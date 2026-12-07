package com.eli.townsfolk.entity.ai.farming;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.FarmPlots;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** A vine has one claim for the whole column. A stem instead claims the actual fruit. */
public record FieldHarvest(BlockPos soil, BlockPos part) {
    BlockPos access() {
        return part.getY() == soil.getY() + 1 ? part : soil.above();
    }

    boolean valid(ServerLevel level, Village village, Building farm) {
        return LoadedChunks.contains(level, soil)
                && LoadedChunks.contains(level, part)
                && AgriculturalFields.rule(farm, soil).mode() != AgriculturalFields.Mode.PAUSE
                && FarmPlots.bed(level, soil)
                && farm.ownsFarmBed(village, soil)
                && part.equals(
                        FarmPlots.ripePart(
                                level, village, farm, soil, level.getBlockState(soil.above())));
    }

    /**
     * A returning worker uses the same harvest and replanting rules as a live farmer. The storage
     * transaction calls the action only after accepting the entire yield.
     */
    public boolean harvestStored(
            ServerLevel level,
            Village village,
            Building farm,
            TownsfolkEntity worker,
            BiPredicate<List<ItemStack>, BooleanSupplier> collect) {
        if (!valid(level, village, farm)
                || !village.farms.available(access(), worker.getUUID(), level.getGameTime()))
            return false;
        var before = level.getBlockState(part);
        var harvest = plan(level, village, farm, worker, worker, 0);
        if (harvest == null) return false;
        return collect.test(
                harvest.drops(),
                () -> {
                    var seed = harvest.reserve();
                    if (level.getBlockState(part) != before || !valid(level, village, farm))
                        return false;
                    if (!seed.isEmpty()
                            && worker.inventory.getItems().stream().noneMatch(s -> s == seed))
                        return false;
                    if (!apply(level, farm, harvest)) return false;
                    if (!seed.isEmpty()) {
                        village.economy.useForWork(worker, seed.copyWithCount(1));
                        seed.shrink(1);
                        worker.inventory.setChanged();
                    }
                    return true;
                });
    }

    FarmerWorkGoal.@Nullable Harvest plan(
            ServerLevel level,
            Village village,
            Building farm,
            TownsfolkEntity worker,
            TownsfolkEntity owner,
            int bonus) {
        var root = level.getBlockState(soil.above());
        var rule = AgriculturalFields.rule(farm, soil);
        Item seed = FarmPlots.plantingItem(root);
        boolean annual = part.equals(soil.above()) && !FarmPlots.perennial(root) && seed != null;
        boolean replant =
                annual
                        && switch (rule.mode()) {
                            case KEEP -> true;
                            case SINGLE -> AgriculturalFields.seed(rule.seedId()) == seed;
                            case DEMAND ->
                                    new FieldSowing(level, village, farm, owner).retain(part, seed);
                            case HARVEST, PAUSE -> false;
                        };
        return FarmerWorkGoal.planHarvest(
                level,
                worker,
                part,
                level.getBlockState(part),
                part.equals(soil.above()) ? bonus : 0,
                worker == owner,
                replant);
    }

    /**
     * Commit only when the replacement and every drop fit, and remember a failed annual replant.
     */
    boolean apply(ServerLevel level, Building farm, FarmerWorkGoal.Harvest harvest) {
        var root = level.getBlockState(soil.above());
        if (!level.setBlock(part, harvest.replacement(), 3)) return false;
        boolean gap =
                harvest.replacement().isAir()
                        && !FarmPlots.perennial(root)
                        && AgriculturalFields.rule(farm, soil).mode()
                                == AgriculturalFields.Mode.KEEP;
        if (gap || harvest.replacement().isAir() || farm.agriculture.missing(soil) != null)
            farm.agriculture.remember(soil, gap ? FarmPlots.plantingItem(root) : null);
        return true;
    }
}
