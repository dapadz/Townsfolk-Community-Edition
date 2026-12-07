package com.eli.townsfolk.gametest.profession;

import static com.eli.townsfolk.gametest.profession.Fixture.TEMPLATE;
import static com.eli.townsfolk.gametest.profession.Fixture.fixture;
import static com.eli.townsfolk.gametest.profession.Fixture.run;
import static com.eli.townsfolk.gametest.profession.Fixture.tickMachine;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.food.DrinkWork;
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
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks hop cultivation, native brewing equipment and drink recipe selection. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class BreweryGameTests {
    @GameTest(template = TEMPLATE)
    public static void brewerPlantsHopsAndBrewsBeer(GameTestHelper h) {
        if (DrinkProduction.prefersBeerStation()) {
            h.succeed();
            return;
        }
        Fixture f = fixture(h, BuildingType.BREWERY);
        f.block(5, 2, 5, Blocks.BARREL.defaultBlockState());
        f.block(5, 1, 4, Blocks.FARMLAND.defaultBlockState());
        f.scan();
        var brewer = f.folk(Profession.BREWER, 4, 2, 4);
        brewer.services.supplies.addItem(new ItemStack(ModItems.HOP_SEEDS.get()));
        run(h, WorkGoals.create(brewer, Profession.BREWER), 100);
        h.assertTrue(
                f.level.getBlockState(f.at(5, 2, 4)).is(ModBlocks.HOP_CROP.get())
                        && brewer.services.supplies.isEmpty(),
                "Brewer did not plant the seed");
        f.block(5, 2, 4, ModBlocks.HOP_CROP.get().getStateForAge(7));
        run(h, WorkGoals.create(brewer, Profession.BREWER), 100);
        h.assertTrue(
                brewer.services.supplies.countItem(ModItems.HOPS.get()) == 2,
                "Brewer did not harvest ripe hops");
        brewer.services.supplies.addItem(new ItemStack(Items.WHEAT, 3));
        run(h, WorkGoals.create(brewer, Profession.BREWER), 100);
        h.assertTrue(
                Shops.count(f.level, f.building, t -> t.is(ModItems.MUG_OF_BEER.get())) == 2
                        && brewer.services.supplies.isEmpty(),
                "Brewing did not turn hops and grain into sale stock");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void breweryFillsAndStartsRealKettle(GameTestHelper h) {
        if (!DrinkProduction.prefersBeerStation()) {
            h.succeed();
            return;
        }
        runBrewery(h, "wooden", false);
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void breweryCollectsRealBeerAndSpendsOneMug(GameTestHelper h) {
        if (!DrinkProduction.prefersBeerStation()) {
            h.succeed();
            return;
        }
        // Netherite stations have deterministic native production without timed random events.
        runBrewery(h, "netherite", true);
        h.succeed();
    }

    private static void runBrewery(GameTestHelper h, String material, boolean finish) {
        Fixture f = fixture(h, BuildingType.BREWERY);
        BlockPos pos = f.at(6, 2, 5);
        var block =
                BuiltInRegistries.BLOCK.get(
                        ResourceLocation.parse("brewery:" + material + "_brewingstation"));
        var state =
                block.defaultBlockState()
                        .setValue(
                                net.minecraft.world.level.block.state.properties
                                        .BlockStateProperties.HORIZONTAL_FACING,
                                Direction.NORTH);
        f.block(6, 2, 5, state);
        block.setPlacedBy(f.level, pos, state, null, new ItemStack(block));
        if (finish)
            f.block(
                    5,
                    2,
                    4,
                    BuiltInRegistries.BLOCK
                            .get(ResourceLocation.parse("farm_and_charm:silo_wood"))
                            .defaultBlockState());
        f.scan();
        var brewer = f.folk(Profession.BREWER, 4, 2, 4);
        brewer.services.supplies.addItem(new ItemStack(Items.WATER_BUCKET));
        brewer.services.supplies.addItem(new ItemStack(Items.COAL));
        for (String id :
                List.of(
                        "brewery:hops",
                        finish ? "farm_and_charm:barley" : "brewery:dried_barley",
                        "farm_and_charm:yeast",
                        "brewery:beer_mug"))
            brewer.services.supplies.addItem(
                    new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id))));
        if (finish) {
            var dry = DrinkWork.next(brewer, f.building);
            BlockPos silo = f.at(5, 2, 4);
            h.assertTrue(
                    dry != null && dry.target().equals(silo),
                    "Fresh barley was not sent to the silo");
            dry.perform();
            var machine = f.level.getBlockEntity(silo);
            tickMachine(
                    f, silo, machine.getType(), () -> !((Container) machine).getItem(81).isEmpty());
            var collect = DrinkWork.next(brewer, f.building);
            h.assertTrue(
                    collect != null && collect.target().equals(silo),
                    "Dried barley was not collected");
            collect.perform();
        }
        for (int step = 0; step < 6; step++) {
            var task = DrinkWork.next(brewer, f.building);
            h.assertTrue(task != null, "Could not load brewery at step " + step);
            h.assertTrue(
                    DrinkWork.next(brewer, f.building) == null, "Two reservations for one kettle");
            task.perform();
        }
        h.assertTrue(
                f.level
                                .getBlockEntity(pos)
                                .saveWithoutMetadata(f.level.registryAccess())
                                .getBoolean("started")
                        && brewer.services.supplies.countItem(Items.BUCKET) == 1
                        && Shops.count(f.level, f.building, DrinkProduction::beer) == 0,
                "Kettle should be running with a returned bucket and no instant beer");
        if (finish) {
            var machine = f.level.getBlockEntity(pos);
            var contents = (Container) machine;
            tickMachine(f, pos, machine.getType(), contents::isEmpty);
            var serve = DrinkWork.next(brewer, f.building);
            h.assertTrue(serve != null, "No beer ready after native brewing");
            serve.perform();
            var mug = BuiltInRegistries.ITEM.get(ResourceLocation.parse("brewery:beer_mug"));
            h.assertTrue(
                    Shops.count(f.level, f.building, DrinkProduction::beer) == 1
                            && brewer.services.supplies.countItem(mug) == 0,
                    "One mug must contain one native beer");
            h.assertTrue(
                    DrinkWork.next(brewer, f.building) == null,
                    "A second beer was drawn without a mug");
        }
        f.cleanup();
    }

    @GameTest(template = TEMPLATE)
    public static void nativeDrinkRecipesReplaceBaseCrafts(GameTestHelper h) {
        var recipes = h.getLevel().getRecipeManager();
        h.assertTrue(
                recipes.byKey(ResourceLocation.parse("townsfolk:wine")).isPresent()
                                != DrinkProduction.prefersWineStation()
                        && recipes.byKey(ResourceLocation.parse("townsfolk:mug_of_beer"))
                                        .isPresent()
                                != DrinkProduction.prefersBeerStation(),
                "A native production mod did not disable the instant crafting recipe");
        h.succeed();
    }
}
