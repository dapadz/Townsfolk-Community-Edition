package com.eli.townsfolk.village.family;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingLevels;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class ApartmentGameTests {
    private static Building room(
            GameTestHelper h,
            Village v,
            BuildingType type,
            int x,
            int y,
            int z,
            int w,
            int height,
            int d) {
        BlockPos at = h.absolutePos(new BlockPos(x, y, z));
        var zone = BoundingBox.fromCorners(at, at.offset(w - 1, height - 1, d - 1));
        var door = new Building.Entrance(at, Direction.WEST);
        var b = new Building(type, at, at, door.facing(), zone, true);
        b.mark(List.of(zone), List.of(door));
        v.buildings.put(at.asLong(), b);
        return b;
    }

    @GameTest(template = "service_test", batch = "apartment_ownership")
    public static void nineStackedHomesSurviveGroupingAndReload(GameTestHelper h) {
        var v = new Village(UUID.randomUUID(), "Flats", h.absolutePos(new BlockPos(0, 2, 0)));
        List<UUID> owners = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            int y = 2 + 3 * (i / 3), x = 2 + 4 * (i % 3);
            var b = room(h, v, BuildingType.HOUSE_MEDIUM, x, y, 5, 4, 3, 7);
            b.rename("Flat " + i);
            b.beds.add(b.framePos.offset(1, 0, 1));
            b.beds.add(b.framePos.offset(2, 0, 1));
            b.containers.add(b.framePos.offset(2, 0, 3));
            UUID id = UUID.randomUUID();
            v.assignHome(id, b, b.beds.getFirst());
            owners.add(id);
        }
        var a = room(h, v, BuildingType.BAKERY, 3, 2, 2, 3, 2, 2);
        var b = room(h, v, BuildingType.BAKERY, 9, 2, 2, 3, 2, 2);
        var shell = room(h, v, BuildingType.APARTMENT_BLOCK, 1, 1, 1, 14, 11, 13);
        shell.mark(
                shell.areas(),
                List.of(2, 6, 10).stream()
                        .map(
                                x ->
                                        new Building.Entrance(
                                                h.absolutePos(new BlockPos(x, 2, 1)),
                                                Direction.NORTH))
                        .toList());
        shell.waypoints = List.of(h.absolutePos(new BlockPos(6, 2, 4)));
        BuildingZones.refreshOwnership(v);
        var copy = Village.load(v.save());
        var block = copy.buildings.get(shell.framePos.asLong());
        h.assertTrue(
                block.waypoints.equals(shell.waypoints) && block.entrances().size() == 3,
                "Missing entrances or hints");
        h.assertTrue(BuildingLevels.levels(copy, block).size() == 3, "Incorrect floor count");
        h.assertTrue(
                copy.apartments.stream().map(bld -> bld.flatNumber).distinct().count() == 9
                        && copy.apartments.stream()
                                .allMatch(
                                        unit ->
                                                unit.flatNumber > 0
                                                        && unit.flatNumber
                                                                == v.buildings.get(
                                                                                unit.framePos
                                                                                        .asLong())
                                                                        .flatNumber),
                "Flat numbers changed after reload");
        h.assertTrue(
                copy.apartments.size() == 9
                        && copy.buildings.get(a.framePos.asLong()).complex == block
                        && copy.buildings.get(b.framePos.asLong()).complex == block,
                "Independent occupants of the same structure lost");
        for (int i = 0; i < owners.size(); i++) {
            var owner = owners.get(i);
            var home = copy.homeOf(owner);
            h.assertTrue(
                    home != null
                            && home.complex == block
                            && home.customName().equals("Flat " + i)
                            && home.ownsPointsAt(home.framePos.offset(2, 0, 3))
                            && !block.ownsPointsAt(copy.bedOf(owner)),
                    "Wrong flat after reload");
            h.assertTrue(
                    !copy.canOccupyUnit(home, List.of(UUID.randomUUID())),
                    "Stranger could take private bed");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "apartment_transfer")
    public static void nestedSurveyPreservesPhysicalBed(GameTestHelper h) {
        var s = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_LARGE);
        s.home.mark(List.of(s.home.bounds), s.home.entrances());
        s.bed(6);
        var resident = s.person(Profession.UNEMPLOYED, false);
        var bed = s.home.beds.getFirst();
        s.v.assignHome(resident.getUUID(), s.home, bed);
        resident.setHomeBed(bed);
        h.assertTrue(
                BuildingZones.check(
                                h.getLevel(),
                                s.v,
                                BuildingType.APARTMENT_BLOCK,
                                s.home.framePos.asLong(),
                                s.home.areas(),
                                s.home.entrances())
                        == BuildingZones.Failure.OCCUPIED,
                "Converted occupied house without keeping its flat");
        BlockPos door = h.absolutePos(new BlockPos(5, 2, 6));
        var flat =
                BuildingZones.register(
                                h.getLevel(),
                                s.v,
                                BuildingType.HOUSE_MEDIUM,
                                null,
                                List.of(BoundingBox.fromCorners(door, door.offset(3, 2, 3))),
                                List.of(new Building.Entrance(door, Direction.WEST)))
                        .building();
        h.assertTrue(flat != null, "Could not survey nested flat");
        s.v.validateBeds(h.getLevel(), Set.of(resident.getUUID()), 1L);
        h.assertTrue(
                bed.equals(resident.getHomeBed()) && s.v.homeOf(resident.getUUID()) == flat,
                "Intact bed was revoked");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "apartment_entrances")
    public static void wrongWingCannotUsePrivateFlatAsCorridor(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_MEDIUM);
        scene.v.buildings.clear();
        var shell = room(h, scene.v, BuildingType.APARTMENT_BLOCK, 2, 1, 2, 10, 5, 10);
        var near = new Building.Entrance(h.absolutePos(new BlockPos(3, 2, 2)), Direction.NORTH);
        var far = new Building.Entrance(h.absolutePos(new BlockPos(10, 2, 2)), Direction.NORTH);
        shell.mark(shell.areas(), List.of(near, far));
        // No physical barrier. A shorter route through another household is still forbidden.
        var privateHome = room(h, scene.v, BuildingType.HOUSE_MEDIUM, 5, 1, 2, 2, 5, 10);
        var destination = room(h, scene.v, BuildingType.HOUSE_MEDIUM, 8, 1, 6, 4, 5, 6);
        BuildingZones.refreshOwnership(scene.v);
        scene.v.invalidateCaches();
        var person = scene.person(Profession.UNEMPLOYED, false);
        var start = near.outside();
        person.moveTo(start.getX() + .5, start.getY(), start.getZ() + .5, 0, 0);
        person.setOnGround(true);
        var nav = (RoadPathNavigation) person.getNavigation();
        var path = nav.planInteraction(Set.of(destination.framePos.offset(1, 1, 2)));
        h.assertTrue(path != null && path.canReach(), "No route via second entrance");
        boolean correctWing = false;
        for (int i = 0; i < path.getNodeCount(); i++) {
            var point = path.getNode(i).asBlockPos();
            h.assertTrue(!privateHome.contains(point), "Route cuts through a neighbour's home");
            if (point.equals(far.inside())) correctWing = true;
        }
        h.assertTrue(correctWing, "Failed to choose the reachable wing");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "apartment_landing")
    public static void emptyFloorAndDecorativeStairMarkers(GameTestHelper h) {
        var v = new Village(UUID.randomUUID(), "Floor test", h.absolutePos(new BlockPos(0, 2, 0)));
        var shell = room(h, v, BuildingType.APARTMENT_BLOCK, 2, 2, 2, 8, 9, 8);
        for (int x = 3; x < 9; x++)
            for (int z = 3; z < 9; z++) h.setBlock(new BlockPos(x, 5, z), Blocks.STONE);
        shell.waypoints =
                List.of(
                        h.absolutePos(new BlockPos(4, 4, 4)),
                        h.absolutePos(new BlockPos(4, 5, 4)),
                        h.absolutePos(new BlockPos(4, 9, 4)));
        BuildingScanner.refreshFully(h.getLevel(), shell);
        int y = shell.doorPos.getY();
        h.assertTrue(
                BuildingLevels.levels(v, shell).equals(List.of(y, y + 4)),
                "Missing upper floor or phantom waypoint floor");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "apartment_stairs", timeoutTicks = 280)
    public static void residentWalksUpTheStairsAcrossLandingAndBack(GameTestHelper h) {
        var s = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_MEDIUM);
        s.v.buildings.clear();
        var shell = room(h, s.v, BuildingType.APARTMENT_BLOCK, 2, 1, 1, 11, 7, 11);
        shell.mark(
                shell.areas(),
                List.of(
                        new Building.Entrance(
                                h.absolutePos(new BlockPos(2, 2, 5)), Direction.WEST)));
        var flat = room(h, s.v, BuildingType.HOUSE_MEDIUM, 7, 5, 6, 5, 3, 5);
        for (int x = 7; x < 12; x++)
            for (int z = 3; z < 11; z++) h.setBlock(new BlockPos(x, 4, z), Blocks.STONE);
        for (int i = 0; i < 3; i++)
            h.setBlock(
                    new BlockPos(4 + i, 2 + i, 5),
                    Blocks.OAK_STAIRS
                            .defaultBlockState()
                            .setValue(StairBlock.FACING, Direction.EAST));
        var dest = new BlockPos(10, 5, 9);
        h.setBlock(dest, Blocks.BARREL);
        shell.waypoints = List.of(h.absolutePos(new BlockPos(7, 5, 5)));
        BuildingZones.refreshOwnership(s.v);
        s.v.invalidateCaches();
        var person = s.person(Profession.UNEMPLOYED, false);
        var origin = h.absolutePos(new BlockPos(1, 2, 5));
        person.moveTo(origin.getX() + .5, origin.getY(), origin.getZ() + .5, 0, 0);
        person.setOnGround(true);
        person.setNoAi(false);
        person.goalSelector.removeAllGoals(g -> true);
        person.targetSelector.removeAllGoals(g -> true);
        var nav = (RoadPathNavigation) person.getNavigation();
        var target = h.absolutePos(dest);
        boolean[] returning = {false};
        h.runAtTickTime(
                5,
                () -> {
                    var path = NavigationTargets.interactionPath(person, target, flat, 2.2);
                    h.assertTrue(
                            path != null && nav.followInteraction(path, .85),
                            "No path through stairs");
                    boolean landing = false;
                    for (int i = 0; i < path.getNodeCount(); i++)
                        if (path.getNode(i).asBlockPos().equals(shell.waypoints.getFirst()))
                            landing = true;
                    h.assertTrue(landing, "Missing surveyed landing");
                });
        h.onEachTick(
                () -> {
                    if (!returning[0]
                            && NavigationTargets.atInteraction(person, target, flat, 2.2)) {
                        var back = nav.planInteraction(Set.of(origin));
                        h.assertTrue(
                                back != null && nav.followInteraction(back, .85),
                                "No route downstairs");
                        returning[0] = true;
                    } else if (returning[0] && origin.closerToCenterThan(person.position(), 1.1))
                        s.finish();
                });
    }
}
