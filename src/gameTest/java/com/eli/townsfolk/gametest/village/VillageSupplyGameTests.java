package com.eli.townsfolk.gametest.village;

import static com.eli.townsfolk.gametest.village.VillageTestScene.ROOM;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.gametest.HusbandryGameTests;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Follows ingredients, tools and workshop goods through production and trade. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageSupplyGameTests {
    @GameTest(template = ROOM, batch = "seed_economy", timeoutTicks = 900)
    public static void herbalistGathersSeedsAndFarmerPaysToPlantThem(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        h.setBlock(new BlockPos(3, 2, 4), Blocks.BARREL);
        h.setBlock(new BlockPos(4, 2, 4), Blocks.BREWING_STAND);
        h.setBlock(new BlockPos(4, 2, 5), Blocks.CAULDRON);
        h.setBlock(new BlockPos(2, 2, 4), Blocks.SHORT_GRASS);
        h.setBlock(new BlockPos(9, 1, 4), Blocks.FARMLAND);
        h.setBlock(new BlockPos(10, 2, 5), Blocks.BARREL);
        var hut =
                s.register(
                        BuildingType.HERBALIST_HUT,
                        List.of(s.box(2, 1, 2, 5, 4, 7)),
                        s.entrance(2, 5));
        hut.enclosed = true;
        var farm =
                s.register(BuildingType.FARM, List.of(s.box(8, 1, 2, 12, 4, 7)), s.entrance(8, 5));
        var herbalist = s.folk(Profession.HERBALIST, 3, 5);
        var farmer = s.folk(Profession.FARMER, 9, 5);
        farmer.setTool(new ItemStack(Items.STONE_HOE));
        farmer.credit(200);
        s.village.farms.assignHire(herbalist.getUUID(), hut.framePos.asLong());
        s.village.farms.assignHire(farmer.getUUID(), farm.framePos.asLong());
        herbalist.setNoAi(false);
        farmer.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () -> {
                            h.assertTrue(
                                    s.level.getBlockState(s.at(9, 2, 4)).is(Blocks.WHEAT)
                                            && herbalist.getPurse() > 0
                                            && herbalist.getPurse() + farmer.getPurse() == 200,
                                    "No paid seed purchase and planting. Herbalist "
                                            + herbalist.getWorkStatus().getString()
                                            + " farmer "
                                            + farmer.getWorkStatus().getString());
                        })
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "poultry_sale", timeoutTicks = 900)
    public static void poultryKeeperStocksEggsAtTheCoopWithoutTreasuryPayment(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        BlockPos output = s.at(3, 2, 4), warehouse = s.at(9, 2, 6);
        for (BlockPos chest : List.of(output, warehouse))
            s.level.setBlock(chest, Blocks.BARREL.defaultBlockState(), 3);
        HusbandryGameTests.pen(h, 6, 8);
        h.setBlock(new BlockPos(4, 2, 3), Blocks.HAY_BLOCK);
        var coop =
                s.register(
                        BuildingType.CHICKEN_COOP,
                        List.of(s.box(2, 1, 2, 6, 4, 8)),
                        s.entrance(2, 5));
        s.register(BuildingType.STORAGE, List.of(s.box(8, 1, 2, 12, 4, 8)), s.entrance(8, 6));
        var hen = h.spawnWithNoFreeWill(EntityType.CHICKEN, 4, 2, 6);
        com.eli.townsfolk.village.farming.AnimalCare.markFed(s.level, hen);
        var egg = h.spawnItem(Items.EGG, 5.5F, 2.2F, 6.5F);
        var keeper = s.folk(Profession.POULTRY_KEEPER, 3, 6);
        keeper.setNoAi(false);
        int purse = keeper.getPurse(), treasury = s.village.coffers;
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        !egg.isAlive()
                                                && Shops.count(
                                                                s.level,
                                                                coop,
                                                                stack -> stack.is(Items.EGG))
                                                        == 1
                                                && s.village.farms.get(keeper.getUUID()).building()
                                                        == coop.framePos.asLong(),
                                        "Egg was not stocked at the coop"))
                .thenExecute(
                        () ->
                                h.assertTrue(
                                        keeper.getPurse() == purse
                                                && s.village.coffers == treasury
                                                && StorageAccess.container(s.level, warehouse)
                                                                .countItem(Items.EGG)
                                                        == 0,
                                        "Stocking eggs changed a wallet or used the old warehouse"))
                .thenExecute(hen::discard)
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "poultry_shop_order", timeoutTicks = 900)
    public static void kitchenBuysEggsCooksThemAndSellsAMeal(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        h.setBlock(new BlockPos(3, 2, 4), Blocks.BARREL);
        h.setBlock(new BlockPos(9, 2, 5), Blocks.SMOKER);
        h.setBlock(new BlockPos(10, 2, 5), Blocks.BARREL);
        var coop =
                s.register(
                        BuildingType.CHICKEN_COOP,
                        List.of(s.box(2, 1, 2, 5, 4, 8)),
                        s.entrance(2, 5));
        var kitchen =
                s.register(
                        BuildingType.KITCHEN, List.of(s.box(6, 1, 2, 12, 4, 10)), s.entrance(6, 4));
        var seller = s.folk(Profession.POULTRY_KEEPER, 3, 6);
        var cook = s.folk(Profession.CHEF, 8, 5);
        var customer = s.folk(Profession.FARMER, 10, 6);
        s.village.farms.assignHire(seller.getUUID(), coop.framePos.asLong());
        s.village.farms.assignHire(cook.getUUID(), kitchen.framePos.asLong());
        StorageAccess.container(s.level, s.at(3, 2, 4))
                .setItem(0, ModComponents.mark(new ItemStack(Items.EGG, 4)));
        cook.credit(400);
        customer.credit(400);
        h.assertTrue(
                Shops.isKeeperOf(s.village, coop, seller)
                        && Shops.count(s.level, coop, stack -> stack.is(Items.EGG)) == 4,
                "The coop is not offering the eggs");
        cook.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        Shops.count(
                                                        s.level,
                                                        kitchen,
                                                        stack -> stack.is(ModItems.FRIED_EGG.get()))
                                                == 4,
                                        "The cook did not purchase and cook the eggs. Status "
                                                + cook.getWorkStatus().getString()
                                                + " at "
                                                + cook.blockPosition()
                                                + " coins "
                                                + cook.getPurse()
                                                + " seller "
                                                + seller.getPurse()
                                                + " eggs "
                                                + cook.inventory.countItem(Items.EGG)
                                                + "/"
                                                + cook.services.supplies.countItem(Items.EGG)
                                                + " shelf "
                                                + Shops.count(
                                                        s.level, coop, stack -> stack.is(Items.EGG))
                                                + " fried eggs held "
                                                + cook.inventory.countItem(ModItems.FRIED_EGG.get())
                                                + " active "
                                                + cook.goalSelector.getAvailableGoals().stream()
                                                        .filter(goal -> goal.isRunning())
                                                        .map(
                                                                goal ->
                                                                        goal.getGoal()
                                                                                .getClass()
                                                                                .getSimpleName())
                                                        .toList()))
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    seller.getPurse() > 0
                                            && cook.getPurse() + seller.getPurse() == 400
                                            && StorageAccess.container(s.level, s.at(3, 2, 4))
                                                            .countItem(Items.EGG)
                                                    == 0,
                                    "Purchase did not pay the poultry keeper");
                            ItemStack meal = customer.buyMealAt(s.village, s.at(10, 2, 5), kitchen);
                            h.assertTrue(
                                    meal.is(ModItems.FRIED_EGG.get())
                                            && customer.getPurse() < 400
                                            && cook.getPurse()
                                                            + seller.getPurse()
                                                            + customer.getPurse()
                                                    == 800,
                                    "Meal did not pay the cook");
                            h.assertTrue(
                                    Shops.count(
                                                    s.level,
                                                    kitchen,
                                                    stack -> stack.is(ModItems.FRIED_EGG.get()))
                                            == 3,
                                    "Meal stock was not debited");
                        })
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "industrial_economy", timeoutTicks = 1500)
    public static void smithSellsIngotsAndToolmakerSuppliesMiner(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        h.setBlock(new BlockPos(4, 2, 5), Blocks.FURNACE);
        h.setBlock(new BlockPos(3, 2, 4), Blocks.BARREL);
        h.setBlock(new BlockPos(9, 2, 5), Blocks.CRAFTING_TABLE);
        h.setBlock(new BlockPos(10, 2, 5), Blocks.BARREL);
        var forge =
                s.register(BuildingType.FORGE, List.of(s.box(2, 1, 2, 5, 4, 8)), s.entrance(2, 5));
        var workshop =
                s.register(
                        BuildingType.TOOL_WORKSHOP,
                        List.of(s.box(6, 1, 2, 12, 4, 10)),
                        s.entrance(6, 4));
        forge.enclosed = true;
        var smith = s.folk(Profession.BLACKSMITH, 4, 4);
        var maker = s.folk(Profession.TOOLMAKER, 9, 6);
        var miner = s.folk(Profession.MINER, 11, 8);
        s.village.farms.assignHire(smith.getUUID(), forge.framePos.asLong());
        s.village.farms.assignHire(maker.getUUID(), workshop.framePos.asLong());
        smith.services.supplies.addItem(new ItemStack(Items.RAW_IRON, 4));
        smith.services.supplies.addItem(new ItemStack(Items.COAL));
        maker.services.supplies.addItem(new ItemStack(Items.OAK_LOG));
        maker.credit(400);
        miner.credit(500);
        smith.setNoAi(false);
        maker.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        Shops.count(
                                                        s.level,
                                                        workshop,
                                                        stack -> stack.is(Items.IRON_PICKAXE))
                                                == 1,
                                        "The toolmaker did not buy ingots and make the pickaxe. Smith "
                                                + smith.getWorkStatus().getString()
                                                + " maker "
                                                + maker.getWorkStatus().getString()
                                                + " coins "
                                                + smith.getPurse()
                                                + "/"
                                                + maker.getPurse()
                                                + " stored ingots "
                                                + Shops.count(
                                                        s.level,
                                                        forge,
                                                        stack -> stack.is(Items.IRON_INGOT))
                                                + " maker ingots "
                                                + maker.services.supplies.countItem(
                                                        Items.IRON_INGOT)
                                                + "/"
                                                + maker.inventory.countItem(Items.IRON_INGOT)
                                                + " wood "
                                                + maker.services.supplies.countItem(Items.OAK_LOG)
                                                + " place "
                                                + maker.blockPosition()))
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    smith.getPurse() > 0
                                            && maker.getPurse() + smith.getPurse() == 400
                                            && smith.services.supplies.countItem(Items.RAW_IRON)
                                                    == 0,
                                    "The smith did not smelt and sell the ingots");
                            BlockPos at = s.at(10, 2, 6);
                            miner.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
                            ItemStack pickaxe =
                                    miner.buyAt(
                                            s.village,
                                            s.at(10, 2, 5),
                                            workshop,
                                            stack -> stack.is(Items.IRON_PICKAXE),
                                            1,
                                            false,
                                            2.8);
                            h.assertTrue(
                                    pickaxe.is(Items.IRON_PICKAXE)
                                            && maker.getPurse()
                                                            + smith.getPurse()
                                                            + miner.getPurse()
                                                    == 900,
                                    "The miner did not pay the toolmaker");
                        })
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "food_counter")
    public static void aVisibleLidIsReachableButASealedCounterIsNot(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        h.setBlock(new BlockPos(9, 2, 5), Blocks.SMOKER);
        h.setBlock(new BlockPos(10, 2, 5), Blocks.BARREL);
        var buyer = s.folk(Profession.UNEMPLOYED, 8, 4);
        var barrel = s.at(10, 2, 5);
        h.assertTrue(
                com.eli.townsfolk.entity.ai.nav.NavigationTargets.atInteraction(
                        buyer, barrel, null, 2.5),
                "The stove hid the middle of the barrel but its lid was plainly visible");
        h.setBlock(new BlockPos(9, 3, 5), Blocks.STONE);
        h.assertTrue(
                !com.eli.townsfolk.entity.ai.nav.NavigationTargets.atInteraction(
                        buyer, barrel, null, 2.5),
                "The second sight check reached through a wall");
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "tavern_supplies", timeoutTicks = 1200)
    public static void tavernBuysBeerFromTheBrewer(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        h.setBlock(new BlockPos(9, 2, 5), Blocks.NOTE_BLOCK);
        h.setBlock(new BlockPos(10, 2, 5), Blocks.BARREL);
        BlockPos cellar = s.at(3, 2, 6);
        s.level.setBlock(cellar, Blocks.BARREL.defaultBlockState(), 3);
        h.setBlock(new BlockPos(4, 1, 7), Blocks.FARMLAND);
        Building tavern =
                s.register(
                        BuildingType.TAVERN, List.of(s.box(6, 1, 2, 12, 5, 10)), s.entrance(6, 4));
        Building brewery = s.register(BuildingType.BREWERY, List.of(s.box(2, 1, 5, 5, 4, 8)));
        StorageAccess.container(s.level, cellar)
                .setItem(0, ModComponents.mark(new ItemStack(ModItems.MUG_OF_BEER.get(), 6)));
        var brewer = s.folk(Profession.BREWER, 4, 6);
        s.village.farms.assignHire(brewer.getUUID(), brewery.framePos.asLong());
        var keeper = s.folk(Profession.TAVERN_KEEPER, 8, 5);
        keeper.credit(2000);
        int balance = brewer.getPurse();
        keeper.setNoAi(false);
        s.level.setDayTime(2500);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        keeper.inventoryHas(
                                                        stack ->
                                                                stack.is(
                                                                        ModItems.MUG_OF_BEER.get()))
                                                || Shops.count(
                                                                s.level,
                                                                tavern,
                                                                stack ->
                                                                        stack.is(
                                                                                ModItems.MUG_OF_BEER
                                                                                        .get()))
                                                        > 0,
                                        "Keeper never collected the beer"))
                .thenExecute(
                        () ->
                                h.assertTrue(
                                        Shops.count(
                                                                s.level,
                                                                brewery,
                                                                stack ->
                                                                        stack.is(
                                                                                ModItems.MUG_OF_BEER
                                                                                        .get()))
                                                        < 6
                                                && brewer.getPurse() > balance,
                                        "Brewer did not sell stock to the tavern"))
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "artist_supplies", timeoutTicks = 1500)
    public static void artistBuysPigmentFromTheGardenAndPaints(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        h.setBlock(new BlockPos(9, 2, 5), Blocks.CRAFTING_TABLE);
        h.setBlock(new BlockPos(10, 2, 5), Blocks.BARREL);
        h.setBlock(new BlockPos(4, 1, 7), Blocks.FARMLAND);
        h.setBlock(new BlockPos(4, 2, 5), Blocks.CRAFTING_TABLE);
        BlockPos shop = s.at(3, 2, 6);
        s.level.setBlock(shop, Blocks.BARREL.defaultBlockState(), 3);
        Building workshop =
                s.register(
                        BuildingType.WORKSHOP,
                        List.of(s.box(6, 1, 2, 12, 5, 10)),
                        s.entrance(6, 4));
        Building garden = s.register(BuildingType.FLOWER_GARDEN, List.of(s.box(2, 1, 5, 5, 4, 8)));
        StorageAccess.container(s.level, shop)
                .setItem(0, ModComponents.mark(new ItemStack(Items.RED_DYE, 3)));
        var gardener = s.folk(Profession.GARDENER, 4, 6);
        s.village.farms.assignHire(gardener.getUUID(), garden.framePos.asLong());
        var artist = s.folk(Profession.ARTIST, 8, 5);
        artist.credit(2000);
        artist.services.supplies.addItem(new ItemStack(Items.STICK, 8));
        artist.services.supplies.addItem(new ItemStack(Items.WHITE_WOOL));
        int balance = gardener.getPurse();
        artist.setNoAi(false);
        s.level.setDayTime(2500);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        artist.inventory.countItem(Items.PAINTING) > 0
                                                || Shops.count(
                                                                s.level,
                                                                workshop,
                                                                stack -> stack.is(Items.PAINTING))
                                                        > 0,
                                        "Artist never painted"))
                .thenExecute(
                        () ->
                                h.assertTrue(
                                        gardener.getPurse() > balance
                                                && Shops.count(
                                                                s.level,
                                                                garden,
                                                                stack -> stack.is(Items.RED_DYE))
                                                        < 3,
                                        "Artist never paid the gardener"))
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }
}
