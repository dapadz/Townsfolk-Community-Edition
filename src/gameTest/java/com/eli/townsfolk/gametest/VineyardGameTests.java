package com.eli.townsfolk.gametest;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.entity.ai.nav.VineyardRoutes;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.food.DrinkWork;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VineyardGameTests {
    private static BlockPos at(GameTestHelper h, int x, int z) {
        return h.absolutePos(new BlockPos(x, 2, z));
    }

    private static void bed(GameTestHelper h, int x, int z, boolean planted) {
        boolean vinery = DrinkProduction.prefersWineStation();
        h.setBlock(
                x, 1, z, vinery ? (planted ? Blocks.GRASS_BLOCK : Blocks.DIRT) : Blocks.FARMLAND);
        if (planted)
            h.setBlock(
                    x,
                    2,
                    z,
                    vinery
                            ? BuiltInRegistries.BLOCK.get(
                                    ResourceLocation.parse("vinery:red_grape_bush"))
                            : ModBlocks.GRAPE_CROP.get());
    }

    private static Building rows(GameTestHelper h) {
        // Two pairs of rows, each with a bush, a two-block support and a one-block aisle.
        for (int x = 0; x <= 11; x++)
            for (int z = 0; z <= 11; z++) {
                h.setBlock(x, 1, z, Blocks.GRASS_BLOCK);
                for (int y = 2; y <= 4; y++) h.setBlock(x, y, z, Blocks.AIR);
                h.setBlock(x, 5, z, Blocks.SEA_LANTERN);
                if (x == 0 || x == 11) h.setBlock(x, 2, z, Blocks.OAK_FENCE);
            }
        var support =
                DrinkProduction.prefersWineStation()
                        ? BuiltInRegistries.BLOCK.get(
                                ResourceLocation.parse("vinery:grapevine_stem"))
                        : Blocks.OAK_FENCE;
        for (int x : new int[] {2, 5, 8})
            for (int z : new int[] {4, 5, 7, 8}) {
                bed(h, x, z, true);
                h.setBlock(x + 1, 2, z, support);
                h.setBlock(x + 1, 3, z, support);
            }
        h.assertTrue(
                h.getLevel().getBlockState(at(h, 5, 4)).is(TownsfolkTags.WALK_OBSTACLES),
                "The live grape plant must be a walking obstacle");
        BlockPos entrance = at(h, 1, 1);
        return new Building(
                BuildingType.VINEYARD,
                entrance,
                entrance,
                Direction.NORTH,
                BoundingBox.fromCorners(entrance.below(), at(h, 10, 10).above()),
                false);
    }

    private static TownsfolkEntity walker(GameTestHelper h, int x, int z, double offset) {
        var folk = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        var pos = at(h, x, z);
        folk.moveTo(pos.getX() + offset, pos.getY(), pos.getZ() + .5, 0, 0);
        folk.setOnGround(true);
        h.getLevel().addFreshEntity(folk);
        folk.goalSelector.removeAllGoals(g -> true);
        folk.targetSelector.removeAllGoals(g -> true);
        return folk;
    }

    @GameTest(template = "service_test", batch = "vineyard_rows", timeoutTicks = 220)
    public static void deliveryLeavesBushAfterPushAndFinishesTrip(GameTestHelper h) {
        rows(h);
        var walker = walker(h, 4, 4, .5);
        var nav = (RoadPathNavigation) walker.getNavigation();
        var end = at(h, 7, 9);
        var path = nav.planInteraction(Set.of(end));
        h.assertTrue(
                path != null && nav.followInteraction(path, .65),
                "No way through the vineyard aisles");
        for (int i = 0; i < path.getNodeCount(); i++)
            h.assertFalse(
                    h.getLevel().getBlockState(path.getNodePos(i)).is(TownsfolkTags.VINEYARD_ROWS),
                    "The planned delivery crosses a vine");
        walker.push(.68, 0, 0);
        boolean[] entered = {false};
        h.onEachTick(
                () -> {
                    BlockPos feet =
                            BlockPos.containing(walker.getX(), walker.getY() + .5, walker.getZ());
                    if (h.getLevel().getBlockState(feet).is(TownsfolkTags.VINEYARD_ROWS))
                        entered[0] = true;
                    h.assertTrue(walker.getY() < end.getY() + .5, "Tried to jump over a support");
                    if (nav.isDone()) {
                        h.assertTrue(
                                entered[0] && end.closerToCenterThan(walker.position(), 1),
                                "Delivery interrupted at "
                                        + walker.position()
                                        + ", entered bush="
                                        + entered[0]);
                        walker.discard();
                        h.succeed();
                    }
                });
    }

    @GameTest(template = "service_test", batch = "vineyard_rows", timeoutTicks = 80)
    public static void leavesNarrowPostOrBushWithoutActiveRoute(GameTestHelper h) {
        rows(h);
        // One side of a Vinery post is solid. The centre of a pushed adult can still be in its
        // cell.
        boolean vinery = DrinkProduction.prefersWineStation();
        var walker = vinery ? walker(h, 6, 4, .96) : walker(h, 5, 4, .5);
        h.assertTrue(h.getLevel().noCollision(walker), "Invalid starting position beside post");
        h.runAfterDelay(
                35,
                () -> {
                    var feet =
                            BlockPos.containing(walker.getX(), walker.getY() + .5, walker.getZ());
                    h.assertFalse(
                            h.getLevel().getBlockState(feet).is(TownsfolkTags.VINEYARD_ROWS),
                            "Walker never left the row at " + walker.position());
                    if (vinery)
                        h.assertTrue(feet.equals(at(h, 7, 4)), "Walker went through a post");
                    walker.discard();
                    h.succeed();
                });
    }

    @GameTest(template = "service_test", batch = "vineyard_rows", timeoutTicks = 250)
    public static void newVineInvalidatesAnExistingWalk(GameTestHelper h) {
        rows(h);
        var courier = walker(h, 4, 2, .5);
        var nav = (RoadPathNavigation) courier.getNavigation();
        var end = at(h, 4, 10);
        var route = nav.planInteraction(Set.of(end));
        h.assertTrue(
                route != null && nav.followInteraction(route, .65), "No initial delivery path");
        BlockPos blocked = at(h, 4, 6);
        boolean used = false;
        for (int i = 0; i < route.getNodeCount(); i++) used |= route.getNodePos(i).equals(blocked);
        h.assertTrue(used, "Walk did not use the test aisle");
        bed(h, 4, 6, true);
        h.onEachTick(
                () -> {
                    var feet =
                            BlockPos.containing(
                                    courier.getX(), courier.getY() + .5, courier.getZ());
                    h.assertFalse(
                            feet.equals(blocked),
                            "Walk followed a stale path through the new vine");
                    if (nav.isDone()) {
                        h.assertTrue(
                                end.closerToCenterThan(courier.position(), 1),
                                "Lost the destination at " + feet);
                        courier.discard();
                        h.succeed();
                    }
                });
    }

    @GameTest(template = "service_test", batch = "vineyard_rows")
    public static void seedsCannotTrapWorkerOrBlockAnAisle(GameTestHelper h) {
        var site = rows(h);
        var grower = walker(h, 4, 2, .5);
        grower.setProfession(Profession.VINE_GROWER);
        var seed =
                DrinkProduction.prefersWineStation()
                        ? BuiltInRegistries.ITEM.get(
                                ResourceLocation.parse("vinery:red_grape_seeds"))
                        : ModItems.GRAPE_SEEDS.get();
        grower.services.supplies.addItem(new ItemStack(seed));
        h.assertFalse(
                VineyardRoutes.canPlant(grower, site, at(h, 7, 4), false),
                "A seed would block the only passage between a post and a bush");
        BlockPos bed = at(h, 4, 2);
        bed(h, 4, 2, false);
        site.workstations.add(bed.below());
        var task = DrinkWork.next(grower, site);
        h.assertTrue(task != null && task.target().equals(bed), "Missing planting task");
        h.assertFalse(
                NavigationTargets.atInteraction(grower, bed, site, 2.8),
                "Worker can plant under their feet");
        var approach = NavigationTargets.interactionPath(grower, bed, site, 2.8);
        h.assertTrue(
                approach != null && !approach.getTarget().equals(bed), "No approach from an aisle");
        task.perform();
        h.assertTrue(
                h.getLevel().isEmptyBlock(bed) && grower.services.supplies.countItem(seed) == 1,
                "Planted under worker");
        grower.moveTo(bed.getX() + 1.5, bed.getY(), bed.getZ() + .5, 0, 0);
        var second = DrinkWork.next(grower, site);
        h.assertTrue(second != null, "Could not retry the planting");
        var passerby = walker(h, 4, 2, .5);
        second.perform();
        h.assertTrue(
                h.getLevel().isEmptyBlock(bed) && grower.services.supplies.countItem(seed) == 1,
                "Planted under passerby");
        passerby.discard();
        var third = DrinkWork.next(grower, site);
        h.assertTrue(third != null, "Empty bed stayed reserved");
        third.perform();
        h.assertTrue(
                DrinkProduction.vine(h.getLevel().getBlockState(bed))
                        && grower.services.supplies.isEmpty(),
                "Vine not planted from a safe aisle");
        grower.discard();
        h.succeed();
    }
}
