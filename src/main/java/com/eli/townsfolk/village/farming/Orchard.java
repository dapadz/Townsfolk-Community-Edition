package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * Harvest an actual fruit state, never remove a tree. Vanilla oak harvests are per rooted trunk.
 */
public final class Orchard {
    private Orchard() {}

    private static final ResourceLocation APPLE = ResourceLocation.parse("vinery:apple_leaves");
    private static final ResourceLocation CHERRY =
            ResourceLocation.parse("vinery:dark_cherry_leaves");
    private static final ResourceLocation BERRY = ResourceLocation.parse("vinery:cherry");

    public static boolean fruit(ItemStack stack) {
        return stack.is(Items.APPLE)
                || stack.is(Items.SWEET_BERRIES)
                || BERRY.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private static boolean oak(BlockState state) {
        return state.is(Blocks.OAK_LOG) || state.is(Blocks.DARK_OAK_LOG);
    }

    public static boolean fruiting(BlockState state) {
        if (oak(state) || state.is(Blocks.SWEET_BERRY_BUSH)) return true;
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return APPLE.equals(id) || CHERRY.equals(id);
    }

    private static BooleanProperty fruitFlag(BlockState state) {
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String key = APPLE.equals(id) ? "has_apples" : CHERRY.equals(id) ? "has_cherries" : null;
        return key != null
                        && state.getBlock().getStateDefinition().getProperty(key)
                                instanceof BooleanProperty flag
                ? flag
                : null;
    }

    private static boolean rooted(
            ServerLevel level, Building garden, BlockPos trunk, BlockState state) {
        if (garden.pickedTrees.contains(trunk.asLong()) && garden.harvestDay >= Calendar.day(level)
                || !level.getBlockState(trunk.below()).is(net.minecraft.tags.BlockTags.DIRT))
            return false;
        // A 2x2 trunk counts once. Ignore wooden structures and player-placed leaves.
        if (LoadedChunks.contains(level, trunk.west())
                        && level.getBlockState(trunk.west()).is(state.getBlock())
                || LoadedChunks.contains(level, trunk.north())
                        && level.getBlockState(trunk.north()).is(state.getBlock())) return false;
        var leaves = state.is(Blocks.OAK_LOG) ? Blocks.OAK_LEAVES : Blocks.DARK_OAK_LEAVES;
        for (int height = 1; height <= 12; height++) {
            var p = trunk.above(height);
            if (!garden.ownsPointsAt(p)) break;
            var top = level.getBlockState(p);
            if (!top.is(state.getBlock()))
                return height >= 3 && top.is(leaves) && !top.getValue(LeavesBlock.PERSISTENT);
        }
        return false;
    }

    public static ItemStack crop(ServerLevel level, Building garden, BlockPos p) {
        if (garden.type != BuildingType.ORCHARD
                || !garden.ownsPointsAt(p)
                || !LoadedChunks.contains(level, p)) return ItemStack.EMPTY;
        var state = level.getBlockState(p);
        if (oak(state))
            return rooted(level, garden, p, state) ? new ItemStack(Items.APPLE) : ItemStack.EMPTY;
        if (state.is(Blocks.SWEET_BERRY_BUSH) && state.getValue(SweetBerryBushBlock.AGE) == 3)
            return new ItemStack(Items.SWEET_BERRIES, 2);
        var flag = fruitFlag(state);
        if (flag == null
                || !state.getValue(flag)
                || !(state.getBlock().getStateDefinition().getProperty("age")
                        instanceof IntegerProperty age)
                || state.getValue(age) != 3) return ItemStack.EMPTY;
        return new ItemStack(
                flag.getName().equals("has_apples")
                        ? Items.APPLE
                        : BuiltInRegistries.ITEM.get(BERRY));
    }

    public static BlockPos next(ServerLevel level, Building garden, BlockPos origin, int offset) {
        var ripe =
                garden.workstations.stream()
                        .filter(p -> !crop(level, garden, p).isEmpty())
                        .sorted(Comparator.comparingDouble(p -> p.distSqr(origin)))
                        .toList();
        return ripe.isEmpty() ? null : ripe.get(Math.floorMod(offset, ripe.size()));
    }

    public static boolean pick(ServerLevel level, Building garden, BlockPos p, ItemStack expected) {
        if (expected.isEmpty() || !ItemStack.matches(crop(level, garden, p), expected))
            return false;
        var state = level.getBlockState(p);
        if (oak(state)) {
            long day = Calendar.day(level);
            if (garden.harvestDay < day) {
                garden.harvestDay = day;
                garden.pickedTrees.clear();
            }
            VillageSavedData.get(level).setDirty();
            return garden.pickedTrees.add(p.asLong());
        }
        var flag = fruitFlag(state);
        if (flag != null
                && state.getBlock().getStateDefinition().getProperty("age")
                        instanceof IntegerProperty age)
            return level.setBlock(p, state.setValue(flag, false).setValue(age, 1), 3);
        return state.is(Blocks.SWEET_BERRY_BUSH)
                && level.setBlock(p, state.setValue(SweetBerryBushBlock.AGE, 1), 3);
    }
}
