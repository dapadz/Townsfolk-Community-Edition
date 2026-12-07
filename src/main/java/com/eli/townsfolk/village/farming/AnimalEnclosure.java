package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Flood the actual pen floor. A selection edge must never count as a physical fence. */
public final class AnimalEnclosure {
    private AnimalEnclosure() {}

    /**
     * An emblem normally hangs on a post beside the gate, or on the wall over a door. Start behind
     * that boundary, never from the middle of the old radius. The search must actually reach a
     * usable exit in that same connected component.
     */
    public static boolean discover(ServerLevel level, Building farm) {
        BlockPos frame = farm.framePos;
        // The last discovered opening may be on a different wall from the item frame.
        Direction facing =
                level
                        .getEntitiesOfClass(
                                ItemFrame.class,
                                new AABB(frame).inflate(.5),
                                f ->
                                        f.blockPosition().equals(frame)
                                                && BuildingScanner.emblemOf(f) != null)
                        .stream()
                        .findFirst()
                        .map(ItemFrame::getDirection)
                        .orElse(farm.doorFacing);
        BlockPos support = frame.relative(facing.getOpposite());
        if (facing.getAxis().isHorizontal()) {
            if (fromPost(level, farm, support, facing)) return true;
            // Some signs overhang the opening by a block (e.g. on the front of a lintel).
            for (int dy = 0; dy <= 3; dy++) {
                var below = level.getBlockState(frame.below(dy));
                if (below.getBlock() instanceof FenceGateBlock || DoorBlock.isWoodenDoor(below)) {
                    if (fromPost(level, farm, frame, facing)) return true;
                    break;
                }
            }
        } else {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (fromPost(level, farm, support, side)) return true;
            }
        }
        // Keep the frame registered, so a repaired fence is discovered on the next scan.
        farm.surveyedPen(Set.of(), new BoundingBox(frame), level.getGameTime());
        return false;
    }

    private static boolean fromPost(
            ServerLevel level, Building farm, BlockPos support, Direction out) {
        var candidates = new LinkedHashSet<BlockPos>();
        // The closest opening on the face carrying the emblem takes precedence. Do not
        // borrow a parallel entrance on another fence across a lane.
        Direction along = out.getClockWise();
        for (int offset : new int[] {0, -1, 1, -2, 2, -3, 3}) {
            BlockPos post = support.relative(along, offset);
            if (!LoadedChunks.contains(level, post)) continue;
            for (int dy : new int[] {0, -1, -2, -3, 1}) {
                var p = post.above(dy);
                var state = level.getBlockState(p);
                if (state.getBlock() instanceof FenceGateBlock
                                && state.getValue(FenceGateBlock.FACING).getAxis() == out.getAxis()
                        || DoorBlock.isWoodenDoor(state)
                                && state.getValue(DoorBlock.FACING).getAxis() == out.getAxis()
                                && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                    candidates.add(p);
                    break;
                }
            }
            if (!candidates.isEmpty()) break;
        }
        // A wall-mounted emblem can be farther from the gate. Follow the floor directly
        // behind its own post and locate the entrance along the perimeter.
        if (candidates.isEmpty() && LoadedChunks.contains(level, support)) {
            for (int dy = 0; dy >= -3; dy--) {
                var p = support.above(dy);
                var state = level.getBlockState(p);
                if (barrier(state)
                        || state.isCollisionShapeFullBlock(level, p)
                                && level.getBlockState(p.above())
                                        .isCollisionShapeFullBlock(level, p.above()))
                    candidates.add(p);
            }
        }
        for (BlockPos post : candidates) {
            BlockPos start = post.relative(out.getOpposite());
            if (!LoadedChunks.contains(level, start)
                    || !walkable(level, start)
                    || !Double.isFinite(Passages.floor(level, start, .6, 1.9))) continue;
            Set<BlockPos> floor = new HashSet<>();
            var exit = trace(level, null, start, floor);
            if (exit == null) break;
            BlockPos behind = support.relative(out.getOpposite()).atY(post.getY());
            if (!LoadedChunks.contains(level, behind)
                    || !floor.contains(behind)
                            && !floor.contains(behind.above())
                            && !floor.contains(behind.below())
                            && !barrier(level.getBlockState(behind))) continue;
            var included = new java.util.ArrayList<>(floor);
            included.add(start);
            BoundingBox box =
                    BoundingBox.encapsulatingPositions(included).orElseThrow().inflatedBy(1);
            if (BuildingZones.volume(java.util.List.of(box)) > 200000L) continue;
            farm.doorPos = exit.pos();
            farm.doorFacing = exit.facing();
            farm.surveyedPen(floor, box, level.getGameTime());
            return true;
        }
        return false;
    }

    static boolean check(ServerLevel level, Building farm) {
        if (!BuildingScanner.contentsLoaded(level, farm)) return false;
        var starts = new LinkedHashSet<BlockPos>();
        for (var entry : farm.entrances()) {
            starts.add(entry.inside());
            starts.add(entry.pos());
            starts.add(entry.outside());
        }
        for (var area : farm.areas()) starts.add(area.getCenter());
        // Manual areas may have no marked entrance. The keeper can still use a real gate.
        var failed = new HashSet<BlockPos>();
        for (var seed : starts) {
            for (int y = Math.min(farm.bounds.maxY() + 1, seed.getY() + 1);
                    y >= farm.bounds.minY();
                    y--) {
                BlockPos pos = seed.atY(y);
                if (failed.contains(pos) || !owned(farm, pos) || !LoadedChunks.contains(level, pos))
                    continue;
                if (!walkable(level, pos) || !Double.isFinite(Passages.floor(level, pos, .6, 1.9)))
                    continue;
                var seen = new HashSet<BlockPos>();
                if (trace(level, farm, pos, seen) != null) return true;
                failed.addAll(seen);
                // A tall manual selection can put the first seed on the roof. Keep looking below
                // it.
            }
        }
        return false;
    }

    private static boolean owned(Building farm, BlockPos pos) {
        return farm.ownsPointsAt(pos) || !farm.contains(pos) && farm.ownsPointsAt(pos.below());
    }

    private static boolean barrier(BlockState state) {
        return state.is(BlockTags.FENCES)
                || state.is(BlockTags.WALLS)
                || state.getBlock() instanceof FenceBlock
                || state.getBlock() instanceof WallBlock
                || state.getBlock() instanceof FenceGateBlock
                || state.getBlock() instanceof DoorBlock;
    }

    private static boolean walkable(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (barrier(state)) return false;
        if (state.isAir() || state.getCollisionShape(level, pos).isEmpty()) {
            var floor = level.getBlockState(pos.below());
            return !barrier(floor) && !floor.getCollisionShape(level, pos.below()).isEmpty();
        }
        return Double.isFinite(Passages.floor(level, pos, .6, 1.9));
    }

    private static boolean entrance(
            ServerLevel level, BlockPos gate, Direction out, BlockState state) {
        if (state.getBlock() instanceof FenceGateBlock) {
            if (state.getValue(FenceGateBlock.FACING).getAxis() != out.getAxis()) return false;
        } else if (!DoorBlock.isWoodenDoor(state)
                || state.getValue(DoorBlock.FACING).getAxis() != out.getAxis()) return false;
        if (!Double.isFinite(Passages.floor(level, gate, .6, 1.9))) return false;
        BlockPos outside = gate.relative(out);
        if (!LoadedChunks.contains(level, outside)) return false;
        for (int dy = -1; dy <= 1; dy++) {
            BlockPos p = outside.above(dy);
            if (!barrier(level.getBlockState(p))
                    && Double.isFinite(Passages.floor(level, p, .6, 1.9))) return true;
        }
        return false;
    }

    private static Building.@Nullable Entrance trace(
            ServerLevel level, @Nullable Building farm, BlockPos start, Set<BlockPos> seen) {
        var queue = new ArrayDeque<BlockPos>();
        queue.add(start);
        seen.add(start);
        Building.Entrance gate = null;
        while (!queue.isEmpty()) {
            BlockPos here = queue.removeFirst();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos pos = here.relative(side);
                if (seen.contains(pos)) continue;
                if (!LoadedChunks.contains(level, pos)) return null;
                var state = level.getBlockState(pos);
                if (barrier(state)) {
                    if (gate == null && entrance(level, pos, side, state))
                        gate = new Building.Entrance(pos, side);
                    continue;
                }
                var below = level.getBlockState(pos.below());
                if (barrier(below)) continue;
                // A roof doesn't seal a lateral gap. Small livestock can walk through a low
                // opening.
                // Conversely, single solid blocks with room on top can be stepped onto.
                if (!walkable(level, pos)) {
                    if (!state.getCollisionShape(level, pos).isEmpty()) {
                        var above = level.getBlockState(pos.above());
                        if (barrier(above)
                                || !above.getCollisionShape(level, pos.above()).isEmpty()) continue;
                        pos = pos.above();
                    } else if (walkable(level, pos.below())) pos = pos.below();
                    else if (state.getFluidState().isEmpty() && below.getFluidState().isEmpty())
                        return null;
                }
                if (farm != null) {
                    if (!owned(farm, pos)) return null;
                } else if (seen.size() >= 3500
                        || Math.abs(pos.getY() - start.getY()) > 12
                        || Math.abs(pos.getX() - start.getX()) > 64
                        || Math.abs(pos.getZ() - start.getZ()) > 64) return null;
                if (seen.add(pos)) queue.add(pos);
            }
        }
        return gate;
    }
}
