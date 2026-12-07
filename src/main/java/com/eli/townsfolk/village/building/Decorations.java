package com.eli.townsfolk.village.building;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.block.PosterBlock;
import com.eli.townsfolk.block.TradeSignBlock;
import com.eli.townsfolk.block.WashingLineBlock;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.Direction.Plane;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

/** Finds usable display positions around walls and doors while keeping entrances clear. */
public final class Decorations {
    private Decorations() {}

    public static List<Decorations.Spot> wallSpots(
            ServerLevel level, Building building, int count) {
        ArrayList<Spot> spots = new ArrayList<>();
        if (building.bounds != null && building.doorPos != null) {
            BoundingBox bounds = building.bounds;
            int amount = building.doorPos.getY() + 2;
            if (amount > bounds.maxY()) {
                amount = bounds.maxY();
            }

            if (amount < building.doorPos.getY() + 1) {
                amount = building.doorPos.getY() + 1;
            }

            for (Direction direction : Plane.HORIZONTAL) {
                int quantity =
                        switch (direction) {
                            case NORTH -> bounds.minZ();
                            case SOUTH -> bounds.maxZ();
                            case WEST -> bounds.minX();
                            default -> bounds.maxX();
                        };
                int count2 = direction.getAxis() == Axis.Z ? bounds.minX() : bounds.minZ();
                int count3 = direction.getAxis() == Axis.Z ? bounds.maxX() : bounds.maxZ();

                for (int index = count2; index <= count3; index++) {
                    BlockPos pos =
                            direction.getAxis() == Axis.Z
                                    ? new BlockPos(index, amount, quantity)
                                    : new BlockPos(quantity, amount, index);
                    BlockPos position = pos.relative(direction);
                    if (level.isLoaded(pos)
                            && level.isLoaded(position)
                            && !building.contains(position)) {
                        BlockState blockState = level.getBlockState(pos);
                        if (blockState.isFaceSturdy(level, pos, direction)
                                && !isDoorway(level, pos)
                                && !isDoorway(level, position)
                                && !isDoorway(level, pos.above())
                                && !isDoorway(level, pos.below())
                                && level.getBlockState(position).isAir()
                                && (!level.getBlockState(position.below(2)).isAir()
                                        || !level.getBlockState(position.below(3)).isAir())
                                && level.getBlockState(position.below()).canBeReplaced()
                                && (level.getBlockState(position.above()).canBeReplaced()
                                        || level.getBlockState(position.above())
                                                .isFaceSturdy(
                                                        level, position.above(), direction))) {
                            spots.add(new Decorations.Spot(pos, position, direction));
                            if (spots.size() >= count * 4) {
                                return spots;
                            }
                        }
                    }
                }
            }

            return spots;
        } else {
            return spots;
        }
    }

    private static boolean isDoorway(ServerLevel level, BlockPos pos) {
        BlockState blockState = level.getBlockState(pos);
        return blockState.getBlock() instanceof DoorBlock
                || blockState.is(Blocks.LADDER)
                || blockState.getBlock() instanceof TrapDoorBlock;
    }

    // A marked room may end at the inside of a wall or include the porch.
    // In both cases the entrance, not the envelope of all rooms, defines the facade.
    private static List<Spot> doorSpots(Building building) {
        if (building.doorPos == null || building.doorFacing == null) return List.of();
        var spots = new ArrayList<Spot>();
        for (var entry : building.entrances()) {
            Direction out = entry.facing();
            if (!building.manual()
                    && building.contains(entry.outside())
                    && !building.contains(entry.inside())) out = out.getOpposite();
            for (Direction side : new Direction[] {out.getClockWise(), out.getCounterClockWise()}) {
                BlockPos wall = entry.pos().above().relative(side);
                spots.add(new Spot(wall, wall.relative(out), out));
            }
        }
        return spots;
    }

    public static Decorations.@Nullable Spot overTheDoor(ServerLevel level, Building building) {
        for (var spot : doorSpots(building)) {
            if (level.isLoaded(spot.wall())
                    && level.isLoaded(spot.hang())
                    && level.getBlockState(spot.wall()).isFaceSturdy(level, spot.wall(), spot.out())
                    && !isDoorway(level, spot.wall())
                    && level.getBlockState(spot.hang()).isAir()
                    && !isDoorway(level, spot.hang().below())) return spot;
        }
        return null;
    }

    private static boolean isHome(BuildingType buildingType) {
        return buildingType == BuildingType.HOUSE_SMALL
                || buildingType == BuildingType.HOUSE_MEDIUM
                || buildingType == BuildingType.HOUSE_LARGE;
    }

    public static boolean hangWashingLine(ServerLevel level, Village village, Random random) {
        ArrayList<Building> list = new ArrayList<>();

        for (Building building : village.buildings.values()) {
            if (isHome(building.type)
                    && building.enclosed
                    && lineFor(level, village, building) == null) {
                list.add(building);
            }
        }

        if (list.isEmpty()) {
            return false;
        }

        Building site = list.get(random.nextInt(list.size()));
        var spots = wallSpots(level, site, 2);
        if (spots.isEmpty()) {
            return false;
        }

        Decorations.Spot spot = spots.get(random.nextInt(spots.size()));
        BlockState state =
                ModBlocks.WASHING_LINE
                        .get()
                        .defaultBlockState()
                        .setValue(HorizontalDirectionalBlock.FACING, spot.out())
                        .setValue(WashingLineBlock.HUNG, Boolean.FALSE);
        if (!state.canSurvive(level, spot.hang())) {
            return false;
        }

        level.setBlock(spot.hang(), state, 3);
        village.washingLines.add(spot.hang().asLong());
        return true;
    }

    public static @Nullable BlockPos lineFor(
            ServerLevel level, Village village, Building building) {
        for (Long value : village.washingLines) {
            BlockPos pos = BlockPos.of(value);
            if (building.aabb()
                    .inflate(2.0)
                    .contains(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) {
                if (!level.isLoaded(pos)) {
                    return pos;
                }

                if (level.getBlockState(pos).getBlock() instanceof WashingLineBlock) {
                    return pos;
                }
            }
        }

        return null;
    }

    public static List<BlockPos> washingLines(ServerLevel level, Village village) {
        ArrayList<BlockPos> list = new ArrayList<>();
        var iterator = village.washingLines.iterator();

        while (iterator.hasNext()) {
            BlockPos pos = BlockPos.of(iterator.next());
            if (level.isLoaded(pos)) {
                if (!(level.getBlockState(pos).getBlock() instanceof WashingLineBlock)) {
                    iterator.remove();
                } else {
                    list.add(pos);
                }
            }
        }

        return list;
    }

    public static int setWashing(ServerLevel level, Village village, boolean enabled) {
        int total = 0;

        for (BlockPos pos : washingLines(level, village)) {
            BlockState blockState = level.getBlockState(pos);
            if (blockState.getValue(WashingLineBlock.HUNG) != enabled) {
                WashingLineBlock.setHung(level, pos, enabled);
                total++;
            }
        }

        village.washingIn = !enabled;
        return total;
    }

    private static List<BlockPos> doorstepSpots(ServerLevel level, Building building) {
        ArrayList<BlockPos> list = new ArrayList<>();
        if (building.doorPos != null && building.doorFacing != null) {
            Direction doorFacing = building.doorFacing;
            if (building.contains(building.doorPos.relative(doorFacing))) {
                doorFacing = doorFacing.getOpposite();
            }

            BlockPos position = building.doorPos.relative(doorFacing);

            for (Direction direction :
                    new Direction[] {doorFacing.getClockWise(), doorFacing.getCounterClockWise()}) {
                BlockPos position2 = position.relative(direction, 2);

                for (int index = 0; index >= -1; index--) {
                    BlockPos position3 = position2.offset(0, index, 0);
                    if (level.isLoaded(position3) && !building.contains(position3)) {
                        BlockPos position4 = position3.below();
                        if (level.getBlockState(position4)
                                        .isFaceSturdy(level, position4, Direction.UP)
                                && !isDoorway(level, position3)) {
                            list.add(position3);
                            break;
                        }
                    }
                }
            }

            return list;
        } else {
            return list;
        }
    }

    private static List<BlockPos> freeDoorstepSpots(ServerLevel level, Building building) {
        ArrayList<BlockPos> list = new ArrayList<>();

        for (BlockPos pos : doorstepSpots(level, building)) {
            if (level.getBlockState(pos).isAir()) {
                list.add(pos);
            }
        }

        return list;
    }

    private static boolean hasProp(ServerLevel level, Building building) {
        for (BlockPos pos : doorstepSpots(level, building)) {
            BlockState blockState = level.getBlockState(pos);
            if (!blockState.isAir()) {
                if (blockState.is(Blocks.LANTERN)
                        || blockState.getBlock() instanceof FlowerPotBlock) {
                    return true;
                }

                Block block = yardProp(building.type);
                if (block != null && blockState.is(block)) {
                    return true;
                }
            }
        }

        return doorstepSpots(level, building).isEmpty();
    }

    public static boolean hangALantern(ServerLevel level, Village village, Random random) {
        ArrayList<Building> list = new ArrayList<>();

        for (Building building : village.buildings.values()) {
            if (building.doorPos != null
                    && wantsLantern(building.type)
                    && !hasProp(level, building)) {
                list.add(building);
            }
        }

        if (list.isEmpty()) {
            return false;
        }

        Building site = list.get(random.nextInt(list.size()));
        var posList = freeDoorstepSpots(level, site);
        if (posList.isEmpty()) {
            return false;
        }

        BlockPos pos = posList.get(random.nextInt(posList.size()));
        BlockState state = Blocks.LANTERN.defaultBlockState();
        BlockPos position = pos.above();
        if (level.getBlockState(position).isFaceSturdy(level, position, Direction.DOWN)) {
            state = state.setValue(LanternBlock.HANGING, Boolean.TRUE);
        }

        if (!state.canSurvive(level, pos)) {
            return false;
        }

        level.setBlock(pos, state, 3);
        return true;
    }

    private static boolean wantsLantern(BuildingType buildingType) {
        return switch (buildingType) {
            case TAVERN, TOWN_HALL, CHURCH, BARRACKS, GUARD_POST, JAIL, FORGE -> true;
            default -> false;
        };
    }

    public static boolean dressAYard(ServerLevel level, Village village, Random random) {
        ArrayList<Building> list = new ArrayList<>();

        for (Building building : village.buildings.values()) {
            if (building.doorPos != null
                    && yardProp(building.type) != null
                    && !hasProp(level, building)) {
                list.add(building);
            }
        }

        if (list.isEmpty()) {
            return false;
        }

        Building site = list.get(random.nextInt(list.size()));
        Block block = yardProp(site.type);
        var posList = freeDoorstepSpots(level, site);
        if (!posList.isEmpty() && block != null) {
            BlockPos pos = posList.get(random.nextInt(posList.size()));
            BlockState state = block.defaultBlockState();
            if (!state.canSurvive(level, pos)) {
                return false;
            }

            level.setBlock(pos, state, 3);
            return true;
        } else {
            return false;
        }
    }

    private static @Nullable Block yardProp(BuildingType buildingType) {
        return switch (buildingType) {
            case COWSHED, SHEEPFOLD, PIGSTY, GOAT_PEN, RABBITRY, STABLE -> Blocks.HAY_BLOCK;
            case DOCK -> Blocks.BARREL;
            case FARM -> Blocks.COMPOSTER;
            case LUMBERYARD -> Blocks.CRAFTING_TABLE;
            case KITCHEN -> Blocks.CAULDRON;
            default -> null;
        };
    }

    public static int signFor(BuildingType buildingType) {
        return switch (buildingType) {
            case TAVERN, PUB, WINE_HOUSE, FAMILY_INN, INN, WINERY, BREWERY -> 0;
            case HERBALIST_HUT, HOSPITAL -> 6;
            case TOWN_HALL, STORAGE -> 4;
            case CHURCH -> 11;
            default -> 7;
            case FORGE, ARMORER_SHOP, TOOL_WORKSHOP -> 2;
            case COWSHED, SHEEPFOLD, PIGSTY, GOAT_PEN, RABBITRY -> 10;
            case STABLE, COURIER_YARD, PET_PASTURE -> 9;
            case DOCK -> 8;
            case LUMBERYARD, MINE -> 2;
            case KITCHEN, BAKERY, MILL -> 1;
            case BUTCHERY -> 3;
            case LIBRARY, SCHOOL -> 5;
        };
    }

    private static boolean wantsSign(BuildingType buildingType) {
        return switch (buildingType) {
            case PUB,
                    WINE_HOUSE,
                    FAMILY_INN,
                    INN,
                    GENERAL_STORE,
                    JEWELRY_SHOP,
                    BAKERY,
                    HERBALIST_HUT,
                    HOSPITAL,
                    WINERY,
                    BREWERY,
                    TOOL_WORKSHOP,
                    ARMORER_SHOP,
                    TAILOR_SHOP,
                    MILL,
                    TAVERN,
                    TOWN_HALL,
                    CHURCH,
                    FORGE,
                    COWSHED,
                    SHEEPFOLD,
                    PIGSTY,
                    GOAT_PEN,
                    RABBITRY,
                    STABLE,
                    COURIER_YARD,
                    DOCK,
                    KITCHEN,
                    BUTCHERY,
                    LIBRARY,
                    SCHOOL,
                    STORAGE,
                    PET_PASTURE,
                    WORKSHOP ->
                    true;
            default -> false;
        };
    }

    public static @Nullable Building signSite(Village village, BlockPos pos, int trade) {
        Building nearest = null;
        double best = 36.0;
        for (var building : village.buildings.values()) {
            if (!wantsSign(building.type)
                    || building.doorPos == null
                    || building.doorFacing == null
                    || trade >= 0 && signFor(building.type) != trade) continue;
            for (var entry : building.entrances()) {
                double distance = entry.pos().distSqr(pos);
                if (distance <= best) {
                    nearest = building;
                    best = distance;
                }
            }
        }
        return nearest;
    }

    public static boolean hasTradeSign(ServerLevel level, Building building) {
        for (var spot : doorSpots(building))
            if (level.isLoaded(spot.hang())
                    && level.getBlockState(spot.hang()).getBlock() instanceof TradeSignBlock)
                return true;
        return false;
    }

    public static boolean hangTradeSign(ServerLevel level, Village village, Random random) {
        ArrayList<Building> list = new ArrayList<>();

        for (Building building : village.buildings.values()) {
            if (wantsSign(building.type)
                    && building.doorPos != null
                    && !hasTradeSign(level, building)) {
                Decorations.Spot spot = overTheDoor(level, building);
                if (spot != null) {
                    list.add(building);
                }
            }
        }

        if (list.isEmpty()) {
            return false;
        }

        Building site = list.get(random.nextInt(list.size()));
        Decorations.Spot spot2 = overTheDoor(level, site);
        return spot2 == null
                ? false
                : TradeSignBlock.hang(level, spot2.hang(), spot2.out(), signFor(site.type));
    }

    public static int putUpPosters(
            ServerLevel level, Village village, int count, long time, Random random, int quantity) {
        takeDownPosters(level, village);
        BlockPos pos = village.gatheringPoint(level, Calendar.Gathering.BELL);
        if (pos == null) {
            pos = village.center();
        }

        ArrayList<Building> buildings = new ArrayList<>(village.buildings.values());
        BlockPos position = pos;
        buildings.sort(
                (building, site) ->
                        Double.compare(
                                building.center().distSqr(position),
                                site.center().distSqr(position)));
        int total = 0;

        for (Building building2 : buildings) {
            if (total >= quantity || building2.center().distSqr(position) > 1600.0) {
                break;
            }

            var spots = wallSpots(level, building2, 1);
            Spot spot =
                    spots.isEmpty()
                            ? overTheDoor(level, building2)
                            : spots.get(random.nextInt(spots.size()));
            if (spot != null) {
                int art =
                        total == 0
                                ? count
                                : random.nextBoolean() ? PosterBlock.NOTICE : PosterBlock.LOST;
                if (PosterBlock.paste(level, spot.hang(), spot.out(), art)) {
                    village.posters.add(spot.hang().asLong());
                    total++;
                }
            }
        }

        if (total > 0) {
            village.posterDay = time;
        }

        return total;
    }

    public static void takeDownPosters(ServerLevel level, Village village) {
        HashSet<Long> set = new HashSet<>();

        for (Long value : village.posters) {
            BlockPos pos = BlockPos.of(value);
            if (!level.isLoaded(pos)) {
                set.add(value);
            } else {
                PosterBlock.strip(level, pos);
            }
        }

        village.posters.clear();
        village.posters.addAll(set);
        if (village.posters.isEmpty()) {
            village.posterDay = -1L;
        }
    }

    public record Spot(BlockPos wall, BlockPos hang, Direction out) {}
}
