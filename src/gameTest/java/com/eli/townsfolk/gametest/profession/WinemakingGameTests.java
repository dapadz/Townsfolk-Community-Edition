package com.eli.townsfolk.gametest.profession;

import static com.eli.townsfolk.gametest.profession.Fixture.TEMPLATE;
import static com.eli.townsfolk.gametest.profession.Fixture.fixture;
import static com.eli.townsfolk.gametest.profession.Fixture.run;
import static com.eli.townsfolk.gametest.profession.Fixture.tickMachine;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.entity.ai.work.ProfessionWorkGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.food.DrinkWork;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import net.minecraft.core.BlockPos;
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

/** Checks vineyard jobs, grape processing, fermentation and bottling. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class WinemakingGameTests {
    @GameTest(template = TEMPLATE)
    public static void vineGrowerHarvestsWithoutBarrelOrBottles(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.VINEYARD);
        f.block(5, 1, 4, Blocks.FARMLAND.defaultBlockState());
        f.block(5, 2, 4, ModBlocks.GRAPE_CROP.get().getStateForAge(7));
        f.scan();
        var grower = f.folk(Profession.VINE_GROWER, 4, 2, 4);
        run(h, WorkGoals.create(grower, Profession.VINE_GROWER), 100);
        h.assertTrue(
                Shops.count(f.level, f.building, DrinkProduction::grapes) == 3,
                "Grower kept grapes instead of stocking the vineyard");
        h.assertTrue(
                grower.services.supplies.isEmpty(), "Grower should not reserve winery ingredients");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void wineryUsesChestSuppliesAndExcludesAlcoholFromMeals(GameTestHelper h) {
        h.assertTrue(
                !TradeTables.isEdible(new ItemStack(ModItems.MULLED_WINE.get()))
                        && !TradeTables.isEdible(new ItemStack(ModItems.WINE.get()))
                        && !TradeTables.isEdible(new ItemStack(ModItems.MUG_OF_BEER.get())),
                "Alcohol counted as lunch");
        if (DrinkProduction.prefersWineStation()) {
            h.succeed();
            return;
        }
        Fixture f = fixture(h, BuildingType.WINERY);
        f.block(5, 2, 4, Blocks.BARREL.defaultBlockState());
        f.scan();
        f.chest.setItem(0, new ItemStack(ModItems.GRAPES.get(), 2));
        f.chest.setItem(1, new ItemStack(Items.GLASS_BOTTLE));
        var maker = f.folk(Profession.WINEMAKER, 4, 2, 4);
        run(h, WorkGoals.create(maker, Profession.WINEMAKER), 100);
        h.assertTrue(
                Shops.count(f.level, f.building, DrinkProduction::wine) == 1
                        && f.chest.countItem(ModItems.GRAPES.get()) == 0
                        && f.chest.countItem(Items.GLASS_BOTTLE) == 0,
                "Separate winery failed to use a real batch from its chest");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void vineryGrowerPlantsAndPreservesLattice(GameTestHelper h) {
        if (!DrinkProduction.prefersWineStation()) {
            h.succeed();
            return;
        }
        Fixture f = fixture(h, BuildingType.VINEYARD);
        var lattice = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("vinery:oak_lattice"));
        f.block(5, 2, 4, lattice.defaultBlockState());
        f.scan();
        var grower = f.folk(Profession.VINE_GROWER, 4, 2, 4);
        var seeds =
                BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:jungle_grape_seeds_red"));
        var grapes = BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:jungle_grapes_red"));
        grower.services.supplies.addItem(new ItemStack(seeds));
        run(h, new ProfessionWorkGoal(grower), 100);
        var age = net.minecraft.world.level.block.state.properties.BlockStateProperties.AGE_4;
        var pos = f.at(5, 2, 4);
        var planted = f.level.getBlockState(pos);
        h.assertTrue(
                planted.getValue(age) == 1 && grower.services.supplies.isEmpty(),
                "Jungle grapes not planted on lattice");
        f.level.setBlock(pos, planted.setValue(age, 4), 3);
        run(h, new ProfessionWorkGoal(grower), 100);
        h.assertTrue(
                f.level.getBlockState(pos) == planted
                        && Shops.count(f.level, f.building, s -> s.is(grapes)) >= 3,
                "Harvest lost the lattice or native grapes");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void vineryPressPreservesGrapeVarietyAndRealBottles(GameTestHelper h) {
        if (!DrinkProduction.prefersWineStation()) {
            h.succeed();
            return;
        }
        Fixture f = fixture(h, BuildingType.WINERY);
        f.block(
                5,
                2,
                4,
                BuiltInRegistries.BLOCK
                        .get(ResourceLocation.parse("vinery:grapevine_pot"))
                        .defaultBlockState());
        f.scan();
        var maker = f.folk(Profession.WINEMAKER, 4, 2, 4);
        var grapes =
                BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:taiga_grapes_white"));
        var juice =
                BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:white_taiga_grapejuice"));
        var bottle = BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:wine_bottle"));
        maker.services.supplies.addItem(new ItemStack(grapes, 6));
        maker.services.supplies.addItem(new ItemStack(bottle, 2));
        for (int step = 0; step < 100; step++) {
            var task = DrinkWork.next(maker, f.building);
            if (task == null) break;
            task.perform();
        }
        h.assertTrue(
                Shops.count(f.level, f.building, s -> s.is(juice)) == 2
                        && maker.services.supplies.isEmpty(),
                "Press must turn six grapes and two real bottles into two juices of the same variety");
        h.assertTrue(
                DrinkProduction.emptyVessel(new ItemStack(juice)).is(bottle),
                "Missing Vinery bottle");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void vineryPreservesFinishedBottleComponents(GameTestHelper h) {
        if (!DrinkProduction.prefersWineStation()) {
            h.succeed();
            return;
        }
        Fixture f = fixture(h, BuildingType.WINERY);
        f.block(
                5,
                2,
                4,
                BuiltInRegistries.BLOCK
                        .get(ResourceLocation.parse("vinery:fermentation_barrel"))
                        .defaultBlockState());
        f.scan();
        var barrel = (Container) f.level.getBlockEntity(f.at(5, 2, 4));
        var wine =
                new ItemStack(
                        BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:red_wine")));
        var vintage = net.minecraft.network.chat.Component.literal("Vintage 12");
        wine.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, vintage);
        barrel.setItem(5, wine);
        var maker = f.folk(Profession.WINEMAKER, 4, 2, 4);
        run(h, new ProfessionWorkGoal(maker), 100);
        h.assertTrue(
                barrel.getItem(5).isEmpty()
                        && Shops.count(
                                        f.level,
                                        f.building,
                                        stack ->
                                                DrinkProduction.wine(stack)
                                                        && !TradeTables.isEdible(stack)
                                                        && vintage.equals(
                                                                stack.get(
                                                                        net.minecraft.core.component
                                                                                .DataComponents
                                                                                .CUSTOM_NAME)))
                                == 1,
                "Collection lost the native stack or duplicated the bottle");
        f.cleanup();
        h.succeed();
    }

    // The second trip runs three server ticks later. Concurrent tavern scenes can otherwise
    // change the shared clock to evening while the barrel is processing the juice.
    @GameTest(template = TEMPLATE, batch = "vinery_fermentation")
    public static void vineryLoadsRealBarrelAndWaitsForFermentation(GameTestHelper h) {
        if (!DrinkProduction.prefersWineStation()) {
            h.succeed();
            return;
        }
        Fixture f = fixture(h, BuildingType.WINERY);
        BlockPos pos = f.at(5, 2, 4);
        f.block(
                5,
                2,
                4,
                BuiltInRegistries.BLOCK
                        .get(ResourceLocation.parse("vinery:fermentation_barrel"))
                        .defaultBlockState());
        f.scan();
        var maker = f.folk(Profession.WINEMAKER, 4, 2, 4);
        var juice = BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:red_grapejuice"));
        maker.services.supplies.addItem(new ItemStack(juice));
        maker.services.supplies.addItem(new ItemStack(Items.SUGAR));
        var container = (Container) f.level.getBlockEntity(pos);
        run(h, new ProfessionWorkGoal(maker), 100);
        h.assertTrue(container.getItem(0).is(juice), "Juice was not loaded into Vinery's barrel");
        h.runAfterDelay(
                3,
                () -> {
                    h.assertTrue(
                            ResidentRoutine.phase(maker) == Schedule.Activity.WORK,
                            "Winemaker lost the work shift between deliveries at "
                                    + f.level.getDayTime());
                    h.assertTrue(
                            container.getItem(0).isEmpty()
                                    && container
                                            .getItem(4)
                                            .is(
                                                    BuiltInRegistries.ITEM.get(
                                                            ResourceLocation.parse(
                                                                    "vinery:wine_bottle"))),
                            "Vinery did not drain the juice and return the bottle");
                    run(h, new ProfessionWorkGoal(maker), 100);
                    h.assertTrue(
                            container.getItem(1).is(Items.SUGAR)
                                    && container.getItem(5).isEmpty()
                                    && Shops.count(f.level, f.building, DrinkProduction::wine) == 0,
                            "Vinery recipe was not loaded or wine appeared before fermentation");
                    tickMachine(
                            f,
                            pos,
                            f.level.getBlockEntity(pos).getType(),
                            () -> !container.getItem(5).isEmpty());
                    h.assertTrue(
                            DrinkProduction.wine(container.getItem(5)),
                            "Native fermentation never completed");
                    run(h, new ProfessionWorkGoal(maker), 100);
                    h.assertTrue(
                            container.getItem(5).isEmpty()
                                    && Shops.count(f.level, f.building, DrinkProduction::wine) == 1
                                    && container.getItem(1).isEmpty()
                                    && container.getItem(4).isEmpty(),
                            "Barrel bottle was not collected exactly once");
                    f.cleanup();
                    h.succeed();
                });
    }

    @GameTest(template = TEMPLATE)
    public static void winemakerHarvestsAndBottlesWine(GameTestHelper h) {
        if (DrinkProduction.prefersWineStation()) {
            h.succeed();
            return;
        }
        Fixture f = fixture(h, BuildingType.VINEYARD);
        f.block(6, 2, 4, Blocks.BARREL.defaultBlockState());
        f.block(5, 1, 4, Blocks.FARMLAND.defaultBlockState());
        f.block(
                5,
                2,
                4,
                ModBlocks.GRAPE_CROP
                        .get()
                        .defaultBlockState()
                        .setValue(net.minecraft.world.level.block.CropBlock.AGE, 7));
        f.scan();
        TownsfolkEntity winemaker = f.folk(Profession.WINEMAKER, 4, 2, 4);
        run(h, new ProfessionWorkGoal(winemaker), 100);
        h.assertTrue(
                winemaker.services.supplies.countItem(ModItems.GRAPES.get()) == 2,
                "Harvest not reserved");
        h.assertTrue(
                f.level
                                .getBlockState(f.at(5, 2, 4))
                                .getValue(net.minecraft.world.level.block.CropBlock.AGE)
                        == 0,
                "Crop did not reset");
        winemaker.services.supplies.addItem(new ItemStack(Items.GLASS_BOTTLE));
        run(h, new ProfessionWorkGoal(winemaker), 100);
        h.assertTrue(
                Shops.count(f.level, f.building, t -> t.is(ModItems.WINE.get())) == 1,
                "Wine missing");
        h.assertTrue(
                winemaker.services.supplies.countItem(ModItems.GRAPES.get()) == 0,
                "Wine did not consume grapes");
        f.cleanup();
        h.succeed();
    }
}
