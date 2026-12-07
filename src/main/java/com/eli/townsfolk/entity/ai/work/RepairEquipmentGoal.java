package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.MunicipalSupply;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.production.IndustryRecipes;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** Obtains repairs for worn equipment before the resident returns to work. */
public final class RepairEquipmentGoal extends TownsfolkGoal {
    private static final double REACH = 2.8;
    private final boolean publicEquipment;
    private ItemStack item;
    private BlockPos point;
    private Building shop;
    private TownsfolkEntity artisan;
    private long retryAt;
    private int ticks;

    public RepairEquipmentGoal(TownsfolkEntity folk, boolean publicEquipment) {
        super(folk);
        this.publicEquipment = publicEquipment;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private static BuildingType workshop(ItemStack item, boolean municipal) {
        return municipal
                        || item.is(net.minecraft.world.item.Items.STONE_SWORD)
                        || item.is(net.minecraft.world.item.Items.IRON_SWORD)
                ? BuildingType.ARMORER_SHOP
                : BuildingType.TOOL_WORKSHOP;
    }

    public static boolean canFindService(TownsfolkEntity folk, ItemStack item, boolean municipal) {
        if (!IndustryRecipes.worn(item) || folk.getVillage() == null) return false;
        var village = folk.getVillage();
        ServerLevel level = (ServerLevel) folk.level();
        int cash = municipal ? village.economy.publicCash(level) : VillageEconomy.cash(folk);
        if (cash < IndustryRecipes.repairPrice(item)) return false;
        return village.buildingsOf(workshop(item, municipal)).stream()
                .anyMatch(
                        building -> {
                            var maker = Shops.keeper(village, building);
                            return maker != null
                                    && IndustryRecipes.repairMaterial(item) != null
                                    && WorkSupplies.count(
                                                    maker.services.supplies,
                                                    IndustryRecipes.repairMaterial(item))
                                            > 0;
                        });
    }

    private ItemStack findWorn() {
        if (!publicEquipment) return folk.getTool();
        if (IndustryRecipes.worn(folk.getMainHandItem())) return folk.getMainHandItem();
        if (IndustryRecipes.worn(folk.getOffhandItem())) return folk.getOffhandItem();
        for (EquipmentSlot slot : MunicipalSupply.ARMOR_SLOTS) {
            if (IndustryRecipes.worn(folk.getItemBySlot(slot))) return folk.getItemBySlot(slot);
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canUse() {
        if (village() == null
                || level().getGameTime() < retryAt
                || folk.getTarget() != null
                || folk.isSleeping()
                || folk.isIll()
                || folk.isJailed()
                || phase() != Schedule.Activity.WORK) return false;
        retryAt = level().getGameTime() + 200;
        item = findWorn();
        if (!canFindService(folk, item, publicEquipment)) return false;
        for (Building candidate : village().buildingsOf(workshop(item, publicEquipment))) {
            var maker = Shops.keeper(village(), candidate);
            var material = IndustryRecipes.repairMaterial(item);
            if (maker == null
                    || material == null
                    || WorkSupplies.count(maker.services.supplies, material) == 0) continue;
            for (BlockPos station : candidate.workstations) {
                if (NavigationTargets.reachable(folk, station, candidate)) {
                    shop = candidate;
                    artisan = maker;
                    point = station;
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        return point != null
                && village() != null
                && folk.getTarget() == null
                && item == findWorn()
                && ticks < 900;
    }

    @Override
    public void start() {
        ticks = 0;
        resetStuck();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (point == null || village() == null) return;
        ticks++;
        if (NavigationTargets.atInteraction(folk, point, shop, REACH)) {
            if (artisan.isAlive()
                    && artisan.getProfession() != Profession.UNEMPLOYED
                    && village().buildings.get(shop.framePos.asLong()) == shop
                    && Shops.isKeeperOf(village(), shop, artisan)) {
                village().economy.repair(level(), folk, artisan, item, publicEquipment);
            }
            point = null;
        } else if (ticks % 20 == 1
                && (roadNavigation().isDone() || checkStuck(100))
                && !walkToInteraction(point, shop, REACH, .65)
                && !NavigationTargets.deferred(folk)) {
            point = null;
        }
    }

    @Override
    public void stop() {
        folk.getNavigation().stop();
        point = null;
        artisan = null;
    }
}
