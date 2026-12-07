package com.eli.townsfolk.entity.ai.household;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.WorkState;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.pathfinder.Path;

/** Locates a bed and manages arrival, sleep and waking as the resident's schedule changes. */
public final class SleepGoal extends TownsfolkGoal {
    private static final String BLOCKED = "text.townsfolk.sleepgoal.cannot_reach_their_bed.6c916f";
    private Village village;
    private Building home;
    private BlockPos bed;
    private BlockPos destination;
    private long nextCheck;
    private long nextRecovery;

    public SleepGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override
    public boolean canUse() {
        long now = this.level().getGameTime();
        if (now < this.nextCheck || !ResidentRoutine.goHome(this.folk) || !this.canRest()) {
            return false;
        }

        Village village = this.village();
        if (village == null) {
            return false;
        }
        BlockPos bed = this.folk.getHomeBed();
        if (bed == null || !this.folk.getUUID().equals(village.bedOwners.get(bed.asLong()))) {
            bed = village.bedOf(this.folk.getUUID());
        }
        Building home = bed == null ? null : village.homeForBed(this.folk.getUUID(), bed);
        // homeForBed already checks ownership and role, including pensioners awaiting relocation.
        if (home == null) {
            this.nextCheck = now + 100;
            if (village.rentals.rents(folk.getUUID())) return false;
            this.folk.setWorkStatus(
                    Text.t(
                            this.folk.getProfession() == Profession.GUARD
                                    ? "village.upgrade.no_barracks"
                                    : "village.upgrade.no_bed"));
            return false;
        }

        this.village = village;
        this.home = home;
        this.bed = bed;
        this.folk.setHomeBed(bed);
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return this.bed != null
                && (this.isEvening() || this.isNighttime())
                && this.canRest()
                && this.village == this.village()
                && this.village.homeForBed(this.folk.getUUID(), this.bed) == this.home;
    }

    private boolean canRest() {
        return !this.folk.isJailed()
                && !this.folk.isUnderArrest()
                && (this.folk.getLastHurtByMob() == null
                        || this.folk.tickCount - this.folk.getLastHurtByMobTimestamp() >= 60);
    }

    @Override
    public void start() {
        SitGoal.standUp(this.folk);
        if (this.folk.isPassenger()) {
            this.folk.stopRiding();
        }
        if (this.folk.getSleepingPos().filter(pos -> !pos.equals(this.bed)).isPresent()) {
            this.folk.stopSleeping();
        }
        this.nextCheck = this.level().getGameTime() + Math.floorMod(this.folk.getId(), 12);
        this.nextRecovery = this.level().getGameTime() + 160;
        this.folk.setWorking(false);
        this.resetStuck();
    }

    @Override
    public void tick() {
        if (this.bed == null) {
            return;
        }

        long now = this.level().getGameTime();
        if (this.folk.isSleeping()) {
            if (now >= this.nextRecovery
                    && !this.folk.isIll()
                    && !this.folk.isHungry()
                    && this.folk.getSleepingPos().filter(this.bed::equals).isPresent()) {
                this.folk.heal(1.0F);
                this.nextRecovery = now + 160;
            }
            return;
        }
        boolean loaded = HomeBeds.loaded(this.level(), this.bed);
        boolean bedPresent =
                loaded
                        && this.home.contains(this.bed)
                        && HomeBeds.isPresent(this.level(), this.bed);
        var navigation = (RoadPathNavigation) this.folk.getNavigation();
        boolean atBed =
                bedPresent
                        && this.folk.onGround()
                        && NavigationTargets.atInteraction(
                                this.folk, this.bed, this.home, HomeBeds.REACH);
        if (atBed) {
            if (this.destination == null && now < this.nextCheck) {
                return;
            }
            navigation.stop();
            this.destination = null;
            if (!this.isNighttime()) {
                return;
            }
            if (HomeBeds.occupiedByAnother(this.level(), this.folk, this.bed)) {
                this.folk.setWorkStatus(Text.t("village.sleep.bed_occupied"));
                this.nextCheck = now + 20;
            } else {
                this.folk.startSleeping(this.bed);
                this.folk.setWorkStatus(Component.empty());
                this.folk.addHappiness(1);
            }
            return;
        }

        if (this.destination != null
                && this.destination.equals(navigation.getTargetPos())
                && !this.checkStuck(100)
                && (navigation.isInProgress() || navigation.finishInteractionApproach())) {
            return;
        }
        if (now < this.nextCheck) {
            return;
        }

        this.nextCheck = now + 60 + Math.floorMod(this.folk.getId(), 20);
        navigation.stop();
        this.destination = null;
        Path route =
                bedPresent
                        ? NavigationTargets.interactionPath(
                                this.folk, this.bed, this.home, HomeBeds.REACH)
                        : null;
        if (route == null
                && !this.home.contains(this.folk.blockPosition())
                && !NavigationTargets.deferred(this.folk)) {
            route = NavigationTargets.buildingPath(this.folk, this.home);
        }
        if (route != null && navigation.followInteraction(route, 0.62)) {
            this.destination = route.getTarget();
            this.resetStuck();
            this.folk.setWorkStatus(Text.t("village.sleep.going_home"));
        } else if (NavigationTargets.deferred(this.folk)) {
            this.folk.setWorkStatus(WorkState.SEARCH.label());
            this.nextCheck = now + 15 + Math.floorMod(this.folk.getId(), 15);
        } else {
            this.folk.setWorkStatus(
                    Text.t(
                            !loaded
                                    ? "village.upgrade.unloaded_home"
                                    : !bedPresent ? "village.sleep.bed_missing" : BLOCKED));
        }
    }

    @Override
    public void stop() {
        if (this.bed != null && this.folk.getSleepingPos().filter(this.bed::equals).isPresent()) {
            this.folk.stopSleeping();
        }
        this.folk.getNavigation().stop();
        this.village = null;
        this.home = null;
        this.bed = null;
        this.destination = null;
        this.nextCheck = this.level().getGameTime() + 20;
    }
}
