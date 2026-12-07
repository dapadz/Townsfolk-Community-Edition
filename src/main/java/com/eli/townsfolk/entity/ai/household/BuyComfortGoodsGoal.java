package com.eli.townsfolk.entity.ai.household;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Shops;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A bounded household demand for the new non-food products, paid from the buyer's purse. */
public final class BuyComfortGoodsGoal extends TownsfolkGoal {
    private Building shop;
    private BlockPos chest;
    private int retry, ticks;

    public BuyComfortGoodsGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean wanted(ItemStack stack) {
        return stack.is(ModItems.WOOL_CLOTHES.get()) || stack.is(Items.BOOK);
    }

    @Override
    public boolean canUse() {
        if (--retry > 0) return false;
        retry = 300;
        if (village() == null
                || folk.isChild()
                || folk.isIll()
                || folk.isSleeping()
                || folk.isJailed()
                || folk.isUnderArrest()
                || !isEvening()
                || folk.getPurse() < 200
                || Calendar.day(level()) - folk.services.lastPurchaseDay < 7) return false;
        shop = Shops.nearestWith(level(), village(), this::wanted, folk.blockPosition());
        chest = shop == null ? null : Shops.chestPos(level(), shop);
        return chest != null;
    }

    @Override
    public void start() {
        ticks = 0;
        walkTo(chest, .65);
    }

    @Override
    public boolean canContinueToUse() {
        return chest != null
                && ++ticks < 300
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest();
    }

    @Override
    public void tick() {
        if (!isNear(chest, 3) || !canUseContainer(chest)) {
            if (ticks % 20 == 0) walkTo(chest, .65);
            return;
        }
        ItemStack bought = folk.buyAt(village(), chest, shop, this::wanted, 1, true, 3);
        if (!bought.isEmpty()) {
            folk.addHappiness(5);
            if (bought.is(Items.BOOK)) folk.addXp(8);
            folk.services.lastPurchaseDay = Calendar.day(level());
        }
        chest = null;
    }

    @Override
    public void stop() {
        folk.getNavigation().stop();
        chest = null;
        retry = 300;
    }
}
