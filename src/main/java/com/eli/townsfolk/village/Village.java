package com.eli.townsfolk.village;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.book.BookAccounts;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.Pastime;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.community.VillageMeetings;
import com.eli.townsfolk.village.culture.Parish;
import com.eli.townsfolk.village.economy.BankAccounts;
import com.eli.townsfolk.village.economy.Pensions;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.economy.VillagePayroll;
import com.eli.townsfolk.village.family.FamilyHistory;
import com.eli.townsfolk.village.family.FamilyHousing;
import com.eli.townsfolk.village.farming.FarmAssignments;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.health.SickLeave;
import com.eli.townsfolk.village.hospitality.RentalLedger;
import com.eli.townsfolk.village.justice.VillageJustice;
import com.eli.townsfolk.village.logistics.LocalDeliveries;
import com.eli.townsfolk.village.mission.Mission;
import com.eli.townsfolk.village.security.VillageWatch;
import com.eli.townsfolk.village.work.MissedShifts;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.eli.townsfolk.village.work.VillageHiring;
import com.eli.townsfolk.village.work.WeeklyRoster;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * Owns one settlement's durable records and runtime caches. The roster includes absent residents,
 * while live entity queries only cover loaded residents.
 */
public final class Village {
    public static final int RADIUS = 96;
    public final VillageTerritory territory = new VillageTerritory();
    public final MissedShifts shifts = new MissedShifts();
    public final FarmAssignments farms = new FarmAssignments();
    public final VillageHiring hiring = new VillageHiring(this);
    public final FamilyHistory historyFamily = new FamilyHistory(this);
    public final FamilyHousing families = new FamilyHousing(this);
    public final VillageMeetings meetings = new VillageMeetings(this);
    public final RentalLedger rentals = new RentalLedger(this);
    public final VillagePayroll payroll = new VillagePayroll(this);
    public final SickLeave sickLeave = new SickLeave(this);
    public final Pensions pensions = new Pensions();
    public final WeeklyRoster week = new WeeklyRoster(this);
    public final VillageEconomy economy = new VillageEconomy(this);
    public int additionalMeals;
    public final LocalDeliveries deliveries = new LocalDeliveries(this);
    public final Map<UUID, ResidentRecord> roster = new LinkedHashMap<>();

    public boolean onExpedition(UUID id) {
        for (CompoundTag t : expeditions)
            if ((t.hasUUID("id") && id.equals(t.getUUID("id")))
                    || (t.getCompound("entity").hasUUID("UUID")
                            && id.equals(t.getCompound("entity").getUUID("UUID")))) return true;
        return false;
    }

    public void noteResident(TownsfolkEntity folk) {
        if (!folk.isAlive() || !folk.getProfession().isResidentRole()) return;
        // Registration precedes the first tick. Preserve the signed contract until the real entity
        // resumes.
        if (hiring.awaitingJoin(folk.getUUID())) return;
        historyFamily.reconcile(folk);
        if (folk.inWeddingDress()
                && (weddingDay != Calendar.day(folk.level())
                        || !folk.getUUID().equals(weddingGroom)
                                && !folk.getUUID().equals(weddingBride)))
            folk.setWeddingDress(false);
        ResidentRecord current = ResidentRecord.of(folk);
        ResidentRecord previous = this.roster.put(folk.getUUID(), current);
        if (folk.getProfession() == Profession.UNEMPLOYED) {
            current.unemployedSince =
                    previous != null && previous.profession.equals(Profession.UNEMPLOYED.key())
                            ? previous.unemployedSince
                            : folk.level().getGameTime();
        }
        if (previous == null || !previous.profession.equals(current.profession)) {
            current.roleSince = Calendar.day(folk.level());
            week.invalidate();
        } else {
            current.roleSince = previous.roleSince;
            current.reliefRestDay = previous.reliefRestDay;
            if (Hospital.clinician(folk.getProfession())
                    || folk.getProfession() == Profession.FIREFIGHTER)
                current.lacksServiceKit = previous.lacksServiceKit;
        }
        boolean wasGuard = previous != null && previous.profession.equals(Profession.GUARD.key());
        if (wasGuard && folk.getProfession() != Profession.GUARD) watch.remove(folk.getUUID());
        if (wasGuard != (folk.getProfession() == Profession.GUARD)) this.guardRoster = null;
    }

    public void removeResident(UUID id) {
        hiring.removeResident(id);
        deliveries.removeResident(id);
        shifts.remove(id);
        justice.remove(id);
        watch.remove(id);
        families.remove(id);
        meetings.remove(id);
        rentals.release(id);
        // Do not let the next housing review reconstruct an engagement with someone who died or
        // left.
        if (id.equals(weddingGroom) || id.equals(weddingBride)) VillageManager.clearBanns(this);
        ResidentRecord previous = this.roster.remove(id);
        if (previous != null && previous.profession.equals(Profession.GUARD.key()))
            this.guardRoster = null;
        releaseBed(id);
        farms.remove(id);
        payroll.remove(id);
        pensions.remove(id);
        sickLeave.remove(id);
        week.invalidate();
        economy.remove(id);
    }

    public @Nullable BlockPos bedOf(UUID id) {
        return housing.bedOf(id);
    }

    public int population() {
        return roster.size();
    }

    public final UUID id;
    public String name;
    public BlockPos townHallFrame;
    public final Map<Long, Building> buildings = new LinkedHashMap<>();
    public final Map<Long, UUID> bedOwners = new HashMap<>();
    // A pin belongs to an existing bed claim. It cannot reserve an empty building.
    public final Set<UUID> fixedHomes = new HashSet<>();
    public transient long layoutRevision;
    public transient List<Building> apartments = List.of();
    private final VillageHousing housing = new VillageHousing(this);
    public long founded;
    public long lastScan;
    public long lastVisitor;
    public long lastCaravanDay = -1L;
    public long lastMerchant;
    public long lastBirth;
    public int emeraldsEarned;
    public boolean officialsSpawned;
    public int taxRate = 1;
    public int coffers = 6400;
    public int exportLevel = 2;
    public long lastExportDay = -1L;
    public transient long lastExportTick = -4611686018427387904L;
    public int workStart = 1000;
    public int workEnd = 11000;
    public boolean discoverByEmblems = true;
    public final Set<Long> removedZones = new HashSet<>();
    public final java.util.EnumMap<VillageAgenda.Slot, VillageAgenda.Window> agendaHours =
            new java.util.EnumMap<>(VillageAgenda.Slot.class);
    public long lastTaxDay = -1L;
    public int treasury;
    public int tithesToday;
    public int stipendToday;
    public transient int crimesToday;
    public transient long crimeDay = Long.MIN_VALUE;
    public final List<VillageEvent> history = new ArrayList<>();
    public long lastSocialDay = -1L;
    public long lastFestivalDay = -1L;
    public final List<Mission> missions = new ArrayList<>();
    public long lastMissionDay = -1L;
    public long weddingDay = -1L;
    public @Nullable UUID weddingGroom;
    public @Nullable UUID weddingBride;
    public String weddingGroomName = "";
    public String weddingBrideName = "";
    public boolean weddingHeld;
    public final Parish parish = new Parish(this);
    public long funeralDay = -1L;
    public Component funeralFor = Component.empty();
    public final Set<UUID> funeralMourners = new HashSet<>();
    public long lastAgendaDay = -1L;
    public transient List<Events.Event> eventsToday;
    public transient long eventsDay = -1L;
    public transient long eventsBuiltAt;
    public final List<CompoundTag> expeditions = new ArrayList<>();
    public final java.util.Map<BlockPos, UUID> shopOwners = new java.util.LinkedHashMap<>();
    public final java.util.Map<BlockPos, UUID> cellOwners = new java.util.LinkedHashMap<>();
    public final java.util.Map<BlockPos, UUID> medicalBeds = new java.util.LinkedHashMap<>();
    public final Map<BlockPos, UUID> guestBeds = new HashMap<>();
    public final Map<BlockPos, Long> guestBedUntil = new HashMap<>();
    public final transient Map<BlockPos, Long> medicalTravelUntil = new HashMap<>();
    public final BankAccounts bankAccounts = new BankAccounts(this);
    public final java.util.Map<UUID, ResourceLoan> resourceLoans = new java.util.LinkedHashMap<>();
    public final Set<Long> heldPoi = new HashSet<>();
    public long stallDay = -1L;
    public long lastRaidDay = -1000L;
    public int watchedRaid = -1;
    public long raidRollDay = -1L;
    public final List<Long> decorPos = new ArrayList<>();
    public final List<String> decorBlock = new ArrayList<>();
    public long decorDay = -1L;
    public transient long serviceBellDay = -1L;
    public transient @Nullable Pastime pastime;
    public final List<Long> stalls = new ArrayList<>();
    public final Set<Long> raisedStalls = new HashSet<>();
    public long marketDay = -1L;
    public transient Map<BlockPos, UUID> marketKeepers = Collections.emptyMap();
    public final Set<Long> washingLines = new HashSet<>();
    public final Set<Long> posters = new HashSet<>();
    public long posterDay = -1L;
    public long decorSweepDay = -1L;
    public transient boolean washingIn;
    public transient boolean raining;
    public long crierDay = -1L;
    public transient long hourCalledDay = -1L;
    public transient int hourCalledSlot = -1;
    private transient BlockPos centreCache;
    private transient AABB areaCache;
    public transient int scanCursor;
    public transient int lastOfficialCheck = -1073741824;
    public transient boolean surveyed;
    public transient List<TownsfolkEntity> residentsCache = List.of();
    private transient List<TownsfolkEntity> countedResidents;
    private transient int countedSize;
    private final transient int[] roleCounts = new int[Profession.values().length];
    private transient AABB peopleCache;
    private transient Map<BuildingType, List<Building>> byTypeCache;
    private transient Map<Long, List<Building>> buildingsByChunk;
    private transient Map<Long, Building> buildingsByPoint;
    public final Celebrations celebrations = new Celebrations(this);

    /** Municipal defenders are kept independently of private pets and loaded entity lists. */
    public final com.eli.townsfolk.village.security.CityDefense defense =
            new com.eli.townsfolk.village.security.CityDefense(this);

    public final VillageJustice justice = new VillageJustice(this);
    public final VillageWatch watch = new VillageWatch(this);
    private transient List<UUID> guardRoster;
    public final Map<UUID, Long> seenDay = new HashMap<>();
    private final VillageStorage storage = new VillageStorage(this);
    private static final int HISTORY_CAP = 120;
    private final VillageGatherings gatherings = new VillageGatherings(this);
    private final VillageTreasury vault = new VillageTreasury(this);
    public final Set<Long> protectedTrees = new HashSet<>();
    public int notoriety;
    public long cakePos = Long.MIN_VALUE;
    public long cakeDay = -1L;
    public final Set<Long> unfinishedFells = new HashSet<>();
    private static final int MAX_UNFINISHED_FELLS = 2048;
    public final Set<Long> builtLogs = new HashSet<>();
    private static final int MAX_BUILT_LOGS = 20000;
    public @Nullable UUID owner;
    public String ownerName = "";
    public int charterEra = 1;
    public final Map<UUID, Long> retinue = new HashMap<>();
    private static final long RETINUE_GRACE = 8L;
    public static final int SHAFT_DEPTH = 32;
    private static final int MAX_DUG_PER_SHAFT = 4096;
    private static final long SHAFT_CLAIM = 200L;
    public final Map<Long, LinkedHashSet<Long>> shaftDug = new HashMap<>();
    private final transient Map<Long, UUID> shaftHolder = new HashMap<>();
    private final transient Map<Long, Long> shaftUntil = new HashMap<>();

    public boolean crimeAllowedToday(long crimeDay) {
        if (this.crimeDay != crimeDay) {
            this.crimeDay = crimeDay;
            this.crimesToday = 0;
        }

        return this.crimesToday < 1 + this.residents().size() / 15;
    }

    public void noteCrime(long crimeDay) {
        if (this.crimeDay != crimeDay) {
            this.crimeDay = crimeDay;
            this.crimesToday = 0;
        }

        this.crimesToday++;
    }

    public Village(UUID id, String name, BlockPos townHallFrame) {
        this.id = id;
        this.name = name;
        this.townHallFrame = townHallFrame;
    }

    public BlockPos center() {
        if (this.centreCache != null) {
            return this.centreCache;
        }

        Building building = this.townHall();
        this.centreCache = building != null ? building.center() : this.townHallFrame;
        return this.centreCache;
    }

    public boolean isInside(BlockPos pos) {
        return this.territory.contains(pos, this.townHallFrame);
    }

    public List<AABB> territoryAreas() {
        return this.territory.areas(this.townHallFrame, -2048, 2048);
    }

    public AABB scanArea() {
        AABB result = this.territoryAreas().getFirst();
        for (AABB area : this.territoryAreas()) result = result.minmax(area);
        return result;
    }

    public <T extends Entity> List<T> entities(
            ServerLevel level, Class<T> type, Predicate<? super T> filter) {
        Map<UUID, T> found = new LinkedHashMap<>();
        for (AABB area : territoryAreas())
            for (T entity :
                    level.getEntitiesOfClass(
                            type, area, e -> isInside(e.blockPosition()) && filter.test(e)))
                found.put(entity.getUUID(), entity);
        return new ArrayList<>(found.values());
    }

    public <T extends Entity> List<T> entities(ServerLevel level, Class<T> type) {
        return entities(level, type, e -> true);
    }

    public AABB peopleArea() {
        return scanArea();
    }

    public AABB area() {
        return scanArea();
    }

    public @Nullable Building townHall() {
        return this.buildings.get(this.townHallFrame.asLong());
    }

    private Map<BuildingType, List<Building>> byType() {
        if (this.byTypeCache != null) {
            return this.byTypeCache;
        }

        EnumMap<BuildingType, List<Building>> byTypeCache = new EnumMap<>(BuildingType.class);

        for (Building building : this.buildings.values()) {
            byTypeCache
                    .computeIfAbsent(building.type, buildingType -> new ArrayList<>())
                    .add(building);
        }

        this.byTypeCache = byTypeCache;
        return byTypeCache;
    }

    public List<Building> buildingsOf(BuildingType buildingType) {
        var buildings =
                this.byTypeCache == null
                        ? this.byType().get(buildingType)
                        : this.byTypeCache.get(buildingType);
        if (buildings == null) {
            buildings = this.byType().get(buildingType);
        }

        return buildings == null ? List.of() : Collections.unmodifiableList(buildings);
    }

    public List<Building> workplaces(Profession role) {
        if (role.workplace != BuildingType.TAVERN
                && role != Profession.COURIER
                && role != Profession.DAIRYMAN
                && role != Profession.GARDENER
                && role != Profession.WINEMAKER) return buildingsOf(role.workplace);
        return buildings.values().stream().filter(building -> role.worksAt(building.type)).toList();
    }

    public boolean hasKeeper() {
        for (TownsfolkEntity f : this.residentsCache) {
            if (f.getProfession() == Profession.TAVERN_KEEPER
                    && f.isAlive()
                    && !f.isJailed()
                    && !f.isIll()) return true;
        }
        return false;
    }

    public boolean hasVenue() {
        return has(BuildingType.TAVERN)
                || has(BuildingType.FAMILY_INN)
                || has(BuildingType.PUB)
                || has(BuildingType.INN)
                || has(BuildingType.WINE_HOUSE);
    }

    public boolean has(BuildingType buildingType) {
        return !this.buildingsOf(buildingType).isEmpty();
    }

    public @Nullable Building nearest(BuildingType buildingType, BlockPos pos) {
        Building building = null;
        double bestDistance = Double.MAX_VALUE;

        for (Building site : this.buildingsOf(buildingType)) {
            double distanceSquared = site.center().distSqr(pos);
            if (distanceSquared < bestDistance) {
                bestDistance = distanceSquared;
                building = site;
            }
        }

        return building;
    }

    public @Nullable Building buildingAt(BlockPos pos) {
        return BuildingZones.mostSpecific(this.buildingsAt(pos), pos);
    }

    public List<Building> buildingsAt(BlockPos pos) {
        if (this.buildingsByChunk == null) {
            this.buildingsByChunk = new HashMap<>();
            for (Building building : this.buildings.values()) {
                Set<Long> occupiedChunks = new HashSet<>();
                for (BoundingBox area : building.areas()) {
                    for (int x = area.minX() >> 4; x <= area.maxX() >> 4; x++) {
                        for (int z = area.minZ() >> 4; z <= area.maxZ() >> 4; z++) {
                            occupiedChunks.add(net.minecraft.world.level.ChunkPos.asLong(x, z));
                        }
                    }
                }
                for (long chunk : occupiedChunks)
                    this.buildingsByChunk
                            .computeIfAbsent(chunk, key -> new ArrayList<>())
                            .add(building);
            }
        }
        return this.buildingsByChunk.getOrDefault(
                net.minecraft.world.level.ChunkPos.asLong(pos), List.of());
    }

    public @Nullable Building pointBuilding(BlockPos pos) {
        if (this.buildingsByPoint == null) this.buildingsByPoint = new HashMap<>();
        long key = pos.asLong();
        if (!this.buildingsByPoint.containsKey(key)) {
            List<Building> found =
                    this.buildingsAt(pos).stream()
                            .filter(
                                    building ->
                                            building.ownsPointsAt(pos)
                                                    && (building.beds.contains(pos)
                                                            || building.containers.contains(pos)
                                                            || building.workstations.contains(pos)
                                                            || building.seats.contains(pos)))
                            .toList();
            this.buildingsByPoint.put(key, BuildingZones.mostSpecific(found, pos));
        }
        return this.buildingsByPoint.get(key);
    }

    public ResidentRoutine.GuardShift guardShift(UUID resident, long day) {
        if (this.guardRoster == null) {
            this.guardRoster =
                    this.roster.values().stream()
                            .filter(r -> Profession.byKey(r.profession) == Profession.GUARD)
                            .map(r -> r.id)
                            .sorted()
                            .toList();
        }
        int rank = this.guardRoster.indexOf(resident);
        // Two guards need fixed opposite watches. With a relief crew the cycle is
        // day -> night -> recovery (evening reinforcement) -> day.
        if (rank < 0 || guardRoster.size() < 2) return ResidentRoutine.GuardShift.DAY;
        if (guardRoster.size() == 2)
            return rank == 0 ? ResidentRoutine.GuardShift.DAY : ResidentRoutine.GuardShift.NIGHT;
        return switch (Math.floorMod(day + rank, 3)) {
            case 0 -> ResidentRoutine.GuardShift.DAY;
            case 1 -> ResidentRoutine.GuardShift.NIGHT;
            default -> ResidentRoutine.GuardShift.RELIEF;
        };
    }

    public int mealOffset(UUID id) {
        return guardRoster == null || guardRoster.size() <= 3
                ? 0
                : (guardRoster.indexOf(id) / 3 % 2) * 2000;
    }

    public @Nullable ResidentRecord captain() {
        return roster.values().stream()
                .filter(r -> r.profession.equals(Profession.GUARD.key()) && r.level >= 2)
                .max(
                        java.util.Comparator.comparingInt((ResidentRecord r) -> r.level)
                                .thenComparingInt(r -> r.experience)
                                .thenComparing(r -> r.id))
                .orElse(null);
    }

    void pointsChanged() {
        vault.invalidate();
        this.buildingsByPoint = null;
        storage.pointsChanged();
    }

    public int totalBeds() {
        return housing.totalBeds();
    }

    public int freeBeds() {
        return housing.freeBeds();
    }

    public int tavernRooms() {
        return housing.tavernRooms();
    }

    public int freeTavernRooms() {
        return housing.freeTavernRooms();
    }

    public int houseBeds() {
        return housing.houseBeds();
    }

    public int barrackBeds() {
        return housing.barrackBeds();
    }

    public int freeBeds(@Nullable Predicate<BuildingType> filter) {
        return housing.freeBeds(filter);
    }

    public static boolean isCivilianHousing(BuildingType buildingType) {
        return VillageHousing.isCivilianHousing(buildingType);
    }

    public int freeHouseBeds() {
        return housing.freeHouseBeds();
    }

    public int freeBarrackBeds() {
        return housing.freeBarrackBeds();
    }

    public void automaticHousing(UUID resident) {
        housing.automaticHousing(resident);
    }

    public boolean needsHomeReview(TownsfolkEntity resident) {
        return housing.needsHomeReview(resident);
    }

    public @Nullable BlockPos claimBed(TownsfolkEntity resident) {
        return housing.claimBed(resident);
    }

    void moveRetiredGuard(TownsfolkEntity resident) {
        housing.moveRetiredGuard(resident);
    }

    public void assignHome(UUID resident, Building home, BlockPos bed) {
        housing.assignHome(resident, home, bed);
    }

    public void assignRecruitBed(TownsfolkEntity resident, Building barracks, BlockPos bed) {
        housing.assignRecruitBed(resident, barracks, bed);
    }

    public void releaseBed(UUID resident) {
        housing.releaseBed(resident);
    }

    public void noteSeen(Collection<UUID> ids, long time) {
        housing.noteSeen(ids, time);
    }

    /** Reconcile bed claims after a survey while retaining the addresses of absent residents. */
    public void validateBeds(ServerLevel level, Set<UUID> ids, long time) {
        housing.validateBeds(level, ids, time);
    }

    /** Discard location and balance estimates after a building rescan. */
    public void invalidateCaches() {
        vault.invalidate();
        this.forgetHomes();
        storage.invalidateLocations();
        this.centreCache = null;
        this.areaCache = null;
        this.peopleCache = null;
        this.byTypeCache = null;
        this.buildingsByChunk = null;
        this.buildingsByPoint = null;
        gatherings.invalidate();
    }

    /** Use town hall containers only if the village has no dedicated warehouse storage. */
    public List<BlockPos> storageContainers() {
        return storage.storageContainers();
    }

    public @Nullable BlockPos nearestStorage(BlockPos pos) {
        return storage.nearestStorage(pos);
    }

    public ItemStack deposit(ServerLevel level, ItemStack stack) {
        return storage.deposit(level, stack);
    }

    public static ItemStack insert(Container container, ItemStack stack) {
        return VillageStorage.insert(container, stack);
    }

    public static List<Container> containersAt(ServerLevel level, Collection<BlockPos> posList) {
        return VillageStorage.containersAt(level, posList);
    }

    public void contentsChanged() {
        this.coinsChanged();
    }

    public int countForSale(ServerLevel level, Predicate<ItemStack> matches) {
        return storage.countForSale(level, matches);
    }

    public int countInStorage(ServerLevel level, Predicate<ItemStack> matches) {
        return storage.countInStorage(level, matches);
    }

    public Map<Item, Integer> countItems(ServerLevel level, Set<Item> items) {
        return storage.countItems(level, items);
    }

    public int[] countEach(ServerLevel level, List<Predicate<ItemStack>> matchesList) {
        return storage.countEach(level, matchesList);
    }

    public ItemStack takeFromBuilding(
            ServerLevel level,
            @Nullable Building building,
            Predicate<ItemStack> matches,
            int count) {
        return storage.takeFromBuilding(level, building, matches, count);
    }

    public ItemStack takeFromStorage(ServerLevel level, Predicate<ItemStack> matches, int count) {
        return storage.takeFromStorage(level, matches, count);
    }

    public ItemStack peekBuilding(
            ServerLevel level, @Nullable Building building, Predicate<ItemStack> matches) {
        return storage.peekBuilding(level, building, matches);
    }

    public ItemStack depositToBuilding(
            ServerLevel level, @Nullable Building building, ItemStack stack) {
        return storage.depositToBuilding(level, building, stack);
    }

    public ItemStack peekStorage(ServerLevel level, Predicate<ItemStack> matches) {
        return storage.peekStorage(level, matches);
    }

    public List<TownsfolkEntity> residents() {
        return this.residentsCache;
    }

    public void invalidateProfessionCounts() {
        countedResidents = null;
        guardRoster = null;
    }

    /** Keep the same scope as residents(): only the currently loaded population. */
    public int countProfession(Profession role) {
        if (countedResidents != residentsCache || countedSize != residentsCache.size()) {
            java.util.Arrays.fill(roleCounts, 0);
            for (TownsfolkEntity resident : residentsCache)
                roleCounts[resident.getProfession().ordinal()]++;
            countedResidents = residentsCache;
            countedSize = residentsCache.size();
        }
        return role == null ? 0 : roleCounts[role.ordinal()];
    }

    public int averageHappiness() {
        if (this.residentsCache.isEmpty()) {
            return 50;
        }

        int total = 0;

        for (TownsfolkEntity resident : this.residentsCache) {
            total += resident.getHappiness();
        }

        return total / this.residentsCache.size();
    }

    public List<BlockPos> treasuryContainers() {
        Building building = this.townHall();
        return building == null ? List.of() : building.containers;
    }

    public int workingResidents() {
        int total = 0;

        for (TownsfolkEntity resident : this.residentsCache) {
            if (resident.getProfession().isWorker()) {
                total++;
            }
        }

        return total;
    }

    public void clampSettings() {
        this.taxRate = Math.max(0, Math.min(5, this.taxRate));
        this.exportLevel = Math.max(0, Math.min(4, this.exportLevel));
        this.workStart = Math.max(0, Math.min(6000, this.workStart));
        this.workEnd = Math.max(this.workStart + 2000, Math.min(12000, this.workEnd));
    }

    public void record(long time, VillageEvent.Kind kind, Component message) {
        this.history.add(new VillageEvent(time, kind, message));

        while (this.history.size() > 120) {
            this.history.remove(0);
        }
    }

    public List<VillageEvent> recentHistory(int count) {
        var list = new ArrayList<VillageEvent>();

        for (int index = this.history.size() - 1; index >= 0 && list.size() < count; index--) {
            list.add(this.history.get(index));
        }

        return list;
    }

    public @Nullable BlockPos square(ServerLevel level) {
        return gatherings.square(level);
    }

    public @Nullable BlockPos gatheringPoint(ServerLevel level, Calendar.Gathering gathering) {
        return gatherings.gatheringPoint(level, gathering);
    }

    public @Nullable BlockPos bellPos(ServerLevel level) {
        return gatherings.bellPos(level);
    }

    public @Nullable Building homeOf(UUID id) {
        return housing.homeOf(id);
    }

    public void forgetHomes() {
        housing.forgetHomes();
    }

    public @Nullable Building homeForBed(UUID resident, BlockPos bed) {
        return housing.homeForBed(resident, bed);
    }

    public Map<UUID, Building> homes() {
        return housing.homes();
    }

    public List<UUID> householdOf(Building building) {
        return housing.householdOf(building);
    }

    public static boolean isFamilyHome(BuildingType buildingType) {
        return VillageHousing.isFamilyHome(buildingType);
    }

    public boolean canOccupyUnit(Building home, Collection<UUID> members) {
        return housing.canOccupyUnit(home, members);
    }

    public @Nullable BlockPos claimBedFor(UUID id, @Nullable Building building) {
        return housing.claimBedFor(id, building);
    }

    /** Return the village balance in hundredths of an emerald, including its public vaults. */
    public int wealth(ServerLevel level) {
        return vault.wealth(level);
    }

    public void coinsChanged() {
        vault.invalidate();
        storage.invalidateStock();
    }

    /** Return distinct loaded public containers, excluding household and church chests. */
    public List<BlockPos> publicVaults(ServerLevel level) {
        return vault.publicVaults(level);
    }

    public int withdraw(ServerLevel level, int count) {
        return vault.withdraw(level, count);
    }

    public int withdraw(
            ServerLevel level, int count, BookAccounts.Flow flow, boolean allowPartial) {
        return vault.withdraw(level, count, flow, allowPartial);
    }

    public void receiveFine(ServerLevel level, int amount) {
        vault.receiveFine(level, amount);
    }

    public void receiveRestitution(ServerLevel level, int amount) {
        vault.receiveRestitution(level, amount);
    }

    public void earn(ServerLevel level, int count) {
        vault.earn(level, count);
    }

    public void earn(ServerLevel level, int count, BookAccounts.Flow flow) {
        vault.earn(level, count, flow);
    }

    public void bank(ServerLevel level) {
        vault.bank(level);
    }

    public ItemStack depositToTreasury(ServerLevel level, ItemStack stack) {
        return vault.depositToTreasury(level, stack);
    }

    public int exportReserve() {
        return switch (this.exportLevel) {
            case 0 -> Integer.MAX_VALUE;
            case 1 -> 192;
            case 2 -> 96;
            case 3 -> 48;
            default -> 24;
        };
    }

    public Component exportLevelName() {
        return switch (this.exportLevel) {
            case 0 -> Text.t("text.townsfolk.village.none.6eef66");
            case 1 -> Text.t("text.townsfolk.village.cautious.d38713");
            case 2 -> Text.t("text.townsfolk.village.steady.b3012d");
            case 3 -> Text.t("text.townsfolk.village.brisk.5d0389");
            default -> Text.t("text.townsfolk.village.aggressive.b46eb2");
        };
    }

    public List<Component> report(ServerLevel level) {
        return VillageReport.report(this, level);
    }

    public boolean isProtectedTree(BlockPos pos) {
        if (this.protectedTrees.isEmpty()) {
            return false;
        }

        for (int index = -1; index <= 1; index++) {
            for (int index2 = -1; index2 <= 1; index2++) {
                for (int index3 = -1; index3 <= 1; index3++) {
                    if (this.protectedTrees.contains(
                            BlockPos.asLong(
                                    pos.getX() + index,
                                    pos.getY() + index3,
                                    pos.getZ() + index2))) {
                        return true;
                    }
                }
            }
        }

        return false;
    }

    public void stainReputation(int count) {
        this.notoriety = Math.max(0, Math.min(100, this.notoriety + count));
    }

    public Component standingName() {
        if (this.notoriety <= 0) {
            return Text.t("text.townsfolk.village.well_thought_of.375fc6");
        } else if (this.notoriety < 15) {
            return Text.t("text.townsfolk.village.word_has_got_about.a4efd2");
        } else if (this.notoriety < 30) {
            return Text.t("text.townsfolk.village.a_doubtful_name.13d139");
        } else {
            return this.notoriety < 60
                    ? Text.t("text.townsfolk.village.travellers_have_heard_things.758143")
                    : Text.t("text.townsfolk.village.the_roads_avoid_this_place.bada6d");
        }
    }

    public double welcomeFactor() {
        return 1.0 - Math.min(0.8, this.notoriety / 125.0);
    }

    public boolean hasCake() {
        return this.cakePos != Long.MIN_VALUE;
    }

    public void noteUnfinishedFell(BlockPos pos) {
        if (this.unfinishedFells.size() >= 2048) {
            BlockPos center = this.center();
            long time = 0L;
            double distance = -1.0;

            for (Long value : this.unfinishedFells) {
                double distanceSquared = BlockPos.of(value).distSqr(center);
                if (distanceSquared > distance) {
                    distance = distanceSquared;
                    time = value;
                }
            }

            if (distance < 0.0) {
                return;
            }

            this.unfinishedFells.remove(time);
        }

        this.unfinishedFells.add(pos.asLong());
    }

    public boolean isUnfinishedFell(BlockPos pos) {
        return !this.unfinishedFells.isEmpty() && this.unfinishedFells.contains(pos.asLong());
    }

    public void clearUnfinishedFell(BlockPos pos) {
        this.unfinishedFells.remove(pos.asLong());
    }

    public void noteBuiltLog(BlockPos pos) {
        if (this.builtLogs.size() < 20000) {
            this.builtLogs.add(pos.asLong());
        }
    }

    public boolean isBuiltLog(BlockPos pos) {
        return !this.builtLogs.isEmpty() && this.builtLogs.contains(pos.asLong());
    }

    public void clearBuiltLog(BlockPos pos) {
        this.builtLogs.remove(pos.asLong());
    }

    public boolean isOwned() {
        return this.owner != null;
    }

    public boolean isOwner(@Nullable UUID id) {
        return this.owner != null && id != null && this.owner.equals(id);
    }

    public static final int CHARTER_TRUST = 35;

    /**
     * Creative grants management only while active. The charter and retinue still belong to their
     * holder.
     */
    public boolean mayGovern(Player player) {
        return player.isCreative() || isOwner(player.getUUID());
    }

    public boolean mayDebug(Player player) {
        return mayGovern(player) || player.hasPermissions(1);
    }

    public boolean canClaim(Player player, int regard) {
        return !isOwned() && (player.isCreative() || regard >= CHARTER_TRUST);
    }

    public void claim(UUID owner, String text) {
        this.owner = owner;
        this.ownerName = text == null ? "" : text;
        this.charterEra++;
    }

    public void unclaim() {
        this.owner = null;
        this.ownerName = "";
        this.retinue.clear();
        this.charterEra++;
    }

    public int retinueCap() {
        return Math.min(4, this.barrackBeds() / 3);
    }

    public int retinueSize() {
        return this.retinue.size();
    }

    public void noteSworn(UUID id, long time) {
        this.retinue.put(id, time);
    }

    public void noteReleased(UUID id) {
        this.retinue.remove(id);
    }

    public boolean inRetinue(UUID id) {
        return this.retinue.containsKey(id);
    }

    public void reconcileRetinue(ServerLevel level, long time) {
        this.retinue
                .entrySet()
                .removeIf(
                        entry -> {
                            Entity entity = level.getEntity(entry.getKey());
                            if (entity == null) {
                                return time - entry.getValue() > 8L;
                            } else if (entity instanceof TownsfolkEntity resident
                                    && resident.isAlive()
                                    && resident.isSworn()) {
                                entry.setValue(time);
                                return false;
                            } else {
                                return true;
                            }
                        });
        if (this.owner != null) {
            for (TownsfolkEntity currentResident : this.residents()) {
                if (currentResident.isAlive()
                        && currentResident.isSwornTo(this.owner)
                        && currentResident.getSwornEra() == this.charterEra) {
                    this.retinue.putIfAbsent(currentResident.getUUID(), time);
                }
            }
        }
    }

    public int releaseRetinue(ServerLevel level) {
        int total = 0;

        for (UUID id : new ArrayList<>(this.retinue.keySet())) {
            if (level.getEntity(id) instanceof TownsfolkEntity resident && resident.isSworn()) {
                resident.dismiss();
                total++;
            }
        }

        this.retinue.clear();
        return total;
    }

    public boolean claimShaft(long time, UUID id, long timestamp) {
        UUID id2 = this.shaftHolder.get(time);
        Long value = this.shaftUntil.get(time);
        if (id2 != null && !id2.equals(id) && value != null && timestamp < value) {
            return false;
        }

        this.shaftHolder.put(time, id);
        this.shaftUntil.put(time, timestamp + 200L);
        return true;
    }

    public boolean shaftHeldByOther(long time, UUID id, long timestamp) {
        UUID id2 = this.shaftHolder.get(time);
        Long value = this.shaftUntil.get(time);
        return id2 != null && !id2.equals(id) && value != null && timestamp < value;
    }

    public void releaseShaft(long time, UUID id) {
        if (id.equals(this.shaftHolder.get(time))) {
            this.shaftHolder.remove(time);
            this.shaftUntil.remove(time);
        }
    }

    public boolean shaftWorked(long time, long timestamp) {
        Long value = this.shaftUntil.get(time);
        return value != null && timestamp < value;
    }

    public void noteDug(long time, BlockPos pos) {
        var linkedHashSet = this.shaftDug.computeIfAbsent(time, value -> new LinkedHashSet<>());
        if (linkedHashSet.size() < MAX_DUG_PER_SHAFT) {
            linkedHashSet.add(pos.asLong());
        }
    }

    public Collection<Long> dugIn(long time) {
        var linkedHashSet = this.shaftDug.get(time);
        return linkedHashSet == null ? List.of() : linkedHashSet;
    }

    public void forgetShaft(long time) {
        this.shaftDug.remove(time);
        this.shaftHolder.remove(time);
        this.shaftUntil.remove(time);
    }

    public void forgetDug(long time, BlockPos pos) {
        var linkedHashSet = this.shaftDug.get(time);
        if (linkedHashSet != null) {
            linkedHashSet.remove(pos.asLong());
            if (linkedHashSet.isEmpty()) {
                this.shaftDug.remove(time);
            }
        }
    }

    @Nullable Long savedHome(long bed) {
        return housing.savedHome(bed);
    }

    void restoreHome(long bed, long home) {
        housing.restoreHome(bed, home);
    }

    /**
     * Serializes persistent town data including pending orders. Live entity references and cached
     * paths stay in memory.
     */
    public CompoundTag save() {
        return VillagePersistence.save(this, vault);
    }

    /**
     * Restores a town with defaults for sections introduced after the save was created. Residents
     * may still be outside loaded chunks.
     */
    public static Village load(CompoundTag currentTag) {
        Village village =
                new Village(
                        currentTag.getUUID("id"),
                        currentTag.getString("name"),
                        NbtUtils.readBlockPos(currentTag, "hall").orElse(BlockPos.ZERO));
        VillagePersistence.load(village, village.vault, currentTag);
        return village;
    }
}
