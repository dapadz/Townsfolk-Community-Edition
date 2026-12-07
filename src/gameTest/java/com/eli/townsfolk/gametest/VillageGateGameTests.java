package com.eli.townsfolk.gametest;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.OpenGateGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageGateGameTests {
    private static void room(GameTestHelper h, int halfWidth) {
        int north = 6 - halfWidth, south = 6 + halfWidth;
        for (int x = 0; x <= 12; x++)
            for (int z = north; z <= south; z++)
                for (int y = 1; y <= 5; y++) {
                    boolean wall =
                            x == 0 || x == 12 || z == north || z == south || y == 1 || y == 5;
                    h.setBlock(new BlockPos(x, y, z), wall ? Blocks.STONE : Blocks.AIR);
                }
    }

    private static TownsfolkEntity pedestrian(GameTestHelper h, int x, int z) {
        var f = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        var from = h.absolutePos(new BlockPos(x, 2, z));
        f.moveTo(from.getX() + .5, from.getY(), from.getZ() + .5, 0, 0);
        f.setOnGround(true);
        h.getLevel().addFreshEntity(f);
        f.goalSelector.removeAllGoals(g -> true);
        f.targetSelector.removeAllGoals(g -> true);
        f.goalSelector.addGoal(0, new OpenGateGoal(f));
        return f;
    }

    @GameTest(template = "service_test", batch = "village_gates", timeoutTicks = 220)
    public static void workersPassGateTogetherOnTheirWayToStorage(GameTestHelper h) {
        room(h, 6);
        var entrance = new BlockPos(6, 2, 6);
        var gate = h.absolutePos(entrance);
        for (int z = 1; z < 12; z++) {
            h.setBlock(new BlockPos(5, 1, z), Blocks.DIRT_PATH);
            h.setBlock(new BlockPos(7, 1, z), Blocks.DIRT_PATH);
            if (z != 6) h.setBlock(new BlockPos(6, 2, z), Blocks.SPRUCE_FENCE);
        }
        h.setBlock(entrance.below(), Blocks.DIRT_PATH);
        h.setBlock(
                entrance,
                Blocks.SPRUCE_FENCE_GATE
                        .defaultBlockState()
                        .setValue(FenceGateBlock.FACING, Direction.WEST));
        h.setBlock(new BlockPos(10, 2, 5), Blocks.BARREL);
        h.setBlock(new BlockPos(10, 2, 7), Blocks.BARREL);
        var walkers = new TownsfolkEntity[] {pedestrian(h, 3, 5), pedestrian(h, 1, 7)};
        var crossed = new boolean[2];
        h.runAtTickTime(
                5,
                () -> {
                    for (int i = 0; i < walkers.length; i++) {
                        var target = h.absolutePos(new BlockPos(10, 2, 5 + 2 * i));
                        var route =
                                NavigationTargets.interactionPath(walkers[i], target, null, 2.2);
                        var nav = (RoadPathNavigation) walkers[i].getNavigation();
                        h.assertTrue(
                                route != null && nav.followInteraction(route, .8),
                                "Could not plan a storage trip through a closed gate");
                    }
                });
        h.onEachTick(
                () -> {
                    boolean open = h.getLevel().getBlockState(gate).getValue(FenceGateBlock.OPEN);
                    for (int i = 0; i < walkers.length; i++) {
                        var f = walkers[i];
                        if (f.getBoundingBox().intersects(new AABB(gate))) {
                            h.assertTrue(open, "Gate closed on an approaching worker");
                            crossed[i] = true;
                        }
                        h.assertTrue(f.getY() < gate.getY() + .5, "Tried to jump the fence");
                    }
                });
        h.succeedWhen(
                () -> {
                    for (int i = 0; i < walkers.length; i++) {
                        h.assertTrue(
                                crossed[i] && walkers[i].getX() > gate.getX() + 1.5,
                                "Worker stuck at gate "
                                        + walkers[i].position()
                                        + " route "
                                        + walkers[i].getNavigation().getPath());
                    }
                    h.assertTrue(
                            !h.getLevel().getBlockState(gate).getValue(FenceGateBlock.OPEN),
                            "Gate remained open behind the crowd");
                    for (var f : walkers) f.discard();
                });
    }

    @GameTest(template = "service_test", batch = "village_gates", timeoutTicks = 220)
    public static void keepToThePathBesideFarmFenceAndIgnoreUnrelatedGate(GameTestHelper h) {
        room(h, 1);
        var fence =
                BuiltInRegistries.BLOCK
                        .getOptional(
                                ResourceLocation.fromNamespaceAndPath(
                                        "farmersdelight", "rope_fence"))
                        .orElse(Blocks.SPRUCE_FENCE);
        var farmland =
                BuiltInRegistries.BLOCK
                        .getOptional(
                                ResourceLocation.fromNamespaceAndPath(
                                        "farmersdelight", "rich_soil_farmland"))
                        .orElse(Blocks.FARMLAND);
        var gate = new BlockPos(6, 2, 5);
        for (int x = 1; x <= 11; x++) {
            h.setBlock(new BlockPos(x, 1, 6), Blocks.DIRT_PATH);
            h.setBlock(new BlockPos(x, 3, 5), Blocks.AIR);
            h.setBlock(new BlockPos(x, 2, 5), fence);
        }
        h.setBlock(
                gate,
                Blocks.SPRUCE_FENCE_GATE
                        .defaultBlockState()
                        .setValue(FenceGateBlock.FACING, Direction.SOUTH));
        h.setBlock(new BlockPos(9, 5, 6), Blocks.GLOWSTONE);
        h.setBlock(new BlockPos(9, 1, 6), farmland);
        h.setBlock(new BlockPos(9, 2, 6), Blocks.WHEAT);
        var f = pedestrian(h, 1, 6);
        var end = h.absolutePos(new BlockPos(11, 2, 6));
        h.runAtTickTime(
                5,
                () -> {
                    var nav = f.getNavigation();
                    var route = nav.createPath(end, 0);
                    h.assertTrue(
                            route != null && route.canReach() && nav.moveTo(route, .8),
                            "Could not plan along farm fence");
                });
        h.onEachTick(
                () -> {
                    h.assertTrue(
                            Math.abs(f.getZ() - end.getZ() - .5) < .5,
                            "Left dirt path beside fence");
                    h.assertTrue(
                            Math.abs(f.getY() - end.getY()) <= .1,
                            "Jumped beside fence or trampled farmland");
                    h.assertTrue(
                            !h.getLevel()
                                    .getBlockState(h.absolutePos(gate))
                                    .getValue(FenceGateBlock.OPEN),
                            "Opened unrelated gate");
                });
        h.succeedWhen(
                () -> {
                    h.assertTrue(
                            f.getX() > end.getX() - .1,
                            "Stuck beside fence "
                                    + f.position()
                                    + " route "
                                    + f.getNavigation().getPath());
                    h.assertTrue(
                            h.getLevel().getBlockState(end.west(2).below()).is(farmland),
                            "Trampled farmland");
                    f.discard();
                });
    }

    @GameTest(template = "service_test", batch = "village_gates", timeoutTicks = 220)
    public static void walkOnClosedHatchesAndAlongDecorativePanels(GameTestHelper h) {
        room(h, 1);
        var hatch =
                BuiltInRegistries.BLOCK
                        .getOptional(ResourceLocation.parse("chipped:checkered_oak_trapdoor"))
                        .orElse(Blocks.SPRUCE_TRAPDOOR)
                        .defaultBlockState();
        h.setBlock(new BlockPos(3, 2, 6), hatch.setValue(TrapDoorBlock.HALF, Half.BOTTOM));
        for (int x = 4; x <= 8; x++)
            h.setBlock(new BlockPos(x, 1, 6), hatch.setValue(TrapDoorBlock.HALF, Half.TOP));
        var panel = new BlockPos(9, 2, 6);
        h.setBlock(
                panel,
                hatch.setValue(TrapDoorBlock.OPEN, true)
                        .setValue(TrapDoorBlock.FACING, Direction.SOUTH));
        var f = pedestrian(h, 1, 6);
        var end = h.absolutePos(new BlockPos(11, 2, 6));
        h.runAtTickTime(
                5,
                () -> {
                    var nav = (RoadPathNavigation) f.getNavigation();
                    var route = nav.planInteraction(Set.of(end));
                    h.assertTrue(
                            route != null && nav.followInteraction(route, .8),
                            "Closed trapdoor deck rejected");
                });
        h.onEachTick(
                () -> {
                    h.assertTrue(f.getY() >= end.getY() - .02, "Fell through the trapdoor deck");
                    h.assertTrue(
                            f.getY() <= end.getY() + .25,
                            "Tried to jump an upright decorative panel");
                    h.assertTrue(
                            h.getLevel()
                                    .getBlockState(h.absolutePos(panel))
                                    .getValue(TrapDoorBlock.OPEN),
                            "Moved decorative trapdoor");
                });
        h.succeedWhen(
                () -> {
                    h.assertTrue(
                            f.getX() > end.getX() - .1,
                            "Stuck on trapdoor walkway "
                                    + f.position()
                                    + " route "
                                    + f.getNavigation().getPath());
                    f.discard();
                });
    }

    @GameTest(template = "service_test", batch = "village_gates")
    public static void noPathsOverPostsThroughPanelsOrAcrossOpenHatches(GameTestHelper h) {
        room(h, 1);
        var mid = new BlockPos(6, 2, 6);
        var pos = h.absolutePos(mid);
        var end = h.absolutePos(new BlockPos(10, 2, 6));
        var f = pedestrian(h, 1, 6);
        var nav = (RoadPathNavigation) f.getNavigation();
        for (var barrier :
                new net.minecraft.world.level.block.Block[] {
                    Blocks.SPRUCE_FENCE, Blocks.COBBLESTONE_WALL
                }) {
            h.setBlock(mid, barrier);
            h.assertTrue(
                    Passages.stand(h.getLevel(), pos.above(), .6, 1.9) == null,
                    "Allowed standing on " + barrier);
            h.assertTrue(
                    nav.planInteraction(Set.of(end)) == null && !nav.searchDeferred(),
                    "Path over " + barrier);
        }
        var panel = Blocks.SPRUCE_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true);
        h.setBlock(mid, panel.setValue(TrapDoorBlock.FACING, Direction.WEST));
        h.assertTrue(
                nav.planInteraction(Set.of(end)) == null && !nav.searchDeferred(),
                "Path through solid side of upright panel");
        h.setBlock(mid, Blocks.AIR);
        h.setBlock(mid.below(), panel);
        h.assertTrue(
                Passages.stand(h.getLevel(), pos, .6, 1.9) == null, "Standing over an open hatch");
        h.assertTrue(
                nav.planInteraction(Set.of(end)) == null && !nav.searchDeferred(),
                "Path over an open hatch");
        h.setBlock(mid.below(), Blocks.AIR);
        h.setBlock(
                mid,
                Blocks.SPRUCE_FENCE_GATE
                        .defaultBlockState()
                        .setValue(FenceGateBlock.FACING, Direction.EAST));
        h.assertTrue(
                nav.planInteraction(Set.of(end)) == null && !nav.searchDeferred(),
                "Gate used as a bridge over a hole");
        f.discard();
        h.succeed();
    }
}
