package com.eli.townsfolk.village.building;

import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.economy.TavernAccount;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.health.Clinic;
import com.eli.townsfolk.village.hospitality.Library;
import com.eli.townsfolk.village.hospitality.VenuePolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * A registered site with a frame identity, surveyed rooms, usable furniture and local policies.
 * Positions refer to blocks in the owning village's dimension.
 */
public final class Building {
    public record Entrance(BlockPos pos, Direction facing) {
        public BlockPos inside() {
            return this.pos.relative(this.facing.getOpposite());
        }

        public BlockPos outside() {
            return this.pos.relative(this.facing);
        }
    }

    public BuildingType type;
    public final VenuePolicy venuePolicy;
    public final Library library = new Library();
    public final TavernAccount tavern = new TavernAccount();
    public long harvestDay = Long.MIN_VALUE;
    public final Set<Long> pickedTrees = new java.util.HashSet<>();
    public final AgriculturalFields.Rules agriculture = new AgriculturalFields.Rules();
    public final List<BlockPos> composters = new ArrayList<>();
    transient List<BlockPos> stageComposters;
    public int animalLimit;
    public int animalReserve;
    public final Clinic clinic = new Clinic();
    public long helpDay = -1;

    public boolean helpedToday(net.minecraft.server.level.ServerLevel level) {
        return helpDay == Calendar.day(level);
    }

    public long lastLivestockSale = -1, livestockExportDay = -1, surplusSince = -1;
    public int livestockExports;
    public boolean breedAnimals, buyAnimals, sellAnimals, produceMilk;
    public boolean animalTypePending, animalSurveyed;
    public final Set<java.util.UUID> herd = new java.util.HashSet<>();

    public void resetAnimalSettings() {
        animalLimit =
                switch (type) {
                    case COWSHED, PIGSTY, RABBITRY -> 12;
                    case SHEEPFOLD, CHICKEN_COOP -> 16;
                    case GOAT_PEN -> 8;
                    case STABLE -> 6;
                    case PET_PASTURE -> 14;
                    default -> 0;
                };
        animalReserve =
                switch (type) {
                    case COWSHED, CHICKEN_COOP -> 6;
                    case SHEEPFOLD -> 8;
                    case PIGSTY, RABBITRY, GOAT_PEN -> 4;
                    case STABLE, PET_PASTURE -> 2;
                    default -> 0;
                };
        breedAnimals = buyAnimals = animalLimit > 0;
        sellAnimals =
                animalLimit > 0 && type != BuildingType.STABLE && type != BuildingType.GOAT_PEN;
        produceMilk = type == BuildingType.COWSHED || type == BuildingType.GOAT_PEN;
    }

    public void setAnimalLimits(int max, int min) {
        animalLimit = Math.clamp(max, 2, 256);
        animalReserve = Math.clamp(min, 2, animalLimit);
    }

    public static final int NAME_LENGTH = 32;
    private String customName = "";

    public String customName() {
        return customName;
    }

    public void rename(String name) {
        String cleaned = net.minecraft.util.StringUtil.filterText(name).strip();
        if (cleaned.length() <= NAME_LENGTH) customName = cleaned;
    }

    private List<String> areaNames = List.of(), doorNames = List.of();

    public List<String> surveyLabels(boolean doors) {
        return doors ? doorNames : areaNames;
    }

    public void setSurveyLabels(List<String> areas, List<String> doors) {
        areaNames = labels(areas, markedAreas.size());
        doorNames = labels(doors, markedEntrances.size());
    }

    private static List<String> labels(List<String> source, int count) {
        return java.util.stream.IntStream.range(0, count)
                .mapToObj(
                        index -> {
                            String name =
                                    index < source.size()
                                            ? net.minecraft.util.StringUtil.filterText(
                                                            source.get(index))
                                                    .strip()
                                            : "";
                            return name.length() <= NAME_LENGTH ? name : "";
                        })
                .toList();
    }

    private static void writeLabels(CompoundTag tag, String key, List<String> labels) {
        if (labels.stream().allMatch(String::isEmpty)) return;
        var list = new ListTag();
        labels.forEach(label -> list.add(StringTag.valueOf(label)));
        tag.put(key, list);
    }

    public void copySettings(Building source) {
        if (type == source.type) hiringEquipment = source.hiringEquipment;
        waypoints = source.waypoints;
        flatNumber = source.flatNumber;
        if (source.type != type || source == this) return;
        if (type.isVenue()) {
            tavern.load(source.tavern.save());
            venuePolicy.load(source.venuePolicy.save());
        }
        stallSpots.addAll(source.stallSpots);
        agriculture.copyFrom(source.agriculture);
        if (type == BuildingType.LIBRARY && source.type == type)
            library.load(source.library.save());
        harvestDay = source.harvestDay;
        pickedTrees.addAll(source.pickedTrees);
        animalLimit = source.animalLimit;
        animalReserve = source.animalReserve;
        helpDay = source.helpDay;
        if (type == BuildingType.HOSPITAL) clinic.load(source.clinic.save());
        lastLivestockSale = source.lastLivestockSale;
        surplusSince = source.surplusSince;
        livestockExportDay = source.livestockExportDay;
        livestockExports = source.livestockExports;
        breedAnimals = source.breedAnimals;
        buyAnimals = source.buyAnimals;
        sellAnimals = source.sellAnimals;
        produceMilk = source.produceMilk;
        animalTypePending = source.animalTypePending;
        animalSurveyed = source.animalSurveyed;
        herd.addAll(source.herd);
    }

    // The containing building is derived from the marked volumes. Child ids, storage and jobs stay
    // stable.
    public transient @Nullable Building complex;

    public boolean isApartment() {
        return complex != null && Village.isFamilyHome(type);
    }

    public Building structure() {
        return complex == null ? this : complex;
    }

    public List<BlockPos> waypoints = List.of();
    public static final int MAX_STALL_SPOTS = 32;
    public final List<BlockPos> stallSpots = new ArrayList<>();

    public boolean containsStall(BlockPos pos) {
        return type == BuildingType.TOWN_SQUARE && (contains(pos) || contains(pos.below()));
    }

    public BlockPos framePos;
    public BlockPos doorPos;
    public Direction doorFacing;
    public BoundingBox bounds;
    public boolean enclosed;
    // Last complete equipment inspection. Never overwrite it with a partial chunk survey.
    public Boolean hiringEquipment;
    private List<BoundingBox> markedAreas = List.of();
    private List<Entrance> markedEntrances = List.of();
    private transient List<BoundingBox> excludedAreas = List.of();
    public transient int scanCounter;
    public transient int scanY = Integer.MIN_VALUE;
    transient int scanArea;
    public transient List<BlockPos> stageBeds;
    public transient List<BlockPos> stageContainers;
    public transient List<BlockPos> stageWorkstations;
    public transient List<BlockPos> stageSeats;
    public transient int stageFloor;
    final transient java.util.Map<Integer, Integer> stageLevels = new java.util.HashMap<>();
    List<Integer> storeys = List.of();
    public int flatNumber;
    public transient int stageHeadroom;
    public transient int stageCramped;
    public int floorTiles;
    public boolean lowCeiling;
    public final List<BlockPos> beds = new ArrayList<>();
    public final List<BlockPos> containers = new ArrayList<>();
    public final List<BlockPos> domesticContainers = new ArrayList<>();
    public final List<BlockPos> workstations = new ArrayList<>();
    private transient long lastFarmSurvey = Long.MIN_VALUE;
    public final List<BlockPos> seats = new ArrayList<>();
    private transient AABB aabbCache;
    private transient Object aabbOf;
    public transient boolean shopBusy;
    public transient long shopChestRetryAt;
    public transient Set<BlockPos> penCells;
    private transient Set<BlockPos> emblemFloor = Set.of();
    public transient BoundingBox penBox;
    public transient long penFoundAt = -4611686018427387904L;
    public transient BlockPos penMiddle;
    private transient BlockPos centreCache;
    private transient BoundingBox centreOf;
    private transient BlockPos frontCache;
    private transient BlockPos altarCache;
    private transient @Nullable BlockPos lecternCache;
    private transient @Nullable Direction congregationFacing;

    public Building(
            BuildingType buildingType,
            BlockPos framePos,
            BlockPos doorPos,
            Direction doorFacing,
            BoundingBox bounds,
            boolean enclosed) {
        this.type = buildingType;
        this.venuePolicy = new VenuePolicy(buildingType);
        resetAnimalSettings();
        this.framePos = framePos;
        this.doorPos = doorPos;
        this.doorFacing = doorFacing;
        this.bounds = bounds;
        this.enclosed = enclosed;
    }

    public boolean contains(BlockPos pos) {
        return this.bounds.isInside(pos)
                && (this.markedAreas.isEmpty()
                        || this.markedAreas.stream().anyMatch(area -> area.isInside(pos)));
    }

    public boolean manual() {
        return !this.markedAreas.isEmpty();
    }

    public List<BoundingBox> areas() {
        return this.manual() ? this.markedAreas : List.of(this.bounds);
    }

    public List<Entrance> entrances() {
        return this.manual()
                ? this.markedEntrances
                : List.of(new Entrance(this.doorPos, this.doorFacing));
    }

    public boolean ownsPointsAt(BlockPos pos) {
        if (!this.contains(pos)) return false;
        // The rectangular envelope of an irregular pen includes neighbouring yards. Only the
        // surveyed floor, fixtures below it and the space immediately above it belong to this
        // emblem.
        if (emblemPen()
                && !emblemFloor.contains(pos)
                && !emblemFloor.contains(pos.above())
                && !emblemFloor.contains(pos.below())) return false;
        return this.excludedAreas.stream().noneMatch(area -> area.isInside(pos));
    }

    boolean emblemPen() {
        return !this.enclosed && !this.manual() && Husbandry.managed(this.type);
    }

    public void surveyedPen(Set<BlockPos> floor, BoundingBox box, long now) {
        this.emblemFloor = floor;
        this.bounds = box;
        this.penCells = floor.isEmpty() ? null : floor;
        this.penBox = floor.isEmpty() ? null : box;
        this.penFoundAt = now;
        BlockPos middle = box.getCenter();
        this.penMiddle =
                floor.stream()
                        .min(java.util.Comparator.comparingDouble(p -> p.distSqr(middle)))
                        .orElse(null);
        this.beds.removeIf(p -> !ownsPointsAt(p));
        this.workstations.removeIf(p -> !ownsPointsAt(p));
        this.containers.removeIf(p -> !ownsPointsAt(p));
        this.domesticContainers.removeIf(p -> !ownsPointsAt(p));
        this.seats.removeIf(p -> !ownsPointsAt(p));
        this.forgetFront();
    }

    /**
     * A marked field can start on either the soil or the crop. Only soil gets the one-block
     * allowance.
     */
    public boolean ownsFarmBed(BlockPos soil) {
        if (type != BuildingType.FARM) return false;
        BlockPos crop = soil.above();
        if (!contains(soil) && !(manual() && contains(crop))) return false;
        for (BoundingBox excluded : excludedAreas) {
            if (excluded.isInside(soil) || excluded.isInside(crop)) return false;
        }
        return true;
    }

    /** Resolve overlapping legacy emblems and crops on the boundary of two stacked fields. */
    public boolean ownsFarmBed(Village village, BlockPos soil) {
        if (!ownsFarmBed(soil) || village.buildings.get(framePos.asLong()) != this) return false;
        for (Building other : village.buildingsAt(soil)) {
            if (other == this || !other.ownsFarmBed(soil)) continue;
            if (other.manual() != manual()) {
                if (other.manual()) return false;
            } else if (other.contains(soil) != contains(soil)) {
                if (other.contains(soil)) return false;
            } else {
                int order = Double.compare(other.framePos.distSqr(soil), framePos.distSqr(soil));
                if (order < 0 || order == 0 && other.framePos.asLong() < framePos.asLong())
                    return false;
            }
        }
        return true;
    }

    /**
     * Old saves may have an empty or partial vanilla-only index. Rebuild once with the live block
     * registry.
     */
    public List<BlockPos> farmBeds(ServerLevel level) {
        if (type != BuildingType.FARM) return List.of();
        long now = level.getGameTime();
        if (stageBeds == null
                && (lastFarmSurvey == Long.MIN_VALUE
                        || scanY == Integer.MIN_VALUE
                        || workstations.isEmpty() && now - lastFarmSurvey >= 200)
                && BuildingScanner.contentsLoaded(level, this)) {
            BuildingScanner.refreshFully(level, this);
        }
        return workstations;
    }

    void surveyedFarm(ServerLevel level) {
        lastFarmSurvey = level.getGameTime();
    }

    public void rememberFarmBed(BlockPos soil) {
        if (!ownsFarmBed(soil)) return;
        if (!workstations.contains(soil)) workstations.add(soil.immutable());
        if (stageWorkstations != null && !stageWorkstations.contains(soil))
            stageWorkstations.add(soil.immutable());
    }

    void excludePointsIn(List<BoundingBox> areas) {
        if (this.excludedAreas.equals(areas)) return;
        this.excludedAreas = List.copyOf(areas);
        this.scanY = Integer.MIN_VALUE;
        this.stageBeds = null;
    }

    public void mark(List<BoundingBox> areas, List<Entrance> entrances) {
        this.markedAreas = List.copyOf(areas);
        this.markedEntrances = List.copyOf(entrances);
    }

    public AABB aabb() {
        if (this.aabbCache == null || this.aabbOf != this.bounds) {
            this.aabbOf = this.bounds;
            this.aabbCache =
                    new AABB(
                            this.bounds.minX(),
                            this.bounds.minY(),
                            this.bounds.minZ(),
                            this.bounds.maxX() + 1,
                            this.bounds.maxY() + 1,
                            this.bounds.maxZ() + 1);
        }

        return this.aabbCache;
    }

    public BlockPos center() {
        if (this.centreCache == null || this.centreOf != this.bounds) {
            this.centreOf = this.bounds;
            this.centreCache = this.bounds.getCenter();
        }

        return this.centreCache;
    }

    public BlockPos insidePos() {
        return this.doorPos.relative(this.doorFacing.getOpposite());
    }

    public BlockPos frontPos() {
        if (this.frontCache != null) {
            return this.frontCache;
        }

        int count =
                this.doorPos.getX() - this.bounds.minX() > this.bounds.maxX() - this.doorPos.getX()
                        ? this.bounds.minX() + 1
                        : this.bounds.maxX() - 1;
        int quantity =
                this.doorPos.getZ() - this.bounds.minZ() > this.bounds.maxZ() - this.doorPos.getZ()
                        ? this.bounds.minZ() + 1
                        : this.bounds.maxZ() - 1;
        if (this.bounds.getXSpan() >= this.bounds.getZSpan()) {
            quantity = this.doorPos.getZ();
        } else {
            count = this.doorPos.getX();
        }

        this.frontCache = new BlockPos(count, this.doorPos.getY(), quantity);
        return this.frontCache;
    }

    public BlockPos frontPos(Level level) {
        if (this.altarCache != null) {
            return this.altarCache;
        }

        BlockPos pos = null;

        for (BlockPos position : this.workstations) {
            if (level.isLoaded(position) && level.getBlockState(position).is(Blocks.LECTERN)) {
                pos = position;
                break;
            }
        }

        Direction congregationFacing = null;
        BlockPos pos2 = null;
        if (!this.seats.isEmpty()) {
            int[] counts = new int[4];
            long time = 0L;
            long timestamp = 0L;
            long time2 = 0L;
            int total = 0;

            for (BlockPos pos3 : this.seats) {
                if (level.isLoaded(pos3)) {
                    BlockState blockState = level.getBlockState(pos3);
                    if (blockState.hasProperty(HorizontalDirectionalBlock.FACING)) {
                        Direction opposite =
                                blockState
                                        .getValue(HorizontalDirectionalBlock.FACING)
                                        .getOpposite();
                        counts[opposite.get2DDataValue()]++;
                        time += pos3.getX();
                        timestamp += pos3.getY();
                        time2 += pos3.getZ();
                        total++;
                    }
                }
            }

            if (total > 0) {
                int total2 = 0;

                for (int index = 1; index < 4; index++) {
                    if (counts[index] > counts[total2]) {
                        total2 = index;
                    }
                }

                if (counts[total2] > 0) {
                    congregationFacing = Direction.from2DDataValue(total2);
                    pos2 =
                            new BlockPos(
                                    (int) (time / total),
                                    (int) (timestamp / total),
                                    (int) (time2 / total));
                }
            }
        }

        if (pos != null) {
            this.lecternCache = pos.immutable();
            BlockPos pos4 =
                    congregationFacing == null
                            ? pos.relative(this.doorFacing)
                            : pos.relative(congregationFacing.getOpposite());
            this.altarCache = this.contains(pos4) && standable(level, pos4) ? pos4 : pos.above();
            this.congregationFacing = congregationFacing;
            return this.altarCache;
        }

        if (congregationFacing == null) {
            this.altarCache = this.frontPos();
            return this.altarCache;
        }

        BlockPos altarCache = pos2;

        for (int index2 = 0; index2 < 24; index2++) {
            BlockPos position2 = altarCache.relative(congregationFacing);
            if (!this.contains(position2) || !passable(level, position2)) {
                break;
            }

            altarCache = position2;
        }

        this.altarCache = altarCache;
        return this.altarCache;
    }

    public BlockPos pulpitPos(Level level) {
        BlockPos pos = this.frontPos(level);
        BlockPos lecternCache = this.lecternCache;
        if (lecternCache == null) {
            return pos;
        }

        Direction congregationFacing = this.congregationFacing;
        if (congregationFacing == null) {
            int amount = lecternCache.getX() - pos.getX();
            int amount2 = lecternCache.getZ() - pos.getZ();
            if (amount == 0 && amount2 == 0) {
                return pos;
            }

            congregationFacing = Direction.getNearest(amount, 0.0F, amount2);
        }

        BlockPos position = lecternCache.relative(congregationFacing);
        return this.contains(position) && standable(level, position) ? position : pos;
    }

    public @Nullable BlockPos lecternPos(Level level) {
        this.frontPos(level);
        return this.lecternCache;
    }

    public static boolean standable(Level level, BlockPos pos) {
        if (passable(level, pos) && passable(level, pos.above())) {
            BlockPos position = pos.below();
            return level.getBlockState(position).isFaceSturdy(level, position, Direction.UP);
        } else {
            return false;
        }
    }

    private static boolean passable(Level level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    public void forgetFront() {
        this.frontCache = null;
        this.altarCache = null;
        this.lecternCache = null;
        this.congregationFacing = null;
    }

    public BlockPos outsidePos() {
        return this.doorPos.relative(this.doorFacing);
    }

    public int bedCount() {
        return (int) this.beds.stream().distinct().count();
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", this.type.key());
        if (helpDay >= 0) tag.putLong("HelpDay", helpDay);
        if (type == BuildingType.HOSPITAL) tag.put("Clinic", clinic.save());
        if (flatNumber > 0) tag.putInt("flatNumber", flatNumber);
        if (!storeys.isEmpty()) tag.putIntArray("storeys", storeys);
        if (!stallSpots.isEmpty())
            tag.putLongArray(
                    "stallSpots", stallSpots.stream().mapToLong(BlockPos::asLong).toArray());
        if (!waypoints.isEmpty())
            tag.putLongArray(
                    "routeHints", waypoints.stream().mapToLong(BlockPos::asLong).toArray());
        if (type.isVenue()) {
            tag.put("Tavern", tavern.save());
            tag.put("VenuePolicy", venuePolicy.save());
        }
        if (!customName.isEmpty()) tag.putString("villageName", customName);
        if (type == BuildingType.ORCHARD && !pickedTrees.isEmpty()) {
            tag.putLong("harvestDay", harvestDay);
            tag.putLongArray(
                    "pickedTrees", pickedTrees.stream().mapToLong(Long::longValue).toArray());
        }
        if (type == BuildingType.FARM) tag.put("agriculture", agriculture.save());
        if (animalLimit > 0) {
            tag.putBoolean("animalTypePending", animalTypePending);
            if (animalTypePending) tag.putBoolean("animalSurveyed", animalSurveyed);
            tag.putInt("animalLimit", animalLimit);
            tag.putInt("animalReserve", animalReserve);
            tag.putLong("HerdLastSale", lastLivestockSale);
            tag.putLong("SurplusSince", surplusSince);
            tag.putLong("LivestockDay", livestockExportDay);
            tag.putInt("LivestockExports", livestockExports);
            tag.putBoolean("breedAnimals", breedAnimals);
            tag.putBoolean("buyAnimals", buyAnimals);
            tag.putBoolean("sellAnimals", sellAnimals);
            tag.putBoolean("produceMilk", produceMilk);
            var ids = new net.minecraft.nbt.ListTag();
            herd.forEach(id -> ids.add(NbtUtils.createUUID(id)));
            tag.put("herd", ids);
        }
        tag.put("frame", NbtUtils.writeBlockPos(this.framePos));
        tag.put("door", NbtUtils.writeBlockPos(this.doorPos));
        tag.putInt("facing", this.doorFacing.get3DDataValue());
        tag.putIntArray(
                "bounds",
                new int[] {
                    this.bounds.minX(),
                    this.bounds.minY(),
                    this.bounds.minZ(),
                    this.bounds.maxX(),
                    this.bounds.maxY(),
                    this.bounds.maxZ()
                });
        tag.putBoolean("enclosed", this.enclosed);
        if (hiringEquipment != null) tag.putBoolean("HiringEquipment", hiringEquipment);
        tag.putLongArray("beds", this.beds.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putLongArray(
                "containers", this.containers.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putLongArray(
                "domesticContainers",
                this.domesticContainers.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putLongArray(
                "workstations", this.workstations.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putLongArray("seats", this.seats.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putInt("floorTiles", this.floorTiles);
        tag.putBoolean("lowCeiling", this.lowCeiling);
        if (this.manual()) {
            tag.put("markedAreas", BuildingZones.saveAreas(this.markedAreas));
            tag.put("entrances", BuildingZones.saveEntrances(this.markedEntrances));
            writeLabels(tag, "areaNames", areaNames);
            writeLabels(tag, "doorNames", doorNames);
        }
        if (type == BuildingType.LIBRARY) tag.put("Library", library.save());
        return tag;
    }

    public static Building load(CompoundTag tag) {
        boolean legacy = "pasture".equals(tag.getString("type"));
        BuildingType buildingType =
                legacy ? BuildingType.COWSHED : BuildingType.byKey(tag.getString("type"));
        if (buildingType == null) {
            return null;
        }

        BlockPos position = NbtUtils.readBlockPos(tag, "frame").orElse(BlockPos.ZERO);
        BlockPos pos2 = NbtUtils.readBlockPos(tag, "door").orElse(BlockPos.ZERO);
        Direction direction = Direction.from3DDataValue(tag.getInt("facing"));
        int[] bounds = tag.getIntArray("bounds");
        BoundingBox bounds2 =
                bounds.length == 6
                        ? new BoundingBox(
                                bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5])
                        : new BoundingBox(pos2);
        Building building =
                new Building(
                        buildingType,
                        position,
                        pos2,
                        direction,
                        bounds2,
                        tag.getBoolean("enclosed"));
        if (tag.contains("HiringEquipment"))
            building.hiringEquipment = tag.getBoolean("HiringEquipment");
        building.rename(tag.getString("villageName"));
        building.flatNumber = Math.max(0, tag.getInt("flatNumber"));
        if (tag.contains("HelpDay")) building.helpDay = tag.getLong("HelpDay");
        if (building.type == BuildingType.HOSPITAL) building.clinic.load(tag.getCompound("Clinic"));
        building.storeys = java.util.Arrays.stream(tag.getIntArray("storeys")).boxed().toList();
        if (building.type == BuildingType.TOWN_SQUARE || building.type == BuildingType.GRAVEYARD) {
            java.util.Arrays.stream(tag.getLongArray("stallSpots"))
                    .limit(MAX_STALL_SPOTS)
                    .distinct()
                    .mapToObj(BlockPos::of)
                    .forEach(building.stallSpots::add);
        }
        building.waypoints =
                java.util.Arrays.stream(tag.getLongArray("routeHints"))
                        .limit(32)
                        .mapToObj(BlockPos::of)
                        .toList();
        building.animalSurveyed = tag.getBoolean("animalSurveyed");
        building.animalTypePending = legacy || tag.getBoolean("animalTypePending");
        if (building.type == BuildingType.ORCHARD && tag.contains("harvestDay")) {
            building.harvestDay = tag.getLong("harvestDay");
            for (long pos : tag.getLongArray("pickedTrees")) building.pickedTrees.add(pos);
        }
        if (building.type.isVenue()) {
            building.tavern.load(tag.getCompound("Tavern"));
            building.venuePolicy.load(tag.getCompound("VenuePolicy"));
        }
        if (building.type == BuildingType.FARM)
            building.agriculture.load(tag.getCompound("agriculture"));
        if (building.type == BuildingType.LIBRARY)
            building.library.load(tag.getCompound("Library"));
        if (building.animalLimit > 0 && tag.contains("animalLimit")) {
            building.setAnimalLimits(tag.getInt("animalLimit"), tag.getInt("animalReserve"));
            if (tag.contains("LivestockDay")) {
                building.lastLivestockSale = tag.getLong("HerdLastSale");
                building.surplusSince = tag.getLong("SurplusSince");
                building.livestockExportDay = tag.getLong("LivestockDay");
                building.livestockExports = Math.max(0, tag.getInt("LivestockExports"));
            }
            building.breedAnimals = tag.getBoolean("breedAnimals");
            building.buyAnimals = tag.getBoolean("buyAnimals");
            building.sellAnimals = tag.getBoolean("sellAnimals");
            building.produceMilk = tag.getBoolean("produceMilk");
            var ids = tag.getList("herd", net.minecraft.nbt.Tag.TAG_INT_ARRAY);
            for (int i = 0; i < ids.size(); i++) {
                if (ids.getIntArray(i).length == 4)
                    building.herd.add(NbtUtils.loadUUID(ids.get(i)));
            }
        }
        if (tag.contains("markedAreas")) {
            building.mark(
                    BuildingZones.loadAreas(
                            tag.getList("markedAreas", net.minecraft.nbt.Tag.TAG_INT_ARRAY)),
                    BuildingZones.loadEntrances(tag.getList("entrances", Tag.TAG_COMPOUND)));
            building.setSurveyLabels(
                    tag.getList("areaNames", Tag.TAG_STRING).stream()
                            .map(Tag::getAsString)
                            .toList(),
                    tag.getList("doorNames", Tag.TAG_STRING).stream()
                            .map(Tag::getAsString)
                            .toList());
        }

        for (long time : tag.getLongArray("beds")) {
            building.beds.add(BlockPos.of(time));
        }

        for (long timestamp : tag.getLongArray("containers")) {
            building.containers.add(BlockPos.of(timestamp));
        }

        for (long packed : tag.getLongArray("domesticContainers"))
            building.domesticContainers.add(BlockPos.of(packed));
        for (long time2 : tag.getLongArray("workstations")) {
            building.workstations.add(BlockPos.of(time2));
        }

        for (long time3 : tag.getLongArray("seats")) {
            building.seats.add(BlockPos.of(time3));
        }

        building.floorTiles = tag.getInt("floorTiles");
        building.lowCeiling = tag.getBoolean("lowCeiling");
        return building;
    }
}
