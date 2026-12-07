package com.eli.townsfolk.entity.ai.nav;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Bounded approach search shared by work, housing and storage. */
public final class NavigationTargets {
    private NavigationTargets() {}

    public static boolean atInteraction(
            TownsfolkEntity folk, BlockPos target, @Nullable Building building, double reach) {
        return (building == null || building.contains(folk.blockPosition()))
                && folk.position().distanceToSqr(Vec3.atCenterOf(target)) <= reach * reach
                && (building == null
                        || building.type != BuildingType.VINEYARD
                        || VineyardRoutes.inAisle(folk, target))
                && canInteract(folk, target);
    }

    /** A route must end at a standable point within reach and sight of the actual block. */
    public static @Nullable Path interactionPath(
            TownsfolkEntity folk, BlockPos target, @Nullable Building building, double reach) {
        return interactionPath(folk, target, building, reach, point -> true);
    }

    public static @Nullable Path interactionPath(
            TownsfolkEntity folk,
            BlockPos target,
            @Nullable Building building,
            double reach,
            java.util.function.Predicate<BlockPos> permitted) {
        RoadPathNavigation navigation = (RoadPathNavigation) folk.getNavigation();
        if (!LoadedChunks.contains(folk.level(), target))
            return navigation.planInteraction(Set.of());
        // Avoid enumerating 75 cells and raycasting when this tick cannot admit a trip.
        if (!navigation.maySearch()) return null;
        Set<BlockPos> approaches = new LinkedHashSet<>();
        Set<BlockPos> edge = new LinkedHashSet<>();
        approaches(folk, target, building, reach, permitted, approaches, edge);
        if (approaches.isEmpty()) return navigation.planInteraction(edge);
        Path primary = navigation.planInteraction(approaches);
        if (primary != null || edge.isEmpty() || navigation.searchDeferred()) return primary;
        return navigation.planInteraction(edge);
    }

    /**
     * Group alternate targets in a single route search without losing their individual
     * line-of-sight checks.
     */
    public static void approaches(
            TownsfolkEntity folk,
            BlockPos target,
            @Nullable Building building,
            double reach,
            java.util.function.Predicate<BlockPos> permitted,
            Set<BlockPos> approaches,
            Set<BlockPos> edge) {
        Vec3 center = Vec3.atCenterOf(target);
        // The last few centimetres of a walk vary with momentum. A diagonal next
        // to a chair is exactly 1.5 blocks from its centre, with no margin at all.
        double preferred = Math.max(0, reach - .15);
        int radius = reach <= 1.5 ? 1 : 2;
        for (BlockPos p :
                BlockPos.betweenClosed(
                        target.offset(-radius, -1, -radius), target.offset(radius, 1, radius))) {
            if (!LoadedChunks.contains(folk.level(), p)
                    || !permitted.test(p)
                    || (building != null && !building.contains(p))) {
                continue;
            }
            // An empty bed still looks walkable until the worker actually plants the seed.
            if (building != null
                    && building.type == BuildingType.VINEYARD
                    && p.getX() == target.getX()
                    && p.getZ() == target.getZ()) continue;
            Vec3 stand = Passages.stand(folk.level(), p, folk.getBbWidth(), folk.getBbHeight());
            if (stand == null) continue;
            double distance = stand.distanceToSqr(center);
            if (distance > reach * reach
                    || !hasLineOfSight(folk, stand.add(0, folk.getEyeHeight(), 0), target))
                continue;
            (distance <= preferred * preferred ? approaches : edge).add(p.immutable());
        }
    }

    public static @Nullable Path buildingPath(TownsfolkEntity folk, Building building) {
        RoadPathNavigation navigation = (RoadPathNavigation) folk.getNavigation();
        if (!navigation.maySearch()) return null;
        Set<BlockPos> positions = new LinkedHashSet<>();
        for (Building.Entrance entrance : building.entrances()) {
            BlockPos point = building.type.enclosed ? entrance.inside() : entrance.pos();
            // A marker can sit over a stair, a counter, or the end of a bridge.
            // Keep alternatives on the inside of a building, never on the street.
            for (int inward = 0; inward <= 1; inward++) {
                for (int side : new int[] {0, -1, 1}) {
                    BlockPos base =
                            point.relative(entrance.facing().getOpposite(), inward)
                                    .relative(entrance.facing().getClockWise(), side);
                    addStand(folk, building, base, positions);
                }
            }
        }
        Path route = navigation.planInteraction(positions);
        if (route != null || navigation.searchDeferred()) return route;
        positions.clear();
        // A registered entrance may be unreachable even though another entrance or
        // outdoor work area is open. Sample actual work points, including multi-zone farms.
        sampleApproaches(folk, building, building.workstations, positions);
        sampleApproaches(folk, building, building.containers, positions);
        if (!building.type.enclosed) {
            for (var area : building.areas()) {
                BlockPos center = area.getCenter();
                for (int offset = -2; offset <= 2; offset++)
                    addStand(folk, building, center.offset(offset, 0, 0), positions);
            }
        }
        return navigation.planInteraction(positions);
    }

    private static void sampleApproaches(
            TownsfolkEntity folk,
            Building building,
            List<BlockPos> points,
            Set<BlockPos> positions) {
        int stride = Math.max(1, (points.size() + 7) / 8);
        for (int i = 0; i < points.size(); i += stride) {
            BlockPos point = points.get(i);
            addStand(folk, building, point.above(), positions);
            for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL)
                addStand(folk, building, point.relative(side), positions);
        }
    }

    private static void addStand(
            TownsfolkEntity folk, Building building, BlockPos base, Set<BlockPos> positions) {
        if (!LoadedChunks.contains(folk.level(), base)) return;
        for (int dy : new int[] {0, 1, -1}) {
            BlockPos candidate = base.offset(0, dy, 0);
            if (building.contains(candidate)
                    && Passages.stand(
                                    folk.level(), candidate, folk.getBbWidth(), folk.getBbHeight())
                            != null) {
                positions.add(candidate.immutable());
                return;
            }
        }
    }

    public static boolean deferred(TownsfolkEntity folk) {
        return ((RoadPathNavigation) folk.getNavigation()).searchDeferred();
    }

    /** Check before expensive target selection. A refused attempt can be retried next tick. */
    public static boolean maySearch(TownsfolkEntity folk) {
        return ((RoadPathNavigation) folk.getNavigation()).maySearch();
    }

    public static boolean reachable(
            TownsfolkEntity folk, BlockPos target, @Nullable Building building) {
        return atInteraction(folk, target, building, 2.2)
                || interactionPath(folk, target, building, 2.2) != null;
    }

    public static boolean canInteract(TownsfolkEntity folk, BlockPos target) {
        return hasLineOfSight(folk, folk.getEyePosition(), target);
    }

    private static boolean hasLineOfSight(TownsfolkEntity folk, Vec3 eye, BlockPos target) {
        BlockPos start = BlockPos.containing(eye);
        for (int x = Math.min(start.getX(), target.getX()) >> 4;
                x <= Math.max(start.getX(), target.getX()) >> 4;
                x++) {
            for (int z = Math.min(start.getZ(), target.getZ()) >> 4;
                    z <= Math.max(start.getZ(), target.getZ()) >> 4;
                    z++) {
                if (!folk.level().hasChunk(x, z)) {
                    return false;
                }
            }
        }
        Vec3 center = Vec3.atCenterOf(target);
        var hit =
                folk.level()
                        .clip(
                                new ClipContext(
                                        eye,
                                        center,
                                        ClipContext.Block.COLLIDER,
                                        ClipContext.Fluid.NONE,
                                        folk));
        if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(target)) return true;
        // A stove beside a counter can hide its centre while leaving the lid in plain view.
        // Require an actual hit on the container, even for a chest with a lowered top.
        if (!(folk.level().getBlockEntity(target) instanceof net.minecraft.world.Container))
            return false;
        var top =
                folk.level()
                        .clip(
                                new ClipContext(
                                        eye,
                                        center.add(0, .35, 0),
                                        ClipContext.Block.COLLIDER,
                                        ClipContext.Fluid.NONE,
                                        folk));
        return top.getType() == HitResult.Type.BLOCK && top.getBlockPos().equals(target);
    }

    public static @Nullable Path path(TownsfolkEntity folk, BlockPos target) {
        RoadPathNavigation navigation = (RoadPathNavigation) folk.getNavigation();
        if (LoadedChunks.contains(folk.level(), target)
                && Passages.stand(folk.level(), target, folk.getBbWidth(), folk.getBbHeight())
                        != null) {
            Path direct = navigation.planInteraction(Set.of(target));
            if (direct != null || navigation.searchDeferred()) return direct;
        }
        Set<BlockPos> approaches = new LinkedHashSet<>();
        for (BlockPos point :
                BlockPos.betweenClosed(target.offset(-2, -1, -2), target.offset(2, 1, 2))) {
            if (point.equals(target)
                    || point.distSqr(target) > 4
                    || !LoadedChunks.contains(folk.level(), point)) continue;
            Vec3 stand = Passages.stand(folk.level(), point, folk.getBbWidth(), folk.getBbHeight());
            // A nearby cell on the opposite side of a wall is not a usable fallback.
            if (stand != null && hasLineOfSight(folk, stand.add(0, folk.getEyeHeight(), 0), target))
                approaches.add(point.immutable());
        }
        return navigation.planInteraction(approaches);
    }
}
