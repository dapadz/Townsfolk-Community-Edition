package com.eli.townsfolk.village.family;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.family.FamilyHousing.Family;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BedBlock;
import org.jspecify.annotations.Nullable;

/**
 * Searches for a complete set of usable beds before anyone moves. The housing queue owns all
 * reservations, messages and changes of address. Only successful route checks are cached here.
 */
final class FamilyBedPlanner {
    private final Village village;
    private final LongFunction<@Nullable Family> reservation;

    FamilyBedPlanner(Village village, LongFunction<@Nullable Family> reservation) {
        this.village = village;
        this.reservation = reservation;
    }

    sealed interface Result permits Plan, Shortage, Deferred {}

    /** Bed order follows assignment order. A wedding also requires an accessible spare bed. */
    record Plan(Building home, Map<UUID, BlockPos> beds, @Nullable BlockPos spare)
            implements Result {}

    /** Every available home was checked, so the queue may request additional capacity. */
    record Shortage(int needed) implements Result {}

    /** Missing entities, unloaded rooms or a deferred path search leave a booking intact. */
    enum Deferred implements Result {
        RETRY
    }

    private record BedRoute(UUID resident, BlockPos from, long revision, long until) {}

    /** Short-lived route checks belong to one household and are discarded with its booking. */
    static final class Routes {
        private final Map<BlockPos, BedRoute> checks = new HashMap<>();

        void clear() {
            checks.clear();
        }
    }

    /**
     * Find a new address for a single applicant and dependents or reunite a child with a guardian.
     */
    @Nullable Plan relocation(
            ServerLevel level,
            Map<UUID, TownsfolkEntity> members,
            @Nullable Building current,
            @Nullable Building guardianHome) {
        for (Building home : village.buildings.values()) {
            if (guardianHome == null
                    ? home == current || !Village.isFamilyHome(home.type)
                    : home != guardianHome) continue;
            if (!village.canOccupyUnit(home, members.keySet())
                    || !BuildingScanner.contentsLoaded(level, home)) continue;
            var beds = new LinkedHashMap<UUID, BlockPos>();
            for (var entry : members.entrySet()) {
                for (BlockPos bed : home.beds) {
                    if (beds.containsValue(bed)
                            || !BedUse.owns(village, home, bed)
                            || reservation.apply(bed.asLong()) != null
                            || village.bedOwners.containsKey(bed.asLong())
                            || village.guestBeds.containsKey(bed)
                            || village.medicalBeds.containsKey(bed)
                            || village.cellOwners.containsKey(bed)) continue;
                    if (HomeBeds.canAssign(entry.getValue(), home, bed)) {
                        beds.put(entry.getKey(), bed);
                        break;
                    }
                    if (NavigationTargets.deferred(entry.getValue())) return null;
                }
            }
            if (beds.size() != members.size()) continue;
            return new Plan(home, beds, null);
        }
        return null;
    }

    /** Keep old reservations until the complete household and the booked home can be inspected. */
    Result plan(
            ServerLevel level,
            Family family,
            TownsfolkEntity father,
            TownsfolkEntity mother,
            @Nullable Building required) {
        Building booked = village.buildings.get(family.home);
        if (booked != null && !BuildingScanner.contentsLoaded(level, booked)) return Deferred.RETRY;

        var people = new LinkedHashMap<UUID, TownsfolkEntity>();
        people.put(family.father, father);
        people.put(family.mother, mother);
        Set<UUID> children = village.historyFamily.dependents(father.getUUID(), mother.getUUID());
        for (UUID id : children) {
            var record = village.roster.get(id);
            if (record == null || Profession.byKey(record.profession) != Profession.CHILD) continue;
            if (!(level.getEntity(id) instanceof TownsfolkEntity child)) return Deferred.RETRY;
            if (child.isChild() && child.isAlive()) people.put(id, child);
        }

        int needed = people.size() + (family.married ? 0 : 1);
        for (Building home : candidates(family, people.keySet(), required, booked, needed)) {
            if (!familyUnit(home, family.father, family.mother, people.keySet())
                    || !BuildingScanner.contentsLoaded(level, home)) continue;
            Result result = assign(level, family, people, mother, home, needed);
            if (!(result instanceof Shortage)) return result;
        }
        return new Shortage(needed);
    }

    /** Preserve settled households and workplace obligations before considering open housing. */
    private List<Building> candidates(
            Family family,
            Set<UUID> members,
            @Nullable Building required,
            @Nullable Building booked,
            int needed) {
        Building current = village.homeOf(family.father);
        if (family.married
                && current != null
                && (required == null ? Village.isFamilyHome(current.type) : current == required)
                && members.stream().allMatch(id -> village.homeOf(id) == current))
            return List.of(current);
        if (required != null) return List.of(required);
        if (family.married
                && booked != null
                && Village.isFamilyHome(booked.type)
                && (village.fixedHomes.contains(family.father)
                        || village.fixedHomes.contains(family.mother))) return List.of(booked);

        return village.buildings.values().stream()
                .filter(home -> Village.isFamilyHome(home.type) && home.beds.size() >= needed)
                .sorted(
                        Comparator.comparingInt(
                                        (Building home) ->
                                                preference(home, booked, current, family.mother))
                                .thenComparingInt(home -> home.beds.size()))
                .toList();
    }

    private int preference(
            Building home, @Nullable Building booked, @Nullable Building current, UUID mother) {
        if (home == booked) return 0;
        if (home == current || home == village.homeOf(mother)) return 1;
        return 2;
    }

    /** Reuse the family's existing beds and give its reservations priority over other free beds. */
    private Result assign(
            ServerLevel level,
            Family family,
            Map<UUID, TownsfolkEntity> people,
            TownsfolkEntity mother,
            Building home,
            int needed) {
        Map<UUID, BlockPos> beds = new LinkedHashMap<>();
        var free = new ArrayList<BlockPos>();
        for (BlockPos bed : home.beds) {
            if (!BedUse.owns(village, home, bed)
                    || !HomeBeds.isPresent(level, bed)
                    || village.medicalBeds.containsKey(bed)
                    || village.guestBeds.containsKey(bed)
                    || village.cellOwners.containsKey(bed)) continue;
            UUID id = village.bedOwners.get(bed.asLong());
            if (id != null && people.containsKey(id)) beds.put(id, bed);
            else if (id == null) {
                Family heldBy = reservation.apply(bed.asLong());
                if ((heldBy == null || heldBy == family) && !free.contains(bed)) free.add(bed);
            }
        }
        if (free.size() + beds.size() < needed) return new Shortage(needed);
        free.sort(Comparator.comparing(bed -> !family.held.contains(bed.asLong())));
        for (var person : people.values()) {
            UUID id = person.getUUID();
            if (beds.containsKey(id)) {
                if (!family.married && !canMoveIn(family, person, home, beds.get(id)))
                    return unavailable(person, needed);
                continue;
            }
            BlockPos chosen =
                    free.stream()
                            .filter(bed -> canMoveIn(family, person, home, bed))
                            .findFirst()
                            .orElse(null);
            if (chosen == null) return unavailable(person, needed);
            beds.put(id, chosen);
            free.remove(chosen);
        }
        if (beds.size() != people.size()) return new Shortage(needed);
        BlockPos spare =
                free.stream()
                        .filter(
                                bed ->
                                        family.married
                                                ? family.held.contains(bed.asLong())
                                                        || HomeBeds.usableCradle(mother, home, bed)
                                                : canMoveIn(family, mother, home, bed))
                        .findFirst()
                        .orElse(null);
        if (!family.married
                && spare == null
                && !free.isEmpty()
                && NavigationTargets.deferred(mother)) return Deferred.RETRY;
        if (spare == null && !family.married) return new Shortage(needed);
        return new Plan(home, beds, spare);
    }

    private static Result unavailable(TownsfolkEntity person, int needed) {
        return NavigationTargets.deferred(person) ? Deferred.RETRY : new Shortage(needed);
    }

    /** An adult may keep a childhood bed. Their new spouse may not claim the parents' flat. */
    boolean familyUnit(Building home, UUID first, @Nullable UUID second, Set<UUID> members) {
        if (!village.canOccupyUnit(home, members)) return false;
        if (!home.isApartment()) return true;
        for (BlockPos bed : home.beds) {
            UUID owner = village.bedOwners.get(bed.asLong());
            if (owner == null || members.contains(owner)) continue;
            var resident = village.roster.get(owner);
            if (resident == null
                    || resident.spouse != null
                    || !village.historyFamily.caredBy(resident, first)
                            && (second == null || !village.historyFamily.caredBy(resident, second)))
                return false;
        }
        return true;
    }

    /**
     * A distant home can require three district searches. Keep completed checks while the remaining
     * ones wait for a tick with enough budget. Ownership, presence and occupancy are still checked
     * on every attempt. Never persist these route results.
     */
    private boolean canMoveIn(Family family, TownsfolkEntity person, Building home, BlockPos bed) {
        if (family.married) return HomeBeds.canAssign(person, home, bed);
        boolean planning = family.held.isEmpty() || !family.father.equals(village.weddingGroom);
        if (!planning && !Objects.equals(family.home, home.framePos.asLong()))
            return HomeBeds.canAssign(person, home, bed);
        long now = person.level().getGameTime();
        BedRoute route = family.routes.checks.get(bed);
        // A provisional search is revisited every 300 ticks. All provisional routes
        // are discarded by the queue before booking and rechecked at the ceremony.
        if (route != null
                && route.until >= now
                && route.revision == village.layoutRevision
                && route.resident.equals(person.getUUID())
                && (planning || route.from.equals(person.blockPosition()))) {
            return home.contains(bed)
                    && !person.level().getBlockState(bed).getValue(BedBlock.OCCUPIED);
        }
        if (!HomeBeds.canAssign(person, home, bed)) return false;
        family.routes.checks.put(
                bed,
                new BedRoute(
                        person.getUUID(),
                        person.blockPosition(),
                        village.layoutRevision,
                        now + (planning ? 1200 : 120)));
        return true;
    }
}
