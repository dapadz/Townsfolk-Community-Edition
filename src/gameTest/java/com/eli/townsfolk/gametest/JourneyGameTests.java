package com.eli.townsfolk.gametest;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.village.work.WorkState;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class JourneyGameTests {
    private static TownsfolkEntity traveler(GameTestHelper h) {
        // Six lanes of dirt path separated by walls force a 70-block walk inside a single template.
        for (int x = 0; x <= 12; x++)
            for (int z = 0; z <= 12; z++) {
                boolean lane =
                        x > 0
                                && x < 12
                                && z > 0
                                && z < 12
                                && (z % 2 == 1 || x == (z % 4 == 2 ? 11 : 1));
                for (int y = 4; y >= 2; y--)
                    h.setBlock(new BlockPos(x, y, z), lane ? Blocks.AIR : Blocks.STONE);
                h.setBlock(new BlockPos(x, 1, z), lane ? Blocks.DIRT_PATH : Blocks.STONE);
            }
        var folk = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        var start = h.absolutePos(new BlockPos(1, 2, 1));
        folk.moveTo(start.getX() + .5, start.getY() - .0625, start.getZ() + .5, 0, 0);
        folk.setOnGround(true);
        h.getLevel().addFreshEntity(folk);
        folk.goalSelector.removeAllGoals(g -> true);
        folk.targetSelector.removeAllGoals(g -> true);
        return folk;
    }

    @GameTest(template = "service_test", batch = "long_journey", timeoutTicks = 1500)
    public static void windingRoadDoesNotExpireWhileWalking(GameTestHelper h) {
        var folk = traveler(h);
        var end = h.absolutePos(new BlockPos(1, 2, 11));
        var nav = (RoadPathNavigation) folk.getNavigation();
        var route = nav.planInteraction(Set.of(end));
        h.assertTrue(
                route != null && route.getNodeCount() >= 60 && nav.followInteraction(route, .62),
                "No continuous path along all six lanes");
        h.assertFalse(
                nav.shouldRecomputePath(end.west(5)),
                "An unrelated block change interrupted a walk");
        h.onEachTick(
                () -> {
                    h.assertTrue(
                            nav.getPath() == route,
                            "Continuous walk lost its path at " + folk.position());
                    if (nav.isDone()) {
                        h.assertTrue(
                                end.closerToCenterThan(folk.position(), 1),
                                "Walker stopped short at " + folk.position());
                        h.succeed();
                    }
                });
    }

    @GameTest(template = "service_test", batch = "long_journey", timeoutTicks = 1500)
    public static void interruptedWorkerKeepsDestination(GameTestHelper h) {
        var folk = traveler(h);
        var end = h.absolutePos(new BlockPos(1, 2, 11));
        class Delivery extends AbstractWorkGoal {
            int assignments;
            boolean delivered;

            Delivery(TownsfolkEntity worker) {
                super(worker, Profession.UNEMPLOYED);
            }

            @Override
            public boolean canUse() {
                return !delivered;
            }

            @Override
            public boolean canContinueToUse() {
                return !delivered;
            }

            @Override
            protected boolean requiresWorkplace() {
                return false;
            }

            @Override
            protected BlockPos findTarget() {
                assignments++;
                return end;
            }

            @Override
            protected boolean withinReach(BlockPos pos) {
                return pos.closerToCenterThan(this.folk.position(), 1);
            }

            @Override
            protected int duration() {
                return 5;
            }

            @Override
            protected void performAction(BlockPos pos) {
                delivered = true;
            }
        }
        var delivery = new Delivery(folk);
        folk.goalSelector.addGoal(0, delivery);
        var nav = folk.getNavigation();
        h.runAtTickTime(
                140,
                () -> {
                    h.assertTrue(
                            nav.isInProgress() && nav.getPath().getNextNodeIndex() > 5,
                            "Worker was not making progress");
                    nav.stop();
                });
        h.runAtTickTime(
                145,
                () ->
                        h.assertTrue(
                                nav.isInProgress() && end.equals(nav.getTargetPos()),
                                "Worker did not restore the lost route within five ticks"));
        // A failed search in the middle of the trip must not give up the job either.
        // The last lane cannot be reached until the temporary obstacle is removed.
        var obstruction = new BlockPos(6, 2, 9);
        h.runAtTickTime(
                180,
                () -> {
                    h.setBlock(obstruction, Blocks.SPRUCE_FENCE);
                    nav.stop();
                });
        h.runAtTickTime(
                185,
                () -> {
                    h.assertTrue(
                            folk.getWorkState() == WorkState.SEARCH,
                            "Worker did not wait for a fresh route");
                    h.setBlock(obstruction, Blocks.AIR);
                });
        h.runAtTickTime(
                200,
                () ->
                        h.assertTrue(
                                nav.isInProgress() && end.equals(nav.getTargetPos()),
                                "Worker never recovered from the failed search"));
        h.onEachTick(
                () -> {
                    h.assertTrue(
                            folk.getWorkState() != WorkState.BLOCKED,
                            "Route loss was misreported as an obstruction");
                    if (delivery.delivered) {
                        h.assertTrue(
                                delivery.assignments == 1,
                                "Worker abandoned the original assignment");
                        h.succeed();
                    }
                });
    }
}
