package com.eli.townsfolk.entity.ai.farming;

import com.eli.townsfolk.village.building.Building;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

/** Searches for an enclosed interior suitable for keeping livestock. */
public final class PenFinder {
    private static final int MAX_CELLS = 1200;
    private static final int TOTAL_CELLS = 2800;
    private static final int MAX_REACH = 64;

    private PenFinder() {}

    public static @Nullable Set<BlockPos> interior(Level level, Building building) {
        if (building == null) {
            return null;
        }

        long gameTime = level.getGameTime();
        long time = building.penCells == null ? 12000L : 1200L;
        if (Math.abs(gameTime - building.penFoundAt) < time) {
            return building.penCells;
        }

        HashSet<BlockPos> set = new HashSet<>();
        set.add(building.doorPos.immutable());
        set.add(building.doorPos.above());
        set.add(building.doorPos.below());
        List<BlockPos> posList = starts(level, building, set);
        if (posList.isEmpty()) {
            building.penFoundAt = gameTime - time + 100L;
            return building.penCells;
        }

        building.penFoundAt = gameTime;
        HashSet<BlockPos> set2 = new HashSet<>();
        int[] counts = new int[] {2800};
        Set<BlockPos> posList2 = null;

        for (BlockPos pos : posList) {
            if (!set2.contains(pos)) {
                if (counts[0] <= 0) {
                    break;
                }

                boolean[] enableds = new boolean[] {false};
                var set3 = fill(level, pos, set, building.doorPos, set2, counts, enableds);
                if (set3 != null
                        && !enableds[0]
                        && set3.size() >= 4
                        && (posList2 == null || set3.size() > posList2.size())) {
                    posList2 = set3;
                }
            }
        }

        if (posList2 == null) {
            building.penCells = null;
            building.penBox = null;
            building.penMiddle = null;
            return null;
        }

        BoundingBox bounds = BoundingBox.encapsulatingPositions(posList2).orElseThrow();

        building.penCells = posList2;
        building.penBox = bounds;
        building.penMiddle = pickMiddle(posList2, bounds, building.doorPos);
        return posList2;
    }

    private static List<BlockPos> starts(Level level, Building building, Set<BlockPos> posList) {
        ArrayList<BlockPos> list = new ArrayList<>();

        for (int index = 0; index >= -1; index--) {
            for (Direction direction : Plane.HORIZONTAL) {
                BlockPos position = building.doorPos.relative(direction).above(index);
                if (!posList.contains(position)
                        && (!building.manual() || building.contains(position))
                        && standable(level, position)) {
                    list.add(position.immutable());
                }
            }
        }

        return list;
    }

    public static @Nullable BlockPos middle(Level level, Building building) {
        if (building == null) {
            return null;
        }

        interior(level, building);
        return building.penMiddle;
    }

    public static boolean encloses(Level level, Building building, BlockPos pos) {
        if (building.manual() && !building.contains(pos)) return false;
        var posList = interior(level, building);
        return posList == null
                ? false
                : posList.contains(pos.immutable())
                        || posList.contains(pos.below())
                        || posList.contains(pos.above());
    }

    private static @Nullable BlockPos pickMiddle(
            Set<BlockPos> posList, BoundingBox bounds, BlockPos pos) {
        BlockPos center = bounds.getCenter();
        BlockPos position = null;
        double bestDistance = Double.MAX_VALUE;

        for (BlockPos pos2 : posList) {
            double offset = pos2.distSqr(center) - pos2.distSqr(pos) * 0.05;
            if (offset < bestDistance) {
                bestDistance = offset;
                position = pos2;
            }
        }

        return position == null ? null : position.immutable();
    }

    private static @Nullable Set<BlockPos> fill(
            Level level,
            BlockPos pos,
            Set<BlockPos> posList,
            BlockPos position,
            Set<BlockPos> posList2,
            int[] counts,
            boolean[] enableds) {
        HashSet<BlockPos> set = new HashSet<>();
        ArrayDeque<BlockPos> arrayDeque = new ArrayDeque<>();
        posList2.add(pos.immutable());
        set.add(pos.immutable());
        arrayDeque.add(pos.immutable());

        while (!arrayDeque.isEmpty()) {
            BlockPos pos2 = arrayDeque.poll();

            for (Direction direction : Plane.HORIZONTAL) {
                for (int index = -1; index <= 1; index++) {
                    BlockPos position2 = pos2.relative(direction).above(index);
                    if (!posList.contains(position2)) {
                        if (posList2.contains(position2)) {
                            if (!set.contains(position2)) {
                                enableds[0] = true;
                            }
                        } else {
                            int count = Math.abs(position2.getX() - position.getX());
                            int quantity = Math.abs(position2.getZ() - position.getZ());
                            if (count + quantity <= 64 && standable(level, position2)) {
                                BlockPos position3 = position2.immutable();
                                posList2.add(position3);
                                set.add(position3);
                                if (--counts[0] <= 0 || set.size() > 1200) {
                                    return null;
                                }

                                arrayDeque.add(position3);
                            }
                        }
                    }
                }
            }
        }

        return set;
    }

    private static boolean standable(Level level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }

        BlockState blockState = level.getBlockState(pos);
        if (isBarrier(blockState)) {
            return false;
        }

        if (!blockState.getCollisionShape(level, pos).isEmpty()) {
            return false;
        }

        BlockPos position = pos.above();
        if (!level.getBlockState(position).getCollisionShape(level, position).isEmpty()) {
            return false;
        }

        BlockPos position2 = pos.below();
        BlockState blockState2 = level.getBlockState(position2);
        return isBarrier(blockState2)
                ? false
                : !blockState2.getCollisionShape(level, position2).isEmpty();
    }

    private static boolean isBarrier(BlockState state) {
        return state.getBlock() instanceof FenceBlock
                || state.getBlock() instanceof FenceGateBlock
                || state.getBlock() instanceof WallBlock
                || state.getBlock() instanceof DoorBlock;
    }
}
