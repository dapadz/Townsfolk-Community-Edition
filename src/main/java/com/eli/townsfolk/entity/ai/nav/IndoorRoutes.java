package com.eli.townsfolk.entity.ai.nav;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import org.jspecify.annotations.Nullable;

/**
 * Search real walkable connections from outside doors to the requested floor. Never move a live
 * resident to probe a landing. Only full, connected paths are returned to the calling goal.
 */
final class IndoorRoutes {
    private record Key(
            BlockPos from,
            Set<BlockPos> targets,
            int width,
            int height,
            boolean doors,
            long revision,
            List<BlockPos> hints) {}

    private record Leg(long expires, List<Node> nodes) {}

    private static final Map<Building, Map<Key, Leg>> CACHE = new WeakHashMap<>();

    private IndoorRoutes() {}

    static @Nullable Path plan(
            RoadPathNavigation nav,
            TownsfolkEntity folk,
            Village village,
            BlockPos origin,
            Set<BlockPos> targets,
            BlockPos nearest,
            @Nullable Building preview,
            @Nullable Building destination) {
        Building room = destination != null ? destination : village.buildingAt(nearest);
        if (room == null) return null;
        Building site = preview != null ? preview : room.structure();
        if (!site.manual() || !site.enclosed) return null;
        // A counter on the far side of the room can be just a few blocks from
        // the street through a solid wall. Search for the doorway first.
        if (site.type != BuildingType.APARTMENT_BLOCK
                && site.waypoints.isEmpty()
                && Math.abs(nearest.getY() - site.doorPos.getY()) < 3
                && (site.contains(origin) || nearest.distSqr(site.doorPos) < 16)) return null;
        List<BlockPos> hints = new ArrayList<>(site.waypoints);
        if (room != site) hints.addAll(room.waypoints);
        if (site.contains(origin)) {
            // Resume on the current floor. Avoid backtracking to landings we have passed.
            if (hints.isEmpty() || room != site && room.contains(origin)) return null;
            int dy = nearest.getY() - origin.getY();
            hints.removeIf(
                    p ->
                            p.distSqr(origin) <= 2
                                    || (p.getY() - origin.getY()) * Integer.signum(dy) < 0
                                    || Math.abs(p.getY() - origin.getY()) > Math.abs(dy)
                                    || p.distSqr(nearest) >= origin.distSqr(nearest));
            if (hints.isEmpty()) return null;
            List<Node> interior = connector(nav, folk, village, site, origin, targets, hints);
            if (interior == null) return null;
            List<Node> copy = new ArrayList<>(interior.size());
            for (Node node : interior) copy.add(node.cloneAndMove(node.x, node.y, node.z));
            return new Path(copy, copy.getLast().asBlockPos(), true);
        }
        var entries =
                site.entrances().stream()
                        .sorted(
                                Comparator.comparingDouble(
                                        e ->
                                                Math.sqrt(e.outside().distSqr(origin))
                                                        + Math.sqrt(e.inside().distSqr(nearest))))
                        .toList();
        for (Building.Entrance entry : entries) {
            BlockPos threshold = entry.inside();
            if (!LoadedChunks.contains(folk.level(), threshold)
                    || Passages.stand(
                                    folk.level(), threshold, folk.getBbWidth(), folk.getBbHeight())
                            == null) continue;
            List<Node> interior = connector(nav, folk, village, site, threshold, targets, hints);
            if (nav.searchDeferred()) return null;
            if (interior == null) continue;
            Path street = nav.segment(origin, Set.of(threshold), false, null);
            if (nav.searchDeferred()) return null;
            if (street == null) continue;
            List<Node> nodes = new ArrayList<>();
            for (int i = 0; i < street.getNodeCount(); i++) nodes.add(street.getNode(i));
            append(nodes, interior);
            return new Path(nodes, nodes.getLast().asBlockPos(), true);
        }
        return null;
    }

    private static @Nullable List<Node> connector(
            RoadPathNavigation nav,
            TownsfolkEntity folk,
            Village village,
            Building site,
            BlockPos from,
            Set<BlockPos> targets,
            List<BlockPos> hints) {
        var cache = CACHE.computeIfAbsent(site, b -> new LinkedHashMap<>());
        var key =
                new Key(
                        from,
                        Set.copyOf(targets),
                        Float.floatToIntBits(folk.getBbWidth()),
                        Float.floatToIntBits(folk.getBbHeight()),
                        nav.canOpenDoors() && !folk.isJailed() && !folk.isUnderArrest(),
                        village.layoutRevision,
                        List.copyOf(hints));
        long now = folk.level().getGameTime();
        Leg leg = cache.get(key);
        if (leg != null && leg.expires > now && leg.nodes.isEmpty()) return null;
        if (leg != null
                && leg.expires > now
                && leg.nodes.stream()
                        .allMatch(
                                n ->
                                        !nav.avoiding(n.asBlockPos())
                                                && LoadedChunks.contains(
                                                        folk.level(), n.asBlockPos())
                                                && Passages.stand(
                                                                folk.level(),
                                                                n.asBlockPos(),
                                                                folk.getBbWidth(),
                                                                folk.getBbHeight())
                                                        != null)) return leg.nodes;
        List<Node> nodes = new ArrayList<>();
        BlockPos at = from;
        for (BlockPos hint : hints) {
            if (at.equals(hint)) continue;
            Path part = nav.segment(at, Set.of(hint), true, site);
            if (part == null) {
                if (nav.searchDeferred()) return null;
                // The hint may be on a different disconnected stairwell. Try without it.
                nodes.clear();
                at = from;
                break;
            }
            append(nodes, part);
            at = hint;
        }
        Path last = nav.segment(at, targets, true, site);
        if (cache.size() >= 96) cache.remove(cache.keySet().iterator().next());
        if (last == null) {
            // Retry other entrances even if the first disconnected hall exhausted this tick's
            // budget.
            if (!nav.searchDeferred()) cache.put(key, new Leg(now + 20, List.of()));
            return null;
        }
        append(nodes, last);
        cache.put(key, new Leg(now + 120, nodes));
        return nodes;
    }

    private static void append(List<Node> nodes, Path path) {
        for (int i = nodes.isEmpty() ? 0 : 1; i < path.getNodeCount(); i++)
            nodes.add(path.getNode(i));
    }

    private static void append(List<Node> nodes, List<Node> suffix) {
        for (int i = 1; i < suffix.size(); i++) {
            Node n = suffix.get(i);
            nodes.add(n.cloneAndMove(n.x, n.y, n.z));
        }
    }
}
