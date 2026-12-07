package com.eli.townsfolk.village.hospitality;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.pathfinder.Path;

/** Visitors reserve a particular seat or floor tile before travelling. Leases expire on unload. */
public final class LeisurePlaces {
    public record Place(BlockPos pos, boolean chair, Path route) {}

    private record Claim(UUID guest, long until) {}

    private record Space(Set<BlockPos> survey, Set<BlockPos> open) {}

    private static final Map<Building, Map<BlockPos, Claim>> CLAIMS = new WeakHashMap<>();
    private static final Map<Building, Space> STANDING = new WeakHashMap<>();

    private LeisurePlaces() {}

    public static boolean venue(BuildingType type) {
        return type.isVenue() || type == BuildingType.BATHHOUSE || type == BuildingType.PARK;
    }

    private static Map<BlockPos, Claim> claims(ServerLevel level, Building building) {
        var claims = CLAIMS.computeIfAbsent(building, ignored -> new HashMap<>());
        long now = level.getGameTime();
        claims.values().removeIf(claim -> claim.until < now);
        return claims;
    }

    /** Includes visitors on their way. Unloaded guests lose their reservation automatically. */
    public static int occupied(ServerLevel level, Building venue) {
        return claims(level, venue).size();
    }

    public static boolean booked(ServerLevel level, Building venue, UUID id) {
        return id != null
                && claims(level, venue).values().stream().anyMatch(c -> c.guest.equals(id));
    }

    public static int company(TownsfolkEntity guest, Building venue) {
        int best = 0;
        for (var claim : claims((ServerLevel) guest.level(), venue).values()) {
            UUID id = claim.guest;
            if (id.equals(guest.getSpouse())
                    || id.equals(guest.getMotherId())
                    || id.equals(guest.getFatherId())
                    || guest.getChildren().contains(id)) return 65;
            best =
                    Math.max(
                            best,
                            id.equals(guest.getFavouritePerson()) ? 50 : guest.friendship(id) / 2);
        }
        return best;
    }

    private static int limit(Building venue, int physical) {
        int cap = venue.type.isVenue() ? venue.venuePolicy.capacity() : 0;
        return cap == 0 ? physical : Math.min(physical, cap);
    }

    private static int standing(Building venue, int tiles) {
        return limit(venue, Math.min((tiles + 5) / 6, venue.type == BuildingType.PARK ? 12 : 4));
    }

    public static int capacity(ServerLevel level, Building venue) {
        var inside = venue.type.enclosed ? VenueInterior.floor(level, venue) : null;
        int chairs = 0;
        for (var p : venue.seats) {
            if ((inside == null ? venue.ownsPointsAt(p) : inside.contains(p))
                    && LoadedChunks.contains(level, p)
                    && SitGoal.isSeat(level.getBlockState(p))) chairs++;
        }
        return chairs > 0 ? limit(venue, chairs) : standing(venue, floor(level, venue).size());
    }

    private static Set<BlockPos> floor(ServerLevel level, Building venue) {
        if (venue.type.enclosed) {
            // Share the interior's survey lifetime across all visitors and the book.
            var survey = VenueInterior.floor(level, venue);
            var previous = STANDING.get(venue);
            if (previous != null && previous.survey == survey) return previous.open;
            Set<BlockPos> usable = new HashSet<>();
            var doors = venue.entrances();
            for (BlockPos p : survey) {
                if (!LoadedChunks.contains(level, p) || !level.getBlockState(p).isAir()) continue;
                boolean clear = true;
                for (var entry : doors)
                    if (entry.pos().distSqr(p) < 4) {
                        clear = false;
                        break;
                    }
                if (clear) usable.add(p);
            }
            STANDING.put(venue, new Space(survey, usable));
            return usable;
        }
        Set<BlockPos> usable = new HashSet<>();
        var queue = new ArrayDeque<BlockPos>();
        Set<BlockPos> visited = new HashSet<>();
        for (var area : venue.areas()) {
            var center = area.getCenter();
            for (int y = area.minY(); y <= Math.min(area.maxY(), area.minY() + 16); y++) {
                var p = new BlockPos(center.getX(), y, center.getZ());
                if (standable(level, p)) {
                    queue.add(p);
                    break;
                }
            }
        }
        while (!queue.isEmpty() && usable.size() < 96 && visited.size() < 400) {
            BlockPos p = queue.removeFirst();
            if (!visited.add(p) || !venue.ownsPointsAt(p) || !standable(level, p)) continue;
            usable.add(p);
            for (var direction : Direction.Plane.HORIZONTAL) queue.add(p.relative(direction));
        }
        return usable;
    }

    private static boolean standable(ServerLevel level, BlockPos p) {
        if (!LoadedChunks.contains(level, p)
                || !level.getBlockState(p).isAir()
                || level.getBlockState(p.below()).getBlock() instanceof DoorBlock) return false;
        var stand = Passages.stand(level, p, .6, 1.8);
        return stand != null && BlockPos.containing(stand).equals(p);
    }

    public static Place choose(TownsfolkEntity guest, Building venue) {
        ServerLevel level = (ServerLevel) guest.level();
        var claims = claims(level, venue);
        if (claims.size() >= limit(venue, Integer.MAX_VALUE)) return null;
        var interior =
                venue.type.enclosed
                        ? VenueInterior.floor((ServerLevel) guest.level(), venue)
                        : null;
        java.util.function.Predicate<BlockPos> inside =
                interior == null ? venue::ownsPointsAt : interior::contains;
        boolean chairs =
                venue.seats.stream()
                        .anyMatch(
                                p ->
                                        inside.test(p)
                                                && LoadedChunks.contains(guest.level(), p)
                                                && SitGoal.isSeat(guest.level().getBlockState(p)));
        if (chairs) {
            var available = SitGoal.freeChairs(guest, venue);
            // Families arriving separately sit together, even if the hall has several tables.
            var companion =
                    claims.entrySet().stream()
                            .filter(
                                    e -> {
                                        UUID id = e.getValue().guest;
                                        return id.equals(guest.getMotherId())
                                                || id.equals(guest.getFatherId())
                                                || id.equals(guest.getSpouse())
                                                || guest.getChildren().contains(id)
                                                || guest.friendship(id) >= 35;
                                    })
                            .findFirst();
            if (companion.isPresent() && available.size() > 1)
                available.sort(
                        java.util.Comparator.comparingDouble(
                                p -> companion.get().getKey().distSqr(p)));
            // Run one multi-goal search instead of one or two district searches per chair.
            // Keep the seat associated with each approach so reservation and arrival agree.
            if (!NavigationTargets.maySearch(guest)) return null;
            var near = new java.util.LinkedHashMap<BlockPos, BlockPos>();
            var edge = new java.util.LinkedHashMap<BlockPos, BlockPos>();
            boolean here = inside.test(guest.blockPosition());
            int examined = 0;
            for (var seat : available) {
                if (claims.containsKey(seat) || !inside.test(seat)) continue;
                if (here && NavigationTargets.atInteraction(guest, seat, venue, 1.5))
                    return new Place(seat, true, null);
                var preferred = new HashSet<BlockPos>();
                var fallback = new HashSet<BlockPos>();
                NavigationTargets.approaches(guest, seat, venue, 1.5, inside, preferred, fallback);
                for (var p : preferred) near.putIfAbsent(p, seat);
                for (var p : fallback) edge.putIfAbsent(p, seat);
                // freeChairs rotates each attempt. A separate table can still be tried next time.
                if (++examined >= 12) break;
            }
            var navigation = (RoadPathNavigation) guest.getNavigation();
            var options = near.isEmpty() ? edge : near;
            if (options.isEmpty()) return null;
            Path route = navigation.planInteraction(options.keySet());
            if (route == null
                    && options == near
                    && !edge.isEmpty()
                    && !navigation.searchDeferred()) {
                edge.keySet().removeAll(near.keySet());
                if (edge.isEmpty()) return null;
                options = edge;
                route = navigation.planInteraction(options.keySet());
            }
            if (route == null) return null;
            var chosen = options.get(route.getTarget());
            return chosen == null ? null : new Place(chosen, true, route);
        }
        Set<BlockPos> spots = floor(level, venue);
        int capacity = standing(venue, spots.size());
        if (claims.size() >= capacity) return null;
        // Keep the doorway and a little space around people clear.
        var spaced =
                spots.stream()
                        .filter(
                                p ->
                                        claims.keySet().stream()
                                                .noneMatch(taken -> taken.distSqr(p) < 4))
                        .toList();
        if (spaced.isEmpty()) return null;
        var sample = new HashSet<BlockPos>();
        int start = guest.getRandom().nextInt(spaced.size());
        for (int i = 0; i < Math.min(6, spaced.size()); i++)
            sample.add(spaced.get((start + i) % spaced.size()));
        if (sample.contains(guest.blockPosition()))
            return new Place(guest.blockPosition(), false, null);
        Path route = ((RoadPathNavigation) guest.getNavigation()).planInteraction(sample);
        return route == null ? null : new Place(route.getTarget(), false, route);
    }

    public static boolean reserve(TownsfolkEntity guest, Building venue, Place place) {
        long now = guest.level().getGameTime();
        var claims = claims((ServerLevel) guest.level(), venue);
        Claim existing = claims.get(place.pos);
        if (existing != null && !existing.guest.equals(guest.getUUID())) return false;
        if (existing == null
                && (claims.size() >= limit(venue, Integer.MAX_VALUE)
                        || claims.values().stream().anyMatch(c -> c.guest.equals(guest.getUUID()))))
            return false;
        claims.put(place.pos, new Claim(guest.getUUID(), now + 100));
        return true;
    }

    public static void release(TownsfolkEntity guest, Building venue, Place place) {
        var claims = CLAIMS.get(venue);
        if (claims != null)
            claims.computeIfPresent(
                    place.pos, (p, claim) -> claim.guest.equals(guest.getUUID()) ? null : claim);
    }
}
