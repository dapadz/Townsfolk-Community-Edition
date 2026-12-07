package com.eli.townsfolk.village.food;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.venue.ChefWorkGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class KitchenRecipeGameTests {
    private static boolean delight(GameTestHelper h) {
        if (ModList.get().isLoaded("farmersdelight")) return true;
        h.succeed();
        return false;
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM
                .getOptional(ResourceLocation.fromNamespaceAndPath("farmersdelight", path))
                .orElseThrow();
    }

    @GameTest(template = "service_test", batch = "kitchen_recipes")
    public static void optionalFoodsDrinksAndSeafoodStaySeparate(GameTestHelper h) {
        h.assertTrue(
                VillageEconomy.meal(new ItemStack(Items.COOKED_COD))
                        && !VillageEconomy.meal(new ItemStack(Items.COD)),
                "The vanilla fish menu changed");
        for (String id :
                List.of(
                        "herbalbrews:milk_coffee",
                        "herbalbrews:green_tea",
                        "farmersdelight:melon_juice",
                        "farmersdelight:apple_cider",
                        "farm_and_charm:strawberry_tea_cup")) {
            BuiltInRegistries.ITEM
                    .getOptional(ResourceLocation.parse(id))
                    .ifPresent(
                            item -> {
                                var drink = new ItemStack(item);
                                h.assertTrue(
                                        DrinkProduction.softDrink(drink)
                                                && !DrinkProduction.alcohol(drink)
                                                && !VillageEconomy.meal(drink),
                                        "Drink classified as alcohol or a meal: " + id);
                            });
        }
        for (String id :
                List.of(
                        "farmersdelight:cod_slice",
                        "meadow:raw_buffalo_meat",
                        "lilis_lucky_lures:uncooked_cod_meal",
                        "bakery:sweet_dough")) {
            BuiltInRegistries.ITEM
                    .getOptional(ResourceLocation.parse(id))
                    .ifPresent(
                            item ->
                                    h.assertTrue(
                                            !VillageEconomy.meal(new ItemStack(item)),
                                            "A raw ingredient reached diners: " + id));
        }
        if (ModList.get().isLoaded("lilis_lucky_lures")
                && ModList.get().isLoaded("farmersdelight")) {
            var dishes = KitchenRecipes.dishes(h.getLevel());
            h.assertTrue(
                    dishes.stream()
                                    .anyMatch(
                                            d ->
                                                    d.type().equals(KitchenTable.TYPE)
                                                            && AgriculturalDemand.id(d.result())
                                                                    .equals(
                                                                            "lilis_lucky_lures:uncooked_cod_meal"))
                            && dishes.stream()
                                    .anyMatch(
                                            d ->
                                                    d.type().equals(DelightStove.TYPE)
                                                            && AgriculturalDemand.id(d.result())
                                                                    .equals(
                                                                            "lilis_lucky_lures:cooked_cod_meal")),
                    "Missing one step of the cod meal recipe");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "kitchen_recipes")
    public static void overlappingAlternativesCannotDoubleSpendOneIngredient(GameTestHelper h) {
        if (!delight(h)) return;
        try (var scene = new Kitchen(h)) {
            var flexible = Ingredient.of(Items.CARROT, Items.POTATO);
            var fixed = Ingredient.of(Items.CARROT);
            var dish =
                    new KitchenRecipes.Dish(
                            ResourceLocation.parse("townsfolk:tag_matching"),
                            "test",
                            List.of(flexible, fixed, flexible),
                            new ItemStack(Items.MUSHROOM_STEW),
                            20);
            scene.supply(Items.CARROT, 1);
            scene.supply(Items.POTATO, 1);
            h.assertTrue(
                    scene.match(dish) == null, "Two vegetables covered three ingredient slots");
            scene.supply(Items.POTATO, 1);
            var plan = scene.match(dish);
            h.assertTrue(
                    plan != null
                            && plan.assigned().get(0).is(Items.POTATO)
                            && plan.assigned().get(1).is(Items.CARROT)
                            && plan.assigned().get(2).is(Items.POTATO),
                    "A broad ingredient stole the only carrot from a stricter slot");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "kitchen_recipes")
    public static void repeatedIngredientsAndExplicitServingContainerUsePhysicalStock(
            GameTestHelper h) {
        if (!delight(h)) return;
        try (var scene = new Kitchen(h)) {
            var dishes = KitchenRecipes.dishes(scene.level);
            h.assertTrue(
                    dishes.stream().filter(r -> r.type().equals("farmersdelight:cooking")).count()
                            >= 24,
                    "The kitchen ignored most of the installed pot recipes");
            h.assertTrue(
                    dishes.stream()
                            .noneMatch(
                                    r ->
                                            r.type().equals("farmersdelight:cooking")
                                                    && (r.result().is(item("dog_food"))
                                                            || r.result().is(item("apple_cider")))),
                    "Non-meal pot output was included in the menu");
            scene.supply(Items.BEETROOT, 2);
            scene.supply(Items.BOWL, 1);
            h.assertTrue(scene.plan() == null, "Two beetroots were counted as three");
            scene.supply(Items.BEETROOT, 1);
            var order = scene.plan();
            h.assertTrue(
                    order != null
                            && order.result() == Items.BEETROOT_SOUP
                            && order.inputs().size() == 2
                            && order.inputs().getFirst().count() == 3,
                    "The server recipe's bowl override or quantity was lost");
            scene.level.setBlockAndUpdate(scene.pot.below(), Blocks.STONE.defaultBlockState());
            h.assertTrue(
                    !order.perform(scene.level, scene.chef, scene.site)
                            && scene.chef.services.supplies.countItem(Items.BEETROOT) == 3,
                    "A cold pot consumed ingredients");
            scene.level.setBlockAndUpdate(
                    scene.pot.below(), Blocks.MAGMA_BLOCK.defaultBlockState());
            WorkSupplies.take(scene.chef.services.supplies, s -> s.is(Items.BOWL), 1);
            h.assertTrue(
                    !order.perform(scene.level, scene.chef, scene.site)
                            && scene.chef.services.supplies.countItem(Items.BEETROOT) == 3,
                    "The lost serving bowl consumed other ingredients");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "kitchen_recipes", timeoutTicks = 285)
    public static void chefChoosesFriedRiceThenCollectsOnlyTheFinishedNativeMeal(GameTestHelper h) {
        if (!delight(h)) return;
        var scene = new Kitchen(h);
        var rice = item("rice");
        var fried = item("fried_rice");
        for (var material : List.of(rice, Items.EGG, Items.CARROT, item("onion"), Items.BOWL))
            scene.supply(material, 1);
        var plan = scene.plan();
        h.assertTrue(
                plan != null && plan.result() == fried,
                "A complete fried rice recipe lost to plain rice");
        var alternate =
                KitchenRecipes.plan(
                        scene.level, scene.chef, scene.site, p -> false, List.of(fried));
        h.assertTrue(
                alternate != null && alternate.result() == item("cooked_rice"),
                "The recent meal history never affected the menu");
        scene.work(70);
        h.assertTrue(
                scene.chef.services.supplies.isEmpty()
                        && scene.plan() == null
                        && Shops.count(scene.level, scene.site, s -> s.is(fried)) == 0,
                "The chef skipped cooking time or left the native pot empty");
        h.runAfterDelay(
                240,
                () -> {
                    try (scene) {
                        // The manually assembled fixture has no town hall. Collect by the recorded
                        // station,
                        // independent of automatic reassignment during the native pot's two hundred
                        // game ticks.
                        var pickup =
                                KitchenRecipes.pickup(
                                        scene.level, scene.chef, scene.site, p -> false);
                        h.assertTrue(
                                pickup != null
                                        && pickup.perform(scene.level, scene.chef, scene.site)
                                        && !pickup.perform(scene.level, scene.chef, scene.site),
                                "The ready serving did not leave the pot exactly once");
                        var shelf = StorageAccess.container(scene.level, scene.shelf);
                        h.assertTrue(
                                shelf.countItem(fried) == 1
                                        && shelf.countItem(Items.BOWL) == 0
                                        && scene.chef.inventory.countItem(fried) == 0
                                        && scene.chef.services.supplies.isEmpty(),
                                "The chef copied a meal or refunded the serving vessel while the bowl was full");
                        var serving = WorkSupplies.take(shelf, s -> s.is(fried), 1);
                        h.assertTrue(
                                ModComponents.isMarked(serving)
                                        && WorkSupplies.cost(serving) == 500,
                                "Food cost lost a purchased ingredient or the serving bowl");
                    }
                    h.succeed();
                });
    }

    @GameTest(template = "service_test", batch = "kitchen_recipes", timeoutTicks = 740)
    public static void stoveUsesNativeTimeAndNeverScoopsUpNearbyCookedFood(GameTestHelper h) {
        if (!delight(h)) return;
        var scene = new Kitchen(h);
        var stove =
                BuiltInRegistries.BLOCK
                        .getOptional(DelightStove.STOVE)
                        .orElseThrow()
                        .defaultBlockState();
        var lit = net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;
        scene.level.setBlockAndUpdate(scene.pot, stove.setValue(lit, false));
        scene.supply(Items.BEEF, 1);
        h.assertTrue(scene.plan() == null, "A cold stove accepted beef");
        scene.level.setBlockAndUpdate(scene.pot, stove.setValue(lit, true));
        var order = scene.plan();
        h.assertTrue(
                order != null
                        && order.result() == Items.COOKED_BEEF
                        && order.prepare(scene.chef, scene.site)
                        && order.perform(scene.level, scene.chef, scene.site),
                "The chef could not load an empty native stove");
        var pos = scene.pot.above();
        var unrelated =
                new net.minecraft.world.entity.item.ItemEntity(
                        scene.level,
                        pos.getX() + .2,
                        pos.getY(),
                        pos.getZ() + .1,
                        new ItemStack(Items.COOKED_BEEF));
        scene.level.addFreshEntity(unrelated);
        h.assertTrue(
                KitchenRecipes.pickup(scene.level, scene.chef, scene.site, p -> false) == null,
                "The chef took somebody else's cooked beef from the floor");
        unrelated.discard();
        h.runAfterDelay(
                650,
                () -> {
                    try (scene) {
                        var pickup =
                                KitchenRecipes.pickup(
                                        scene.level, scene.chef, scene.site, p -> false);
                        h.assertTrue(
                                pickup != null
                                        && pickup.perform(scene.level, scene.chef, scene.site)
                                        && !pickup.perform(scene.level, scene.chef, scene.site),
                                "The chef missed or duplicated a stove ejection");
                        h.assertTrue(
                                StorageAccess.container(scene.level, scene.shelf)
                                                .countItem(Items.COOKED_BEEF)
                                        == 1,
                                "The chef did not put the cooked beef on sale");
                    }
                    h.succeed();
                });
    }

    @GameTest(template = "service_test", batch = "kitchen_recipes")
    public static void menuRespectsTheBudgetAndCountsTheFarmReserveOnlyOnceAcrossLots(
            GameTestHelper h) {
        if (!delight(h)) return;
        try (var scene = new Kitchen(h)) {
            var level = scene.level;
            var village = scene.village;
            var shelf = scene.shelf.east(3);
            var crop = shelf.south();
            level.setBlockAndUpdate(shelf, Blocks.BARREL.defaultBlockState());
            level.setBlockAndUpdate(crop.below(), Blocks.FARMLAND.defaultBlockState());
            var farm =
                    new Building(
                            BuildingType.FARM,
                            shelf,
                            shelf.north(),
                            Direction.NORTH,
                            BoundingBox.fromCorners(
                                    shelf.offset(-1, -1, -1), shelf.offset(1, 2, 2)),
                            false);
            farm.containers.add(shelf);
            village.buildings.put(shelf.asLong(), farm);
            village.invalidateCaches();
            var farmer = ModEntities.TOWNSFOLK.get().create(level);
            farmer.setNoAi(true);
            farmer.setProfession(Profession.FARMER);
            farmer.setVillageId(village.id);
            farmer.moveTo(shelf.getX() + .5, shelf.getY(), shelf.getZ() - .5, 0, 0);
            farmer.setOnGround(true);
            level.addFreshEntity(farmer);
            village.residentsCache = List.of(scene.chef, farmer);
            village.farms.assignHire(farmer.getUUID(), shelf.asLong());
            try {
                var stock = StorageAccess.container(level, shelf);
                stock.setItem(
                        0,
                        ModComponents.mark(
                                WorkSupplies.withCost(new ItemStack(Items.CARROT, 2), 500)));
                stock.setItem(
                        1,
                        ModComponents.mark(
                                WorkSupplies.withCost(new ItemStack(Items.CARROT), 1000)));
                farm.agriculture.set(0, AgriculturalFields.Mode.SINGLE, "minecraft:carrot");
                AgriculturalFields.summary(level, village, farm);
                var material = Ingredient.of(Items.CARROT);
                var dish =
                        new KitchenRecipes.Dish(
                                ResourceLocation.parse("townsfolk:market"),
                                "test",
                                List.of(material, material, material),
                                new ItemStack(Items.MUSHROOM_STEW),
                                20);
                scene.chef.credit(10000);
                h.assertTrue(
                        AgriculturalFields.reserve(farm, new ItemStack(Items.CARROT)) == 1
                                && scene.match(dish) == null,
                        "A farmer's planting stock was counted again for a different cost lot");
                farm.agriculture.set(0, AgriculturalFields.Mode.HARVEST, "");
                int price = VillageEconomy.price(new ItemStack(Items.CARROT), 1, 2);
                scene.chef.clearPurse();
                scene.chef.credit(2 * price);
                h.assertTrue(
                        scene.match(dish) == null,
                        "The same money was committed to several purchases");
                scene.chef.credit(price);
                h.assertTrue(
                        scene.match(dish) != null && stock.countItem(Items.CARROT) == 3,
                        "Affordable unreserved stock was ignored or transferred before a supply trip");
            } finally {
                farmer.discard();
            }
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "kitchen_recipes")
    public static void boardUsesOnlySuppliedUtensilsAndLeavesPlayerFoodAlone(GameTestHelper h) {
        if (!delight(h)) return;
        try (var scene = new Kitchen(h)) {
            var board =
                    BuiltInRegistries.BLOCK
                            .getOptional(ResourceLocation.parse("farmersdelight:cutting_board"))
                            .orElseThrow();
            scene.level.setBlockAndUpdate(scene.pot, board.defaultBlockState());
            var knife = item("iron_knife");
            var mince = item("minced_beef");
            scene.supply(Items.BEEF, 1);
            h.assertTrue(scene.plan() == null, "Board operated without an actual utensil");
            scene.supply(knife, 1);
            var order = scene.plan();
            h.assertTrue(
                    order != null
                            && order.result() == mince
                            && order.prepare(scene.chef, scene.site),
                    "A supplied chef could not plan the installed cutting recipe");
            var handler =
                    scene.level.getCapability(
                            net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,
                            scene.pot,
                            Direction.UP);
            h.assertTrue(
                    handler != null
                            && handler.insertItem(0, new ItemStack(Items.CARROT), false).isEmpty(),
                    "Could not occupy the board");
            h.assertTrue(
                    !order.perform(scene.level, scene.chef, scene.site)
                            && handler.getStackInSlot(0).is(Items.CARROT)
                            && scene.chef.services.supplies.countItem(Items.BEEF) == 1,
                    "The cook took another player's board");
            handler.extractItem(0, 1, false);
            h.assertTrue(
                    order.perform(scene.level, scene.chef, scene.site)
                            && !order.perform(scene.level, scene.chef, scene.site)
                            && handler.getStackInSlot(0).isEmpty()
                            && scene.chef.services.supplies.countItem(mince) == 2
                            && scene.chef.services.supplies.countItem(knife) == 1,
                    "Unexpected portion or utensil count");
            var utensil = WorkSupplies.take(scene.chef.services.supplies, x -> x.is(knife), 1);
            h.assertTrue(
                    utensil.getDamageValue() == 1
                            && WorkSupplies.cost(
                                            WorkSupplies.take(
                                                    scene.chef.services.supplies,
                                                    s -> s.is(mince),
                                                    2))
                                    == 100,
                    "The installed recipe did not debit the tool or carry the material cost");
        }
        h.succeed();
    }

    private static final class Kitchen implements AutoCloseable {
        final ServerLevel level;
        final Village village;
        final Building site;
        final TownsfolkEntity chef;
        final BlockPos pot, shelf;
        final GameTestHelper h;

        Kitchen(GameTestHelper h) {
            this.h = h;
            level = h.getLevel();
            level.setDayTime(2200);
            for (int x = 2; x <= 10; x++)
                for (int z = 2; z <= 8; z++)
                    for (int y = 1; y <= 4; y++)
                        h.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
            var at = h.absolutePos(new BlockPos(5, 2, 5));
            pot = at.west();
            shelf = at.east();
            var stove =
                    BuiltInRegistries.BLOCK
                            .getOptional(ResourceLocation.parse("farmersdelight:cooking_pot"))
                            .orElseThrow();
            level.setBlockAndUpdate(pot.below(), Blocks.MAGMA_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(pot, stove.defaultBlockState());
            level.setBlockAndUpdate(shelf, Blocks.BARREL.defaultBlockState());
            village = new Village(UUID.randomUUID(), "Kitchen", at.north(4));
            VillageSavedData.get(level).villages.put(village.id, village);
            site =
                    new Building(
                            BuildingType.KITCHEN,
                            shelf,
                            at.north(2),
                            Direction.NORTH,
                            BoundingBox.fromCorners(at.offset(-2, -1, -2), at.offset(2, 2, 2)),
                            true);
            site.containers.add(shelf);
            site.workstations.add(pot);
            village.buildings.put(shelf.asLong(), site);
            village.invalidateCaches();
            chef = ModEntities.TOWNSFOLK.get().create(level);
            chef.setNoAi(true);
            chef.setProfession(Profession.CHEF);
            chef.setVillageId(village.id);
            chef.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
            chef.setOnGround(true);
            chef.clearPurse();
            level.addFreshEntity(chef);
            village.residentsCache = List.of(chef);
            village.farms.assignHire(chef.getUUID(), shelf.asLong());
        }

        void supply(Item item, int count) {
            WorkSupplies.keep(
                    chef, WorkSupplies.withCost(new ItemStack(item, count), count * 100L));
        }

        KitchenPantry.Choice match(KitchenRecipes.Dish dish) {
            return new KitchenPantry(level, chef, site, List.of()).match(dish);
        }

        KitchenRecipes.Task plan() {
            return KitchenRecipes.plan(level, chef, site, p -> false, List.of());
        }

        void work(int ticks) {
            var goal = new ChefWorkGoal(chef);
            h.assertTrue(goal.canUse(), "Chef could not start work");
            goal.start();
            for (int i = 0; i < ticks && goal.canContinueToUse(); i++) goal.tick();
            goal.stop();
        }

        @Override
        public void close() {
            chef.discard();
            VillageSavedData.get(level).villages.remove(village.id);
        }
    }
}
