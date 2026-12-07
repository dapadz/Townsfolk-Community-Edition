package com.eli.townsfolk.village.food;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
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
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class CharmMealGameTests {
    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath("farm_and_charm", key);
    }

    @GameTest(template = "service_test")
    public static void chefMakesSoupInRealCharmPot(GameTestHelper h) {
        cook(h, "cooking_pot", "potato_soup");
    }

    @GameTest(template = "service_test")
    public static void chefRoastsBaconAndEggs(GameTestHelper h) {
        cook(h, "roaster", "bacon_with_eggs");
    }

    @GameTest(template = "service_test")
    public static void chefUsesRealCharmStove(GameTestHelper h) {
        cook(h, "stove", "farmers_bread");
    }

    @GameTest(template = "service_test")
    public static void workbenchRequiresBothEggsAndIsRecheckedBeforeAssembly(GameTestHelper h) {
        if (!ModList.get().isLoaded("farmersdelight")) {
            h.succeed();
            return;
        }
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4, 2, 4));
        var kitchen =
                new Building(
                        BuildingType.KITCHEN, pos, pos, Direction.WEST, new BoundingBox(pos), true);
        level.setBlockAndUpdate(pos, Blocks.CRAFTING_TABLE.defaultBlockState());
        kitchen.workstations.add(pos);
        var chef = ModEntities.TOWNSFOLK.get().create(level);
        chef.moveTo(pos.getX() + 1.5, pos.getY(), pos.getZ() + .5, 0, 0);
        chef.setProfession(Profession.CHEF);
        chef.setNoAi(true);
        var egg = BuiltInRegistries.ITEM.get(ResourceLocation.parse("farmersdelight:fried_egg"));
        var result =
                BuiltInRegistries.ITEM.get(ResourceLocation.parse("farmersdelight:egg_sandwich"));
        WorkSupplies.keep(chef, WorkSupplies.withCost(new ItemStack(Items.BREAD), 500));
        WorkSupplies.keep(chef, WorkSupplies.withCost(new ItemStack(egg), 300));
        h.assertTrue(
                KitchenRecipes.plan(level, chef, kitchen, p -> false, List.of()) == null,
                "A single egg was counted twice");
        WorkSupplies.keep(chef, WorkSupplies.withCost(new ItemStack(egg), 300));
        var task = KitchenRecipes.plan(level, chef, kitchen, p -> false, List.of());
        h.assertTrue(
                task != null && task.result() == result && task.prepare(chef, kitchen),
                "No sandwich for real ingredients");
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        h.assertTrue(
                !task.perform(level, chef, kitchen) && chef.services.supplies.countItem(egg) == 2,
                "Consumed food at missing bench");
        level.setBlockAndUpdate(pos, Blocks.CRAFTING_TABLE.defaultBlockState());
        h.assertTrue(
                task.perform(level, chef, kitchen)
                        && !task.perform(level, chef, kitchen)
                        && chef.services.supplies.isEmpty()
                        && chef.inventory.countItem(result) == 1
                        && WorkSupplies.cost(
                                        WorkSupplies.take(chef.inventory, s -> s.is(result), 1))
                                == 1100,
                "Invalid assembly or cost");
        chef.discard();
        h.succeed();
    }

    private static void cook(GameTestHelper h, String station, String dish) {
        if (!ModList.get().isLoaded("farm_and_charm")) {
            h.succeed();
            return;
        }
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4, 2, 4));
        var kitchen =
                new Building(
                        BuildingType.KITCHEN, pos, pos, Direction.WEST, new BoundingBox(pos), true);
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, BuiltInRegistries.BLOCK.get(id(station)).defaultBlockState());
        kitchen.workstations.add(pos);
        var chef = ModEntities.TOWNSFOLK.get().create(level);
        chef.moveTo(pos.getX() + 1.5, pos.getY(), pos.getZ() + .5, 0, 0);
        chef.setProfession(Profession.CHEF);
        chef.setNoAi(true);
        level.addFreshEntity(chef);
        var product = BuiltInRegistries.ITEM.get(id(dish));
        var recipe =
                KitchenRecipes.dishes(level).stream()
                        .filter(r -> r.result().is(product))
                        .findFirst()
                        .orElse(null);
        h.assertTrue(
                recipe != null && KitchenRecipes.station(level.getBlockState(pos)),
                "Missing recipe or equipment " + dish);
        if (!station.equals("stove")) {
            h.assertTrue(!CharmKitchen.accepts(level, pos, recipe), "No heat but order accepted");
            level.setBlockAndUpdate(pos.below(), Blocks.MAGMA_BLOCK.defaultBlockState());
        }
        var entity = level.getBlockEntity(pos);
        var inventory = (Container) entity;
        h.assertTrue(
                CharmKitchen.accepts(level, pos, recipe), "Cannot use a free, heated " + station);
        int slot = station.equals("stove") ? 0 : 7;
        inventory.setItem(slot, new ItemStack(product));
        h.assertTrue(
                CharmKitchen.collect(level, kitchen, pos).isEmpty()
                        && !inventory.getItem(slot).isEmpty(),
                "Player's dish was taken by the cook");
        inventory.removeItem(slot, 1);
        for (var part : recipe.ingredients()) {
            h.assertTrue(
                    !part.isEmpty() && part.getItems().length > 0, "Empty ingredient in " + dish);
            WorkSupplies.keep(
                    chef, WorkSupplies.withCost(part.getItems()[0].copyWithCount(1), 300));
        }
        var task = KitchenRecipes.plan(level, chef, kitchen, p -> false, List.of());
        h.assertTrue(
                task != null
                        && task.result() == product
                        && task.prepare(chef, kitchen)
                        && task.perform(level, chef, kitchen),
                "Cannot plan and start a batch of " + dish);
        h.assertTrue(
                CharmKitchen.ready(level, kitchen, pos).isEmpty()
                        && !inventory.getItem(station.equals("stove") ? 4 : 6).isEmpty(),
                "Fuel or tableware missing, or skipped cooking time");
        tick(h, pos, entity.getType(), inventory, slot);
        var meal = CharmKitchen.collect(level, kitchen, pos);
        h.assertTrue(
                meal.is(product)
                        && meal.getCount() == recipe.result().getCount()
                        && WorkSupplies.cost(meal) == recipe.ingredients().size() * 300L,
                "Incorrect native yield or cost for "
                        + dish
                        + " / "
                        + meal
                        + " / "
                        + WorkSupplies.cost(meal));
        h.assertTrue(
                CharmKitchen.collect(level, kitchen, pos).isEmpty()
                        && inventory.getItem(slot).isEmpty()
                        && chef.services.supplies.countItem(Items.BOWL) == 0,
                "Replayed batch or tableware generated");
        chef.discard();
        h.succeed();
    }

    private static <T extends BlockEntity> void tick(
            GameTestHelper h,
            BlockPos pos,
            BlockEntityType<T> type,
            Container inventory,
            int output) {
        var level = h.getLevel();
        T machine = type.getBlockEntity(level, pos);
        var ticker = level.getBlockState(pos).getTicker(level, type);
        h.assertTrue(ticker != null && machine != null, "Missing kitchen ticker");
        for (int i = 0; i < 1600 && inventory.getItem(output).isEmpty(); i++)
            ticker.tick(level, pos, level.getBlockState(pos), machine);
    }
}
