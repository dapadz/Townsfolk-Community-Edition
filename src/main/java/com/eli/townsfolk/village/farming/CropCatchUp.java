package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.farming.FieldHarvest;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.food.DrinkWork;
import com.eli.townsfolk.village.food.NativeDrinks;
import com.eli.townsfolk.village.production.ShiftStock;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/** Revisit a bounded stretch of an existing field. Never till, expand a row or place a new vine. */
final class CropCatchUp {
    private static final int MAX_VISITS = 96, MAX_GROWTH = 12;

    private CropCatchUp() {}

    static boolean perform(
            ServerLevel level,
            Village village,
            TownsfolkEntity worker,
            Building site,
            List<Container> stores,
            boolean grow) {
        boolean vineyard = site.type == BuildingType.VINEYARD;
        var beds = vineyard ? site.workstations : site.farmBeds(level);
        if (beds.isEmpty()) return false;
        var stock =
                new ShiftStock(
                        List.of(), stores.isEmpty() ? List.of(worker.inventory) : stores, false);
        int first = level.random.nextInt(beds.size());
        int grown = 0;
        boolean harvested = false;
        var visited = new HashSet<BlockPos>();
        grow &= level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) > 0;
        for (int i = 0; i < Math.min(beds.size(), MAX_VISITS); i++) {
            BlockPos bed = beds.get((first + i) % beds.size());
            if (!LoadedChunks.covers(level, bed.offset(-1, 0, -1), bed.offset(1, 0, 1))) continue;
            BlockPos pos;
            if (vineyard) {
                if (!site.ownsPointsAt(bed)) continue;
                pos = DrinkProduction.vineSoil(level.getBlockState(bed)) ? bed.above() : bed;
                if (!site.ownsPointsAt(pos)
                        || !DrinkProduction.vine(level.getBlockState(pos))
                        || DrinkWork.reserved(level, pos)) continue;
            } else {
                if (!FarmPlots.bed(level, bed)
                        || !site.ownsFarmBed(village, bed)
                        || AgriculturalFields.rule(site, bed).mode()
                                == AgriculturalFields.Mode.PAUSE) continue;
                pos = bed.above();
            }
            // A vineyard survey can contain both the soil and its bush.
            if (!visited.add(pos)
                    || !village.farms.available(pos, worker.getUUID(), level.getGameTime()))
                continue;
            var plant = level.getBlockState(pos);
            if (grow && grown < MAX_GROWTH && advance(level, pos, plant, vineyard)) {
                grown++;
                plant = level.getBlockState(pos);
            }
            if (!harvested) {
                if (vineyard) {
                    harvested = harvestGrapes(level, pos, plant, stock);
                } else {
                    var ripe = FarmPlots.ripePart(level, village, site, bed, plant);
                    if (ripe != null
                            && LoadedChunks.covers(
                                    level, ripe.offset(-1, 0, -1), ripe.offset(1, 0, 1)))
                        harvested =
                                new FieldHarvest(bed, ripe)
                                        .harvestStored(
                                                level, village, site, worker, stock::collect);
                }
            }
            if (harvested && (!grow || grown == MAX_GROWTH)) break;
        }
        return harvested || grown > 0;
    }

    /** One stage for each cultivated plant. Credit earned in daylight may be claimed at night. */
    private static boolean advance(
            ServerLevel level, BlockPos pos, BlockState plant, boolean vineyard) {
        if (plant.isAir()
                || FarmPlots.giant(plant)
                || !plant.isRandomlyTicking()
                || !(plant.getBlock().getStateDefinition().getProperty("age")
                        instanceof IntegerProperty age)
                || level.getRawBrightness(pos, 0) < 9
                || !plant.canSurvive(level, pos)) return false;
        int current = plant.getValue(age);
        if (!age.getPossibleValues().contains(current + 1)) return false;
        if (vineyard && !plant.is(ModBlocks.GRAPE_CROP.get())) {
            // Bare trellises are not vines. Only a planted lattice has a variety attached.
            if (current >= 3 || grape(level, pos, plant).isEmpty()) return false;
            return setVineAge(level, pos, plant, age, current + 1);
        }
        if (!(plant.getBlock() instanceof CropBlock crop)
                || crop.isMaxAge(plant)
                || FarmPlots.plantingItem(plant) == null) return false;
        return level.setBlock(pos, plant.setValue(age, current + 1), 2);
    }

    private static boolean harvestGrapes(
            ServerLevel level, BlockPos pos, BlockState plant, ShiftStock stock) {
        if (plant.is(ModBlocks.GRAPE_CROP.get()) && plant.getBlock() instanceof CropBlock crop) {
            return crop.isMaxAge(plant)
                    && stock.collect(
                            List.of(new ItemStack(ModItems.GRAPES.get(), 3)),
                            () ->
                                    level.getBlockState(pos) == plant
                                            && level.setBlock(pos, crop.getStateForAge(0), 3));
        }
        // Vinery permits picking at 3. Lattices can continue to 4 before the next visit.
        if (!(plant.getBlock().getStateDefinition().getProperty("age")
                        instanceof IntegerProperty age)
                || plant.getValue(age) < 3
                || !age.getPossibleValues().contains(1)) return false;
        var fruit = grape(level, pos, plant);
        return !fruit.isEmpty()
                && stock.collect(
                        List.of(fruit),
                        () ->
                                level.getBlockState(pos) == plant
                                        && setVineAge(level, pos, plant, age, 1));
    }

    /** Vinery keeps the variety on the trellis entity and mirrors the age of the block there. */
    private static boolean setVineAge(
            ServerLevel level, BlockPos pos, BlockState plant, IntegerProperty age, int value) {
        var next = plant.setValue(age, value);
        if (!level.setBlock(pos, next, 2)) return false;
        if (DrinkProduction.id(plant).endsWith("_lattice") && level.getBlockEntity(pos) != null) {
            var lattice = level.getBlockEntity(pos);
            var data = lattice.saveWithoutMetadata(level.registryAccess());
            data.putInt("Age", value);
            lattice.loadCustomOnly(data, level.registryAccess());
            lattice.setChanged();
            level.sendBlockUpdated(pos, plant, next, 2);
        }
        return true;
    }

    private static ItemStack grape(ServerLevel level, BlockPos pos, BlockState plant) {
        String id = DrinkProduction.id(plant);
        String item =
                switch (id) {
                    case "vinery:white_grape_bush" -> "white_grape";
                    case "vinery:red_grape_bush" -> "red_grape";
                    case "vinery:taiga_grape_bush_white" -> "taiga_grapes_white";
                    case "vinery:taiga_grape_bush_red" -> "taiga_grapes_red";
                    case "vinery:savanna_grape_bush_white" -> "savanna_grapes_white";
                    case "vinery:savanna_grape_bush_red" -> "savanna_grapes_red";
                    default -> "";
                };
        if (id.endsWith("_lattice")) {
            if (NativeDrinks.number(plant, "age") <= 0) return ItemStack.EMPTY;
            var lattice = level.getBlockEntity(pos);
            if (lattice == null) return ItemStack.EMPTY;
            var type = lattice.saveWithoutMetadata(level.registryAccess()).getString("Grape");
            item =
                    switch (type) {
                        case "jungle_red" -> "jungle_grapes_red";
                        case "jungle_white" -> "jungle_grapes_white";
                        default -> "";
                    };
        }
        if (item.isEmpty()) return ItemStack.EMPTY;
        var grapes = DrinkProduction.item("vinery:" + item);
        return grapes == Items.AIR ? ItemStack.EMPTY : new ItemStack(grapes);
    }
}
