package com.eli.townsfolk.village.food;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class CharmPrepGameTests {
    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath("farm_and_charm", key);
    }

    private record Scene(ServerLevel level, BlockPos pos, Building kitchen, TownsfolkEntity chef) {}

    private static Scene setup(GameTestHelper h, String station) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4, 2, 4));
        var kitchen =
                new Building(
                        BuildingType.KITCHEN,
                        pos,
                        pos,
                        Direction.WEST,
                        BoundingBox.fromCorners(pos, pos.east()),
                        true);
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, BuiltInRegistries.BLOCK.get(id(station)).defaultBlockState());
        kitchen.workstations.add(pos);
        var chef = ModEntities.TOWNSFOLK.get().create(level);
        chef.moveTo(pos.getX() - .5, pos.getY(), pos.getZ() + .5, 0, 0);
        chef.setProfession(Profession.CHEF);
        chef.setNoAi(true);
        level.addFreshEntity(chef);
        h.assertTrue(
                KitchenRecipes.station(level.getBlockState(pos)),
                "Not a kitchen station: " + station);
        return new Scene(level, pos, kitchen, chef);
    }

    private static <T extends BlockEntity> void run(
            GameTestHelper h, Scene f, BlockEntityType<T> type) {
        var machine = type.getBlockEntity(f.level, f.pos);
        var ticker = f.level.getBlockState(f.pos).getTicker(f.level, type);
        for (int tick = 0;
                tick < 600 && CharmKitchen.ready(f.level, f.kitchen, f.pos).isEmpty();
                tick++) {
            if (tick % 4 == 0) {
                var job = KitchenRecipes.pickup(f.level, f.chef, f.kitchen, p -> false);
                if (job != null && job.manual()) job.operate(f.level, f.chef, f.kitchen);
            }
            if (ticker != null) ticker.tick(f.level, f.pos, f.level.getBlockState(f.pos), machine);
        }
        h.assertTrue(
                !CharmKitchen.ready(f.level, f.kitchen, f.pos).isEmpty(),
                "Unfinished manual work: " + machine.saveWithoutMetadata(f.level.registryAccess()));
    }

    private static void prepare(
            GameTestHelper h, Scene f, String path, Item ingredient, int amount) {
        var dish =
                KitchenRecipes.dishes(f.level).stream()
                        .filter(r -> r.id().equals(id(path)))
                        .findFirst()
                        .orElse(null);
        h.assertTrue(
                dish != null && CharmKitchen.accepts(f.level, f.pos, dish),
                "Missing recipe or idle station: " + path);
        var wanted = dish.result().getItem();
        var nearby =
                new ItemEntity(
                        f.level,
                        f.pos.getX() + .7,
                        f.pos.getY() + .1,
                        f.pos.getZ() + .7,
                        new ItemStack(wanted, amount));
        f.level.addFreshEntity(nearby);
        WorkSupplies.keep(f.chef, WorkSupplies.withCost(new ItemStack(ingredient), 4000));
        var plan = KitchenRecipes.plan(f.level, f.chef, f.kitchen, p -> false, List.of());
        h.assertTrue(
                plan != null
                        && plan.result() == wanted
                        && plan.prepare(f.chef, f.kitchen)
                        && plan.perform(f.level, f.chef, f.kitchen)
                        && f.chef.services.supplies.countItem(ingredient) == 0,
                "Cannot plan and make intermediate ingredients: " + path);
        h.assertTrue(
                CharmKitchen.ready(f.level, f.kitchen, f.pos).isEmpty()
                        && !CharmKitchen.accepts(f.level, f.pos, dish),
                "Skipped preparation or re-used a busy station");
        run(h, f, f.level.getBlockEntity(f.pos).getType());
        var result = CharmKitchen.ready(f.level, f.kitchen, f.pos);
        h.assertTrue(
                result.is(wanted)
                        && result.getCount() == amount
                        && WorkSupplies.cost(result) == 4000,
                "Unexpected output or price: " + result);
        var job = KitchenRecipes.pickup(f.level, f.chef, f.kitchen, p -> false);
        h.assertTrue(
                job != null
                        && !job.manual()
                        && job.perform(f.level, f.chef, f.kitchen)
                        && f.chef.services.supplies.countItem(wanted) == amount
                        && CharmKitchen.collect(f.level, f.kitchen, f.pos).isEmpty()
                        && nearby.isAlive(),
                "Intermediate product was lost, collected twice, or taken from the floor");
        nearby.discard();
    }

    @GameTest(template = "service_test")
    public static void chefStirsButterAndRecoversMilkBucket(GameTestHelper h) {
        if (!ModList.get().isLoaded("farm_and_charm")) {
            h.succeed();
            return;
        }
        var f = setup(h, "crafting_bowl");
        prepare(h, f, "crafting_bowl/butter", Items.MILK_BUCKET, 4);
        h.assertTrue(
                f.chef.services.supplies.countItem(Items.BUCKET) == 1
                        && ((Container) f.level.getBlockEntity(f.pos)).isEmpty(),
                "Milk pail missing or mixer not cleared");
        f.chef.discard();
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void chefCranksMincerAndCollectsItsOutput(GameTestHelper h) {
        if (!ModList.get().isLoaded("farm_and_charm")) {
            h.succeed();
            return;
        }
        var f = setup(h, "mincer");
        prepare(h, f, "mincer/minced_beef", Items.BEEF, 1);
        f.chef.discard();
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void chefCutsBaconUsingInstalledCleaver(GameTestHelper h) {
        if (!ModList.get().isLoaded("farm_and_charm")) {
            h.succeed();
            return;
        }
        var f = setup(h, "cutting_board");
        var dish =
                CharmPrep.describe(
                        f.level,
                        f.level.getRecipeManager().byKey(id("cutting_board/bacon")).orElseThrow());
        h.assertTrue(
                dish != null && !CharmKitchen.accepts(f.level, f.pos, dish),
                "Cutting with no tool");
        var player = FakePlayerFactory.getMinecraft(f.level);
        player.setItemInHand(
                InteractionHand.MAIN_HAND,
                new ItemStack(BuiltInRegistries.ITEM.get(id("iron_cleaver"))));
        f.level
                .getBlockState(f.pos)
                .useItemOn(
                        player.getMainHandItem(),
                        f.level,
                        player,
                        InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(f.pos), Direction.UP, f.pos, false));
        h.assertTrue(player.getMainHandItem().isEmpty(), "Cannot install the cleaver");
        prepare(h, f, "cutting_board/bacon", Items.PORKCHOP, 2);
        h.assertTrue(
                CharmKitchen.accepts(f.level, f.pos, dish),
                "Board should be ready for the next order");
        var roaster = f.pos.east();
        f.level.setBlockAndUpdate(roaster.below(), Blocks.MAGMA_BLOCK.defaultBlockState());
        f.level.setBlockAndUpdate(
                roaster, BuiltInRegistries.BLOCK.get(id("roaster")).defaultBlockState());
        f.kitchen.workstations.add(roaster);
        WorkSupplies.keep(f.chef, new ItemStack(Items.EGG, 2));
        WorkSupplies.keep(f.chef, new ItemStack(Items.BOWL));
        WorkSupplies.keep(f.chef, new ItemStack(BuiltInRegistries.ITEM.get(id("butter"))));
        var next = KitchenRecipes.plan(f.level, f.chef, f.kitchen, p -> false, List.of());
        h.assertTrue(
                next != null
                        && next.result() == BuiltInRegistries.ITEM.get(id("bacon_with_eggs"))
                        && next.prepare(f.chef, f.kitchen)
                        && next.perform(f.level, f.chef, f.kitchen)
                        && f.chef.services.supplies.isEmpty()
                        && ((Container) f.level.getBlockEntity(roaster))
                                        .countItem(dish.result().getItem())
                                == 2,
                "The cook did not use both slices from the board in the next dish");
        f.chef.discard();
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void chefRejectsNonFoodAndLeavesReplacedBatchUntouched(GameTestHelper h) {
        if (!ModList.get().isLoaded("farm_and_charm")) {
            h.succeed();
            return;
        }
        var f = setup(h, "mincer");
        for (String path :
                List.of(
                        "mincer/cobblestone",
                        "cutting_board/bone_meal",
                        "cutting_board_assembly/cat_food")) {
            var holder = f.level.getRecipeManager().byKey(id(path)).orElseThrow();
            h.assertTrue(CharmPrep.describe(f.level, holder) == null, "Not a meal: " + path);
        }
        var dish =
                CharmPrep.describe(
                        f.level,
                        f.level.getRecipeManager().byKey(id("mincer/minced_beef")).orElseThrow());
        var c = (Container) f.level.getBlockEntity(f.pos);
        h.assertTrue(
                CharmKitchen.start(
                        f.level,
                        f.chef,
                        f.kitchen,
                        f.pos,
                        dish,
                        List.of(new ItemStack(Items.BEEF))),
                "Mincer was not loaded");
        c.setItem(0, new ItemStack(Items.WHEAT));
        CharmPrep.operate(f.level, f.chef, f.kitchen, f.pos);
        h.assertTrue(
                !CharmPrep.inProgress(f.level, f.kitchen, f.pos)
                        && c.getItem(0).is(Items.WHEAT)
                        && CharmKitchen.collect(f.level, f.kitchen, f.pos).isEmpty(),
                "Player's replacement batch was processed");
        f.chef.discard();
        h.succeed();
    }
}
