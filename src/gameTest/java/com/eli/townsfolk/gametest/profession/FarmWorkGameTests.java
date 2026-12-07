package com.eli.townsfolk.gametest.profession;

import static com.eli.townsfolk.gametest.profession.Fixture.TEMPLATE;
import static com.eli.townsfolk.gametest.profession.Fixture.fixture;
import static com.eli.townsfolk.gametest.profession.Fixture.run;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.entity.ai.farming.HusbandryWorkGoal;
import com.eli.townsfolk.entity.ai.work.ProfessionWorkGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.HarvestReport;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.AnimalCare;
import com.eli.townsfolk.village.farming.Orchard;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks livestock care, crop reserves, orchard harvests and flower gardens. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class FarmWorkGameTests {
    @GameTest(template = TEMPLATE)
    public static void honeyAndMilkConsumeContainers(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.APIARY);
        f.block(
                5,
                2,
                4,
                Blocks.BEEHIVE
                        .defaultBlockState()
                        .setValue(net.minecraft.world.level.block.BeehiveBlock.HONEY_LEVEL, 5));
        f.scan();
        TownsfolkEntity keeper = f.folk(Profession.BEEKEEPER, 4, 2, 4);
        keeper.services.supplies.addItem(new ItemStack(Items.GLASS_BOTTLE));
        run(h, new ProfessionWorkGoal(keeper), 100);
        h.assertTrue(
                Shops.count(f.level, f.building, s -> s.is(Items.HONEY_BOTTLE)) == 1,
                "Honey missing");
        h.assertTrue(
                f.level
                                .getBlockState(f.at(5, 2, 4))
                                .getValue(net.minecraft.world.level.block.BeehiveBlock.HONEY_LEVEL)
                        == 0,
                "Honey duplicated");
        h.assertTrue(
                keeper.services.supplies.countItem(Items.GLASS_BOTTLE) == 0,
                "Honey did not consume a bottle");
        f.block(5, 2, 4, Blocks.AIR.defaultBlockState());
        f.building.type = BuildingType.COWSHED;
        f.building.resetAnimalSettings();
        keeper.setProfession(Profession.DAIRYMAN);
        verifyMilking(f, keeper, h.spawnWithNoFreeWill(EntityType.COW, 5, 2, 4));
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void dairymanFindsAndMilksGoatWithoutACowshed(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.GOAT_PEN);
        var keeper = f.folk(Profession.DAIRYMAN, 4, 2, 4);
        verifyMilking(f, keeper, h.spawnWithNoFreeWill(EntityType.GOAT, 5, 2, 4));
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void cattleKeeperStocksMilkWithoutDairyman(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.COWSHED);
        var keeper = f.folk(Profession.CATTLE_KEEPER, 4, 2, 4);
        verifyMilking(f, keeper, h.spawnWithNoFreeWill(EntityType.COW, 5, 2, 4));
        f.cleanup();
        h.succeed();
    }

    private static void verifyMilking(Fixture f, TownsfolkEntity keeper, Animal animal) {
        var h = f.helper;
        f.building.buyAnimals = false;
        for (int x = 2; x <= 10; x++)
            for (int z = 2; z <= 10; z++) {
                if (x == 2 || x == 10 || z == 2 || z == 10)
                    f.block(x, 2, z, Blocks.SPRUCE_FENCE.defaultBlockState());
            }
        f.block(
                2,
                2,
                6,
                Blocks.SPRUCE_FENCE_GATE
                        .defaultBlockState()
                        .setValue(FenceGateBlock.FACING, Direction.WEST));
        if (AnimalCare.available()) {
            var feeder =
                    BuiltInRegistries.BLOCK
                            .getOptional(ResourceLocation.parse("farm_and_charm:feeding_trough"))
                            .orElseThrow();
            var drinker =
                    BuiltInRegistries.BLOCK
                            .getOptional(ResourceLocation.parse("farm_and_charm:water_trough"))
                            .orElseThrow();
            f.block(7, 2, 4, feeder.defaultBlockState());
            var water = (IntegerProperty) drinker.getStateDefinition().getProperty("level");
            f.block(7, 2, 6, drinker.defaultBlockState().setValue(water, 3));
        }
        f.scan();
        AnimalCare.markFed(f.level, animal);
        h.assertTrue(ProfessionBuildings.equipped(f.level, f.building), "Pen is not equipped");
        h.assertTrue(
                ProfessionBuildings.workplace(keeper) == f.building,
                "Worker failed to find " + f.building.type);
        java.util.function.Supplier<Goal> task =
                keeper.getProfession() == Profession.CATTLE_KEEPER
                        ? () -> new HusbandryWorkGoal(keeper, Profession.CATTLE_KEEPER)
                        : () -> new ProfessionWorkGoal(keeper);
        keeper.services.supplies.addItem(new ItemStack(Items.BUCKET, 2));
        f.building.produceMilk = false;
        h.assertTrue(!task.get().canUse(), "Worker ignored disabled milking");
        f.building.produceMilk = true;
        run(h, task.get(), 100);
        h.assertTrue(
                Shops.count(f.level, f.building, s -> s.is(Items.MILK_BUCKET)) == 1,
                "Milk missing");
        h.assertTrue(
                Shops.count(
                                f.level,
                                f.building,
                                s ->
                                        s.is(Items.MILK_BUCKET)
                                                && Shops.isStock(keeper.getProfession(), s))
                        == 1,
                "Worker does not recognise the milk as their own product");
        h.assertTrue(
                keeper.services.supplies.countItem(Items.BUCKET) == 1,
                "Milking did not consume exactly one bucket");
        h.assertTrue(!task.get().canUse(), "Animal milked twice without cooldown");
        animal.discard();
    }

    @GameTest(template = TEMPLATE)
    public static void gardenerPlantsFlowersAndGrindsDyes(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.FLOWER_GARDEN);
        f.block(5, 2, 5, Blocks.CRAFTING_TABLE.defaultBlockState());
        f.block(5, 1, 4, Blocks.FARMLAND.defaultBlockState());
        f.scan();
        var gardener = f.folk(Profession.GARDENER, 4, 2, 4);
        gardener.services.supplies.addItem(new ItemStack(ModItems.FLOWER_SEEDS.get()));
        run(h, WorkGoals.create(gardener, Profession.GARDENER), 100);
        h.assertTrue(
                f.level.getBlockState(f.at(5, 2, 4)).is(ModBlocks.FLOWER_CROP.get())
                        && gardener.services.supplies.isEmpty(),
                "Gardener did not plant the seeds");
        f.block(5, 2, 4, ModBlocks.FLOWER_CROP.get().getStateForAge(7));
        run(h, WorkGoals.create(gardener, Profession.GARDENER), 100);
        h.assertTrue(
                WorkSupplies.count(
                                gardener.services.supplies,
                                s -> s.is(net.minecraft.tags.ItemTags.FLOWERS))
                        == 2,
                "Gardener did not harvest ripe flowers");
        run(h, WorkGoals.create(gardener, Profession.GARDENER), 100);
        h.assertTrue(
                WorkSupplies.count(
                                        gardener.services.supplies,
                                        s -> s.is(net.minecraft.tags.ItemTags.FLOWERS))
                                == 1
                        && Shops.count(
                                        f.level,
                                        f.building,
                                        s ->
                                                s.getItem()
                                                        instanceof net.minecraft.world.item.DyeItem)
                                == 1,
                "Flower was not processed into dye for sale");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void orchardPickingPreservesBushAndVineryLeaves(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.ORCHARD);
        f.block(5, 1, 4, Blocks.DIRT.defaultBlockState());
        f.block(
                5,
                2,
                4,
                Blocks.SWEET_BERRY_BUSH
                        .defaultBlockState()
                        .setValue(net.minecraft.world.level.block.SweetBerryBushBlock.AGE, 3));
        f.scan();
        var gardener = f.folk(Profession.GARDENER, 4, 2, 4);
        h.assertTrue(
                f.village.workplaces(Profession.GARDENER).contains(f.building),
                "Orchard is not a gardener workplace");
        run(h, new ProfessionWorkGoal(gardener), 100);
        h.assertTrue(
                f.level
                                        .getBlockState(f.at(5, 2, 4))
                                        .getValue(
                                                net.minecraft.world.level.block.SweetBerryBushBlock
                                                        .AGE)
                                == 1
                        && Shops.count(f.level, f.building, Orchard::fruit) == 2,
                "Bush was destroyed or fruit disappeared");
        var leaves =
                BuiltInRegistries.BLOCK
                        .getOptional(ResourceLocation.parse("vinery:apple_leaves"))
                        .orElse(null);
        if (leaves != null) {
            var ripe =
                    (net.minecraft.world.level.block.state.properties.BooleanProperty)
                            leaves.getStateDefinition().getProperty("has_apples");
            var age = (IntegerProperty) leaves.getStateDefinition().getProperty("age");
            f.block(5, 2, 5, leaves.defaultBlockState().setValue(ripe, true).setValue(age, 2));
            h.assertTrue(
                    Orchard.crop(f.level, f.building, f.at(5, 2, 5)).isEmpty(),
                    "Picked an immature apple");
            f.block(5, 2, 5, leaves.defaultBlockState().setValue(ripe, true).setValue(age, 3));
            f.scan();
            run(h, new ProfessionWorkGoal(gardener), 100);
            h.assertTrue(
                    !f.level.getBlockState(f.at(5, 2, 5)).getValue(ripe)
                            && Shops.count(f.level, f.building, s -> s.is(Items.APPLE)) == 1,
                    "Vinery apple state or stock was not updated");
        }
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void fieldRulesAndSaleReserveSurviveReload(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.FARM);
        f.block(5, 1, 4, Blocks.FARMLAND.defaultBlockState());
        f.block(5, 1, 5, Blocks.FARMLAND.defaultBlockState());
        f.scan();
        int single = AgriculturalFields.Mode.SINGLE.ordinal();
        h.assertTrue(
                HarvestReport.configure(f.level, f.building, 0, single, "minecraft:carrot")
                        && !HarvestReport.configure(
                                f.level, f.building, 1, single, "minecraft:potato")
                        && !HarvestReport.configure(
                                f.level, f.building, 0, single, "minecraft:bedrock"),
                "Accepted invalid field settings");
        var restored = Building.load(f.building.save());
        h.assertTrue(
                restored.agriculture.get(0).seedId().equals("minecraft:carrot"),
                "Lost field rules on reload");
        var stock = com.eli.townsfolk.component.ModComponents.mark(new ItemStack(Items.CARROT, 7));
        f.chest.setItem(0, stock);
        var pos = f.at(3, 2, 3);
        h.assertTrue(
                f.village.economy.forSale(f.level, f.building, pos, stock) == 5
                        && f.village.economy.unreserved(f.level, pos, stock) == 7,
                "Seed buffer was sold or farmer cannot access stock");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void flowerGardenUsesRegisteredDyeAndPreservesBloom(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.FLOWER_GARDEN);
        var flower =
                BuiltInRegistries.BLOCK
                        .getOptional(ResourceLocation.parse("bloomingnature:bluebell"))
                        .orElse(Blocks.CORNFLOWER);
        f.block(5, 1, 5, Blocks.DIRT.defaultBlockState());
        f.block(5, 2, 5, flower.defaultBlockState());
        f.block(5, 1, 4, Blocks.FARMLAND.defaultBlockState());
        f.block(5, 2, 4, ModBlocks.FLOWER_CROP.get().getStateForAge(7));
        f.block(4, 2, 5, Blocks.CRAFTING_TABLE.defaultBlockState());
        f.scan();
        var g = f.folk(Profession.GARDENER, 4, 2, 4);
        run(h, new ProfessionWorkGoal(g), 100);
        h.assertTrue(
                g.services.supplies.countItem(flower.asItem()) == 2,
                "Garden ignored the mother flower");
        run(h, new ProfessionWorkGoal(g), 100);
        h.assertTrue(
                f.level.getBlockState(f.at(5, 2, 5)).is(flower)
                        && Shops.count(f.level, f.building, s -> s.is(Items.BLUE_DYE)) > 0,
                "Dye production consumed decorative plant");
        f.cleanup();
        h.succeed();
    }
}
