package com.eli.townsfolk.entity.ai.guard;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

/** Collect one town-funded meal inside the mess during each watch's break. */
public final class GuardLunchGoal extends EatGoal {
    private long retryAt;
    private long shift;
    private BlockPos lastFailedStand;
    private long avoidUntil;

    public GuardLunchGoal(TownsfolkEntity folk) {
        super(folk);
    }

    private boolean onBreak() {
        return phase() == Schedule.Activity.BREAK
                && !folk.isSworn()
                && folk.getTarget() == null
                && !folk.isSleeping()
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest();
    }

    @Override
    public boolean canUse() {
        Village village = village();
        if (level().getGameTime() < retryAt || village == null || !onBreak()) return false;
        shift = Calendar.day(level()) * 3 + ResidentRoutine.guardShift(folk).ordinal();
        if (folk.services.lastGuardLunch == shift) return false;
        retryAt = level().getGameTime() + 60;
        var kitchens =
                village.buildingsOf(BuildingType.GUARD_KITCHEN).stream()
                        .filter(kitchen -> kitchen.enclosed)
                        .sorted(
                                Comparator.comparingDouble(
                                        kitchen -> kitchen.doorPos.distSqr(folk.blockPosition())))
                        .toList();
        for (Building kitchen : kitchens) {
            for (BlockPos chest : kitchen.containers) {
                var store = StorageAccess.container(level(), chest);
                if (store == null || WorkSupplies.count(store, VillageEconomy::meal) == 0) continue;
                var source = new StorageAccess.Source(chest, null);
                if (NavigationTargets.atInteraction(folk, chest, kitchen, REACH)) {
                    dineAt(kitchen, new StorageAccess.Trip(source, null));
                    return true;
                }
                // Allow some room for the final step and for staff already at the stove.
                // A position on top of a counter is only a fallback in a cramped mess.
                var path =
                        NavigationTargets.interactionPath(
                                folk,
                                chest,
                                kitchen,
                                1.8,
                                point ->
                                        point.getY() == chest.getY()
                                                && freeApproach(point)
                                                && level().getEntitiesOfClass(
                                                                TownsfolkEntity.class,
                                                                new AABB(point),
                                                                other ->
                                                                        other != folk
                                                                                && other.isAlive())
                                                        .isEmpty());
                if (path == null && !NavigationTargets.deferred(folk))
                    path =
                            NavigationTargets.interactionPath(
                                    folk, chest, kitchen, REACH, this::freeApproach);
                if (path != null) {
                    dineAt(kitchen, new StorageAccess.Trip(source, path));
                    return true;
                }
                if (NavigationTargets.deferred(folk)) return false;
            }
        }
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        return onBreak() && super.canContinueToUse();
    }

    @Override
    protected void failedApproach(BlockPos stand) {
        lastFailedStand = stand.immutable();
        avoidUntil = level().getGameTime() + 200;
    }

    private boolean freeApproach(BlockPos point) {
        return level().getGameTime() >= avoidUntil || !point.equals(lastFailedStand);
    }

    @Override
    protected void finishedMeal() {
        folk.services.lastGuardLunch = shift;
        lastFailedStand = null;
    }
}
