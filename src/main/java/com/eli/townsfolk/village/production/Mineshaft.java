package com.eli.townsfolk.village.production;

import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Identifies usable mining locations for the village's miners. */
public final class Mineshaft {
    private Mineshaft() {}

    public static long key(Building building) {
        return building.framePos.asLong();
    }

    public static Direction heading(Building building) {
        return building.doorFacing.getOpposite();
    }

    public static BlockPos at(Building building, int count) {
        return building.doorPos.relative(heading(building), count);
    }

    public static int openDepth(Level level, Building building) {
        Direction direction = heading(building);
        BlockPos doorPos = building.doorPos;
        int total = 0;

        for (int index = 1; index <= 32; total = index++) {
            BlockPos position = doorPos.relative(direction, index);
            if (!level.isLoaded(position)
                    || !clear(level, position)
                    || !clear(level, position.above())) {
                break;
            }
        }

        return total;
    }

    public static boolean spent(Level level, @Nullable Village village, Building building) {
        return face(level, village, building).block() == null;
    }

    public static Mineshaft.Face face(Level level, @Nullable Village village, Building building) {
        Direction direction = heading(building);
        BlockPos doorPos = building.doorPos;
        int total = 0;

        for (int index = 1; index <= 32; total = index++) {
            BlockPos position = doorPos.relative(direction, index);
            BlockPos position2 = position.above();
            if (!level.isLoaded(position)) {
                return new Mineshaft.Face(total, null, false);
            }

            if (level.getHeight(
                            net.minecraft.world.level.levelgen.Heightmap.Types
                                    .MOTION_BLOCKING_NO_LEAVES,
                            position2.getX(),
                            position2.getZ())
                    <= position2.getY()) {
                return new Mineshaft.Face(total, null, false);
            }

            boolean enabled = clear(level, position);
            boolean enabled2 = clear(level, position2);
            if (!enabled || !enabled2) {
                if (!enabled && workable(level, village, building, position)) {
                    return new Mineshaft.Face(total, position, false);
                }

                if (!enabled2 && workable(level, village, building, position2)) {
                    return new Mineshaft.Face(total, position2, false);
                }

                return new Mineshaft.Face(total, null, true);
            }
        }

        return new Mineshaft.Face(32, null, false);
    }

    public static boolean workable(
            Level level, @Nullable Village village, Building building, BlockPos pos) {
        BlockState blockState = level.getBlockState(pos);
        if (!isRock(blockState)) {
            return false;
        } else if (blockState.getDestroySpeed(level, pos) < 0.0F) {
            return false;
        } else if (level.getBlockEntity(pos) != null) {
            return false;
        } else {
            return nearFluid(level, pos) ? false : !inAnotherBuilding(village, building, pos);
        }
    }

    public static boolean inAnotherBuilding(
            @Nullable Village village, Building building, BlockPos pos) {
        if (village == null) {
            return false;
        }

        for (Building site : village.buildings.values()) {
            if (!site.framePos.equals(building.framePos) && site.enclosed && site.contains(pos)) {
                return true;
            }
        }

        return false;
    }

    public static boolean nearFluid(Level level, BlockPos pos) {
        for (Direction direction : Direction.values()) {
            if (!level.getBlockState(pos.relative(direction)).getFluidState().isEmpty()) {
                return true;
            }
        }

        return !level.getBlockState(pos).getFluidState().isEmpty();
    }

    public static boolean clear(Level level, BlockPos pos) {
        BlockState blockState = level.getBlockState(pos);
        return !blockState.getFluidState().isEmpty()
                ? false
                : blockState.getCollisionShape(level, pos).isEmpty();
    }

    public static boolean isRock(BlockState state) {
        if (state.isAir()) {
            return false;
        } else {
            return !state.getFluidState().isEmpty()
                    ? false
                    : state.is(BlockTags.BASE_STONE_OVERWORLD)
                            || state.is(BlockTags.STONE_ORE_REPLACEABLES)
                            || state.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)
                            || isOre(state)
                            || state.is(Blocks.GRAVEL)
                            || state.is(Blocks.DIRT)
                            || state.is(Blocks.COARSE_DIRT)
                            || state.is(Blocks.CLAY)
                            || state.is(Blocks.SAND)
                            || state.is(Blocks.CALCITE)
                            || state.is(Blocks.SMOOTH_BASALT);
        }
    }

    public static boolean isOre(BlockState state) {
        return state.is(BlockTags.COAL_ORES)
                || state.is(BlockTags.IRON_ORES)
                || state.is(BlockTags.COPPER_ORES)
                || state.is(BlockTags.GOLD_ORES)
                || state.is(BlockTags.REDSTONE_ORES)
                || state.is(BlockTags.LAPIS_ORES)
                || state.is(BlockTags.DIAMOND_ORES)
                || state.is(BlockTags.EMERALD_ORES)
                || state.is(Blocks.ANCIENT_DEBRIS)
                || state.is(Blocks.AMETHYST_CLUSTER);
    }

    public record Face(int depth, @Nullable BlockPos block, boolean blocked) {}
}
