package com.eli.townsfolk.gametest;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.farming.FarmerWorkGoal;
import com.eli.townsfolk.entity.ai.guard.GuardPatrolGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.RoadNodeEvaluator;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.WorkState;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageTravelGameTests {
    private static void street(GameTestHelper h) {
        for (int x = 0; x <= 12; x++)
            for (int z = 0; z <= 12; z++) {
                boolean road = (z == 2 && x >= 2 && x <= 10) || (x == 10 && z >= 2 && z <= 10);
                for (int y = 2; y <= 5; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                h.setBlock(new BlockPos(x, 1, z), road ? Blocks.DIRT_PATH : Blocks.STONE);
            }
    }

    private static TownsfolkEntity pedestrian(GameTestHelper h) {
        var f = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        var from = h.absolutePos(new BlockPos(2, 2, 2));
        f.setNoAi(true);
        f.moveTo(from.getX() + .5, from.getY() - .0625, from.getZ() + .5, 0, 0);
        f.setOnGround(true);
        h.getLevel().addFreshEntity(f);
        return f;
    }

    @GameTest(template = "service_test", batch = "street_rush")
    public static void fiftyWalkersUseConnectedDirtPathAndCanBypassAGap(GameTestHelper h) {
        street(h);
        BlockPos target = h.absolutePos(new BlockPos(10, 2, 10));
        for (int i = 0; i < 50; i++) {
            var f = pedestrian(h);
            var path = NavigationTargets.path(f, target);
            h.assertTrue(
                    path != null && path.canReach() && path.getTarget().equals(target),
                    "Simple commute was deferred or incomplete for resident " + i);
            for (int j = 0; j < path.getNodeCount(); j++) {
                h.assertTrue(
                        RoadNodeEvaluator.isRoad(h.getLevel(), path.getNode(j).asBlockPos()),
                        "Cut across the field while a connected dirt road was available");
            }
            f.discard();
        }
        h.setBlock(new BlockPos(5, 1, 2), Blocks.STONE);
        h.setBlock(new BlockPos(6, 1, 2), Blocks.STONE);
        var f = pedestrian(h);
        var mixed = NavigationTargets.path(f, target);
        h.assertTrue(
                mixed != null && mixed.canReach() && mixed.getTarget().equals(target),
                "A missing stretch of road prevented access");
        f.discard();
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "street_detour")
    public static void followsRoadFromPorchWhenStartingDeepInside(GameTestHelper h) {
        street(h);
        for (int x = 2; x <= 10; x++)
            for (int z = 2; z <= 11; z++) {
                boolean road = x == 2 && z >= 8 || z == 11 || x == 10;
                h.setBlock(new BlockPos(x, 1, z), road ? Blocks.DIRT_PATH : Blocks.GRASS_BLOCK);
            }
        var door = h.absolutePos(new BlockPos(2, 2, 7));
        var village = new Village(UUID.randomUUID(), "Porch", door);
        var site =
                new Building(
                        BuildingType.INN,
                        door,
                        door,
                        Direction.SOUTH,
                        BoundingBox.fromCorners(door.offset(-1, -1, -6), door.offset(1, 3, 0)),
                        true);
        village.buildings.put(door.asLong(), site);
        VillageSavedData.get(h.getLevel()).villages.put(village.id, village);
        var f = pedestrian(h);
        f.setPos(f.getX(), f.getY() + .0625, f.getZ());
        f.setVillageId(village.id);
        var path = NavigationTargets.path(f, h.absolutePos(new BlockPos(10, 2, 2)));
        h.assertTrue(path != null && path.canReach(), "Could not reach the road from the inn");
        boolean roundedCorner = false;
        for (int j = 0; j < path.getNodeCount(); j++) {
            var pos = path.getNode(j).asBlockPos().subtract(h.absolutePos(BlockPos.ZERO));
            if (pos.getX() >= 8 && pos.getZ() == 11) roundedCorner = true;
        }
        h.assertTrue(
                roundedCorner,
                "Took a shortcut across the grass instead of following the connected road");
        f.discard();
        VillageSavedData.get(h.getLevel()).villages.remove(village.id);
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "counter_walk", timeoutTicks = 450)
    public static void reachesStorageAroundKitchenCounter(GameTestHelper h) {
        street(h);
        for (int z = 0; z < 10; z++) {
            h.setBlock(new BlockPos(5, 2, z), z % 2 == 0 ? Blocks.FURNACE : Blocks.CRAFTING_TABLE);
        }
        h.setBlock(new BlockPos(8, 2, 2), Blocks.CHEST);
        var target = h.absolutePos(new BlockPos(8, 2, 2));
        var f = pedestrian(h);
        var path = NavigationTargets.interactionPath(f, target, null, 1.65);
        h.assertTrue(path != null && path.canReach(), "No path around the counter");
        boolean usedAisle = false;
        for (int i = 0; i < path.getNodeCount(); i++) {
            var pos = path.getNode(i).asBlockPos().subtract(h.absolutePos(BlockPos.ZERO));
            h.assertTrue(pos.getY() == 2, "Route climbed onto kitchen equipment at " + pos);
            if (pos.getX() == 5 && pos.getZ() >= 10) usedAisle = true;
        }
        h.assertTrue(usedAisle, "Did not find the aisle");
        f.goalSelector.removeAllGoals(g -> true);
        f.setNoAi(false);
        ((RoadPathNavigation) f.getNavigation()).followInteraction(path, .62);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        NavigationTargets.atInteraction(f, target, null, 1.65),
                                        "Did not finish walking around the counter at "
                                                + f.position()))
                .thenExecute(f::discard)
                .thenSucceed();
    }

    @GameTest(template = "service_test", batch = "counter_walk")
    public static void dinerStepsBackIntoAisle(GameTestHelper h) {
        street(h);
        h.setBlock(new BlockPos(3, 2, 2), ModBlocks.CHAIR.get());
        h.setBlock(new BlockPos(4, 2, 2), Blocks.CRAFTING_TABLE);
        h.setBlock(new BlockPos(3, 2, 1), Blocks.FURNACE);
        h.setBlock(new BlockPos(3, 2, 3), Blocks.BARREL);
        var f = pedestrian(h);
        var chair = h.absolutePos(new BlockPos(3, 2, 2));
        h.assertTrue(
                SitGoal.settle(f, chair, TownsfolkEntity.Action.SIT), "Could not take the seat");
        h.runAfterDelay(
                3,
                () -> {
                    SitGoal.standUp(f);
                    h.assertTrue(
                            f.position()
                                            .distanceToSqr(
                                                    chair.getX() - .5,
                                                    chair.getY() - .0625,
                                                    chair.getZ() + .5)
                                    < .02,
                            "Did not dismount onto the path at the side of the table "
                                    + f.position());
                    f.discard();
                    h.succeed();
                });
    }

    @GameTest(template = "service_test", batch = "street_cliff")
    public static void avoidTwoBlockDropAndUseSideOfObstructedEntrance(GameTestHelper h) {
        street(h);
        var f = pedestrian(h);
        var nav = (RoadPathNavigation) f.getNavigation();
        var platform = h.absolutePos(new BlockPos(5, 4, 5));
        h.setBlock(new BlockPos(5, 2, 5), Blocks.STONE);
        h.setBlock(new BlockPos(5, 3, 5), Blocks.STONE);
        f.moveTo(platform.getX() + .5, platform.getY(), platform.getZ() + .5, 0, 0);
        f.setOnGround(true);
        h.assertTrue(
                nav.planInteraction(Set.of(platform.east().below(2))) == null,
                "Walked off a two-block ledge");
        f.discard();
        f = pedestrian(h);
        var door = h.absolutePos(new BlockPos(6, 2, 7));
        var room =
                new Building(
                        BuildingType.KITCHEN,
                        door,
                        door,
                        Direction.WEST,
                        BoundingBox.fromCorners(door.offset(0, -1, -2), door.offset(4, 3, 2)),
                        true);
        h.setBlock(new BlockPos(7, 2, 7), Blocks.STONE);
        h.setBlock(new BlockPos(7, 3, 7), Blocks.STONE);
        var path = NavigationTargets.buildingPath(f, room);
        h.assertTrue(
                path != null
                        && path.canReach()
                        && room.contains(path.getTarget())
                        && !room.insidePos().equals(path.getTarget()),
                "One obstructed entrance tile blocked the whole workplace");
        f.discard();
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "street_jobs")
    public static void ripeCropNeedsNoSeedsAndFarmPathsSurvive(GameTestHelper h) {
        street(h);
        var anchor = h.absolutePos(new BlockPos(4, 2, 2));
        var village = new Village(UUID.randomUUID(), "Crops", anchor);
        VillageSavedData.get(h.getLevel()).villages.put(village.id, village);
        var farm =
                new Building(
                        BuildingType.FARM,
                        anchor,
                        anchor,
                        Direction.WEST,
                        BoundingBox.fromCorners(anchor.offset(-2, -1, -1), anchor.offset(2, 2, 1)),
                        false);
        village.buildings.put(anchor.asLong(), farm);
        var f = pedestrian(h);
        f.setVillageId(village.id);
        f.setProfession(Profession.FARMER);
        for (int x = 3; x <= 5; x++) {
            h.setBlock(new BlockPos(x, 1, 3), Blocks.FARMLAND);
            h.setBlock(new BlockPos(x, 2, 3), Blocks.WHEAT);
            farm.workstations.add(h.absolutePos(new BlockPos(x, 1, 3)));
        }
        class Field extends FarmerWorkGoal {
            Field() {
                super(f);
                workplace = farm;
            }

            BlockPos choose() {
                return findTarget();
            }
        }
        var goal = new Field();
        h.assertTrue(goal.choose() == null, "Farmer tried to plough a dirt path between crops");
        h.setBlock(
                new BlockPos(4, 2, 3), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
        h.assertTrue(
                anchor.south().equals(goal.choose()),
                "Mature wheat was ignored without seed in inventory");
        f.discard();
        VillageSavedData.get(h.getLevel()).villages.remove(village.id);
        h.succeed();
    }

    @GameTest(template = "service_test", skyAccess = true, batch = "street_retry")
    public static void failedWalkPreservesReasonThenGuardChoosesNextPoint(GameTestHelper h) {
        street(h);
        var anchor = h.absolutePos(new BlockPos(2, 2, 2));
        var village = new Village(UUID.randomUUID(), "Patrol", anchor);
        VillageSavedData.get(h.getLevel()).villages.put(village.id, village);
        var f = pedestrian(h);
        f.setVillageId(village.id);
        f.setProfession(Profession.GUARD);
        class Patrol extends GuardPatrolGoal {
            private int attempts;

            Patrol() {
                super(f);
            }

            @Override
            protected BlockPos findTarget() {
                return ++attempts == 1 ? anchor.east(400) : anchor.east(6);
            }
        }
        var goal = new Patrol();
        goal.start();
        goal.tick();
        goal.tick();
        h.assertTrue(
                f.getWorkState() == WorkState.BLOCKED,
                "A failed patrol was reported as having no work");
        for (int tick = 0; tick < 16; tick++) goal.tick();
        h.assertTrue(
                f.activeRoute() != null && f.getWorkState() == WorkState.TRAVEL,
                "Guard stalled instead of retrying another patrol point");
        goal.stop();
        f.discard();
        VillageSavedData.get(h.getLevel()).villages.remove(village.id);
        h.succeed();
    }
}
