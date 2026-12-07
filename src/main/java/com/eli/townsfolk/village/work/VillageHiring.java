package com.eli.townsfolk.village.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillagePayroll;
import com.eli.townsfolk.village.family.BedUse;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.health.Hospital;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BedBlock;
import org.jspecify.annotations.Nullable;

/**
 * A village's staffing policy and temporary reservations for applicants walking to the town hall.
 */
public final class VillageHiring {
    private static final int OPEN = 3000, CLOSE = 5000;
    private static final int LEASE_TICKS = 1600;
    private static final List<Profession> ROLES =
            Arrays.stream(Profession.values())
                    .filter(role -> role.assignable && role.workplace != null)
                    .toList();

    private record Position(long building, Profession profession) {}

    private record Policy(int positions, int priority) {}

    private record Application(Position position, long expires, long arrives) {
        boolean remote() {
            return arrives >= 0;
        }
    }

    private record Contract(Position position, Profession previous) {}

    private record Vacancy(
            Building building,
            Position position,
            int capacity,
            int target,
            int priority,
            List<ResidentRecord> employed,
            List<BlockPos> freeBeds,
            String readiness) {
        int openings() {
            int unfilled = Math.max(0, target - employed.size());
            return position.profession == Profession.GUARD
                    ? Math.min(unfilled, freeBeds.size())
                    : unfilled;
        }

        boolean ready() {
            return readiness.equals("ready");
        }
    }

    private final Village village;
    private final Map<Position, Policy> policies = new LinkedHashMap<>();
    private final Map<UUID, Application> applications = new LinkedHashMap<>();
    private final Map<UUID, Contract> contracts = new LinkedHashMap<>();
    private final Map<UUID, Long> retryAt = new HashMap<>();
    private boolean enabled = true;

    public VillageHiring(Village village) {
        this.village = village;
    }

    public boolean goingToHall(UUID id) {
        return applications.containsKey(id);
    }

    public boolean canCover(TownsfolkEntity candidate) {
        return enabled
                && !goingToHall(candidate.getUUID())
                && !awaitingJoin(candidate.getUUID())
                && candidate.getProfession() == Profession.UNEMPLOYED
                && available(candidate)
                && !candidate.isHungry()
                && candidate.getTradingPlayer() == null
                && !candidate.isWorking()
                && village.farms.get(candidate.getUUID()) == null
                && !village.onExpedition(candidate.getUUID());
    }

    public boolean walksToHall(UUID id) {
        var application = applications.get(id);
        return application != null && !application.remote();
    }

    public boolean awaitingJoin(UUID id) {
        return contracts.containsKey(id);
    }

    public void removeResident(UUID id) {
        contracts.remove(id);
        applications.remove(id);
        retryAt.remove(id);
    }

    public void toggle() {
        enabled = !enabled;
        if (!enabled) applications.clear();
    }

    public boolean configure(Building building, Profession profession, int count, int priority) {
        if (building.animalTypePending
                || !profession.worksAt(building.type)
                || !profession.assignable
                || priority < 0
                || priority > 2
                || count < 0
                || count > capacity(building, profession)) return false;
        policies.put(
                new Position(building.framePos.asLong(), profession), new Policy(count, priority));
        return true;
    }

    public void convertPen(Building pen, Profession role) {
        long key = pen.framePos.asLong();
        Policy old = policies.remove(new Position(key, Profession.SHEPHERD));
        if (old != null && role != null) policies.put(new Position(key, role), old);
        policies.keySet()
                .removeIf(
                        position ->
                                position.building == key && !position.profession.worksAt(pen.type));
        applications
                .values()
                .removeIf(
                        application ->
                                application.position.building == key
                                        && !application.position.profession.worksAt(pen.type));
    }

    public void removeBuilding(long building) {
        for (var entry : List.copyOf(contracts.entrySet())) {
            if (entry.getValue().position.building == building)
                undo(entry.getKey(), entry.getValue());
        }
        policies.keySet().removeIf(position -> position.building == building);
        applications.values().removeIf(application -> application.position.building == building);
    }

    public void cancel(UUID resident, long now) {
        if (applications.remove(resident) != null) retryAt.put(resident, now + 240);
    }

    private int capacity(Building building, Profession profession) {
        if (profession == Profession.COURIER) return 4;
        if (Hospital.clinician(profession)) return Math.clamp(building.beds.size(), 2, 6);
        if (profession == Profession.TAVERN_KEEPER)
            return Math.clamp(1 + building.seats.size() / 8, 2, 4);
        if (profession != Profession.GUARD) return 1;
        return (int)
                building.beds.stream()
                        .distinct()
                        .filter(bed -> BedUse.owns(village, building, bed))
                        .count();
    }

    private static int defaultTarget(Profession profession, int capacity) {
        return switch (profession) {
            case CHURCH_ATTENDANT, GROUNDSKEEPER, SCHOLAR -> 0;
            case GUARD -> Math.min(4, capacity);
            case NANNY, BOUNCER, BARD, DANCER, ENCHANTER, WRITER, DAIRYMAN -> 0;
            default -> 1;
        };
    }

    private static int venueTarget(Building b, Profession role, int capacity) {
        if (!b.venuePolicy.autoHire()) return 0;
        int guests = b.tavern.demand();
        if (role == Profession.TAVERN_KEEPER) {
            if (!b.tavern.canHire(role)) return 1;
            return Math.min(capacity, 1 + guests / 8);
        }
        if (!b.tavern.canHire(role)) return 0;
        return switch (role) {
            case BOUNCER -> guests >= 10 && b.type != BuildingType.FAMILY_INN ? 1 : 0;
            case BARD -> guests >= 6 && b.venuePolicy.events() ? 1 : 0;
            case DANCER ->
                    guests >= 10 && b.type == BuildingType.TAVERN && b.venuePolicy.events() ? 1 : 0;
            default -> 0;
        };
    }

    private static int defaultPriority(Profession profession) {
        return switch (profession) {
            case GUARD, NURSE, PHYSICIAN -> 2;
            case NANNY, BOUNCER, BARD, DANCER, ENCHANTER, WRITER, DAIRYMAN -> 0;
            default -> 1;
        };
    }

    public boolean usableBed(ServerLevel level, Building building, BlockPos bed) {
        return BedUse.owns(village, building, bed)
                && !village.bedOwners.containsKey(bed.asLong())
                && !village.families.reserved(bed.asLong())
                && !village.medicalBeds.containsKey(bed)
                && !village.cellOwners.containsKey(bed)
                && !village.guestBeds.containsKey(bed)
                && (!HomeBeds.loaded(level, bed)
                        || HomeBeds.isPresent(level, bed)
                                && !level.getBlockState(bed).getValue(BedBlock.OCCUPIED));
    }

    public static boolean equipped(ServerLevel level, Building building) {
        boolean venue = building.type.isVenue();
        if (!venue && !ProfessionBuildings.hasSupplies(building.type)) return true;
        if (BuildingScanner.contentsLoaded(level, building)) {
            boolean ready =
                    venue
                            ? !Shops.chests(level, building).isEmpty()
                                    && !building.workstations.isEmpty()
                            : ProfessionBuildings.equipped(level, building);
            if (!Boolean.valueOf(ready).equals(building.hiringEquipment)) {
                building.hiringEquipment = ready;
                VillageSavedData.get(level).setDirty();
            }
            return ready;
        }
        // Legacy saves contain the last scanned positions, but no explicit equipment flag.
        if (building.hiringEquipment != null) return building.hiringEquipment;
        return (building.type == BuildingType.BATHHOUSE || !building.containers.isEmpty())
                && (building.type == BuildingType.HUNTER_HUT
                        || building.type == BuildingType.COURIER_YARD
                        || !building.workstations.isEmpty());
    }

    private static String readiness(
            ServerLevel level, Building building, Profession profession, int capacity) {
        if (building.type.enclosed && !building.enclosed) return "room";
        if (profession == Profession.GUARD && capacity == 0) return "beds";
        if (profession == Profession.TEACHER && building.workstations.isEmpty())
            return "school_equipment";
        if (!equipped(level, building))
            return building.type.isVenue() ? "tavern_equipment" : "equipment";
        return "ready";
    }

    /**
     * Read the existing post without running pathfinding or changing an assignment from the ledger.
     */
    public @Nullable Building workplace(ResidentRecord resident, @Nullable Building home) {
        Profession role = Profession.byKey(resident.profession);
        if (role.workplace == null || role == Profession.CHILD) return null;
        var assignment = village.farms.get(resident.id);
        Building site = assignment == null ? null : village.buildings.get(assignment.building());
        if (site != null && (site.animalTypePending || !role.worksAt(site.type))) site = null;
        if (role == Profession.GUARD) {
            // GuardPatrolGoal uses an explicit pin first. A guard without one belongs to their
            // barracks.
            if (site != null && assignment.pinned()) return site;
            if (home != null && home.type == BuildingType.BARRACKS) return home;
        }
        if (role == Profession.SHOPKEEPER) {
            // The general store's owner takes precedence in Shops.isKeeperOf.
            if (site != null && resident.id.equals(village.shopOwners.get(site.framePos)))
                return site;
            for (var entry : village.shopOwners.entrySet()) {
                if (!resident.id.equals(entry.getValue())) continue;
                Building shop = village.buildings.get(entry.getKey().asLong());
                if (shop != null && role.worksAt(shop.type)) return shop;
            }
            if (site != null && village.shopOwners.containsKey(site.framePos)) return null;
        }
        if (site == null && (role == Profession.MAYOR || role == Profession.TRADER)) {
            Building hall = village.townHall();
            if (hall != null && role.worksAt(hall.type)) return hall;
        }
        return site;
    }

    private List<Vacancy> vacancies(ServerLevel level) {
        Map<Position, List<ResidentRecord>> staffed = new HashMap<>();
        Map<UUID, Building> homes = village.homes();
        for (ResidentRecord resident : village.roster.values()) {
            if (village.sickLeave.isCover(resident.id)) continue;
            Profession profession = Profession.byKey(resident.profession);
            if (!profession.assignable || profession.workplace == null) continue;
            Building building = workplace(resident, homes.get(resident.id));
            if (building != null) {
                staffed.computeIfAbsent(
                                new Position(building.framePos.asLong(), profession),
                                key -> new ArrayList<>())
                        .add(resident);
            }
        }
        var rows = new ArrayList<Vacancy>();
        for (Profession profession : ROLES) {
            for (Building building : village.workplaces(profession)) {
                if (building.animalTypePending) continue;
                Position position = new Position(building.framePos.asLong(), profession);
                int capacity = capacity(building, profession);
                Policy policy =
                        policies.getOrDefault(
                                position,
                                new Policy(
                                        profession == Profession.WINEMAKER
                                                        && building.type == BuildingType.VINEYARD
                                                ? 0
                                                : building.type.isVenue()
                                                        ? venueTarget(
                                                                building, profession, capacity)
                                                        : defaultTarget(profession, capacity),
                                        defaultPriority(profession)));
                String ready = readiness(level, building, profession, capacity);
                List<BlockPos> beds =
                        profession == Profession.GUARD && ready.equals("ready")
                                ? building.beds.stream()
                                        .distinct()
                                        .filter(bed -> usableBed(level, building, bed))
                                        .toList()
                                : List.of();
                // Existing guards with a workplace and no bed get first use of newly available
                // beds.
                var employed = staffed.getOrDefault(position, List.of());
                if (building.type.isVenue()
                        && ready.equals("ready")
                        && policy.positions > employed.size()
                        && (profession != Profession.TAVERN_KEEPER || !employed.isEmpty())
                        && !building.tavern.canHire(profession)) ready = "budget";
                if (ready.equals("ready")
                        && VillagePayroll.service(profession)
                        && employed.size() < policy.positions
                        && village.economy.publicCash(level)
                                < 2
                                        * (village.payroll.dailyForecast()
                                                + VillagePayroll.rate(profession)))
                    ready = "budget";
                int waitingForBed =
                        (int)
                                employed.stream()
                                        .filter(resident -> !homes.containsKey(resident.id))
                                        .count();
                if (!beds.isEmpty() && waitingForBed > 0)
                    beds = beds.subList(Math.min(waitingForBed, beds.size()), beds.size());
                rows.add(
                        new Vacancy(
                                building,
                                position,
                                capacity,
                                Math.min(policy.positions, capacity),
                                policy.priority,
                                employed,
                                beds,
                                ready));
            }
        }
        return rows;
    }

    private boolean available(TownsfolkEntity resident) {
        return resident.getVillage() == village
                && resident.isAlive()
                && !resident.isNoAi()
                && !resident.isChild()
                && !resident.isSleeping()
                && !Hospital.onLeave(resident)
                && !village.sickLeave.isCover(resident.getUUID())
                && !resident.isJailed()
                && !resident.isUnderArrest()
                && !resident.isPassenger()
                && !resident.isSworn()
                && resident.getTarget() == null
                && !ResidentRoutine.criticalHunger(resident)
                && !Events.excusedFromWork(resident);
    }

    private boolean eligible(TownsfolkEntity resident, Profession profession) {
        if (profession == Profession.GUARD
                && (resident.isMarried() || village.families.engaged(resident.getUUID())))
            return false;
        return available(resident)
                && (resident.getProfession() == Profession.UNEMPLOYED
                        || resident.getProfession() == profession
                                && village.farms.get(resident.getUUID()) == null
                                && (profession != Profession.GUARD
                                        || village.bedOf(resident.getUUID()) == null));
    }

    private int pending(Position position) {
        return (int)
                applications.values().stream()
                        .filter(application -> application.position.equals(position))
                        .count();
    }

    private static boolean officeReady(@Nullable Building hall) {
        return hall != null && hall.enclosed;
    }

    private boolean candidate(ServerLevel level, ResidentRecord person, Profession role) {
        if (contracts.containsKey(person.id) || village.onExpedition(person.id)) return false;
        if (level.getEntity(person.id) instanceof TownsfolkEntity live
                && level.isPositionEntityTicking(live.blockPosition())) return eligible(live, role);
        if (person.unavailable
                || role == Profession.GUARD
                        && (person.spouse != null || village.families.engaged(person.id)))
            return false;
        Profession current = Profession.byKey(person.profession);
        return current == Profession.UNEMPLOYED
                || current == role
                        && village.farms.get(person.id) == null
                        && (role != Profession.GUARD || village.bedOf(person.id) == null);
    }

    private int score(ServerLevel level, ResidentRecord person, Profession role) {
        return level.getEntity(person.id) instanceof TownsfolkEntity live
                ? 2 * live.getStat(role.primary) + live.getStat(role.secondary)
                : person.aptitude(role);
    }

    // Check the intervening chunks too. A loaded hall and farm can be on separate islands of
    // simulation.
    private static boolean connected(ServerLevel level, BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        int steps = 1 + Math.max(Math.abs(dx), Math.abs(dz)) / 8;
        if (steps > 512) return false;
        for (int i = 0; i <= steps; i++) {
            if (!level.isPositionEntityTicking(from.offset(dx * i / steps, 0, dz * i / steps)))
                return false;
        }
        return true;
    }

    private static boolean remote(
            ServerLevel level, @Nullable TownsfolkEntity live, Building hall, Building site) {
        return live == null
                || !BuildingScanner.contentsLoaded(level, hall)
                || !BuildingScanner.contentsLoaded(level, site)
                || !connected(level, live.blockPosition(), hall.doorPos)
                || !connected(level, hall.doorPos, site.doorPos);
    }

    private static Application journey(
            long now, ResidentRecord person, Building hall, Vacancy row) {
        double blocks =
                Math.sqrt(person.position.distSqr(hall.doorPos))
                        + Math.sqrt(hall.doorPos.distSqr(row.building.doorPos));
        long arrival = now + Math.clamp((long) Math.ceil(blocks * 6), 20, 12000);
        return new Application(row.position, arrival + LEASE_TICKS, arrival);
    }

    public void tick(ServerLevel level) {
        tick(level, Math.floorMod(level.getDayTime(), 24000), level.getGameTime());
    }

    void tick(ServerLevel level, int time, long now) {
        if (!enabled || village.roster.isEmpty()) return;
        boolean recruiting = time >= OPEN && time < CLOSE;
        if (!recruiting && applications.isEmpty()) return;
        Building hall = village.townHall();
        if (!officeReady(hall)) {
            applications.clear();
            return;
        }
        retryAt.values().removeIf(until -> until <= now);
        var rows = vacancies(level);
        Map<Position, Vacancy> byPosition = new HashMap<>();
        rows.forEach(row -> byPosition.put(row.position, row));
        Map<Position, Integer> accepted = new HashMap<>();
        boolean placed = false;
        for (var entry : List.copyOf(applications.entrySet())) {
            UUID id = entry.getKey();
            Application application = entry.getValue();
            Vacancy row = byPosition.get(application.position);
            var person = village.roster.get(id);
            if (application.expires <= now
                    || row == null
                    || !row.ready()
                    || row.openings() <= accepted.getOrDefault(row.position, 0)
                    || person == null
                    || !candidate(level, person, row.position.profession)) {
                cancel(id, now);
                continue;
            }
            accepted.merge(row.position, 1, Integer::sum);
            var resident = level.getEntity(id) instanceof TownsfolkEntity f ? f : null;
            if (!application.remote() && remote(level, resident, hall, row.building)) {
                applications.put(id, journey(now, person, hall, row));
                VillageSavedData.get(level).setDirty();
                continue;
            }
            if (application.remote()
                    ? now < application.arrives
                    : !hall.contains(resident.blockPosition())) continue;
            var role = row.position.profession;
            if (VillagePayroll.service(role)
                    && village.economy.publicCash(level)
                            < 2 * (village.payroll.dailyForecast() + VillagePayroll.rate(role))) {
                cancel(id, now);
                continue;
            }
            if (application.remote()
                    ? sign(level, person, row, resident)
                    : place(level, resident, row)) {
                applications.remove(id);
                placed = true;
            } else if (application.remote() || !NavigationTargets.deferred(resident))
                cancel(id, now);
        }
        if (!recruiting) return;
        for (Vacancy row :
                (placed ? vacancies(level) : rows)
                        .stream()
                                .filter(Vacancy::ready)
                                .sorted(Comparator.comparingInt(Vacancy::priority).reversed())
                                .toList()) {
            if (row.openings() <= pending(row.position)) continue;
            Profession profession = row.position.profession;
            var person =
                    village.roster.values().stream()
                            .filter(
                                    r ->
                                            !applications.containsKey(r.id)
                                                    && !retryAt.containsKey(r.id)
                                                    && candidate(level, r, profession))
                            .min(
                                    Comparator.<ResidentRecord, Boolean>comparing(
                                                    r -> !r.profession.equals(profession.key()))
                                            .thenComparing(
                                                    Comparator.comparingInt(
                                                                    (ResidentRecord r) ->
                                                                            score(
                                                                                    level,
                                                                                    r,
                                                                                    profession))
                                                            .reversed())
                                            .thenComparingLong(r -> r.unemployedSince)
                                            .thenComparing(r -> r.id))
                            .orElse(null);
            if (person == null) continue;
            var resident = level.getEntity(person.id) instanceof TownsfolkEntity f ? f : null;
            var application =
                    remote(level, resident, hall, row.building)
                            ? journey(now, person, hall, row)
                            : new Application(row.position, now + LEASE_TICKS, -1);
            applications.put(person.id, application);
            VillageSavedData.get(level).setDirty();
            break;
        }
    }

    /** Sign against the registry even if the entity is still in a chunk file. */
    private boolean sign(
            ServerLevel level, ResidentRecord person, Vacancy row, @Nullable TownsfolkEntity live) {
        var role = row.position.profession;
        var site = row.building;
        BlockPos bed = null;
        if (role == Profession.GUARD) {
            bed =
                    row.freeBeds.stream()
                            .filter(p -> usableBed(level, site, p))
                            .findFirst()
                            .orElse(null);
            if (bed == null) return false;
        }
        if (live != null && level.isPositionEntityTicking(live.blockPosition())) {
            hire(level, live, site, role, bed);
            return true;
        }
        UUID id = person.id;
        Profession previous = Profession.byKey(person.profession);
        contracts.put(id, new Contract(row.position, previous));
        person.profession = role.key();
        if (previous != role)
            person.lacksServiceKit =
                    role == Profession.GUARD
                            || role == Profession.JAILER
                            || Hospital.clinician(role)
                            || role == Profession.FIREFIGHTER;
        person.roleSince = Calendar.day(level);
        person.unemployedSince = 0;
        person.reliefRestDay = -1;
        person.workState = WorkState.IDLE;
        person.status = Text.encode(Text.t("village.hiring.remote"));
        village.week.invalidate();
        village.invalidateProfessionCounts();
        village.farms.assignHire(id, row.position.building);
        if (bed != null) {
            village.releaseBed(id);
            village.assignHome(id, site, bed);
        }
        if (role == Profession.SHOPKEEPER) village.shopOwners.put(site.framePos, id);
        village.shifts.begin(level, id, site, role);
        village.record(
                Calendar.day(level),
                VillageEvent.Kind.NOTE,
                Text.t("village.hiring.hired", person.name, role.displayName(person.female)));
        VillageSavedData.get(level).setDirty();
        return true;
    }

    private void undo(UUID id, Contract contract) {
        contracts.remove(id);
        var person = village.roster.get(id);
        var position = contract.position;
        if (person != null && person.profession.equals(position.profession.key())) {
            person.profession = contract.previous.key();
            if (contract.previous == Profession.UNEMPLOYED) person.lacksServiceKit = false;
            person.status = Text.encode(net.minecraft.network.chat.Component.empty());
            village.week.invalidate();
            village.invalidateProfessionCounts();
        }
        if (position.profession == Profession.GUARD
                && village.homeOf(id) != null
                && village.homeOf(id).framePos.asLong() == position.building)
            village.releaseBed(id);
        var assignment = village.farms.get(id);
        if (assignment != null && assignment.hired() && assignment.building() == position.building)
            village.farms.remove(id);
        village.shopOwners.remove(BlockPos.of(position.building), id);
        village.shifts.remove(id);
    }

    public void joined(ServerLevel level, TownsfolkEntity resident) {
        UUID id = resident.getUUID();
        Contract contract = contracts.get(id);
        if (contract == null || level.getEntity(id) != resident) return;
        var position = contract.position;
        Building site = village.buildings.get(position.building);
        var assignment = village.farms.get(id);
        var role = position.profession;
        BlockPos bed = village.bedOf(id);
        if (site == null
                || site.animalTypePending
                || !role.worksAt(site.type)
                || assignment == null
                || assignment.building() != position.building
                || !assignment.hired()
                || resident.getProfession() != contract.previous && resident.getProfession() != role
                || resident.isChild()
                || role == Profession.GUARD
                        && (resident.isMarried()
                                || bed == null
                                || !site.beds.contains(bed)
                                || HomeBeds.removed(level, bed))) {
            undo(id, contract);
        } else {
            // setProfession re-registers the resident, clears assignments and may release a guard
            // bed.
            contracts.remove(id);
            village.farms.remove(id);
            resident.setProfession(role);
            village.farms.assignHire(id, position.building);
            if (role == Profession.GUARD) village.assignRecruitBed(resident, site, bed);
            else if (bed != null) resident.setHomeBed(bed);
            if (role == Profession.SHOPKEEPER) village.shopOwners.put(site.framePos, id);
            resident.refreshWorkAssignment();
        }
        village.noteResident(resident);
        VillageSavedData.get(level).setDirty();
    }

    private boolean place(ServerLevel level, TownsfolkEntity resident, Vacancy vacancy) {
        Profession profession = vacancy.position.profession;
        Building building = vacancy.building;
        BlockPos bed = null;
        if (profession == Profession.GUARD) {
            if (resident.isMarried()) return false;
            bed =
                    vacancy.freeBeds.stream()
                            .filter(
                                    pos ->
                                            usableBed(level, building, pos)
                                                    && HomeBeds.canAssign(resident, building, pos))
                            .findFirst()
                            .orElse(null);
            if (bed == null) return false;
        } else if (!building.contains(resident.blockPosition())
                && NavigationTargets.buildingPath(resident, building) == null) {
            return false;
        }
        hire(level, resident, building, profession, bed);
        return true;
    }

    /** A visitor can take a vacant job with a bed even when all ordinary houses are full. */
    public boolean recruitWithLodging(ServerLevel level, TownsfolkEntity visitor) {
        if (visitor.getProfession() != Profession.VISITOR) return false;
        for (Vacancy vacancy :
                vacancies(level).stream()
                        .filter(
                                row ->
                                        row.ready()
                                                && BuildingScanner.contentsLoaded(
                                                        level, row.building)
                                                && row.openings() > pending(row.position)
                                                && BedUse.of(row.building.type) == BedUse.WORKER)
                        .sorted(
                                Comparator.comparingInt(Vacancy::priority)
                                        .reversed()
                                        .thenComparingDouble(
                                                row ->
                                                        row.building
                                                                .center()
                                                                .distSqr(visitor.blockPosition())))
                        .toList()) {
            for (BlockPos bed : vacancy.building.beds) {
                if (usableBed(level, vacancy.building, bed)
                        && HomeBeds.canAssign(visitor, vacancy.building, bed)) {
                    visitor.setVillageId(village.id);
                    hire(level, visitor, vacancy.building, vacancy.position.profession, bed);
                    return true;
                }
            }
        }
        return false;
    }

    private void hire(
            ServerLevel level,
            TownsfolkEntity resident,
            Building building,
            Profession profession,
            @Nullable BlockPos bed) {
        resident.setProfession(profession);
        village.farms.assignHire(resident.getUUID(), building.framePos.asLong());
        if (bed != null) village.assignRecruitBed(resident, building, bed);
        if (BedUse.of(building.type) == BedUse.WORKER) resident.refreshHome();
        if (profession == Profession.SHOPKEEPER)
            village.shopOwners.put(building.framePos, resident.getUUID());
        resident.refreshWorkAssignment();
        village.record(
                Calendar.day(level),
                VillageEvent.Kind.NOTE,
                Text.t(
                        "village.hiring.hired",
                        resident.getFullName(),
                        profession.displayName(resident.isFemale())));
        VillageSavedData.get(level).setDirty();
    }

    /** Handed-in item contracts still work independently of the town hall hours. */
    public boolean placeManual(ServerLevel level, TownsfolkEntity resident, Profession profession) {
        if (profession.workplace == null || resident.getProfession() == Profession.PENSIONER)
            return false;
        return vacancies(level).stream()
                .anyMatch(
                        row ->
                                row.position.profession == profession
                                        && row.ready()
                                        && BuildingScanner.contentsLoaded(level, row.building)
                                        && row.openings() > pending(row.position)
                                        && place(level, resident, row));
    }

    /** Public vacancies exclude reservations and never expose individual job applications. */
    public JsonArray notices(ServerLevel level) {
        var result = new JsonArray();
        if (!enabled || !officeReady(village.townHall())) return result;
        vacancies(level).stream()
                .filter(Vacancy::ready)
                .sorted(Comparator.comparingInt(Vacancy::priority).reversed())
                .forEach(
                        row -> {
                            int count = row.openings() - pending(row.position);
                            if (count <= 0 || result.size() >= 96) return;
                            Building site = row.building;
                            var name =
                                    site.customName().isBlank()
                                            ? site.type.displayName
                                            : Text.literal(site.customName());
                            result.add(
                                    Text.row(
                                            "minecraft:iron_pickaxe",
                                            row.position.profession.displayName,
                                            Text.join(name, " · ", site.doorPos.toShortString()),
                                            Text.t(
                                                    "village.bulletin.positions",
                                                    count,
                                                    VillageAgenda.time(OPEN),
                                                    VillageAgenda.time(CLOSE))));
                        });
        return result;
    }

    public JsonObject report(ServerLevel level) {
        var report = new JsonObject();
        report.addProperty("enabled", enabled);
        boolean office = officeReady(village.townHall());
        report.addProperty("office", office);
        var candidates = new JsonArray();
        for (var person : village.roster.values()) {
            if (person.profession.equals(Profession.UNEMPLOYED.key())
                    && !goingToHall(person.id)
                    && candidate(level, person, Profession.UNEMPLOYED))
                candidates.add(person.id.toString());
        }
        report.addProperty("candidates", candidates.size());
        report.add("candidateIds", candidates);
        var data = new JsonArray();
        int open = 0, pending = 0;
        for (Vacancy row :
                vacancies(level).stream()
                        .sorted(
                                Comparator.comparingInt(Vacancy::priority)
                                        .reversed()
                                        .thenComparingInt(row -> -row.openings()))
                        .toList()) {
            var item = new JsonObject();
            item.addProperty("building", row.position.building);
            item.addProperty("role", row.position.profession.ordinal());
            item.add("profession", Text.json(row.position.profession.displayName));
            item.add("name", Text.json(row.building.type.displayName));
            item.addProperty("address", row.building.doorPos.toShortString());
            item.addProperty("capacity", row.capacity);
            item.addProperty("target", row.target);
            item.addProperty("priority", row.priority);
            int reserved = Math.min(row.openings(), pending(row.position));
            int offers = enabled && office && row.ready() ? row.openings() - reserved : 0;
            String status =
                    !enabled
                            ? "paused"
                            : !office
                                    ? "office"
                                    : !row.ready()
                                            ? row.readiness
                                            : row.target == 0
                                                    ? "disabled"
                                                    : row.openings() == 0
                                                                    && row.employed.size()
                                                                            < row.target
                                                            ? "beds"
                                                            : offers > 0
                                                                            && village
                                                                                    .roster
                                                                                    .values()
                                                                                    .stream()
                                                                                    .noneMatch(
                                                                                            r ->
                                                                                                    !goingToHall(
                                                                                                                    r.id)
                                                                                                            && candidate(
                                                                                                                    level,
                                                                                                                    r,
                                                                                                                    row.position
                                                                                                                            .profession))
                                                                    ? "no_candidates"
                                                                    : offers > 0
                                                                                    && (!BuildingScanner
                                                                                                    .contentsLoaded(
                                                                                                            level,
                                                                                                            row.building)
                                                                                            || !BuildingScanner
                                                                                                    .contentsLoaded(
                                                                                                            level,
                                                                                                            village
                                                                                                                    .townHall()))
                                                                            ? "remote"
                                                                            : "ready";
            item.addProperty("open", offers);
            item.addProperty("reserved", reserved);
            item.addProperty("status", status);
            var employed = new JsonArray();
            var employeeIds = new JsonArray();
            row.employed.forEach(
                    person -> {
                        employed.add(person.name);
                        employeeIds.add(person.id.toString());
                    });
            item.add("employed", employed);
            item.add("employeeIds", employeeIds);
            var people = new JsonArray();
            var applicantIds = new JsonArray();
            applications.forEach(
                    (id, application) -> {
                        var person = village.roster.get(id);
                        if (person != null && application.position.equals(row.position)) {
                            people.add(person.name);
                            applicantIds.add(id.toString());
                        }
                    });
            item.add("applicants", people);
            item.add("applicantIds", applicantIds);
            data.add(item);
            open += offers;
            pending += reserved;
        }
        report.add("rows", data);
        report.addProperty("open", open);
        report.addProperty("reserved", pending);
        return report;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putBoolean("Enabled", enabled);
        var list = new ListTag();
        policies.forEach(
                (position, policy) -> {
                    var entry = new CompoundTag();
                    entry.putLong("Building", position.building);
                    entry.putString("Role", position.profession.key());
                    entry.putInt("Count", policy.positions);
                    entry.putInt("Priority", policy.priority);
                    list.add(entry);
                });
        tag.put("Policies", list);
        var journeys = new ListTag();
        applications.forEach(
                (id, application) -> {
                    var entry = positionTag(id, application.position);
                    entry.putLong("Expires", application.expires);
                    entry.putLong("Arrives", application.arrives);
                    journeys.add(entry);
                });
        tag.put("Journeys", journeys);
        var signed = new ListTag();
        contracts.forEach(
                (id, contract) -> {
                    var entry = positionTag(id, contract.position);
                    entry.putString("Previous", contract.previous.key());
                    signed.add(entry);
                });
        tag.put("Signed", signed);
        return tag;
    }

    private static CompoundTag positionTag(UUID id, Position position) {
        var tag = new CompoundTag();
        tag.putUUID("Resident", id);
        tag.putLong("Building", position.building);
        tag.putString("Role", position.profession.key());
        return tag;
    }

    public void load(CompoundTag tag) {
        policies.clear();
        contracts.clear();
        applications.clear();
        retryAt.clear();
        enabled = !tag.contains("Enabled") || tag.getBoolean("Enabled");
        for (String key : List.of("Signed", "Journeys")) {
            for (Tag raw : tag.getList(key, Tag.TAG_COMPOUND)) {
                var entry = (CompoundTag) raw;
                if (!entry.hasUUID("Resident") || !entry.contains("Building")) continue;
                var id = entry.getUUID("Resident");
                var role = Profession.byKey(entry.getString("Role"));
                if (!role.assignable || role.workplace == null || !village.roster.containsKey(id))
                    continue;
                var position = new Position(entry.getLong("Building"), role);
                if (key.equals("Signed"))
                    contracts.put(
                            id,
                            new Contract(position, Profession.byKey(entry.getString("Previous"))));
                else if (enabled && !contracts.containsKey(id))
                    applications.put(
                            id,
                            new Application(
                                    position, entry.getLong("Expires"), entry.getLong("Arrives")));
            }
        }
        for (Tag raw : tag.getList("Policies", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) raw;
            Profession profession = Profession.byKey(entry.getString("Role"));
            if (profession.assignable && profession.workplace != null) {
                policies.put(
                        new Position(entry.getLong("Building"), profession),
                        new Policy(
                                Math.max(0, entry.getInt("Count")),
                                Math.clamp(entry.getInt("Priority"), 0, 2)));
            }
        }
    }
}
