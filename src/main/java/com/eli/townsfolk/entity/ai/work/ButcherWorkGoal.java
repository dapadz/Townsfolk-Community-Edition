package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.economy.LivestockMarket;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameRules;

/** Only an assigned keeper can sell a particular adult. No hunting around the farm perimeter. */
public final class ButcherWorkGoal extends TownsfolkGoal {
    private static final double REACH = 2.8;
    private LivestockMarket.Offer offer;
    private Building shop;
    private BlockPos target;
    private long next;

    public ButcherWorkGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean available() {
        return village() != null
                && folk.getProfession() == Profession.BUTCHER
                && phase() == Schedule.Activity.WORK
                && folk.getHunger() >= 12
                && !folk.isIll()
                && !folk.isSleeping()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !Events.excusedFromWork(folk);
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < next) return false;
        next = now + 60;
        if (!available()) return false;
        shop = ProfessionBuildings.workplace(folk);
        if (shop == null) return false;
        offer = null;
        if (folk.hasStockFor(shop)) {
            target = Shops.stockPoint(level(), shop, folk);
            if (target == null) folk.setWorkStatus(Text.t("village.animals.storage"));
            return target != null;
        }
        if (Shops.chests(level(), shop).isEmpty() || folk.inventoryFull()) {
            folk.setWorkStatus(Text.t("village.animals.storage"));
            return false;
        }
        // Leather, wool and feathers must never close the meat counter.
        if (Shops.count(level(), shop, TradeTables::isRawCookable) >= 48) {
            folk.setWorkStatus(Text.t("village.herd.enough_meat"));
            return false;
        }
        if (!level().getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return false;
        offer = LivestockMarket.local(folk, null);
        if (offer == null) {
            folk.setWorkStatus(Text.t("village.animals.no_sale"));
            return false;
        }
        target = offer.animal().blockPosition();
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (target == null
                || !available()
                || village().buildings.get(shop.framePos.asLong()) != shop) return false;
        var assignment = village().farms.get(folk.getUUID());
        return assignment != null
                && assignment.building() == shop.framePos.asLong()
                && (offer == null || offer.animal().isAlive());
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        startTrip();
        if (offer != null) folk.setClaimedAnimal(offer.animal().getUUID());
        folk.setWorkStatus(
                Text.t(offer == null ? "village.animals.to_shop" : "village.animals.to_farm"));
    }

    @Override
    public void stop() {
        roadNavigation().stop();
        folk.setClaimedAnimal(null);
        folk.setWorking(false);
        target = null;
        offer = null;
    }

    @Override
    public void tick() {
        if (target == null) return;
        if (offer != null) target = offer.animal().blockPosition();
        Building room = offer == null ? null : offer.farm();
        if (!NavigationTargets.atInteraction(folk, target, room, REACH)) {
            if (!continueTrip(() -> approachForTrip(target, room, REACH, .62))) {
                folk.setWorkStatus(WorkState.BLOCKED.label());
                target = null;
            }
            return;
        }
        roadNavigation().stop();
        if (offer == null) folk.stockShop(shop);
        else if (!folk.inventoryFull()
                && level().getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) {
            var area = offer.animal().getBoundingBox().inflate(2);
            var prior = level().getEntitiesOfClass(ItemEntity.class, area);
            if (LivestockMarket.buyForMeat(folk, offer)) {
                if (ToolKind.SWORD.matches(folk.getTool())) folk.damageTool();
                var drops =
                        level().getEntitiesOfClass(
                                        ItemEntity.class,
                                        area,
                                        item ->
                                                !prior.contains(item)
                                                        && Shops.produces(
                                                                Profession.BUTCHER,
                                                                item.getItem()));
                // Reserve the last available slot for meat before secondary drops.
                drops.sort(
                        Comparator.comparing(item -> !TradeTables.isRawCookable(item.getItem())));
                for (ItemEntity drop : drops) {
                    var rest = folk.addToInventory(ModComponents.mark(drop.getItem().copy()));
                    if (rest.isEmpty()) drop.discard();
                    else drop.setItem(rest);
                }
                folk.addXp(4);
                next = level().getGameTime() + 1;
            }
        }
        target = null;
    }
}
