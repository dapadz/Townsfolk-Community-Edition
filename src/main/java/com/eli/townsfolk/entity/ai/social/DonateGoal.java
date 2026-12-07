package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.pathfinder.Path;

/** Handles a resident's voluntary contribution to a village institution. */
public final class DonateGoal extends TownsfolkGoal {
    private static final Component TRAVEL = Text.t("village.church.donating");
    private Building church;
    private BlockPos box;
    private Path route;
    private long retryAt;

    public DonateGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean free() {
        return !folk.isChild()
                && folk.getProfession() != Profession.PRIEST
                && !folk.isSleeping()
                && (folk.getProfession() != Profession.GUARD || !ResidentRoutine.guardOnDuty(folk))
                && !folk.isChatting()
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isAttending()
                && folk.getTradingPlayer() == null
                && !folk.isHungry()
                && !folk.isSworn()
                && phase().isSocial()
                && !ResidentRoutine.goHome(folk);
    }

    private int amount(Village village, long day) {
        var debt = village.resourceLoans.get(folk.getUUID());
        if (folk.getLastDonationDay() == day || debt != null && debt.balance > 0) return 0;
        int affordable = (folk.spendable() - VillageEconomy.FOOD_RESERVE) / 100;
        if (affordable < 1) return 0;
        float generosity = folk.getPersonality().generosity;
        // A day off is not a donation. Check again if the church becomes reachable later.
        int period = Math.max(2, Math.round(5 / generosity));
        if (!Calendar.isSunday(day) && Math.floorMod(folk.getUUID().hashCode() + day, period) != 0)
            return 0;
        return Math.min(affordable, Math.max(1, Math.round(generosity)));
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < retryAt || !free()) return false;
        retryAt = now + 140 + Math.floorMod(folk.getId(), 110);
        Village village = village();
        if (village == null || amount(village, Calendar.day(level())) == 0) return false;
        for (Building candidate :
                village.buildingsOf(BuildingType.CHURCH).stream()
                        .sorted(
                                Comparator.comparingDouble(
                                        b -> b.doorPos.distSqr(folk.blockPosition())))
                        .toList()) {
            for (BlockPos chest : StorageAccess.positions(level(), candidate.containers)) {
                var store = StorageAccess.container(level(), chest);
                if (store == null
                        || !WorkSupplies.room(
                                store, ModComponents.mark(new ItemStack(Items.EMERALD)))) continue;
                route = null;
                if (!NavigationTargets.atInteraction(folk, chest, candidate, 2.6)) {
                    route = NavigationTargets.interactionPath(folk, chest, candidate, 2.6);
                    if (route == null) {
                        if (NavigationTargets.deferred(folk)) return false;
                        continue;
                    }
                }
                church = candidate;
                box = chest;
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        return box != null
                && free()
                && village() != null
                && village().buildings.get(church.framePos.asLong()) == church;
    }

    @Override
    public void start() {
        startTrip();
        folk.setWorkStatus(TRAVEL);
        if (route != null && !continueTrip(() -> roadNavigation().followInteraction(route, .58)))
            box = null;
    }

    @Override
    public void tick() {
        if (box == null) return;
        if (NavigationTargets.atInteraction(folk, box, church, 2.6)) {
            roadNavigation().stop();
            if (StorageAccess.positions(level(), church.containers).contains(box)) give();
            box = null;
        } else if (!continueTrip(() -> approachForTrip(box, church, 2.6, .58))) {
            box = null;
        } else if (!isReplanning()) {
            folk.setWorkStatus(TRAVEL);
        }
    }

    private void give() {
        long day = Calendar.day(level());
        Village village = village();
        int amount = amount(village, day);
        var store = StorageAccess.container(level(), box);
        if (store == null || amount < 1) return;
        int given =
                amount
                        - Village.insert(
                                        store,
                                        ModComponents.mark(new ItemStack(Items.EMERALD, amount)))
                                .getCount();
        if (given == 0) return;
        folk.spend(given * 100);
        folk.addHappiness(3);
        folk.setLastDonationDay(day);
        village.tithesToday += given;
        village.contentsChanged();
        VillageSavedData.get(level()).setDirty();
        swing();
        playSound(SoundEvents.AMETHYST_BLOCK_CHIME, .5F, 1.3F);
        level().sendParticles(
                        ParticleTypes.HAPPY_VILLAGER,
                        folk.getX(),
                        folk.getY() + 1.8,
                        folk.getZ(),
                        3,
                        .2,
                        .2,
                        .2,
                        0);
    }

    @Override
    public void stop() {
        roadNavigation().stop();
        if (folk.getWorkStatus().equals(TRAVEL)) folk.setWorkStatus(Component.empty());
        box = null;
        route = null;
        retryAt = level().getGameTime() + 200;
    }
}
