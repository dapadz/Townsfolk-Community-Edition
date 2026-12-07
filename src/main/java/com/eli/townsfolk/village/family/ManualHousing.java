package com.eli.townsfolk.village.family;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BedBlock;
import org.jspecify.annotations.Nullable;

/**
 * Snapshot for the book. A command always builds a fresh snapshot and verifies routes on the
 * server.
 */
public final class ManualHousing {
    private final ServerLevel level;
    private final Village village;
    private final Map<Building, List<BlockPos>> available = new LinkedHashMap<>();

    public ManualHousing(ServerLevel level, Village village) {
        this.level = level;
        this.village = village;
    }

    private static Component message(String key, Object... args) {
        return Text.t("village.housing." + key, args);
    }

    private List<BlockPos> usable(List<BlockPos> beds) {
        return beds.stream()
                .filter(
                        bed ->
                                !village.guestBeds.containsKey(bed)
                                        && !village.medicalBeds.containsKey(bed)
                                        && !village.cellOwners.containsKey(bed)
                                        && HomeBeds.isPresent(level, bed)
                                        && !level.getBlockState(bed).getValue(BedBlock.OCCUPIED))
                .toList();
    }

    public void describe(Building home, List<BlockPos> beds, JsonObject row) {
        BedUse use = BedUse.of(home.type);
        if (!use.permitsHome(null)) use = BedUse.NONE;
        row.addProperty("housingKind", use.name());
        row.addProperty("housingExclusive", home.isApartment());
        row.addProperty("housingBeds", use == BedUse.NONE ? 0 : beds.size());
        List<BlockPos> slots =
                use != BedUse.NONE && row.get("loaded").getAsBoolean() ? usable(beds) : List.of();
        if (!slots.isEmpty()) available.put(home, slots);
        row.addProperty(
                "housingFree",
                slots.stream()
                        .filter(
                                bed ->
                                        !village.bedOwners.containsKey(bed.asLong())
                                                && !village.families.reserved(bed.asLong()))
                        .count());
    }

    public void describe(ResidentRecord person, @Nullable Building home, JsonObject row) {
        if (home != null && village.fixedHomes.contains(person.id))
            row.addProperty("manualHome", home.framePos.asLong());
        Household household = new Household(person);
        row.addProperty("housingCount", household.ids.size());
        var choices = new JsonArray();
        if (household.reason != null) row.add("housingReason", Text.json(household.reason));
        else
            available.forEach(
                    (site, slots) -> {
                        if (household.allowed(site)
                                && household.slots(slots).size() >= household.ids.size())
                            choices.add(site.framePos.asLong());
                    });
        row.add("housingChoices", choices);
    }

    public static Component assign(
            ServerLevel level, Village village, UUID resident, @Nullable Long homeId) {
        ResidentRecord record = village.roster.get(resident);
        if (record == null) return message("absent");
        if (Profession.byKey(record.profession) == Profession.CHILD) return message("child");
        if (homeId == null) {
            village.automaticHousing(resident);
            VillageSavedData.get(level).setDirty();
            return message("automatic", record.name);
        }
        Building home = village.buildings.get(homeId);
        if (home == null) return message("missing");
        var housing = new ManualHousing(level, village);
        var household = housing.new Household(record);
        if (household.reason != null) return household.reason;
        if (!household.allowed(home)) return message("restricted");
        if (!BuildingScanner.contentsLoaded(level, home)) return message("unloaded");
        List<BlockPos> beds =
                home.beds.stream()
                        .distinct()
                        .filter(bed -> BedUse.owns(village, home, bed))
                        .toList();
        List<BlockPos> slots = household.slots(housing.usable(beds));
        if (slots.size() < household.ids.size())
            return message("capacity", household.ids.size(), slots.size());

        var matching = new Matching(home, slots, village);
        for (var member : household.people.values()) {
            if (!matching.place(member, new HashSet<>()))
                return matching.deferred
                        ? message("retry")
                        : message("route", member.getFullName());
        }
        var assignments = new LinkedHashMap<UUID, BlockPos>();
        matching.owners.forEach((bed, person) -> assignments.put(person.getUUID(), bed));
        TownsfolkEntity spouse = household.people.get(record.spouse);
        BlockPos spare =
                spouse == null
                        ? null
                        : slots.stream()
                                .filter(bed -> !matching.owners.containsKey(bed))
                                .filter(bed -> HomeBeds.canAssign(spouse, home, bed))
                                .findFirst()
                                .orElse(null);
        // No release or mutation of the household queue until every member has a distinct reachable
        // bed.
        village.families.moveManually(
                level, household.people.get(resident), spouse, home, assignments, spare);
        VillageSavedData.get(level).setDirty();
        return message(
                "assigned",
                record.name,
                home.customName().isEmpty() ? home.type.displayName : home.customName(),
                home.doorPos.toShortString());
    }

    private final class Household {
        final ResidentRecord record;
        final Set<UUID> ids = new LinkedHashSet<>();
        final Map<UUID, TownsfolkEntity> people = new LinkedHashMap<>();
        @Nullable Component reason;
        @Nullable Building workplace;
        boolean guard;

        Household(ResidentRecord record) {
            this.record = record;
            ids.add(record.id);
            if (Profession.byKey(record.profession) == Profession.CHILD) {
                reason = message("child");
                return;
            }
            if (record.spouse != null) ids.add(record.spouse);
            ids.addAll(village.historyFamily.dependents(record.id, record.spouse));
            for (UUID id : ids) {
                if (!village.roster.containsKey(id)
                        || !(level.getEntity(id) instanceof TownsfolkEntity folk)
                        || !folk.isAlive()
                        || !folk.getProfession().isResidentRole()
                        || folk.getVillage() != village
                        || village.onExpedition(id)) {
                    reason = message("absent");
                    return;
                }
                if (folk.isSleeping()
                        || folk.isJailed()
                        || folk.isUnderArrest()
                        || folk.isAwaitingJudgement()
                        || folk.isPassenger()) {
                    reason = message("busy", folk.getFullName());
                    return;
                }
                boolean adult = id.equals(record.id) || id.equals(record.spouse);
                UUID partner = id.equals(record.id) ? record.spouse : record.id;
                if (adult == folk.isChild()
                        || adult && !Objects.equals(folk.getSpouse(), partner)) {
                    reason = message("changed");
                    return;
                }
                people.put(id, folk);
                if (!adult) continue;
                if (village.families.weddingBooked(id)) {
                    reason = message("wedding");
                    return;
                }
                guard |= folk.getProfession() == Profession.GUARD;
                Building required = village.families.workplace(folk);
                if (required == null && village.families.boundToWorkshop(id)
                        || required != null && workplace != null && workplace != required) {
                    reason = message("workplace");
                    return;
                }
                if (required != null) workplace = required;
            }
            if (guard && ids.size() > 1) reason = message("guard");
        }

        boolean allowed(Building home) {
            if (guard) return home.type == BuildingType.BARRACKS;
            if (workplace != null) return home == workplace;
            return Village.isFamilyHome(home.type)
                    && village.families.familyUnit(home, record.id, record.spouse, ids);
        }

        List<BlockPos> slots(List<BlockPos> beds) {
            return beds.stream()
                    .filter(
                            bed -> {
                                UUID owner = village.bedOwners.get(bed.asLong());
                                return (owner == null || ids.contains(owner))
                                        && !village.families.reservedForOthers(record.id, bed);
                            })
                    .toList();
        }
    }

    /**
     * A reachable bed for a child may be the only bed reachable by another resident. Reconsider
     * provisional assignments without ever displacing a resident outside this move.
     */
    private static final class Matching {
        final Building home;
        final List<BlockPos> beds;
        final Village village;
        final Map<BlockPos, TownsfolkEntity> owners = new LinkedHashMap<>();
        final Map<UUID, Map<BlockPos, Boolean>> routes = new HashMap<>();
        boolean deferred;

        Matching(Building home, List<BlockPos> beds, Village village) {
            this.home = home;
            this.beds = beds;
            this.village = village;
        }

        boolean place(TownsfolkEntity resident, Set<BlockPos> tried) {
            List<BlockPos> ordered = new ArrayList<>(beds);
            ordered.sort(
                    Comparator.comparingInt(
                            bed ->
                                    resident.getUUID().equals(village.bedOwners.get(bed.asLong()))
                                            ? 0
                                            : owners.containsKey(bed)
                                                    ? 3
                                                    : village.bedOwners.containsKey(bed.asLong())
                                                            ? 2
                                                            : 1));
            var known = routes.computeIfAbsent(resident.getUUID(), id -> new HashMap<>());
            for (BlockPos bed : ordered) {
                if (tried.contains(bed)) continue;
                if (!known.computeIfAbsent(bed, pos -> HomeBeds.canAssign(resident, home, pos))) {
                    if (NavigationTargets.deferred(resident)) {
                        deferred = true;
                        return false;
                    }
                    continue;
                }
                tried.add(bed);
                var previous = owners.get(bed);
                if (previous == null || place(previous, tried)) {
                    owners.put(bed, resident);
                    return true;
                }
                if (deferred) return false;
            }
            return false;
        }
    }
}
