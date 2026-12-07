package com.eli.townsfolk.entity.ai.trade;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.EnumSet;
import java.util.Set;

/** Handles purchases made by a visiting merchant from village stock. */
public final class MerchantBuyGoal extends TownsfolkGoal {
    private static final double REACH = 2.8;
    private Village host;
    private StorageAccess.Trip trip;
    private long retryAt;
    private int ticks;

    public MerchantBuyGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (folk.isSleeping()
                || folk.isLeaving()
                || folk.getTradingPlayer() != null
                || folk.getPurse() <= 0
                || level().getGameTime() < retryAt) return false;
        retryAt = level().getGameTime() + 200;
        host = VillageManager.get(level()).byId(folk.getVisitVillageId());
        if (host == null || !host.isInside(folk.blockPosition())) return false;
        trip =
                StorageAccess.purchaseTrip(
                        folk, host, VillageEconomy::exportable, Set.of(), REACH, false);
        return trip != null;
    }

    @Override
    public boolean canContinueToUse() {
        return trip != null
                && !folk.isSleeping()
                && !folk.isLeaving()
                && folk.getTradingPlayer() == null
                && ticks < 900;
    }

    @Override
    public void start() {
        ticks = 0;
        startTrip();
        if (trip.route() != null)
            continueTrip(() -> roadNavigation().followInteraction(trip.route(), .65));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (trip == null) return;
        ticks++;
        var shelf = trip.source();
        if (NavigationTargets.atInteraction(folk, shelf.chest(), null, REACH)) {
            var goods = host.economy.sellToMerchant(folk, shelf.chest(), shelf.seller(), REACH);
            if (!goods.isEmpty()) {
                folk.addToInventory(goods);
                retryAt = level().getGameTime() + 1600;
            } else StorageAccess.blocked(folk, shelf.chest());
            trip = null;
        } else if (!continueTrip(() -> approachForTrip(shelf.chest(), null, REACH, .65))) {
            StorageAccess.blocked(folk, shelf.chest());
            trip = null;
        }
    }

    @Override
    public void stop() {
        roadNavigation().stop();
        trip = null;
        host = null;
    }
}
