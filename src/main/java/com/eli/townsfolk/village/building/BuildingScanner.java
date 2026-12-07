package com.eli.townsfolk.village.building;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.block.SchoolDeskBlock;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.item.EmblemItem;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.AnimalCare;
import com.eli.townsfolk.village.farming.AnimalEnclosure;
import com.eli.townsfolk.village.farming.FarmPlots;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.Orchard;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.food.KitchenRecipes;
import com.eli.townsfolk.village.hospitality.VenueInterior;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

/** Discovers building bounds and service points from loaded blocks around an emblem. */
public final class BuildingScanner {
    public static boolean contentsLoaded(ServerLevel level, BoundingBox bounds) {
        for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++)
            for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++)
                if (!level.hasChunk(x, z)) return false;
        return true;
    }

    public static boolean contentsLoaded(ServerLevel level, Building building) {
        return building.areas().stream().allMatch(area -> contentsLoaded(level, area));
    }

    private static final int MAX_FILL = 3500;
    private static final int MAX_H = 20;
    private static final int MAX_V = 12;
    private static final int BLOCK_BUDGET = 12000;

    private BuildingScanner() {}

    public static @Nullable BuildingType emblemOf(ItemFrame itemFrame) {
        return itemFrame.getItem().getItem() instanceof EmblemItem emblemItem
                ? emblemItem.type
                : null;
    }

    public static @Nullable BlockPos findDoorUnderFrame(ServerLevel level, ItemFrame itemFrame) {
        BlockPos position =
                itemFrame.blockPosition().relative(itemFrame.getDirection().getOpposite());
        BlockPos pos = null;
        double bestDistance = Double.MAX_VALUE;

        for (int index = -2; index <= 2; index++) {
            for (int index2 = -2; index2 <= 2; index2++) {
                for (int index3 = 1; index3 >= -3; index3--) {
                    BlockPos position2 = position.offset(index, index3, index2);
                    if (!LoadedChunks.contains(level, position2)) continue;
                    BlockState blockState = level.getBlockState(position2);
                    if (blockState.getBlock() instanceof DoorBlock) {
                        BlockPos pos2 =
                                blockState.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER
                                        ? position2.below()
                                        : position2;
                        double offset = index * index + index2 * index2 + Math.abs(index3) * 0.25;
                        if (offset < bestDistance) {
                            bestDistance = offset;
                            pos = pos2.immutable();
                        }
                    }
                }
            }
        }

        return pos;
    }

    private static BlockPos anchorUnderFrame(ServerLevel level, ItemFrame itemFrame) {
        BlockPos position = itemFrame.blockPosition();

        for (int index = 0; index < 8; index++) {
            BlockPos position2 = position.below();
            if (!level.getBlockState(position2).getCollisionShape(level, position2).isEmpty()) {
                return position.immutable();
            }

            position = position2;
        }

        return position.immutable();
    }

    public static @Nullable Building scan(ServerLevel level, ItemFrame itemFrame) {
        BuildingType buildingType = emblemOf(itemFrame);
        if (buildingType == null) {
            return null;
        }

        Direction direction = itemFrame.getDirection();
        if (Husbandry.managed(buildingType)) {
            BlockPos frame = itemFrame.blockPosition();
            Building pen =
                    new Building(
                            buildingType, frame, frame, direction, new BoundingBox(frame), false);
            refreshFully(level, pen);
            return pen;
        }
        BlockPos pos = findDoorUnderFrame(level, itemFrame);
        Building building;
        if (buildingType.enclosed) {
            if (pos == null) {
                return null;
            }

            BlockState blockState = level.getBlockState(pos);
            Direction value = blockState.getValue(DoorBlock.FACING);
            if (direction.getAxis() != value.getAxis()) {
                direction = value;
            }

            var posList =
                    floodFill(
                            level,
                            pos.relative(direction.getOpposite()),
                            pos,
                            buildingType == BuildingType.JAIL);
            if (posList == null) {
                posList =
                        floodFill(
                                level,
                                pos.relative(direction),
                                pos,
                                buildingType == BuildingType.JAIL);
                if (posList != null) direction = direction.getOpposite();
            }

            if (posList != null && !posList.isEmpty()) {
                BoundingBox bounds = BoundingBox.encapsulatingPositions(posList).orElseThrow();

                bounds = bounds.inflatedBy(1);
                building =
                        new Building(
                                buildingType,
                                itemFrame.blockPosition(),
                                pos,
                                direction,
                                bounds,
                                true);
            } else {
                int count = Math.max(6, Math.min(buildingType.radius, 12));
                BoundingBox bounds2 =
                        new BoundingBox(
                                pos.getX() - count,
                                pos.getY() - 2,
                                pos.getZ() - count,
                                pos.getX() + count,
                                pos.getY() + 6,
                                pos.getZ() + count);
                building =
                        new Building(
                                buildingType,
                                itemFrame.blockPosition(),
                                pos,
                                direction,
                                bounds2,
                                false);
            }
        } else {
            BlockPos pos2 = pos != null ? pos : anchorUnderFrame(level, itemFrame);
            int radius = buildingType.radius;
            BoundingBox bounds3 =
                    new BoundingBox(
                            pos2.getX() - radius,
                            pos2.getY() - 6,
                            pos2.getZ() - radius,
                            pos2.getX() + radius,
                            pos2.getY() + 8,
                            pos2.getZ() + radius);
            building =
                    new Building(
                            buildingType,
                            itemFrame.blockPosition(),
                            pos2,
                            direction,
                            bounds3,
                            false);
        }

        refreshFully(level, building);
        return building;
    }

    public static void refreshFully(ServerLevel level, Building building) {
        building.scanY = Integer.MIN_VALUE;

        for (int index = 0; index < 64; index++) {
            refreshContents(level, building);
            if (building.stageBeds == null) {
                return;
            }
        }
    }

    /**
     * Resolve legacy emblem pastures before inspecting their animal species. Manual zones keep
     * their exact areas.
     */
    public static boolean prepareAnimalZone(ServerLevel level, Building b) {
        if (!b.emblemPen()) return true;
        if (!LoadedChunks.contains(level, b.framePos)) return false;
        return AnimalEnclosure.discover(level, b);
    }

    public static boolean needsWorkstations(BuildingType buildingType) {
        return switch (buildingType) {
            case BATHHOUSE,
                    FARM,
                    MINE,
                    LUMBERYARD,
                    COWSHED,
                    SHEEPFOLD,
                    PIGSTY,
                    GOAT_PEN,
                    RABBITRY,
                    PET_PASTURE,
                    CHEESE_DAIRY,
                    DOCK,
                    KITCHEN,
                    GUARD_KITCHEN,
                    FORGE,
                    ARMOURY,
                    SCHOOL,
                    LIBRARY,
                    TAVERN,
                    PUB,
                    WINE_HOUSE,
                    FAMILY_INN,
                    INN,
                    COURT,
                    TOWN_HALL,
                    BUTCHERY,
                    CHURCH,
                    WORKSHOP ->
                    true;
            case COURIER_YARD,
                    BAKERY,
                    WINERY,
                    ORCHARD,
                    BREWERY,
                    FLOWER_GARDEN,
                    HOSPITAL,
                    HERBALIST_HUT,
                    APIARY,
                    TAILOR_SHOP,
                    MILL,
                    JEWELRY_SHOP,
                    GENERAL_STORE,
                    BANK,
                    VINEYARD,
                    FIRE_STATION,
                    HUNTER_HUT,
                    STABLE,
                    JAIL,
                    CHICKEN_COOP,
                    TOOL_WORKSHOP,
                    ARMORER_SHOP ->
                    true;
            default -> false;
        };
    }

    public static void refreshContents(ServerLevel level, Building building) {
        if ((building.scanY == Integer.MIN_VALUE || building.stageBeds == null)
                && !prepareAnimalZone(level, building)) {
            building.stageBeds = null;
            building.scanY = Integer.MIN_VALUE;
            return;
        }
        var areas = building.areas();
        if (!contentsLoaded(level, building)) {
            building.stageBeds = null;
            building.scanY = Integer.MIN_VALUE;
            return;
        }
        if (BuildingZones.volume(areas) <= 200000L) {
            boolean needsWorkstations2 = needsWorkstations(building.type);
            if (building.scanY == Integer.MIN_VALUE || building.stageBeds == null) {
                building.scanArea = 0;
                building.scanY = areas.getFirst().minY();
                building.stageBeds = new ArrayList<>();
                building.stageContainers = new ArrayList<>();
                building.stageWorkstations = new ArrayList<>();
                building.stageComposters = new ArrayList<>();
                building.stageSeats = new ArrayList<>();
                building.stageFloor = 0;
                building.stageLevels.clear();
                building.stageHeadroom = 0;
                building.stageCramped = 0;
            }

            BoundingBox bounds = areas.get(building.scanArea);
            int count = Math.max(1, bounds.getXSpan() * bounds.getZSpan());
            int quantity = Math.max(1, 12000 / count);
            int count2 = Math.min(bounds.maxY(), building.scanY + quantity - 1);
            boolean enclosed = building.type.enclosed;

            for (BlockPos pos :
                    BlockPos.betweenClosed(
                            bounds.minX(),
                            building.scanY,
                            bounds.minZ(),
                            bounds.maxX(),
                            count2,
                            bounds.maxZ())) {
                if (!building.ownsPointsAt(pos)
                        || scannedInPreviousArea(areas, building.scanArea, pos)) {
                    continue;
                }
                if (building.type == BuildingType.FARM
                        && building.manual()
                        && pos.getY() == bounds.minY()
                        && pos.getY() > level.getMinBuildHeight()) {
                    // Do not widen the building or index other points outside its selected areas.
                    BlockPos soil = pos.below();
                    if (!building.contains(soil)
                            && building.ownsFarmBed(soil)
                            && farmBed(level, building, soil)) {
                        building.stageWorkstations.add(soil.immutable());
                    }
                }
                BlockState blockState = level.getBlockState(pos);
                if (enclosed && isFloorTile(level, pos)) {
                    building.stageFloor++;
                    if (pos.getY() < bounds.maxY()
                            && blockState.isAir()
                            && level.getBlockState(pos.below())
                                    .isFaceSturdy(
                                            level, pos.below(), net.minecraft.core.Direction.UP)) {
                        building.stageLevels.merge(pos.getY(), 1, Integer::sum);
                    }
                    if (level.getBlockState(pos.above(2))
                            .getCollisionShape(level, pos.above(2))
                            .isEmpty()) {
                        building.stageHeadroom++;
                    } else {
                        building.stageCramped++;
                    }
                }

                if (!blockState.isAir()) {
                    if (building.type == BuildingType.FARM && blockState.is(Blocks.COMPOSTER)) {
                        building.stageComposters.add(pos.immutable());
                    } else if (blockState.getBlock() instanceof BedBlock) {
                        if (blockState.getValue(BedBlock.PART) == BedPart.HEAD) {
                            building.stageBeds.add(pos.immutable());
                        }
                    } else if (SitGoal.isSeat(blockState)
                            || blockState.getBlock() instanceof SchoolDeskBlock) {
                        building.stageSeats.add(pos.immutable());
                    } else if (needsWorkstations2
                            && (building.type == BuildingType.FARM
                                    ? building.ownsFarmBed(pos) && farmBed(level, building, pos)
                                    : isWorkstationFor(building.type, blockState, level, pos))) {
                        building.stageWorkstations.add(pos.immutable());
                    }
                    // Some counters contain their own working inventory. Count both roles
                    // independently.
                    if (blockState.is(TownsfolkTags.VILLAGE_STORAGE)
                            && (Shops.isShopType(building.type)
                                    || Village.isFamilyHome(building.type)
                                    || ProfessionBuildings.hasSupplies(building.type)
                                    || building.type == BuildingType.STORAGE
                                    || building.type == BuildingType.BARRACKS
                                    || building.type == BuildingType.GUARD_POST
                                    || building.type == BuildingType.TOWN_HALL
                                    || building.type == BuildingType.KITCHEN
                                    || building.type == BuildingType.FORGE
                                    || building.type == BuildingType.ARMOURY
                                    || building.type.isVenue()
                                    || building.type == BuildingType.CHURCH
                                    || building.type == BuildingType.LIBRARY
                                    || building.type == BuildingType.SCHOOL
                                    || building.type == BuildingType.BUTCHERY
                                    || building.type == BuildingType.WORKSHOP)) {
                        if (level.getBlockEntity(pos) instanceof Container) {
                            building.stageContainers.add(pos.immutable());
                        }
                    }
                }
            }

            building.scanY = count2 + 1;
            if (building.scanY > bounds.maxY()) {
                if (++building.scanArea < areas.size()) {
                    building.scanY = areas.get(building.scanArea).minY();
                    return;
                }
                if ((building.type.isVenue() || building.type == BuildingType.BATHHOUSE)
                        && building.enclosed) {
                    VenueInterior.invalidate(building);
                    var interior = VenueInterior.floor(level, building);
                    if (building.type.hasLodging())
                        building.stageBeds.removeIf(p -> !interior.contains(p));
                    building.stageSeats.removeIf(p -> !interior.contains(p));
                }
                building.beds.clear();
                building.beds.addAll(building.stageBeds);
                building.containers.clear();
                building.containers.addAll(building.stageContainers);
                HouseholdStorage.partition(level, building);
                building.workstations.clear();
                if (building.type == BuildingType.FARM) {
                    building.workstations.addAll(
                            new java.util.LinkedHashSet<>(building.stageWorkstations));
                    building.composters.clear();
                    building.composters.addAll(building.stageComposters);
                    building.surveyedFarm(level);
                } else {
                    building.workstations.addAll(building.stageWorkstations);
                }
                building.seats.clear();
                building.seats.addAll(building.stageSeats);
                building.forgetFront();
                building.floorTiles = building.stageFloor;
                building.storeys =
                        building.stageLevels.entrySet().stream()
                                .filter(e -> e.getValue() >= 4)
                                .map(java.util.Map.Entry::getKey)
                                .sorted()
                                .toList();
                building.lowCeiling =
                        enclosed
                                && building.stageFloor > 0
                                && building.stageCramped > building.stageHeadroom;
                building.stageBeds = null;
                building.stageContainers = null;
                building.stageWorkstations = null;
                building.stageComposters = null;
                building.stageSeats = null;
            }
        }
    }

    private static boolean scannedInPreviousArea(
            java.util.List<BoundingBox> areas, int index, BlockPos position) {
        for (int i = 0; i < index; i++) if (areas.get(i).isInside(position)) return true;
        return false;
    }

    private static boolean isFloorTile(ServerLevel level, BlockPos pos) {
        BlockState blockState = level.getBlockState(pos.below());
        if (blockState.getCollisionShape(level, pos.below()).isEmpty()) {
            return false;
        }

        BlockState blockState2 = level.getBlockState(pos);
        return blockState2.getCollisionShape(level, pos).isEmpty()
                ? level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()
                : blockState2.getBlock() instanceof BedBlock
                        || blockState2.hasBlockEntity()
                        || SitGoal.isSeat(blockState2)
                        || blockState2.getBlock() instanceof SchoolDeskBlock;
    }

    private static boolean farmBed(ServerLevel level, Building farm, BlockPos soil) {
        return FarmPlots.bed(level, soil) || AgriculturalFields.paddy(level, farm, soil);
    }

    private static boolean isWorkstationFor(
            BuildingType buildingType, BlockState state, ServerLevel level, BlockPos pos) {
        return switch (buildingType) {
            case HOSPITAL ->
                    state.is(Blocks.BREWING_STAND)
                            || state.is(Blocks.LECTERN)
                            || state.is(Blocks.CRAFTING_TABLE)
                            || state.is(Blocks.CARTOGRAPHY_TABLE);
            case HERBALIST_HUT ->
                    state.is(Blocks.BREWING_STAND)
                            || state.is(Blocks.CAULDRON)
                            || state.is(Blocks.WATER_CAULDRON);
            case APIARY -> state.is(Blocks.BEEHIVE) || state.is(Blocks.BEE_NEST);
            case TAILOR_SHOP -> state.is(Blocks.LOOM);
            case MILL ->
                    state.is(ModBlocks.MILLSTONE.get())
                            || state.is(Blocks.FURNACE)
                            || state.is(Blocks.SMOKER);
            case JEWELRY_SHOP, GENERAL_STORE -> ProfessionBuildings.shopCounter(state);
            case BANK -> state.is(Blocks.LECTERN);
            case BAKERY -> state.is(Blocks.FURNACE) || state.is(Blocks.SMOKER);
            case ORCHARD -> Orchard.fruiting(state);
            case WINERY -> DrinkProduction.wineStation(state);
            case BREWERY ->
                    FarmPlots.soil(state)
                            || DrinkProduction.beerStation(state)
                            || DrinkProduction.beerAuxiliary(state)
                            || state.is(Blocks.WATER) && state.getFluidState().isSource();
            case FLOWER_GARDEN ->
                    FarmPlots.soil(state)
                            || state.is(Blocks.CRAFTING_TABLE)
                            || state.is(BlockTags.SMALL_FLOWERS)
                            || state.is(TownsfolkTags.FLOWER_DISPLAYS);
            case VINEYARD ->
                    DrinkProduction.vine(state)
                            || DrinkProduction.wineStation(state)
                            || DrinkProduction.vineSoil(state);
            case BATHHOUSE ->
                    state.is(Blocks.WATER_CAULDRON)
                            || state.is(Blocks.WATER) && state.getFluidState().isSource();
            case FIRE_STATION ->
                    state.getFluidState().is(FluidTags.WATER) && state.getFluidState().isSource();
            case HUNTER_HUT -> state.is(Blocks.HAY_BLOCK) || state.is(Blocks.CRAFTING_TABLE);
            case JAIL -> state.is(ModBlocks.JAIL_DOOR.get());
            case LUMBERYARD -> state.is(Blocks.CRAFTING_TABLE) || state.is(Blocks.STONECUTTER);
            case CHEESE_DAIRY -> state.is(Blocks.CAULDRON) || state.is(Blocks.WATER_CAULDRON);
            case COWSHED,
                    SHEEPFOLD,
                    PIGSTY,
                    GOAT_PEN,
                    RABBITRY,
                    CHICKEN_COOP,
                    STABLE,
                    PET_PASTURE ->
                    AnimalCare.station(state)
                            || state.is(Blocks.HAY_BLOCK)
                            || state.is(Blocks.COMPOSTER);
            default -> false;
            case MINE ->
                    state.is(BlockTags.BASE_STONE_OVERWORLD)
                            || state.is(BlockTags.STONE_ORE_REPLACEABLES);
            case DOCK ->
                    state.getFluidState().is(FluidTags.WATER) && state.getFluidState().isSource();
            case KITCHEN, GUARD_KITCHEN ->
                    KitchenRecipes.station(state)
                            || state.is(Blocks.FURNACE)
                            || state.is(Blocks.SMOKER)
                            || state.is(BlockTags.CAMPFIRES);
            case FORGE ->
                    state.is(Blocks.FURNACE)
                            || state.is(Blocks.BLAST_FURNACE)
                            || state.is(BlockTags.ANVIL);
            case TOOL_WORKSHOP, ARMORER_SHOP, ARMOURY ->
                    state.is(BlockTags.ANVIL)
                            || state.is(Blocks.CRAFTING_TABLE)
                            || state.is(Blocks.SMITHING_TABLE)
                            || state.is(Blocks.GRINDSTONE);
            case SCHOOL, LIBRARY ->
                    state.is(Blocks.LECTERN)
                            || state.is(Blocks.BOOKSHELF)
                            || state.is(Blocks.ENCHANTING_TABLE)
                            || state.is(Blocks.CHISELED_BOOKSHELF);
            case COURT -> state.is(Blocks.LECTERN);
            case TAVERN, PUB, WINE_HOUSE, FAMILY_INN, INN ->
                    state.is(Blocks.NOTE_BLOCK)
                            || state.is(Blocks.JUKEBOX)
                            || state.is(Blocks.BREWING_STAND)
                            || state.is(Blocks.CAULDRON)
                            || state.is(Blocks.SMOKER)
                            || state.is(Blocks.CRAFTING_TABLE);
            case TOWN_HALL -> state.is(Blocks.BELL) || state.is(Blocks.LECTERN);
            case BUTCHERY ->
                    state.is(Blocks.SMOKER)
                            || state.is(Blocks.CAULDRON)
                            || state.is(Blocks.CRAFTING_TABLE);
            case CHURCH ->
                    state.is(BlockTags.CANDLES)
                            || state.is(Blocks.LECTERN)
                            || state.is(Blocks.BELL)
                            || state.is(Blocks.ENCHANTING_TABLE)
                            || state.is(BlockTags.CANDLE_CAKES);
            case WORKSHOP ->
                    state.is(Blocks.LOOM)
                            || state.is(Blocks.CRAFTING_TABLE)
                            || state.is(Blocks.CAULDRON)
                            || state.is(Blocks.CARTOGRAPHY_TABLE)
                            || state.is(Blocks.COMPOSTER);
        };
    }

    private static @Nullable Set<BlockPos> floodFill(
            ServerLevel level, BlockPos pos, BlockPos position, boolean includeCells) {
        if (!isPassable(level, pos)) {
            return null;
        }

        HashSet<BlockPos> set = new HashSet<>();
        ArrayDeque<BlockPos> arrayDeque = new ArrayDeque<>();
        arrayDeque.add(pos);
        set.add(pos);
        BlockPos position2 = position.above();

        while (!arrayDeque.isEmpty()) {
            BlockPos pos2 = arrayDeque.poll();

            for (Direction direction : Direction.values()) {
                BlockPos position3 = pos2.relative(direction);
                if (!set.contains(position3)
                        && !position3.equals(position)
                        && !position3.equals(position2)) {
                    if (Math.abs(position3.getX() - pos.getX()) > 20
                            || Math.abs(position3.getZ() - pos.getZ()) > 20
                            || Math.abs(position3.getY() - pos.getY()) > 12) {
                        return null;
                    }

                    if (isPassable(level, position3)
                            || includeCells
                                    && level.getBlockState(position3)
                                            .is(ModBlocks.JAIL_DOOR.get())) {
                        set.add(position3);
                        if (set.size() > 3500) {
                            return null;
                        }

                        arrayDeque.add(position3);
                    }
                }
            }
        }

        return set;
    }

    private static boolean isPassable(ServerLevel level, BlockPos pos) {
        if (!LoadedChunks.contains(level, pos)) return false;
        BlockState blockState = level.getBlockState(pos);
        if (blockState.isAir()) {
            return true;
        } else if (blockState.getBlock() instanceof DoorBlock) {
            return false;
        } else if (blockState.is(BlockTags.TRAPDOORS) || blockState.is(BlockTags.FENCE_GATES)) {
            return false;
        } else {
            return !blockState.getFluidState().isEmpty()
                    ? false
                    : blockState.is(BlockTags.WOOL_CARPETS)
                            || blockState.getCollisionShape(level, pos).isEmpty();
        }
    }
}
