package com.eli.townsfolk.entity.ai.farming;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.farming.FarmPlots;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.pathfinder.Path;

/** Performs a harvest task at a suitable crop within the worker's reach. */
public final class HarvestJobGoal extends TownsfolkGoal {
    private static final int PAY = 8;
    private static final double REACH = 2.5;
    private static final int MIN_RIPE = 3;
    private final Map<BlockPos, Long> blocked = new HashMap<>();
    private TownsfolkEntity farmer;
    private Building farm;
    private BlockPos crop;
    private FieldHarvest targetCrop;
    private Path route;
    private long retryAt;
    private int ticks;

    public HarvestJobGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private static boolean canPay(TownsfolkEntity owner) {
        return owner.canAfford(PAY) && owner.getPurse() >= VillageEconomy.FOOD_RESERVE + PAY;
    }

    @Override
    public boolean canUse() {
        var village = village();
        long now = level().getGameTime();
        if (village == null
                || phase() != Schedule.Activity.WORK
                || folk.isHungry()
                || folk.isIll()
                || folk.isSleeping()
                || folk.isJailed()
                || now < retryAt) return false;
        retryAt = now + 180;
        blocked.values().removeIf(until -> until <= now);
        for (var candidate : village.buildingsOf(BuildingType.FARM)) {
            if (!village.farms.helperRoom(candidate, folk.getUUID(), now)) continue;
            var owner = Shops.keeper(village, candidate);
            if (owner == null || !canPay(owner) || candidate.shopBusy) continue;
            var ready = nearestRipe(village, candidate, now);
            if (candidate.containers.isEmpty()) continue;
            for (var target : ready) {
                BlockPos pos = target.access();
                route = null;
                if (!NavigationTargets.atInteraction(folk, pos, null, REACH)) {
                    route = NavigationTargets.interactionPath(folk, pos, null, REACH);
                    if (route == null) {
                        if (NavigationTargets.deferred(folk)) {
                            retryAt = now + 10;
                            return false;
                        }
                        blocked.put(pos, now + 1200);
                        continue;
                    }
                }
                if (!village.farms.claim(pos, folk.getUUID(), now)) continue;
                village.farms.startHarvest(candidate, folk.getUUID(), now);
                farmer = owner;
                farm = candidate;
                crop = pos;
                targetCrop = target;
                return true;
            }
        }
        return false;
    }

    private List<FieldHarvest> nearestRipe(Village village, Building candidate, long now) {
        BlockPos from = folk.blockPosition();
        List<FieldHarvest> nearest = new ArrayList<>(MIN_RIPE);
        int ripe = 0;
        for (BlockPos soil : candidate.farmBeds(level())) {
            if (!LoadedChunks.contains(level(), soil)
                    || !FarmPlots.bed(level(), soil)
                    || AgriculturalFields.rule(candidate, soil).mode()
                            == AgriculturalFields.Mode.PAUSE) continue;
            var part = FarmPlots.ripePart(level(), village, candidate, soil, state(soil.above()));
            if (part == null) continue;
            var target = new FieldHarvest(soil, part);
            var pos = target.access();
            if (!village.farms.available(pos, folk.getUUID(), now)) continue;
            int slot = 0;
            while (slot < nearest.size()
                    && nearest.get(slot).access().distSqr(from) <= pos.distSqr(from)) slot++;
            if (slot == MIN_RIPE || !candidate.ownsFarmBed(village, soil)) continue;
            ripe++;
            if (blocked.containsKey(pos)) continue;
            if (nearest.size() == MIN_RIPE) nearest.removeLast();
            nearest.add(slot, target);
        }
        return ripe >= MIN_RIPE ? nearest : List.of();
    }

    @Override
    public boolean canContinueToUse() {
        return crop != null
                && village() != null
                && phase() == Schedule.Activity.WORK
                && farmer.isAlive()
                && farmer.getProfession() == Profession.FARMER
                && !folk.isHungry()
                && !folk.isIll()
                && !folk.isSleeping()
                && !folk.isJailed()
                && ticks < 450;
    }

    @Override
    public void start() {
        ticks = 0;
        startTrip();
        if (route != null) continueTrip(() -> roadNavigation().followInteraction(route, .65));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        var village = village();
        if (crop == null || village == null) return;
        ticks++;
        if (targetCrop == null
                || !targetCrop.valid(level(), village, farm)
                || !village.farms.claim(crop, folk.getUUID(), level().getGameTime())) {
            crop = null;
            return;
        }
        folk.setWorkStatus(Text.t("village.economy.harvest_job"));
        if (NavigationTargets.atInteraction(folk, crop, null, REACH)) {
            if (Shops.isKeeperOf(village, farm, farmer) && !farm.shopBusy && canPay(farmer))
                harvest(village);
            crop = null;
        } else if (!continueTrip(() -> approachForTrip(crop, null, REACH, .65))) {
            blocked.put(crop, level().getGameTime() + 1200);
            crop = null;
        }
    }

    private void harvest(Village village) {
        var harvest = targetCrop.plan(level(), village, farm, folk, farmer, 0);
        if (harvest == null) return;
        ItemStack goods =
                harvest.drops().stream()
                        .filter(
                                stack ->
                                        !stack.isEmpty()
                                                && FarmGoods.crop(stack)
                                                && !FarmGoods.fieldSeed(stack))
                        .findFirst()
                        .orElse(ItemStack.EMPTY);
        if (goods.isEmpty()) return;
        if (!FarmerWorkGoal.fits(farmer, harvest) || !targetCrop.apply(level(), farm, harvest))
            return;
        int paid = farmer.spend(PAY);
        folk.earn(paid);
        village.economy.workingExpense(farmer, paid);
        for (ItemStack drop : harvest.drops()) {
            if (drop.isEmpty()) continue;
            ItemStack rest = farmer.addToInventory(ModComponents.mark(drop.copy()));
            if (!rest.isEmpty()) folk.spawnAtLocation(rest);
        }
        village.economy.record(
                level(),
                farmer.getFolkName(),
                folk.getFolkName(),
                goods,
                paid,
                VillageEconomy.Purpose.WORK);
    }

    @Override
    public void stop() {
        roadNavigation().stop();
        if (village() != null) village().farms.release(folk.getUUID());
        crop = null;
        targetCrop = null;
        farmer = null;
        farm = null;
        route = null;
    }
}
