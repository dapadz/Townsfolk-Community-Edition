package com.eli.townsfolk.entity.ai.health;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;

/** Keeps a patient resting in bed during illness. */
public final class SickInBedGoal extends TownsfolkGoal {
    private Building room;
    private BlockPos bed;
    private BlockPos failedBed;
    private long failedUntil;
    private long retryAt;
    private long nextRoute;
    private long nextAdmission;
    private long nextMeal;
    private long nextRecovery;

    public SickInBedGoal(TownsfolkEntity folk) {
        super(folk);
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override
    public boolean canUse() {
        long now = this.level().getGameTime();
        if (now < this.retryAt
                || !this.needsRest()
                || this.village() == null
                || Hospital.medicalCost(folk) > folk.spendable()) return false;
        this.retryAt = now + 60;
        if (this.admit()) return true;
        this.bed = this.folk.getHomeBed();
        this.room =
                this.bed == null ? null : this.village().homeForBed(this.folk.getUUID(), this.bed);
        if (this.room == null) {
            this.bed = this.village().rentals.bed(this.folk.getUUID());
            if (this.bed != null)
                this.room =
                        com.eli.townsfolk.village.hospitality.InnBookings.innOf(
                                this.village(), this.bed);
        }
        return this.room != null
                && HomeBeds.isPresent(this.level(), this.bed)
                && (this.folk.isSleeping()
                        || NavigationTargets.atInteraction(
                                this.folk, this.bed, this.room, HomeBeds.REACH)
                        || NavigationTargets.interactionPath(
                                        this.folk, this.bed, this.room, HomeBeds.REACH)
                                != null);
    }

    private boolean admit() {
        boolean blocked = this.failedBed != null && this.level().getGameTime() < this.failedUntil;
        BlockPos admission = Hospital.claim(this.folk, blocked ? Set.of(this.failedBed) : Set.of());
        if (admission == null) return false;
        this.bed = admission;
        this.room = Hospital.buildingFor(this.village(), admission);
        return this.room != null;
    }

    private boolean needsRest() {
        return (Hospital.needsCare(this.folk) || Hospital.underObservation(folk))
                && (!this.folk.isHungry() || Hospital.hasBedsideMeal(this.folk))
                && !this.folk.isJailed()
                && !this.folk.isUnderArrest();
    }

    @Override
    public boolean canContinueToUse() {
        if (this.bed == null
                || !this.needsRest()
                || this.village() == null
                || OutpatientGoal.due(folk)
                || Hospital.medicalCost(folk) > folk.spendable()) return false;
        return this.bed.equals(this.folk.services.hospitalBed)
                ? Hospital.needsAdmission(this.folk)
                        && Hospital.validBed(this.level(), this.village(), this.bed)
                        && this.folk.getUUID().equals(this.village().medicalBeds.get(this.bed))
                : this.village().homeForBed(this.folk.getUUID(), this.bed) == this.room
                        || this.bed.equals(this.village().rentals.bed(this.folk.getUUID()))
                                && com.eli.townsfolk.village.hospitality.InnBookings.innOf(
                                                this.village(), this.bed)
                                        == this.room;
    }

    @Override
    public void start() {
        SitGoal.standUp(this.folk);
        if (this.folk.getSleepingPos().filter(pos -> !pos.equals(this.bed)).isPresent())
            this.folk.stopSleeping();
        this.nextRoute = 0;
        this.nextAdmission = this.level().getGameTime() + 180;
        this.nextRecovery = this.level().getGameTime() + 160;
        this.resetStuck();
    }

    @Override
    public void tick() {
        if (this.bed == null || this.room == null) return;
        long now = this.level().getGameTime();
        if (now >= this.nextAdmission) {
            this.nextAdmission = now + 180;
            BlockPos previous = this.bed;
            boolean inWard = previous.equals(this.folk.services.hospitalBed);
            if (this.admit() && !previous.equals(this.bed)) {
                if (this.folk.isSleeping()) this.folk.stopSleeping();
                this.folk.getNavigation().stop();
                this.nextRoute = 0;
            } else if (inWard && this.folk.services.hospitalBed == null) {
                // The clinic lost its staff, equipment or medicine.
                if (this.folk.isSleeping()) this.folk.stopSleeping();
                this.bed = null;
                return;
            }
        }

        this.eat(now);
        if (this.folk.isSleeping()) {
            if (now >= this.nextRecovery) {
                com.eli.townsfolk.village.health.Pharmacy.selfCare(folk);
                this.nextRecovery = now + 160;
                if (!this.folk.isIll() && !this.folk.isHungry() && Hospital.needsCare(folk))
                    this.folk.heal(1.0F);
            }
            return;
        }
        var navigation = (RoadPathNavigation) this.folk.getNavigation();
        if (HomeBeds.isPresent(this.level(), this.bed)
                && this.folk.onGround()
                && NavigationTargets.atInteraction(this.folk, this.bed, this.room, HomeBeds.REACH)
                && !HomeBeds.occupiedByAnother(this.level(), this.folk, this.bed)) {
            navigation.stop();
            this.folk.startSleeping(this.bed);
            this.folk.setWorkStatus(Text.t("text.townsfolk.sickinbedgoal.ill_in_bed.97b7c6"));
            return;
        }
        if (!this.checkStuck(120)
                && (navigation.isInProgress() || navigation.finishInteractionApproach())) return;
        if (now < this.nextRoute) return;
        this.nextRoute = now + 40;
        var path =
                NavigationTargets.interactionPath(this.folk, this.bed, this.room, HomeBeds.REACH);
        if (path != null && navigation.followInteraction(path, .56)) {
            this.resetStuck();
            this.folk.setWorkStatus(
                    Text.t(
                            this.folk.services.hospitalBed != null
                                    ? "townsfolk.health.walking"
                                    : "village.sleep.going_home"));
        } else if (!NavigationTargets.deferred(this.folk)) {
            this.failedBed = this.bed;
            this.failedUntil = now + 240;
            if (this.bed.equals(this.folk.services.hospitalBed)) Hospital.release(this.folk);
            this.bed = null;
        }
    }

    private void eat(long now) {
        if (now < this.nextMeal || !this.folk.isHungry()) return;
        ItemStack food = this.folk.takeFromInventory(VillageEconomy::meal, 1);
        if (food.isEmpty()
                && this.bed.equals(this.folk.services.hospitalBed)
                && this.room.contains(this.folk.blockPosition())) {
            List<BlockPos> nearby =
                    this.room.containers.stream()
                            .filter(
                                    pos ->
                                            NavigationTargets.atInteraction(
                                                    this.folk, pos, this.room, EatGoal.REACH))
                            .toList();
            food = StorageAccess.take(this.level(), nearby, VillageEconomy::meal, 1);
            if (!food.isEmpty()) {
                this.village().contentsChanged();
                this.room.clinic.fed(this.level());
            }
        }
        this.nextMeal = now + (food.isEmpty() ? 80 : 400);
        if (!food.isEmpty()) {
            this.folk.patientRecord.meal(this.folk, food);
            var nutrition = food.get(DataComponents.FOOD);
            this.folk.feed(nutrition == null ? 3 : nutrition.nutrition());
            this.playSound(SoundEvents.GENERIC_EAT, .4F, 1);
        }
    }

    @Override
    public void stop() {
        if (this.bed != null && this.folk.getSleepingPos().filter(this.bed::equals).isPresent())
            this.folk.stopSleeping();
        Hospital.release(this.folk);
        this.folk.getNavigation().stop();
        this.folk.setWorkStatus(Component.empty());
        this.bed = null;
        this.room = null;
    }
}
