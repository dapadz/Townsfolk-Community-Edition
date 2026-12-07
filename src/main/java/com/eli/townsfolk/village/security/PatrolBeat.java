package com.eli.townsfolk.village.security;

import com.eli.townsfolk.entity.ai.nav.RoadNodeEvaluator;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/**
 * Builds a short local beat from reachable public ground. Buildings suggest the district, never the
 * sequence of stops. Angular order keeps the loop local even in a town with hundreds of doors.
 */
public record PatrolBeat(String mode, List<BlockPos> points) {
    private static final int SECTORS = 8;

    public PatrolBeat {
        points = List.copyOf(points);
    }

    /** A post or district takes precedence over the rotating automatic assignment. */
    public static PatrolBeat automatic(
            ServerLevel level,
            Village town,
            UUID guard,
            BlockPos feet,
            @Nullable BlockPos post,
            @Nullable BlockPos district,
            boolean relief) {
        BlockPos focus = district != null ? district : post;
        String mode = district != null ? "focus" : post != null ? "post" : "auto";
        if (focus == null) {
            var sites =
                    town.buildings.values().stream()
                            .filter(site -> !site.type.isHousing() || site.type.isVenue())
                            .filter(site -> site.type != BuildingType.GUARD_POST)
                            .filter(
                                    site ->
                                            !relief
                                                    || site.type.isVenue()
                                                    || site.type == BuildingType.TOWN_SQUARE)
                            .map(Building::outsidePos)
                            .filter(point -> point.closerThan(feet, 48))
                            .sorted(
                                    Comparator.comparingDouble(
                                            point ->
                                                    priority(
                                                            town,
                                                            guard,
                                                            feet,
                                                            point,
                                                            level.getGameTime())))
                            .limit(3)
                            .toList();
            for (BlockPos site : sites) {
                focus = StreetRoute.nearest(level, town, site, 3);
                if (focus != null) {
                    if (relief) mode = "relief";
                    break;
                }
            }
        }
        // Start near the lowest marked entrance when a guard wakes up in an upstairs room.
        if (focus == null) {
            focus =
                    town.buildingsAt(feet).stream()
                            .filter(site -> VillageWatch.privateColumn(site, feet))
                            .flatMap(site -> site.entrances().stream())
                            .map(Building.Entrance::outside)
                            .min(Comparator.comparingInt(BlockPos::getY))
                            .orElse(feet);
        }
        BlockPos center =
                district != null && StreetRoute.walkable(level, town, district)
                        ? district
                        : StreetRoute.nearest(level, town, focus, 4);
        if (center == null) center = StreetRoute.nearest(level, town, feet, 5);
        if (center == null) return new PatrolBeat(mode, List.of());
        int radius = post != null ? 9 : 18;
        List<BlockPos> pavement = StreetRoute.district(level, town, center, radius);
        List<BlockPos> points = ring(level, town, guard, center, pavement, radius, true);
        if (points.size() < 2) points = ring(level, town, guard, center, pavement, radius, false);
        if (points.size() < 2 || district != null || post != null) {
            if (points.size() >= SECTORS) points.removeLast();
            points.addFirst(center);
        } else {
            if ((guard.hashCode() & 1) != 0) Collections.reverse(points);
            BlockPos nearest = Collections.min(points, Comparator.comparingDouble(feet::distSqr));
            Collections.rotate(points, -points.indexOf(nearest));
        }
        return new PatrolBeat(mode, points);
    }

    private static double priority(
            Village town, UUID guard, BlockPos feet, BlockPos point, long now) {
        return Math.sqrt(feet.distSqr(point))
                + (town.watch.claimed(guard, point) ? 32 : 0)
                - 3 * town.watch.priority(point, now);
    }

    private static List<BlockPos> ring(
            ServerLevel level,
            Village town,
            UUID guard,
            BlockPos center,
            List<BlockPos> pavement,
            int radius,
            boolean roadsOnly) {
        BlockPos[] best = new BlockPos[SECTORS];
        double[] scores = new double[SECTORS];
        long now = level.getGameTime();
        for (BlockPos point : pavement) {
            if (point.closerThan(center, 3) || roadsOnly && !RoadNodeEvaluator.isRoad(level, point))
                continue;
            double angle = Math.atan2(point.getZ() - center.getZ(), point.getX() - center.getX());
            int sector = Math.floorMod((int) Math.round(angle * SECTORS / (2 * Math.PI)), SECTORS);
            double score =
                    Math.abs(radius * .72 - Math.sqrt(point.distSqr(center)))
                            - town.watch.priority(point, now);
            if (best[sector] != null && scores[sector] <= score) continue;
            if (town.watch.claimed(guard, point)) score += 6;
            if (best[sector] == null || scores[sector] > score) {
                best[sector] = point;
                scores[sector] = score;
            }
        }
        var result = new ArrayList<BlockPos>(SECTORS);
        for (BlockPos point : best) {
            if (point != null
                    && town.isInside(point)
                    && result.stream().noneMatch(old -> old.closerThan(point, 4)))
                result.add(point);
        }
        return result;
    }
}
