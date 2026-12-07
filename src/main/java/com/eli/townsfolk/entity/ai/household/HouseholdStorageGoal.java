package com.eli.townsfolk.entity.ai.household;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.pathfinder.Path;

/** Physical trips between a private reserve and the assigned business. */
public final class HouseholdStorageGoal extends TownsfolkGoal {
    private long retryAt;
    private Building home, shop;
    private BlockPos target;
    private Path route;
    private boolean collecting, delivering;
    private Component status;

    public HouseholdStorageGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean available() {
        return !folk.isSleeping()
                && !folk.isIll()
                && !folk.isChild()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isSworn()
                && !folk.isAttending()
                && folk.getTradingPlayer() == null
                && !ResidentRoutine.goHome(folk)
                && !ResidentRoutine.criticalHunger(folk)
                && village() != null;
    }

    @Override
    public boolean canUse() {
        if (level().getGameTime() < retryAt || !available()) return false;
        retryAt = level().getGameTime() + 180 + Math.floorMod(folk.getId(), 59);
        var chests = HouseholdStorage.chests(folk);
        if (chests.isEmpty()) return false;
        home = village().homeOf(folk.getUUID());
        var assignment = village().farms.get(folk.getUUID());
        shop = assignment == null ? null : village().buildings.get(assignment.building());
        boolean stock = folk.hasStockFor(shop);
        // The workplace delivery goal gets first refusal. Never interpret a deferred request as a
        // full shop.
        if (stock
                && (Shops.stockPoint(level(), shop, folk) != null
                        || NavigationTargets.deferred(folk))) return false;
        boolean unload =
                !folk.inventoryEmpty()
                        && (stock || folk.inventoryFull() || phase() == Schedule.Activity.LEISURE);
        delivering = false;
        for (BlockPos chest : chests) {
            var store = StorageAccess.container(level(), chest);
            if (store == null) continue;
            collecting = !(unload && HouseholdStorage.accepts(folk, store));
            if (collecting
                    && (phase() != Schedule.Activity.WORK
                            || stock
                            || !HouseholdStorage.restock(folk, shop, chest, false))) continue;
            route = null;
            if (!NavigationTargets.atInteraction(folk, chest, home, HouseholdStorage.REACH)) {
                route =
                        NavigationTargets.interactionPath(
                                folk, chest, home, HouseholdStorage.REACH);
                if (route == null) {
                    if (NavigationTargets.deferred(folk)) return false;
                    continue;
                }
            }
            target = chest;
            return true;
        }
        return false;
    }

    @Override
    public void start() {
        startTrip();
        status = Text.t(collecting ? "village.home.restock" : "village.home.unloading");
        folk.setWorkStatus(status);
        if (route != null && !continueTrip(() -> roadNavigation().followInteraction(route, .65)))
            target = null;
    }

    @Override
    public boolean canContinueToUse() {
        return target != null
                && available()
                && village().homeOf(folk.getUUID()) == home
                && (!collecting || village().buildings.get(shop.framePos.asLong()) == shop);
    }

    @Override
    public void tick() {
        if (target == null) return;
        if (NavigationTargets.atInteraction(
                folk, target, delivering ? null : home, HouseholdStorage.REACH)) {
            roadNavigation().stop();
            if (delivering) folk.stockShop(shop);
            else if (!collecting) HouseholdStorage.store(folk, target);
            else if (HouseholdStorage.restock(folk, shop, target, true)) {
                // A failed return walk leaves the batch in the producer's inventory.
                delivering = true;
                target = Shops.stockPoint(level(), shop, folk);
                startTrip();
                return;
            }
            target = null;
        } else if (!continueTrip(
                () ->
                        approachForTrip(
                                target, delivering ? null : home, HouseholdStorage.REACH, .65))) {
            target = null;
        } else if (!isReplanning()) {
            folk.setWorkStatus(status);
        }
    }

    @Override
    public void stop() {
        roadNavigation().stop();
        if (folk.getWorkStatus().equals(status)) folk.setWorkStatus(Component.empty());
        target = null;
        route = null;
        retryAt = level().getGameTime() + 160;
    }
}
