package com.eli.townsfolk.entity.ai.nav;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.security.StreetRoute;
import com.eli.townsfolk.village.security.VillageWatch;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.pathfinder.Path;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class ResidentBridgeGameTests {
    /** Two enclosed banks separated by a shallow channel, with one timber crossing. */
    private static TownsfolkEntity scene(GameTestHelper h, BlockPos start) {
        for (int x = 0; x <= 12; x++)
            for (int z = 0; z <= 12; z++) {
                boolean wall = x == 0 || z == 0 || x == 12 || z == 12;
                boolean channel = !wall && x >= 5 && x <= 7;
                h.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
                h.setBlock(
                        new BlockPos(x, 1, z),
                        !channel ? Blocks.STONE : z == 3 ? Blocks.OAK_PLANKS : Blocks.WATER);
                for (int y = 2; y <= 5; y++)
                    h.setBlock(new BlockPos(x, y, z), wall ? Blocks.STONE : Blocks.AIR);
            }
        var walker = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        walker.setNoAi(true);
        walker.moveTo(start.getX() + .5, start.getY(), start.getZ() + .5, 0, 0);
        walker.setOnGround(true);
        h.getLevel().addFreshEntity(walker);
        return walker;
    }

    private static void crosses(GameTestHelper h, Path path, BlockPos deck) {
        h.assertTrue(path != null && path.canReach(), "No path across the bridge");
        boolean crossed = false;
        for (int i = 0; i < path.getNodeCount(); i++) {
            BlockPos pos = path.getNode(i).asBlockPos();
            if (pos.equals(deck)) crossed = true;
            h.assertTrue(
                    Double.isFinite(Passages.floor(h.getLevel(), pos, .6, 1.95)),
                    "Route enters water at " + pos);
        }
        h.assertTrue(crossed, "Route missed the only dry crossing");
    }

    @GameTest(template = "service_test", skyAccess = true, batch = "resident_bridge")
    public static void dryRoutesUseTheBridgeAndRejectBrokenDeck(GameTestHelper h) {
        var level = h.getLevel();
        var start = h.absolutePos(new BlockPos(2, 2, 8));
        var end = start.east(8);
        var deck = start.east(4).north(5);
        var town = new Village(UUID.randomUUID(), "Bridge", start);
        var walker = scene(h, start);
        try {
            var nav = (RoadPathNavigation) walker.getNavigation();
            level.setBlockAndUpdate(deck.below(2), Blocks.WATER.defaultBlockState());
            h.assertTrue(
                    RoadNodeEvaluator.isRoad(level, deck)
                            && StreetRoute.between(level, town, start, end).contains(deck),
                    "Public street misses the timber deck");
            crosses(h, nav.createPath(end, 0), deck);
            crosses(h, nav.planInteraction(Set.of(end)), deck);
            var patrol = nav.planPatrol(town, end);
            crosses(h, patrol, deck);
            h.assertTrue(
                    !StreetRoute.step(level, town, deck.west(2).south(), deck.west()),
                    "Diagonal patrol cut across the water");
            var slab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true);
            level.setBlockAndUpdate(deck.below(), slab.setValue(SlabBlock.TYPE, SlabType.TOP));
            h.assertTrue(StreetRoute.walkable(level, town, deck), "Dry top slab refused");
            level.setBlockAndUpdate(deck.below(), slab.setValue(SlabBlock.TYPE, SlabType.BOTTOM));
            h.assertTrue(
                    !StreetRoute.walkable(level, town, deck)
                            && !VillageWatch.streetPath(level, town, start, patrol),
                    "A flooded lower slab remained in the patrol");
            level.setBlockAndUpdate(deck.below(), Blocks.WATER.defaultBlockState());
            h.assertTrue(
                    nav.planInteraction(Set.of(end)) == null && !nav.searchDeferred(),
                    "Resident forded the river after the bridge broke");
        } finally {
            walker.discard();
        }
        h.succeed();
    }

    @GameTest(
            template = "service_test",
            skyAccess = true,
            batch = "resident_shore",
            timeoutTicks = 180)
    public static void strandedResidentClimbsOutWithoutAJobDestination(GameTestHelper h) {
        var start = h.absolutePos(new BlockPos(6, 1, 8));
        var walker = scene(h, start);
        walker.goalSelector.removeAllGoals(goal -> !(goal instanceof FloatGoal));
        h.runAfterDelay(
                3,
                () -> {
                    h.assertTrue(walker.isInWater(), "Test resident missed the river");
                    walker.setNoAi(false);
                });
        h.succeedWhen(
                () -> {
                    h.assertTrue(
                            !walker.isInWater()
                                    && walker.onGround()
                                    && walker.getY() >= start.getY() + 1,
                            "Resident did not reach the bank");
                    walker.discard();
                });
    }
}
