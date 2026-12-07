package com.eli.townsfolk.village;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.family.BedUse;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.hospitality.InnBookings;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

/** Resolves bed ownership, family occupancy and workplace housing for a single village. */
final class VillageHousing {
    private final Village village;

    VillageHousing(Village village) {
        this.village = village;
    }

    private final Map<Long, Long> bedHomes = new HashMap<>();
    private @Nullable Map<UUID, Building> homesCache;
    private int homesFor = -1;

    /** The frame remains associated with a bed even if its owner is currently unloaded. */
    @Nullable Long savedHome(long bed) {
        return bedHomes.get(bed);
    }

    void restoreHome(long bed, long home) {
        bedHomes.put(bed, home);
    }

    @Nullable BlockPos bedOf(UUID id) {
        return village.bedOwners.entrySet().stream()
                .filter(e -> e.getValue().equals(id))
                .map(e -> BlockPos.of(e.getKey()))
                .findFirst()
                .orElse(null);
    }

    private Set<Long> bedsMatching(Predicate<BuildingType> filter) {
        Set<Long> result = new HashSet<>();
        for (Building b : village.buildings.values())
            if (filter.test(b.type))
                for (BlockPos p : b.beds) if (BedUse.owns(village, b, p)) result.add(p.asLong());
        return result;
    }

    int totalBeds() {
        return bedsMatching(type -> BedUse.of(type).permitsHome(null)).size();
    }

    int freeBeds() {
        return this.freeBeds(null);
    }

    int tavernRooms() {
        return bedsMatching(BuildingType::hasLodging).size();
    }

    int freeTavernRooms() {
        return (int)
                village.buildings.values().stream()
                        .filter(InnBookings::available)
                        .flatMap(
                                site ->
                                        site.beds.stream()
                                                .filter(
                                                        bed ->
                                                                BedUse.owns(village, site, bed)
                                                                        && !village.rentals
                                                                                .reserved(
                                                                                        site, bed)))
                        .distinct()
                        .count();
    }

    int houseBeds() {
        return bedsMatching(Village::isCivilianHousing).size();
    }

    int barrackBeds() {
        return bedsMatching(t -> t == BuildingType.BARRACKS).size();
    }

    int freeBeds(@Nullable Predicate<BuildingType> filter) {
        return (int)
                bedsMatching(
                                t ->
                                        BedUse.of(t).permitsHome(null)
                                                && (filter == null || filter.test(t)))
                        .stream()
                        .filter(
                                p ->
                                        !village.bedOwners.containsKey(p)
                                                && !village.families.reserved(p))
                        .count();
    }

    static boolean isCivilianHousing(BuildingType buildingType) {
        return BedUse.of(buildingType) == BedUse.HOME;
    }

    int freeHouseBeds() {
        return this.freeBeds(Village::isCivilianHousing);
    }

    int freeBarrackBeds() {
        return this.freeBeds(buildingType -> buildingType == BuildingType.BARRACKS);
    }

    void automaticHousing(UUID resident) {
        village.fixedHomes.remove(resident);
        var person = village.roster.get(resident);
        if (person != null && person.spouse != null) village.fixedHomes.remove(person.spouse);
    }

    /** A workshop can gain its first staff bed after the resident chose an ordinary house. */
    private boolean keepsAddress(TownsfolkEntity resident, @Nullable Building home) {
        if (home == null || !village.fixedHomes.contains(resident.getUUID())) return false;
        Building required = village.families.workplace(resident);
        return required == null || required == home;
    }

    boolean needsHomeReview(TownsfolkEntity resident) {
        BlockPos currentBed = resident.getHomeBed();
        if (currentBed == null) return true;
        var frame = bedHomes.get(currentBed.asLong());
        Building home = frame == null ? null : village.buildings.get(frame);
        var assignment = village.farms.get(resident.getUUID());
        if (home == null) return true;
        if (keepsAddress(resident, home) && homeForBed(resident.getUUID(), currentBed) == home)
            return false;
        if (resident.getProfession() == Profession.PENSIONER) return false;
        if (village.families.livesAt(resident.getUUID(), home))
            return village.families.movingToWork(resident, home);
        if (BedUse.of(home.type) == BedUse.WORKER)
            return assignment == null
                    || assignment.building() != frame
                    || !resident.getProfession().worksAt(home.type);
        Building workplace =
                assignment == null ? null : village.buildings.get(assignment.building());
        return workplace != null
                && workplace.type == resident.getProfession().workplace
                && BedUse.of(workplace.type) == BedUse.WORKER
                && workplace.beds.stream()
                        .anyMatch(
                                bed ->
                                        !village.bedOwners.containsKey(bed.asLong())
                                                && !village.families.reserved(bed.asLong()));
    }

    /** Prefer a valid existing address, then staff housing, then a free civilian bed. */
    @Nullable BlockPos claimBed(TownsfolkEntity resident) {
        village.noteResident(resident);
        BlockPos existing = bedOf(resident.getUUID());
        if (existing != null) {
            Building home = homeForBed(resident.getUUID(), existing);
            if (keepsAddress(resident, home)) return existing;
            if (village.families.livesAt(resident.getUUID(), home)
                    && !village.families.movingToWork(resident, home)) return existing;
        }
        var assignment = village.farms.get(resident.getUUID());
        Building workplace =
                assignment == null ? null : village.buildings.get(assignment.building());
        if (workplace != null
                && workplace.type == resident.getProfession().workplace
                && BedUse.of(workplace.type) == BedUse.WORKER
                && (existing == null || homeForBed(resident.getUUID(), existing) != workplace)) {
            BlockPos workerBed = claimBedInBuilding(resident, workplace);
            if (workerBed != null) return workerBed;
        }
        if (existing != null) {
            Building home = homeForBed(resident.getUUID(), existing);
            if (home != null
                    && (resident.getProfession() == Profession.PENSIONER
                            || BedUse.of(home.type).permitsHome(resident.getProfession()))) {
                return existing;
            }
            releaseBed(resident.getUUID());
            resident.setHomeBed(null);
        }
        if (resident.getProfession() == Profession.GUARD) {
            return this.claimBedIn(resident, BuildingType.BARRACKS);
        }

        if (village.families.boundToWorkshop(resident.getUUID())) return null;

        if (resident.getProfession() == Profession.MAYOR
                || resident.getProfession() == Profession.TRADER) {
            BlockPos pos = this.claimBedIn(resident, BuildingType.TOWN_HALL);
            if (pos != null) {
                return pos;
            }
        }

        for (BuildingType buildingType :
                new BuildingType[] {
                    BuildingType.HOUSE_SMALL,
                    BuildingType.HOUSE_MEDIUM,
                    BuildingType.HOUSE_LARGE,
                    BuildingType.TOWN_HALL
                }) {
            BlockPos position = this.claimBedIn(resident, buildingType);
            if (position != null) {
                return position;
            }
        }

        return null;
    }

    /** Release the barracks only after a reachable, unreserved home is ready. */
    void moveRetiredGuard(TownsfolkEntity resident) {
        if (resident.getProfession() != Profession.PENSIONER
                || resident.isSleeping()
                || resident.isIll()
                || resident.isJailed()
                || resident.isUnderArrest()
                || resident.isMarried()
                || !resident.getChildren().isEmpty()) return;
        for (BuildingType type :
                List.of(
                        BuildingType.HOUSE_SMALL,
                        BuildingType.HOUSE_MEDIUM,
                        BuildingType.HOUSE_LARGE)) {
            BlockPos bed = claimBedIn(resident, type);
            if (bed != null) {
                resident.setHomeBed(bed);
                return;
            }
        }
    }

    private @Nullable BlockPos claimBedIn(TownsfolkEntity resident, BuildingType buildingType) {
        for (Building building : village.buildingsOf(buildingType)) {
            BlockPos bed = claimBedInBuilding(resident, building);
            if (bed != null) return bed;
        }
        return null;
    }

    private @Nullable BlockPos claimBedInBuilding(TownsfolkEntity resident, Building building) {
        if (!canOccupyUnit(building, List.of(resident.getUUID()))
                || village.families.waitingForReview(building, resident.getUUID())) return null;
        for (BlockPos bed : building.beds) {
            if (BedUse.owns(village, building, bed)
                    && !village.bedOwners.containsKey(bed.asLong())
                    && !village.families.reserved(bed.asLong())
                    && !village.medicalBeds.containsKey(bed)
                    && !village.cellOwners.containsKey(bed)
                    && !village.guestBeds.containsKey(bed)
                    && HomeBeds.canAssign(resident, building, bed)) {
                releaseBed(resident.getUUID());
                assignHome(resident.getUUID(), building, bed);
                return bed;
            }
        }
        return null;
    }

    void assignHome(UUID resident, Building home, BlockPos bed) {
        village.rentals.release(resident);
        village.families.noteHome(resident, home);
        village.bedOwners.put(bed.asLong(), resident);
        this.bedHomes.put(bed.asLong(), home.framePos.asLong());
        this.forgetHomes();
    }

    void assignRecruitBed(TownsfolkEntity resident, Building barracks, BlockPos bed) {
        this.releaseBed(resident.getUUID());
        this.assignHome(resident.getUUID(), barracks, bed);
        resident.setHomeBed(bed);
    }

    void releaseBed(UUID resident) {
        if (village.fixedHomes.contains(resident)) automaticHousing(resident);
        village.bedOwners
                .entrySet()
                .removeIf(
                        entry -> {
                            if (!resident.equals(entry.getValue())) {
                                return false;
                            }
                            this.bedHomes.remove(entry.getKey());
                            return true;
                        });
        this.forgetHomes();
    }

    void noteSeen(Collection<UUID> ids, long time) {
        for (UUID id : ids) {
            village.seenDay.put(id, time);
        }
    }

    /**
     * Reconcile removed beds and duplicate claims without evicting residents in unloaded chunks.
     */
    void validateBeds(ServerLevel level, Set<UUID> ids, long time) {
        village.bedOwners
                .entrySet()
                .removeIf(
                        entry -> {
                            UUID resident = entry.getValue();
                            BlockPos bed = BlockPos.of(entry.getKey());
                            Building home = this.homeForBed(resident, bed);
                            if (home != null) {
                                village.families.noteHome(resident, home);
                                if (!HomeBeds.removed(level, bed)) return false;
                            }
                            if (level.getEntity(resident) instanceof TownsfolkEntity folk) {
                                if (folk.getSleepingPos().filter(bed::equals).isPresent())
                                    folk.stopSleeping();
                                if (bed.equals(folk.getHomeBed())) folk.setHomeBed(null);
                            }
                            return true;
                        });
        this.noteSeen(ids, time);

        for (CompoundTag tag : village.expeditions) {
            if (tag.hasUUID("id")) {
                village.seenDay.put(tag.getUUID("id"), time);
            } else if (tag.contains("entity")) {
                CompoundTag subject = tag.getCompound("entity");
                if (subject.hasUUID("UUID")) {
                    village.seenDay.put(subject.getUUID("UUID"), time);
                }
            }
        }

        Set<UUID> owners = new HashSet<>();
        // Prefer the entity's persisted bed, then deterministically retain one legacy claim.
        List<Long> keys = new ArrayList<>(village.bedOwners.keySet());
        keys.sort(java.util.Comparator.comparingLong(Long::longValue));
        for (long key : keys) {
            UUID owner = village.bedOwners.get(key);
            Entity entity = level.getEntity(owner);
            if (entity instanceof TownsfolkEntity folk
                    && folk.getHomeBed() != null
                    && village.bedOwners.containsKey(folk.getHomeBed().asLong())
                    && owner.equals(village.bedOwners.get(folk.getHomeBed().asLong()))
                    && key != folk.getHomeBed().asLong()) {
                village.bedOwners.remove(key);
                continue;
            }
            if (!owners.add(owner)) village.bedOwners.remove(key);
        }
        this.bedHomes.keySet().retainAll(village.bedOwners.keySet());
        for (UUID id : List.copyOf(village.fixedHomes))
            if (!owners.contains(id)) automaticHousing(id);
        village.seenDay.keySet().retainAll(new HashSet<>(village.bedOwners.values()));
        this.forgetHomes();
    }

    @Nullable Building homeOf(UUID id) {
        if (this.homesCache == null || village.bedOwners.size() != this.homesFor) {
            this.homesCache = this.homes();
            this.homesFor = village.bedOwners.size();
        }

        return this.homesCache.get(id);
    }

    void forgetHomes() {
        this.homesCache = null;
        this.homesFor = -1;
    }

    /** Resolve legacy bed positions and reassess a home after a property is divided into flats. */
    @Nullable Building homeForBed(UUID resident, BlockPos bed) {
        long position = bed.asLong();
        if (!resident.equals(village.bedOwners.get(position))) {
            return null;
        }
        Long frame = this.bedHomes.get(position);
        ResidentRecord record = village.roster.get(resident);
        Profession profession = record == null ? null : Profession.byKey(record.profession);
        if (frame != null) {
            Building home = village.buildings.get(frame);
            if (home != null
                    && permitsHome(resident, profession, home)
                    && BedUse.owns(village, home, bed)) return home;
            // A surveyed flat can take ownership of an intact bed previously inside a larger house.
            // Do not turn a workshop or barracks into an unrelated replacement.
            if (home == null
                    || !isFamilyHome(home.type) && home.type != BuildingType.APARTMENT_BLOCK)
                return null;
        }
        // Old worlds saved the owner and bed position. Resolve the original house once.
        Building home =
                village.buildings.values().stream()
                        .filter(
                                b ->
                                        (frame == null || isFamilyHome(b.type))
                                                && permitsHome(resident, profession, b)
                                                && BedUse.owns(village, b, bed))
                        .min(
                                Comparator.comparingInt(
                                                (Building b) -> b.beds.contains(bed) ? 0 : 1)
                                        .thenComparingLong(b -> b.framePos.asLong()))
                        .orElse(null);
        if (home != null) {
            this.bedHomes.put(position, home.framePos.asLong());
        }
        return home;
    }

    private boolean permitsHome(UUID resident, Profession profession, Building home) {
        BedUse use = BedUse.of(home.type);
        if (profession == Profession.PENSIONER && (use == BedUse.WORKER || use == BedUse.GUARD))
            return true;
        if (use != BedUse.WORKER) return use.permitsHome(profession);
        if (village.families.livesAt(resident, home)) return true;
        var assignment = village.farms.get(resident);
        return profession != null
                && profession.worksAt(home.type)
                && assignment != null
                && assignment.building() == home.framePos.asLong();
    }

    Map<UUID, Building> homes() {
        Map<UUID, Building> homes = new HashMap<>();
        village.bedOwners.forEach(
                (bed, resident) -> {
                    Building home = this.homeForBed(resident, BlockPos.of(bed));
                    if (home != null) {
                        homes.put(resident, home);
                    }
                });
        return homes;
    }

    List<UUID> householdOf(Building building) {
        return village.bedOwners.entrySet().stream()
                .filter(
                        entry ->
                                this.homeForBed(entry.getValue(), BlockPos.of(entry.getKey()))
                                        == building)
                .map(Entry::getValue)
                .toList();
    }

    static boolean isFamilyHome(BuildingType buildingType) {
        return buildingType == BuildingType.HOUSE_SMALL
                || buildingType == BuildingType.HOUSE_MEDIUM
                || buildingType == BuildingType.HOUSE_LARGE;
    }

    /** A spare bed inside a flat is for this household, including a future child. */
    boolean canOccupyUnit(Building home, Collection<UUID> members) {
        if (!home.isApartment()) return true;
        if (village.families.heldByOthers(home, members)) return false;
        for (BlockPos bed : home.beds) {
            UUID owner = village.bedOwners.get(bed.asLong());
            if (owner != null
                    && !members.contains(owner)
                    && members.stream()
                            .noneMatch(id -> village.historyFamily.sameHousehold(id, owner)))
                return false;
        }
        return true;
    }

    @Nullable BlockPos claimBedFor(UUID id, @Nullable Building building) {
        BlockPos existing = bedOf(id);
        if (existing != null) return existing;
        for (Building site : village.buildings.values()) {
            if (isCivilianHousing(site.type)
                    && site != building
                    && canOccupyUnit(site, List.of(id))) {
                int count = Math.min(site.bedCount(), site.beds.size());

                for (int index = 0; index < count; index++) {
                    BlockPos pos = site.beds.get(index);
                    if (BedUse.owns(village, site, pos)
                            && !village.bedOwners.containsKey(pos.asLong())
                            && !village.families.reserved(pos.asLong())) {
                        this.assignHome(id, site, pos);
                        return pos;
                    }
                }
            }
        }

        return null;
    }
}
