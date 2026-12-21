package com.eli.townsfolk.village.security;

import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.entity.ai.nav.RoadNodeEvaluator;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.world.LoadedChunks;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/**
 * Bounded, read-only street searches shared by the watch and route editor. All positions are feet
 * positions. Search nodes belong to a single request, so changing a wall cannot leave a permanent
 * cached shortcut. No chunk tickets, temporary entities or live mob paths are needed.
 */
public final class StreetRoute {
    private static final int MAX_EXPANDED = 1536;
    private static final int MAX_LEG = 96;
    private static final int MAX_STEPS = 160;
    private static final int[] HEIGHT_CHANGES = {1, -1};

    private StreetRoute() {}

    /**
     * Return a connected walk, including both endpoints. An empty list means no safe route was
     * verified within the search budget. Never draw a straight line in its place.
     */
    public static List<BlockPos> between(ServerLevel level, Village town, BlockPos a, BlockPos b) {
        if (a.distSqr(b) > MAX_LEG * MAX_LEG
                || !town.isInside(a)
                || !town.isInside(b)
                || !walkable(level, town, a)
                || !walkable(level, town, b)) return List.of();
        if (a.equals(b)) return List.of(a.immutable());
        return search(level, town, a, b, MAX_EXPANDED, MAX_STEPS);
    }

    /** Nearby connected pavement and verges for a single watch beat. */
    static List<BlockPos> district(ServerLevel level, Village town, BlockPos center, int radius) {
        return search(level, town, center, null, 384, radius);
    }

    private record Step(BlockPos at, int cost, int estimate, int length, @Nullable Step parent) {
        List<BlockPos> path() {
            List<BlockPos> result = new ArrayList<>(length + 1);
            for (Step step = this; step != null; step = step.parent) result.add(step.at);
            Collections.reverse(result);
            return List.copyOf(result);
        }
    }

    private static List<BlockPos> search(
            ServerLevel level,
            Village town,
            BlockPos start,
            @Nullable BlockPos end,
            int budget,
            int limit) {
        var open =
                new PriorityQueue<>(
                        Comparator.comparingInt(Step::estimate)
                                .thenComparingInt(step -> -step.cost)
                                .thenComparing(Step::at));
        var seen = new Long2ObjectOpenHashMap<Step>();
        var candidates = new ArrayList<BlockPos>();
        Step root = new Step(start.immutable(), 0, 0, 0, null);
        open.add(root);
        seen.put(start.asLong(), root);
        while (!open.isEmpty() && budget-- > 0) {
            Step here = open.remove();
            if (here != seen.get(here.at.asLong())) continue;
            if (end == null) candidates.add(here.at);
            else if (end.equals(here.at)) return here.path();
            if (here.length >= limit) continue;
            for (var side : Direction.Plane.HORIZONTAL) {
                BlockPos same = here.at.relative(side);
                Step known = seen.get(same.asLong());
                if (known != null && known.cost <= here.cost + 10) continue;
                BlockPos next = neighbor(level, town, here.at, same);
                if (next == null) continue;
                int cost =
                        here.cost
                                + (RoadNodeEvaluator.isRoad(level, next) ? 10 : 24)
                                + 4 * Math.abs(next.getY() - here.at.getY());
                Step previous = seen.get(next.asLong());
                if (previous != null && previous.cost <= cost) continue;
                int estimate =
                        end == null
                                ? cost
                                : cost
                                        + 10
                                                * (Math.abs(end.getX() - next.getX())
                                                        + Math.abs(end.getZ() - next.getZ()));
                Step step = new Step(next, cost, estimate, here.length + 1, here);
                seen.put(next.asLong(), step);
                open.add(step);
            }
        }
        return candidates;
    }

    private static @Nullable BlockPos neighbor(
            ServerLevel level, Village town, BlockPos from, BlockPos next) {
        if (!LoadedChunks.contains(level, next)) return null;
        if (walkable(level, town, next)) return next;
        for (int dy : HEIGHT_CHANGES) {
            BlockPos point = next.above(dy);
            if (!walkable(level, town, point)) continue;
            BlockPos low = dy > 0 ? from : point;
            if (!level.getBlockState(low.above(2)).getCollisionShape(level, low.above(2)).isEmpty())
                continue;
            double up =
                    Passages.floor(level, point, .6, 1.95) - Passages.floor(level, from, .6, 1.95);
            if (Math.abs(up) <= 1.125) return point;
        }
        return null;
    }

    /**
     * A public street needs dry footing, clearance and an unobstructed column outside buildings.
     */
    public static boolean walkable(Level level, Village town, BlockPos point) {
        if (!exposed(level, town, point)) return false;
        var state = level.getBlockState(point);
        var below = level.getBlockState(point.below());
        if (state.getBlock() instanceof FenceGateBlock
                || Passages.unsafeSurface(level, point)
                || below.is(Blocks.MAGMA_BLOCK)
                || below.is(Blocks.CAMPFIRE)
                || below.is(Blocks.SOUL_CAMPFIRE)
                || below.is(Blocks.CACTUS)
                || below.is(Blocks.FARMLAND)
                || below.is(BlockTags.LEAVES)
                || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(BlockTags.FIRE)
                || state.is(Blocks.POWDER_SNOW)
                || state.is(BlockTags.CLIMBABLE)) return false;
        double floor = Passages.floor(level, point, .6, 1.95);
        // Use the same node that the resident navigator computes for a half-height slab.
        return floor >= point.getY() - .5 && floor < point.getY() + .5;
    }

    /** Trees do not enclose a street. A solid roof above an unmarked room still does. */
    public static boolean exposed(Level level, Village town, BlockPos point) {
        if (level.isOutsideBuildHeight(point)
                || !LoadedChunks.contains(level, point)
                || !level.getWorldBorder().isWithinBounds(point)
                || !VillageWatch.isOutdoor(town, point)) return false;
        if (level.getBlockState(point).getBlock() instanceof DoorBlock
                || level.getBlockState(point.above()).getBlock() instanceof DoorBlock) return false;
        if (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, point.getX(), point.getZ())
                > point.getY() + 1) return false;
        // A roof may overhang its marked footprint. Paving, slabs and stair tiles can all be
        // roof material. Do not treat a suspended tile above a second dry floor as a street.
        if (level.getBlockState(point.below(2)).isAir()
                && level.getBlockState(point.below(3)).isAir()) {
            for (int down = 4; down <= 7; ++down) {
                var under = level.getBlockState(point.below(down));
                if (!under.getFluidState().isEmpty()) break; // bridge over water
                if (!under.isAir())
                    return !under.isFaceSturdy(level, point.below(down), Direction.UP);
            }
        }
        return true;
    }

    /** A guard who started inside may descend to the exit. Once outside, entry is forbidden. */
    public static boolean step(Level level, Village town, BlockPos from, BlockPos to) {
        if (!LoadedChunks.contains(level, to) || !VillageWatch.streetStep(town, from, to))
            return false;
        if (from.equals(to)) return true;
        // A pushed resident can be several blocks away from the next cached node. Reject jumps
        // instead of steering directly across the intervening columns.
        int span = Math.max(Math.abs(from.getX() - to.getX()), Math.abs(from.getZ() - to.getZ()));
        if (span > 1) {
            if (span > 4) return false;
            BlockPos previous = from;
            for (int i = 1; i <= span; i++) {
                BlockPos intermediate =
                        from.offset(
                                Math.round((to.getX() - from.getX()) * i / (float) span),
                                Math.round((to.getY() - from.getY()) * i / (float) span),
                                Math.round((to.getZ() - from.getZ()) * i / (float) span));
                if (!step(level, town, previous, intermediate)) return false;
                previous = intermediate;
            }
            return true;
        }
        // Exposure only checks the sky. A mounted route or a cached step across a
        // dismantled bridge still needs dry support. Doors and gates may be opened.
        if (!Double.isFinite(Passages.floor(level, to, .6, 1.95))) return false;
        if (exposed(level, town, to)) {
            if (from.getX() != to.getX() && from.getZ() != to.getZ()) {
                // Both corners must be clear when a diagonal skims a private entrance.
                BlockPos first = new BlockPos(from.getX(), to.getY(), to.getZ());
                BlockPos second = new BlockPos(to.getX(), to.getY(), from.getZ());
                if (!exposed(level, town, first)
                        || !exposed(level, town, second)
                        || !Double.isFinite(Passages.floor(level, first, .6, 1.95))
                        || !Double.isFinite(Passages.floor(level, second, .6, 1.95))) return false;
            }
            return true;
        }
        return to.getY() <= from.getY()
                && !exposed(level, town, from)
                && level.getWorldBorder().isWithinBounds(to);
    }

    /**
     * Resolve a map click in its own column. Do not silently relocate manual orders to another
     * street.
     */
    public static @Nullable BlockPos column(ServerLevel level, Village town, BlockPos clicked) {
        if (!town.isInside(clicked)
                || !LoadedChunks.contains(level, clicked)
                || !level.getWorldBorder().isWithinBounds(clicked)) return null;
        for (int step = 0; step <= 32; ++step) {
            BlockPos point = clicked.above((step % 2 == 0 ? -1 : 1) * ((step + 1) / 2));
            if (walkable(level, town, point)) return point.immutable();
        }
        return null;
    }

    /** Prefer nearby pavement to a doorstep. Used only for automatic beats. */
    public static @Nullable BlockPos nearest(
            ServerLevel level, Village town, BlockPos center, int radius) {
        BlockPos best = null;
        double score = Double.POSITIVE_INFINITY;
        for (BlockPos point : BlockPos.withinManhattan(center, radius, 2, radius)) {
            double distance = point.distSqr(center);
            if (distance >= score || !walkable(level, town, point)) continue;
            double value = distance + (RoadNodeEvaluator.isRoad(level, point) ? 0 : 20);
            if (value >= score || !town.isInside(point)) continue;
            best = point.immutable();
            score = value;
            if (score == 0) break;
        }
        return best;
    }
}
