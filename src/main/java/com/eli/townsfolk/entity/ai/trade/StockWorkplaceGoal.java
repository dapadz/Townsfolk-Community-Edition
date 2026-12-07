package com.eli.townsfolk.entity.ai.trade;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.farming.FarmerWorkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;

/** Restocks workplace supplies needed by subsequent production tasks. */
public final class StockWorkplaceGoal extends TownsfolkGoal {
    private Building workplace;
    private BlockPos chest;
    private long retryAt;

    public StockWorkplaceGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (level().getGameTime() < retryAt
                || folk.isSleeping()
                || folk.isChild()
                || folk.isIll()
                || !folk.stocksWorkplace()
                || folk.inventoryEmpty()) return false;
        // The farmer batches harvests and unloads when the bag fills or the field is done.
        // This higher priority goal must not send both farmers back after the first wheat.
        if (folk.getProfession() == Profession.FARMER && folk.activeGoal(FarmerWorkGoal.class))
            return false;
        retryAt = level().getGameTime() + 200;
        workplace = ProfessionBuildings.workplace(folk);
        if (!folk.hasStockFor(workplace)) return false;
        chest = Shops.stockPoint(level(), workplace, folk);
        return chest != null;
    }

    @Override
    public boolean canContinueToUse() {
        return chest != null && !folk.isSleeping() && folk.hasStockFor(workplace);
    }

    @Override
    public void start() {
        startTrip();
    }

    @Override
    public void tick() {
        if (chest == null) return;
        if (NavigationTargets.atInteraction(folk, chest, null, 2.8)) {
            folk.stockShop(workplace);
            chest = null;
        } else if (!continueTrip(() -> approachForTrip(chest, null, 2.8, .65))) {
            StorageAccess.blocked(folk, chest);
            chest = null;
        }
    }

    @Override
    public void stop() {
        folk.getNavigation().stop();
        chest = null;
        workplace = null;
        retryAt = level().getGameTime() + 200;
    }
}
