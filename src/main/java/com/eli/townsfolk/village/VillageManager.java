package com.eli.townsfolk.village;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.PetSitGoal;
import com.eli.townsfolk.server.TickMonitor;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.community.VillageAnnouncements;
import com.eli.townsfolk.village.economy.Bank;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.village.family.FamilyHousing;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.PenSettings;
import com.eli.townsfolk.village.farming.Stock;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.hospitality.InnBookings;
import com.eli.townsfolk.village.production.BackgroundWork;
import com.eli.townsfolk.village.production.Mineshaft;
import com.eli.townsfolk.village.work.ServiceExpeditions;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.PoiTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Coordinates the villages in one server dimension. It maintains the loaded resident index, reacts
 * to building changes and dispatches periodic work.
 */
public class VillageManager {
    private static final Map<ServerLevel, VillageManager> MANAGERS = new WeakHashMap<>();
    public static final String[] VILLAGE_NAMES =
            new String[] {
                "Oakhollow",
                "Brightwater",
                "Stonefield",
                "Elderglen",
                "Mossmere",
                "Hearthvale",
                "Ravenford",
                "Willowbrook",
                "Ashdown",
                "Copperhill",
                "Fernwick",
                "Greymoor",
                "Larkspur",
                "Thornbury",
                "Wyndham",
                "Meadowlark",
                "Harrowgate",
                "Ambervale",
                "Kingsreach",
                "Duskholm"
            };
    private final ServerLevel level;
    private final VillageSavedData data;
    private final VillageRaids raids;
    private final VillageVisitors visitors;
    private final VillageJail jail;
    private final VillageFamilyEvents familyEvents;
    private final VillageFestivals festivals;
    private final VillageSocialLife socialLife;
    private final VillageExpeditions expeditions;
    private int tick;
    private final Map<UUID, Set<TownsfolkEntity>> residentIndex = new HashMap<>();
    private final Set<TownsfolkEntity> unassignedResidents = new LinkedHashSet<>();

    public void trackResident(TownsfolkEntity folk) {
        if (!folk.isAlive() || !folk.getProfession().isResidentRole()) return;
        UUID home = folk.getVillageId();
        if (home == null) this.unassignedResidents.add(folk);
        else {
            this.residentIndex.computeIfAbsent(home, id -> new LinkedHashSet<>()).add(folk);
            Village village = this.byId(home);
            if (village != null) village.noteResident(folk);
        }
    }

    public void untrackResident(TownsfolkEntity folk, @Nullable UUID village) {
        if (village == null) this.unassignedResidents.remove(folk);
        else {
            Set<TownsfolkEntity> people = this.residentIndex.get(village);
            if (people != null && people.remove(folk) && people.isEmpty())
                this.residentIndex.remove(village);
        }
    }

    public static void discardResidentIndex(ServerLevel level, TownsfolkEntity folk) {
        VillageManager manager = MANAGERS.get(level);
        if (manager != null) manager.untrackResident(folk, folk.getVillageId());
    }

    private record Survey(Village village, Building building) {}

    private final Set<Survey> pendingSurveys = new LinkedHashSet<>();

    /**
     * Queues a changed block for building checks instead of scanning the entire town in a block
     * event.
     */
    public void markChanged(BlockPos pos) {
        for (Village village : this.data.villages.values()) {
            for (Building building : village.buildingsAt(pos)) {
                if (building.manual()
                        && (building.ownsPointsAt(pos) || building.ownsFarmBed(village, pos))) {
                    building.scanY = Integer.MIN_VALUE;
                    this.pendingSurveys.add(new Survey(village, building));
                }
            }
        }
    }

    private void refreshMarkedBuildings() {
        if (this.pendingSurveys.isEmpty()) return;
        long started = System.nanoTime();
        var queue = this.pendingSurveys.iterator();
        List<Survey> unfinished = new ArrayList<>();
        int budget = 2;
        while (queue.hasNext() && budget-- > 0) {
            Survey survey = queue.next();
            queue.remove();
            Building building = survey.building();
            if (survey.village().buildings.get(building.framePos.asLong()) != building) continue;
            if (!BuildingScanner.contentsLoaded(this.level, building)) continue;
            BuildingScanner.refreshContents(this.level, building);
            if (building.stageBeds != null) unfinished.add(survey);
            else {
                survey.village().pointsChanged();
                this.data.setDirty();
            }
        }
        this.pendingSurveys.addAll(unfinished);
        TickMonitor.add(level, "buildings", started);
    }

    private final Map<BlockPos, UUID> pendingEmblems = new LinkedHashMap<>();

    public void inspectEmblem(BlockPos pos, UUID player) {
        if (pendingEmblems.size() < 256) pendingEmblems.put(pos.immutable(), player);
    }

    private void installEmblem(Village village, Building building) {
        Building old = village.buildings.get(building.framePos.asLong());
        if (old != null && old.type.isVenue() && old.type != building.type)
            old.tavern.close(level, village, old);
        registerEmblem(village, building);
    }

    /**
     * Replace a surveyed footprint, retaining user settings only while the emblem type is
     * unchanged.
     */
    static void registerEmblem(Village village, Building building) {
        long key = building.framePos.asLong();
        Building previous = village.buildings.put(key, building);
        if (previous == null) return;
        if (previous.type == building.type) {
            building.rename(previous.customName());
            building.copySettings(previous);
            return;
        }
        if (previous.type == BuildingType.MINE) village.forgetShaft(Mineshaft.key(previous));
        village.hiring.removeBuilding(key);
        village.shopOwners.remove(previous.framePos);
        // Milkers can keep a valid post when swapping cow and goat enclosures.
        for (ResidentRecord resident : village.roster.values()) {
            var assignment = village.farms.get(resident.id);
            if (assignment != null
                    && assignment.building() == key
                    && !Profession.byKey(resident.profession).worksAt(building.type))
                village.farms.remove(resident.id);
        }
    }

    private void inspectEmblems() {
        int budget = 2;
        var entries = pendingEmblems.entrySet().iterator();
        while (entries.hasNext() && budget-- > 0) {
            var entry = entries.next();
            BlockPos pos = entry.getKey();
            UUID playerId = entry.getValue();
            entries.remove();
            if (!LoadedChunks.contains(level, pos)) continue;
            var frames =
                    level.getEntitiesOfClass(
                            ItemFrame.class,
                            new AABB(pos).inflate(1),
                            f ->
                                    f.blockPosition().equals(pos)
                                            && BuildingScanner.emblemOf(f) != null);
            if (frames.isEmpty()) continue;
            ItemFrame frame = frames.getFirst();
            if (BuildingScanner.emblemOf(frame) == BuildingType.TOWN_HALL) continue;
            Building b = BuildingScanner.scan(level, frame);
            Village owner = b == null ? null : ownerOf(b);
            Component feedback;
            if (b == null) feedback = Text.t("village.upgrade.emblem_invalid");
            else if (owner == null) feedback = Text.t("village.upgrade.emblem_far");
            else {
                Building existing = owner.buildings.get(b.framePos.asLong());
                if (existing == null
                        && (!owner.discoverByEmblems
                                || owner.removedZones.contains(b.framePos.asLong()))) {
                    setGlint(frame, false);
                    ServerPlayer player = level.getServer().getPlayerList().getPlayer(playerId);
                    if (player != null)
                        player.displayClientMessage(Text.t("townsfolk.survey.discovery_off"), true);
                    continue;
                }
                if (existing == null || !existing.manual()) {
                    installEmblem(owner, b);
                    owner.territory.accept(b);
                    BuildingZones.refreshOwnership(owner);
                    BuildingScanner.refreshFully(this.level, b);
                    owner.invalidateCaches();
                    this.data.setDirty();
                }
                setGlint(frame, true);
                feedback = Text.t("village.upgrade.emblem_owner", owner.name);
            }
            var player = level.getServer().getPlayerList().getPlayer(playerId);
            if (player != null && player.level() == level)
                player.displayClientMessage(feedback, true);
        }
    }

    private final List<UUID> dissolved = new ArrayList<>();
    private final Map<UUID, Integer> missingHalls = new HashMap<>();
    private final Map<UUID, Integer> masterless = new HashMap<>();
    private static final int SEED_CAP = 128;
    public static final String CARAVAN_STOCK_TAG = "townsfolk_caravan_stock";
    private static final int MAX_HELD_POI = 80;
    static final Predicate<Holder<PoiType>> VILLAGE_POI = holder -> holder.is(PoiTypeTags.VILLAGE);

    private VillageManager(ServerLevel level) {
        this.level = level;
        this.data = VillageSavedData.get(level);
        this.raids = new VillageRaids(this, level, data);
        this.visitors = new VillageVisitors(this, level);
        this.jail = new VillageJail(level);
        this.familyEvents = new VillageFamilyEvents(this, level, data);
        this.festivals = new VillageFestivals(this, level, data);
        this.socialLife = new VillageSocialLife(this, level, data, festivals, familyEvents);
        this.expeditions = new VillageExpeditions(this, level, data);
    }

    public static VillageManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level, VillageManager::new);
    }

    public static void clear(ServerLevel level) {
        MANAGERS.remove(level);
    }

    public Collection<Village> villages() {
        return this.data.villages.values();
    }

    public @Nullable Village byId(@Nullable UUID id) {
        return id == null ? null : this.data.villages.get(id);
    }

    public @Nullable Village nearestVillage(BlockPos pos, double distance) {
        Village nearest = null;
        double radiusSquared = distance * distance;

        for (Village village : this.data.villages.values()) {
            double distanceSquared = village.territory.distanceSquared(pos, village.townHallFrame);
            if (distanceSquared <= radiusSquared) {
                radiusSquared = distanceSquared;
                nearest = village;
            }
        }

        return nearest;
    }

    public List<Village> villagesAt(BlockPos pos) {
        var list = new ArrayList<Village>();

        for (Village village : this.data.villages.values()) {
            if (village.isInside(pos)) {
                list.add(village);
            }
        }

        return list;
    }

    public @Nullable Village villageAt(BlockPos pos) {
        return this.data.villages.values().stream()
                .filter(v -> v.isInside(pos))
                .min(
                        Comparator.comparingDouble(
                                        (Village v) ->
                                                v.buildings.values().stream()
                                                        .mapToDouble(
                                                                b ->
                                                                        VillageTerritory
                                                                                .distanceSquared(
                                                                                        new net
                                                                                                .minecraft
                                                                                                .world
                                                                                                .level
                                                                                                .levelgen
                                                                                                .structure
                                                                                                .BoundingBox(
                                                                                                pos),
                                                                                        b.bounds))
                                                        .min()
                                                        .orElse(pos.distSqr(v.townHallFrame)))
                                .thenComparing(v -> v.id))
                .orElse(null);
    }

    private @Nullable Village ownerOf(Building building) {
        for (Village v : this.data.villages.values())
            if (v.buildings.containsKey(building.framePos.asLong())) return v;
        return this.data.villages.values().stream()
                .filter(v -> v.territory.attachmentDistance(building, v.townHallFrame) <= 64.0 * 64)
                .min(
                        Comparator.comparingDouble(
                                        (Village v) ->
                                                v.territory.attachmentDistance(
                                                        building, v.townHallFrame))
                                .thenComparing(v -> v.id))
                .orElse(null);
    }

    private void discoverBorder(Village village) {
        if (!village.discoverByEmblems) return;
        int scanned = 0;
        for (ChunkPos chunk : village.territory.nextChunks(village.townHallFrame, 16)) {
            if (!this.level.hasChunk(chunk.x, chunk.z)
                    || !this.level.areEntitiesLoaded(chunk.toLong())) continue;
            AABB box =
                    new AABB(
                            chunk.getMinBlockX(),
                            this.level.getMinBuildHeight(),
                            chunk.getMinBlockZ(),
                            chunk.getMaxBlockX() + 1,
                            this.level.getMaxBuildHeight(),
                            chunk.getMaxBlockZ() + 1);
            for (ItemFrame frame :
                    this.level.getEntitiesOfClass(
                            ItemFrame.class, box, f -> BuildingScanner.emblemOf(f) != null)) {
                if (BuildingScanner.emblemOf(frame) == BuildingType.TOWN_HALL
                        || village.buildings.containsKey(frame.blockPosition().asLong())
                        || village.removedZones.contains(frame.blockPosition().asLong())) continue;
                if (++scanned > 2) return;
                Building building = BuildingScanner.scan(this.level, frame);
                if (building != null && ownerOf(building) == village) {
                    installEmblem(village, building);
                    BuildingZones.refreshOwnership(village);
                    BuildingScanner.refreshFully(this.level, building);
                    village.territory.accept(building);
                    village.invalidateCaches();
                    setGlint(frame, true);
                    announceBuilding(village, building);
                    this.data.setDirty();
                }
            }
        }
    }

    private List<ItemFrame> buildingFrames(Village village) {
        Map<UUID, ItemFrame> frames = new LinkedHashMap<>();
        List<BlockPos> anchors = new ArrayList<>();
        anchors.add(village.townHallFrame);
        for (Building b : village.buildings.values()) anchors.add(b.framePos);
        for (BlockPos p : anchors)
            if (LoadedChunks.contains(this.level, p))
                for (ItemFrame f :
                        this.level.getEntitiesOfClass(
                                ItemFrame.class,
                                new AABB(p).inflate(2),
                                f -> BuildingScanner.emblemOf(f) != null))
                    frames.put(f.getUUID(), f);
        return new ArrayList<>(frames.values());
    }

    /**
     * Advances the dimension on the server thread. Scheduled tasks use an offset per village to
     * spread work across ticks.
     */
    public void tick() {
        this.tick++;
        this.inspectEmblems();
        this.refreshMarkedBuildings();
        if (this.tick % 200 == 0) {
            this.discoverTownHalls();
        }

        long gameTime = this.level.getGameTime();
        long today = Calendar.day(this.level);
        int villageIndex = 0;

        for (Village village : this.data.villages.values()) {
            if (village.lastTaxDay < today) {
                village.lastTaxDay = today;
                village.tithesToday = 0;
                village.stipendToday = 0;
                village.residents().forEach(TownsfolkEntity::clearEarnedToday);
                this.data.setDirty();
            }
            long localTick = this.tick + 37L * villageIndex++;
            if ((localTick & 3) == 0) village.shifts.tick(this.level, village, localTick);
            if (VillageTask.BORDER.due(localTick)) this.discoverBorder(village);
            if (VillageTask.RESIDENTS.due(localTick)) {
                if (VillageTask.rescanDue(localTick)) {
                    if (!this.rescan(village)) continue;
                    this.ensureOfficials(village);
                } else {
                    this.refreshResidents(village);
                }
                PenSettings.migrate(this.level, village);
                village.parish.tick(this.level);
                village.pensions.tick(this.level, village);
                village.sickLeave.review(this.level);
                if (village.week.postponeRest(today, gameTime)) this.data.setDirty();
            }

            if (VillageTask.TRADE.due(localTick)) {
                long started = System.nanoTime();
                AgriculturalDemand.update(level, village);
                Bank.review(level, village);
                this.collectTax(village);
                village.economy.starterAdvances(this.level);
                village.economy.exportSurplus(this.level);
                TickMonitor.add(level, "economy", started);
            }

            if (VillageTask.LIVESTOCK.due(localTick)) this.keepLivestock(village);
            if (VillageTask.FESTIVAL.due(localTick)) {
                long started = System.nanoTime();
                festivals.festivalTick(village);
                TickMonitor.add(level, "economy", started);
                // The social review runs only every 300 ticks. Check an imminent wedding
                // once per second so a couple arriving near the end is still seen.
                if (village.weddingDay == today && !village.weddingHeld)
                    this.keepWedding(village, today);
            }
            if (VillageTask.JUSTICE.due(localTick)) village.justice.tick(this.level);
            if (VillageTask.HIRING.due(localTick)) village.hiring.tick(this.level);
            if (VillageTask.BACKGROUND.due(localTick))
                BackgroundWork.tick(this.level, village, localTick);
            if (VillageTask.STALLS.due(localTick)) {
                long started = System.nanoTime();
                festivals.stockTheStalls(village);
                TickMonitor.add(level, "economy", started);
            }

            if (VillageTask.EXPEDITIONS.due(localTick)) {
                ServiceExpeditions.tick(this.level, village);
                expeditions.welcomeExplorersHome(village);
            }

            if (VillageTask.HOMES.due(localTick)) this.holdHomes(village);
            if (VillageTask.WATCH.due(localTick)) {
                village.defense.tick(this.level);
                if ((localTick + 10) % 40 == 0) raids.observe(village);
            }
            if (VillageTask.RAIDS.due(localTick)) raids.tryStart(village);
            if (VillageTask.VISITORS.due(localTick)) visitors.tryVisitor(village, gameTime);
            if (VillageTask.CARAVANS.due(localTick)) visitors.tryCaravan(village, gameTime);
            if (VillageTask.BIRTHS.due(localTick)) familyEvents.tryBirth(village, gameTime);
            if (VillageTask.SOCIAL.due(localTick)) socialLife.socialDay(village);
            if (VillageTask.WEATHER.due(localTick)) socialLife.weatherTick(village);
            if (VillageTask.COUNTERS.due(localTick)) {
                long started = System.nanoTime();
                Market.refreshCounters(this.level, village);
                TickMonitor.add(level, "economy", started);
            }
            if (VillageTask.HOUR.due(localTick)) socialLife.callTheHour(village);
            if (VillageTask.VENUES.due(localTick)) {
                village.celebrations.tick(level);
                for (Building venue : village.buildings.values()) {
                    if (venue.type.isVenue()) venue.tavern.tick(this.level, village, venue);
                }
                jail.keepTheGaol(village);
            }
        }

        if (!this.dissolved.isEmpty()) {
            for (UUID id : this.dissolved) {
                this.data.villages.remove(id);
            }

            this.dissolved.clear();
            this.data.setDirty();
        }

        if (this.tick % 200 == 0) {
            this.data.setDirty();
        }
    }

    private void discoverTownHalls() {
        ArrayList<ItemFrame> itemFrames = new ArrayList<>();

        for (ServerPlayer player : this.level.players()) {
            AABB inflate = player.getBoundingBox().inflate(72.0, 40.0, 72.0);

            for (ItemFrame itemFrame :
                    this.level.getEntitiesOfClass(
                            ItemFrame.class,
                            inflate,
                            itemFrame2 ->
                                    BuildingScanner.emblemOf(itemFrame2)
                                            == BuildingType.TOWN_HALL)) {
                if (!itemFrames.contains(itemFrame)) {
                    itemFrames.add(itemFrame);
                }
            }
        }

        if (!itemFrames.isEmpty()) {
            for (ItemFrame itemFrame3 : itemFrames) {
                BlockPos position = itemFrame3.blockPosition();
                boolean enabled = false;

                for (Village village : this.data.villages.values()) {
                    if (village.townHallFrame.equals(position)) {
                        enabled = true;
                        break;
                    }
                }

                if (!enabled) {
                    if (BuildingScanner.findDoorUnderFrame(this.level, itemFrame3) == null) {
                        this.setGlint(itemFrame3, false);
                    } else {
                        Village town = this.nearestVillage(position, 144.0);
                        if (town == null && this.villageAt(position) == null) {
                            this.foundVillage(itemFrame3);
                        }
                    }
                }
            }
        }
    }

    private void foundVillage(ItemFrame itemFrame) {
        RandomSource random = this.level.getRandom();
        var name = VILLAGE_NAMES[random.nextInt(VILLAGE_NAMES.length)];
        var takenNames = new HashSet<String>();

        for (Village village : this.data.villages.values()) {
            takenNames.add(village.name);
        }

        int total = 0;

        while (takenNames.contains(name) && total++ < 30) {
            name = VILLAGE_NAMES[random.nextInt(VILLAGE_NAMES.length)];
        }

        if (takenNames.contains(name)) {
            name = name + " " + (this.data.villages.size() + 1);
        }

        Village town = new Village(UUID.randomUUID(), name, itemFrame.blockPosition());
        town.founded = this.level.getGameTime();
        this.data.villages.put(town.id, town);
        this.rescan(town);
        this.ensureOfficials(town);
        this.data.setDirty();
        Townsfolk.LOGGER.info("Founded village {} at {}", name, itemFrame.blockPosition());

        VillageAnnouncements.send(
                this.level.players(),
                town,
                Text.t(
                                "text.townsfolk.villagemanager.the_village_of_s_has_been_founded.514a2b",
                                name)
                        .withStyle(ChatFormatting.GOLD),
                false);
    }

    public boolean rescan(Village village) {
        long started = System.nanoTime();
        try {
            return rescanVillage(village);
        } finally {
            TickMonitor.add(level, "buildings", started);
        }
    }

    private boolean rescanVillage(Village village) {
        village.lastScan = this.level.getGameTime();
        List<ItemFrame> itemFrames = buildingFrames(village);
        int count = TownsfolkConfig.buildingsPerScan();
        int total = 0;
        int total2 = 0;
        int total3 = 0;
        boolean enabled = village.townHall() != null && village.townHall().manual();
        var observedFrames = new HashSet<Long>();

        for (ItemFrame itemFrame : itemFrames) {
            BuildingType buildingType = BuildingScanner.emblemOf(itemFrame);
            BlockPos position = itemFrame.blockPosition();
            if (buildingType == BuildingType.TOWN_HALL) {
                if (!position.equals(village.townHallFrame)) {
                    continue;
                }

                enabled = true;
            }

            if (village.isInside(position) || village.buildings.containsKey(position.asLong())) {
                Village town = this.nearestVillage(position, 96.0);
                if (village.buildings.containsKey(position.asLong())
                        || town == null
                        || town == village) {
                    Building site = village.buildings.get(position.asLong());
                    if (site != null && site.manual()) {
                        observedFrames.add(position.asLong());
                        this.setGlint(itemFrame, true);
                    } else if (site != null && site.type == buildingType) {
                        int quantity = total3++;
                        if (total2 < count && quantity >= village.scanCursor) {
                            if (site.type == BuildingType.FARM) {
                                BuildingScanner.refreshFully(this.level, site);
                                total2 = count;
                            } else {
                                BuildingScanner.refreshContents(this.level, site);
                                total2++;
                            }

                            total++;
                        }

                        observedFrames.add(position.asLong());
                        this.setGlint(itemFrame, true);
                    } else {
                        if (site == null
                                && buildingType != BuildingType.TOWN_HALL
                                && (!village.discoverByEmblems
                                        || village.removedZones.contains(position.asLong()))) {
                            this.setGlint(itemFrame, false);
                            continue;
                        }
                        Building building2 = BuildingScanner.scan(this.level, itemFrame);
                        if (building2 != null) {
                            installEmblem(village, building2);
                            BuildingZones.refreshOwnership(village);
                            BuildingScanner.refreshFully(this.level, building2);
                            village.territory.accept(building2);
                            observedFrames.add(position.asLong());
                            this.setGlint(itemFrame, true);
                            this.announceBuilding(village, building2);
                        } else {
                            this.setGlint(itemFrame, false);
                        }
                    }
                }
            }
        }

        village.scanCursor = total2 < count ? 0 : village.scanCursor + total;
        if (village.scanCursor >= total3) {
            village.scanCursor = 0;
        }

        village.buildings
                .entrySet()
                .removeIf(
                        entry -> {
                            if (entry.getValue().manual()
                                    || observedFrames.contains(entry.getKey())) {
                                return false;
                            }

                            if (!LoadedChunks.contains(this.level, entry.getValue().framePos)) {
                                return false;
                            }

                            if (!this.level.areEntitiesLoaded(
                                    ChunkPos.asLong(entry.getValue().framePos))) {
                                return false;
                            }

                            if (entry.getValue().type == BuildingType.MINE) {
                                village.forgetShaft(Mineshaft.key(entry.getValue()));
                            }
                            if (entry.getValue().type.isVenue())
                                entry.getValue()
                                        .tavern
                                        .close(this.level, village, entry.getValue());
                            village.hiring.removeBuilding(entry.getKey());
                            village.farms.removeBuilding(entry.getKey());
                            village.shopOwners.remove(entry.getValue().framePos);

                            return true;
                        });
        if (this.tick % 3 == 0) {
            for (Building building : village.buildings.values()) {
                if (building.manual()) this.pendingSurveys.add(new Survey(village, building));
            }
        }
        if (!enabled && this.level.areEntitiesLoaded(ChunkPos.asLong(village.townHallFrame))) {
            int count2 = this.missingHalls.merge(village.id, 1, Integer::sum);
            if (count2 >= 3) {
                // Until arrivals have a safe place, keep their saved entities for the next scan.
                village.expeditions.removeIf(
                        journey ->
                                ServiceExpeditions.recoverWithoutVillage(
                                        this.level, journey, village.townHallFrame));
                if (!village.expeditions.isEmpty()) return false;
                Townsfolk.LOGGER.info(
                        "Village {} lost its town hall and was dissolved", village.name);

                for (TownsfolkEntity resident : village.residents()) {
                    resident.setVillageId(null);
                }

                this.releaseAllHomes(village);

                this.dissolved.add(village.id);
                this.missingHalls.remove(village.id);
                this.data.setDirty();
                return false;
            }
        } else {
            this.missingHalls.remove(village.id);
        }

        village.invalidateCaches();
        this.refreshResidents(village);
        var residentIds = new HashSet<UUID>();

        for (TownsfolkEntity currentResident : village.residents()) {
            residentIds.add(currentResident.getUUID());
        }

        village.validateBeds(this.level, residentIds, Calendar.day(this.level));
        InnBookings.prune(this.level, village);
        Hospital.prune(this.level, village);
        return true;
    }

    private void refreshResidents(Village village) {
        List<TownsfolkEntity> people = new ArrayList<>();
        for (TownsfolkEntity folk : List.copyOf(this.unassignedResidents)) {
            if (!folk.isAlive() || this.level.getEntity(folk.getUUID()) != folk)
                this.unassignedResidents.remove(folk);
            else if (this.villageAt(folk.blockPosition()) == village) folk.setVillageId(village.id);
        }
        Set<TownsfolkEntity> indexed = this.residentIndex.get(village.id);
        if (indexed != null) {
            indexed.removeIf(
                    folk -> !folk.isAlive() || this.level.getEntity(folk.getUUID()) != folk);
            for (TownsfolkEntity folk : indexed) {
                people.add(folk);
                village.noteResident(folk);
            }
        }
        village.surveyed = true;
        village.residentsCache = people;
        village.invalidateProfessionCounts();
    }

    private void ensureOfficials(Village village) {
        Building building = village.townHall();
        if (building != null) {
            if (LoadedChunks.contains(this.level, village.townHallFrame)) {
                if (!village.officialsSpawned || this.tick - village.lastOfficialCheck >= 1200) {
                    village.lastOfficialCheck = this.tick;
                    // Both callers just refreshed residents in rescan().
                    if (village.surveyed) {
                        this.dismissSurplusOfficials(village);
                        boolean enabled = village.countProfession(Profession.MAYOR) > 0;
                        boolean enabled2 = village.countProfession(Profession.TRADER) > 0;
                        if (enabled && enabled2) {
                            village.officialsSpawned = true;
                        } else {
                            BlockPos pos = building.outsidePos();
                            boolean enabled3 = false;
                            if (!enabled) {
                                TownsfolkEntity resident =
                                        this.spawnResident(village, pos, Profession.MAYOR);
                                if (resident != null) {
                                    enabled3 = true;
                                    this.announce(
                                            village,
                                            Text.t(
                                                    "text.townsfolk.villagemanager.a_new_mayor_s_has_taken_office.bf14cd",
                                                    resident.getFullName()));
                                }
                            }

                            if (!enabled2) {
                                TownsfolkEntity currentResident =
                                        this.spawnResident(village, pos, Profession.TRADER);
                                if (currentResident != null) {
                                    enabled3 = true;
                                }
                            }

                            if (enabled3) {
                                this.refreshResidents(village);
                                village.officialsSpawned = true;
                                this.data.setDirty();
                            }
                        }
                    }
                }
            }
        }
    }

    private void dismissSurplusOfficials(Village village) {
        int amount =
                this.dismissSurplus(village, Profession.MAYOR)
                        + this.dismissSurplus(village, Profession.TRADER);
        if (amount > 0) {
            this.refreshResidents(village);
            Townsfolk.LOGGER.warn(
                    "Village {} had {} surplus officials; dismissed", village.name, amount);
            this.announce(
                    village,
                    Text.t(
                            "text.townsfolk.villagemanager.s_people_who_had_been_claiming_to_run_this.66af89",
                            amount));
            this.data.setDirty();
        }
    }

    private int dismissSurplus(Village village, Profession profession) {
        var officials = new ArrayList<TownsfolkEntity>();

        for (TownsfolkEntity resident : village.residents()) {
            if (resident.getProfession() == profession && resident.isAlive()) {
                officials.add(resident);
            }
        }

        if (officials.size() <= 1) {
            return 0;
        }

        officials.sort(
                Comparator.comparingLong(TownsfolkEntity::getBirthDay)
                        .thenComparing(Entity::getUUID));
        int total = 0;

        for (int index = 1; index < officials.size(); index++) {
            TownsfolkEntity currentResident = officials.get(index);
            int count = Math.max(0, currentResident.getPurse());
            if (count > 0) {
                currentResident.clearPurse();
                village.coffers += count;
            }

            village.releaseBed(currentResident.getUUID());
            currentResident.discard();
            total++;
        }

        return total;
    }

    private void setGlint(ItemFrame itemFrame, boolean enabled) {
        ItemStack item = itemFrame.getItem();
        if (!item.isEmpty()) {
            Boolean value = item.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
            if (!Boolean.valueOf(enabled).equals(value)) {
                ItemStack stack = item.copy();
                if (enabled) {
                    stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, Boolean.TRUE);
                } else {
                    stack.remove(DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
                }

                itemFrame.setItem(stack, false);
            }
        }
    }

    private void announceBuilding(Village village, Building building) {
        Component details =
                building.type.isHousing()
                        ? Text.t("text.townsfolk.building.beds", building.bedCount())
                        : building.type == BuildingType.STORAGE
                                ? Text.t(
                                        "text.townsfolk.building.containers",
                                        building.containers.size())
                                : !building.workstations.isEmpty()
                                        ? Text.t(
                                                "text.townsfolk.building.workstations",
                                                building.workstations.size())
                                        : building.type.enclosed
                                                ? Text.t("text.townsfolk.building.no_workstation")
                                                : Component.empty();
        Component message =
                Text.t(
                                "text.townsfolk.building.marked",
                                building.type.displayName,
                                village.name,
                                details)
                        .withStyle(ChatFormatting.GREEN);
        VillageAnnouncements.send(this.level.players(), village, message, false);
        this.level.playSound(
                null,
                building.framePos,
                SoundEvents.PLAYER_LEVELUP,
                SoundSource.BLOCKS,
                0.5F,
                1.6F);
        this.level.sendParticles(
                ParticleTypes.HAPPY_VILLAGER,
                building.framePos.getX() + 0.5,
                building.framePos.getY() + 0.5,
                building.framePos.getZ() + 0.5,
                12,
                0.4,
                0.4,
                0.4,
                0.02);
    }

    /** The family already resolved its unit. An overlapping hall must not capture the birth. */
    @Nullable TownsfolkEntity spawnChild(Village village, FamilyHousing.Cradle cradle) {
        Vec3 spot =
                VillageArrivals.nearby(
                        level, cradle.bed(), ModEntities.TOWNSFOLK.get(), cradle.home());
        TownsfolkEntity child = addTownsfolk(spot, Profession.CHILD);
        if (child != null) child.setVillageId(village.id);
        return child;
    }

    public @Nullable TownsfolkEntity spawnResident(
            Village village, BlockPos anchor, Profession profession) {
        Building home = profession == Profession.CHILD ? village.pointBuilding(anchor) : null;
        TownsfolkEntity person =
                this.addTownsfolk(
                        VillageArrivals.nearby(
                                this.level, anchor, ModEntities.TOWNSFOLK.get(), home),
                        profession);
        if (person != null) person.setVillageId(village.id);
        return person;
    }

    public @Nullable TownsfolkEntity spawnTownsfolk(BlockPos anchor, Profession profession) {
        return this.addTownsfolk(
                VillageArrivals.nearby(this.level, anchor, ModEntities.TOWNSFOLK.get(), null),
                profession);
    }

    @Nullable TownsfolkEntity addTownsfolk(@Nullable Vec3 spot, Profession profession) {
        if (spot == null) return null;
        TownsfolkEntity person = ModEntities.TOWNSFOLK.get().create(this.level);
        if (person == null) return null;
        person.moveTo(spot, this.level.getRandom().nextFloat() * 360.0F, 0.0F);
        person.finalizeSpawn(
                this.level,
                this.level.getCurrentDifficultyAt(person.blockPosition()),
                MobSpawnType.EVENT,
                null);
        person.setProfession(profession);
        return this.level.addFreshEntity(person) ? person : null;
    }

    @Nullable BlockPos edgeSpot(Village village) {
        RandomSource random = this.level.getRandom();
        BlockPos center = village.center();
        for (int attempt = 0; attempt < 10; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            int radius = 36 + random.nextInt(20);
            BlockPos column =
                    center.offset(
                            (int) (Math.cos(angle) * radius), 0, (int) (Math.sin(angle) * radius));
            BlockPos ground = VillageArrivals.outdoors(this.level, village, column);
            if (ground != null) return ground;
        }
        return null;
    }

    private void collectTax(Village village) {
        village.economy.collectTaxes(this.level);
        village.payroll.settle(this.level);
    }

    private void keepLivestock(Village village) {
        if (village.townHall() != null
                && LoadedChunks.contains(this.level, village.townHallFrame)) {
            var claimedMounts = new HashSet<UUID>();

            for (TownsfolkEntity resident : village.residents()) {
                if (resident.isAlive() && resident.getMountId() != null) {
                    claimedMounts.add(resident.getMountId());
                }
            }

            for (AbstractHorse horse :
                    village.entities(
                            this.level,
                            AbstractHorse.class,
                            horse2 ->
                                    horse2.isAlive()
                                            && horse2.isSaddled()
                                            && horse2.isTamed()
                                            && !horse2.isVehicle()
                                            && !horse2.hasCustomName()
                                            && !horse2.isLeashed()
                                            && Stock.unowned(horse2)
                                            && TownsfolkTags.is(horse2, TownsfolkTags.MOUNTS))) {
                if (claimedMounts.contains(horse.getUUID())) {
                    this.masterless.remove(horse.getUUID());
                } else if (this.masterless.merge(horse.getUUID(), 1, Integer::sum) >= 2) {
                    this.masterless.remove(horse.getUUID());
                    ItemStack item = horse.getInventory().getItem(0);
                    horse.equipSaddle(ItemStack.EMPTY, null);
                    if (!item.isEmpty()) {
                        ItemStack stack = village.deposit(this.level, item.copy());
                        if (!stack.isEmpty()) {
                            horse.spawnAtLocation(stack);
                        }
                    }

                    if (horse instanceof Horse horse3 && !horse3.getBodyArmorItem().isEmpty()) {
                        ItemStack currentStack = horse3.getBodyArmorItem().copy();
                        horse3.setBodyArmorItem(ItemStack.EMPTY);
                        ItemStack stack2 = village.deposit(this.level, currentStack);
                        if (!stack2.isEmpty()) {
                            horse3.spawnAtLocation(stack2);
                        }
                    }
                }
            }

            for (TamableAnimal tamableAnimal :
                    village.entities(
                            this.level,
                            TamableAnimal.class,
                            tamableAnimal2 ->
                                    tamableAnimal2.isAlive()
                                            && tamableAnimal2.isTame()
                                            && Stock.isVillageStock(tamableAnimal2))) {
                PetSitGoal.attach(tamableAnimal);
            }
        }
    }

    public void turnOut(Village village, TownsfolkEntity resident) {
        jail.turnOut(village, resident);
    }

    public boolean judge(Village village, UUID accused, boolean pardon) {
        return village.justice.judge(this.level, accused, pardon);
    }

    void keepWedding(Village village, long time) {
        familyEvents.keepWedding(village, time);
    }

    public static void clearBanns(Village village) {
        VillageFamilyEvents.clearBanns(village);
    }

    void holdHomes(Village village) {
        PoiManager poiManager = this.level.getPoiManager();
        boolean raidsEnabled = TownsfolkConfig.raidsEnabled();
        Set<Long> claims = raidsEnabled ? this.villageClaims(village) : Set.of();
        var iterator = village.heldPoi.iterator();

        while (iterator.hasNext()) {
            long key = iterator.next();
            if (!claims.contains(key)) {
                BlockPos pos = BlockPos.of(key);
                if (this.level.isLoaded(pos)) {
                    releaseHome(poiManager, pos);
                    iterator.remove();
                }
            }
        }

        // PoiManager.take already filters candidates to HAS_SPACE before acquiring a ticket.
        for (long timestamp : claims) {
            BlockPos position = BlockPos.of(timestamp);
            if (this.level.isLoaded(position)
                    && !village.heldPoi.contains(timestamp)
                    && poiManager.exists(position, VILLAGE_POI)
                    && poiManager
                            .take(VILLAGE_POI, (holder, pos2) -> pos2.equals(position), position, 1)
                            .isPresent()) {
                village.heldPoi.add(timestamp);
            }
        }
    }

    private Set<Long> villageClaims(Village village) {
        BlockPos center = village.center();
        ArrayList<BlockPos> posList = new ArrayList<>();
        BlockPos pos = village.bellPos(this.level);
        if (pos != null) {
            posList.add(pos);
        }

        for (Building building : village.buildings.values()) {
            for (BlockPos position : building.beds) {
                posList.add(position);
            }
        }

        posList.sort(Comparator.comparingDouble(pos2 -> pos2.distSqr(center)));
        var claims = new LinkedHashSet<Long>();

        for (BlockPos pos3 : posList) {
            claims.add(pos3.asLong());
            if (claims.size() >= MAX_HELD_POI) {
                break;
            }
        }

        return claims;
    }

    private static void releaseHome(PoiManager poiManager, BlockPos pos) {
        try {
            if (poiManager.exists(pos, VILLAGE_POI)) {
                poiManager.release(pos);
            }
        } catch (IllegalStateException illegalStateException) {
        }
    }

    private void releaseAllHomes(Village village) {
        PoiManager poiManager = this.level.getPoiManager();

        for (long time : village.heldPoi) {
            BlockPos pos = BlockPos.of(time);
            if (this.level.isLoaded(pos)) {
                releaseHome(poiManager, pos);
            }
        }

        village.heldPoi.clear();
    }

    public void depart(Village village, TownsfolkEntity resident) {
        expeditions.depart(village, resident);
    }

    public void ringBell(Village village) {
        BlockPos pos = village.bellPos(this.level);
        if (pos != null) {
            BlockState blockState = this.level.getBlockState(pos);
            if (blockState.getBlock() instanceof BellBlock bellBlock) {
                bellBlock.attemptToRing(this.level, pos, blockState.getValue(BellBlock.FACING));
            }
        }
    }

    Component oneOf(Component... messages) {
        return messages[this.level.getRandom().nextInt(messages.length)];
    }

    public void announce(Village village, Component message) {
        VillageAnnouncements.send(
                this.level.players(),
                village,
                Text.literal(Text.join(village.name, ": ", message)).withStyle(ChatFormatting.GOLD),
                false);
    }
}
