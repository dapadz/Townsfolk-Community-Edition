package com.eli.townsfolk.gametest.profession;

import static com.eli.townsfolk.gametest.profession.Fixture.TEMPLATE;
import static com.eli.townsfolk.gametest.profession.Fixture.fixture;
import static com.eli.townsfolk.gametest.profession.Fixture.run;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.entity.ai.work.ProfessionWorkGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks artisan jobs, ingredient consumption and shared kitchen production. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class CraftWorkGameTests {
    @GameTest(template = TEMPLATE)
    public static void professionsAndTailoring(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.TAILOR_SHOP);
        f.block(5, 2, 4, Blocks.LOOM.defaultBlockState());
        f.scan();
        TownsfolkEntity tailor = f.folk(Profession.TAILOR, 4, 2, 4);
        for (Profession profession : Profession.values())
            if (profession.hasServiceSupplies()) {
                tailor.setProfession(profession);
                h.assertTrue(
                        !(WorkGoals.create(tailor, profession)
                                .getClass()
                                .getName()
                                .contains("IdleGoal")),
                        "Missing job: " + profession);
            }
        tailor.setProfession(Profession.TAILOR);
        tailor.services.supplies.addItem(new ItemStack(Items.WHITE_WOOL, 4));
        run(h, new ProfessionWorkGoal(tailor), 100);
        h.assertTrue(
                tailor.services.supplies.countItem(Items.WHITE_WOOL) == 0, "Wool was not consumed");
        h.assertTrue(
                Shops.count(f.level, f.building, s -> s.is(ModItems.WOOL_CLOTHES.get())) == 1,
                "Clothes were not stocked");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void fullShopPreservesIngredients(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.TAILOR_SHOP);
        f.block(5, 2, 4, Blocks.LOOM.defaultBlockState());
        f.scan();
        TownsfolkEntity tailor = f.folk(Profession.TAILOR, 4, 2, 4);
        for (int i = 0; i < f.chest.getContainerSize(); i++)
            f.chest.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        for (int i = 0; i < tailor.inventory.getContainerSize(); i++)
            tailor.inventory.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        tailor.services.supplies.addItem(new ItemStack(Items.WHITE_WOOL, 4));
        h.assertTrue(
                !new ProfessionWorkGoal(tailor).canUse(),
                "Full output inventory should pause work");
        h.assertTrue(
                tailor.services.supplies.countItem(Items.WHITE_WOOL) == 4,
                "Ingredients lost with full shop");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void millUsesWheatAndFuel(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.MILL);
        f.block(5, 2, 4, ModBlocks.MILLSTONE.get().defaultBlockState());
        f.block(5, 2, 5, Blocks.FURNACE.defaultBlockState());
        f.scan();
        TownsfolkEntity miller = f.folk(Profession.MILLER, 4, 2, 4);
        miller.services.supplies.addItem(new ItemStack(Items.WHEAT, 3));
        run(h, new ProfessionWorkGoal(miller), 100);
        h.assertTrue(
                miller.services.supplies.countItem(ModItems.FLOUR.get()) == 3,
                "Flour for baking was not reserved");
        h.assertTrue(
                Shops.count(f.level, f.building, t -> t.is(ModItems.FLOUR.get())) == 1,
                "Sale flour missing");
        h.assertTrue(!new ProfessionWorkGoal(miller).canUse(), "Baked bread without fuel");
        miller.services.supplies.addItem(new ItemStack(Items.COAL));
        run(h, new ProfessionWorkGoal(miller), 100);
        h.assertTrue(
                Shops.count(f.level, f.building, t -> t.is(Items.BREAD)) == 3, "Bread missing");
        h.assertTrue(
                miller.services.supplies.countItem(Items.COAL) == 0
                        && miller.services.supplies.countItem(ModItems.FLOUR.get()) == 0,
                "Fuel or flour not consumed");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void herbalRemedyAndWriterUseIngredients(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.HERBALIST_HUT);
        f.block(5, 2, 4, Blocks.BREWING_STAND.defaultBlockState());
        f.block(5, 2, 5, Blocks.CAULDRON.defaultBlockState());
        f.scan();
        TownsfolkEntity herbalist = f.folk(Profession.HERBALIST, 4, 2, 4);
        herbalist.services.supplies.addItem(new ItemStack(Items.SHEARS));
        herbalist.services.supplies.addItem(new ItemStack(Items.DANDELION));
        herbalist.services.supplies.addItem(new ItemStack(Items.BROWN_MUSHROOM));
        herbalist.services.supplies.addItem(new ItemStack(Items.GLASS_BOTTLE));
        run(h, new ProfessionWorkGoal(herbalist), 100);
        h.assertTrue(
                Shops.count(f.level, f.building, t -> t.is(ModItems.HERBAL_REMEDY.get())) == 1,
                "Medicine missing");
        h.assertTrue(
                herbalist.services.supplies.countItem(Items.GLASS_BOTTLE) == 0,
                "Bottle not consumed");
        f.building.type = BuildingType.LIBRARY;
        f.block(5, 2, 4, Blocks.LECTERN.defaultBlockState());
        f.scan();
        herbalist.setProfession(Profession.WRITER);
        herbalist.services.supplies.addItem(new ItemStack(Items.PAPER, 3));
        herbalist.services.supplies.addItem(new ItemStack(Items.LEATHER));
        run(h, new ProfessionWorkGoal(herbalist), 100);
        h.assertTrue(
                Shops.count(f.level, f.building, t -> t.is(Items.BOOK)) == 1,
                "Writer did not stock a book");
        h.assertTrue(herbalist.services.supplies.countItem(Items.PAPER) == 0, "Paper not consumed");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "production_scheduler", timeoutTicks = 200)
    public static void productionRunsThroughTheRealGoalScheduler(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.TAILOR_SHOP);
        f.block(5, 2, 4, Blocks.LOOM.defaultBlockState());
        f.scan();
        TownsfolkEntity tailor = f.folk(Profession.TAILOR, 4, 2, 4);
        tailor.services.supplies.addItem(new ItemStack(Items.WHITE_WOOL, 4));
        tailor.setNoAi(false);
        h.succeedWhen(
                () -> {
                    h.assertTrue(
                            Shops.count(f.level, f.building, t -> t.is(ModItems.WOOL_CLOTHES.get()))
                                    == 1,
                            "Tailor scheduler did not finish its work: time="
                                    + f.level.getDayTime()
                                    + ", village="
                                    + (tailor.getVillage() != null)
                                    + ", status="
                                    + tailor.getWorkStatus().getString()
                                    + ", goals="
                                    + tailor.goalSelector.getAvailableGoals().stream()
                                            .filter(g -> g.isRunning())
                                            .map(g -> g.getGoal().getClass().getSimpleName())
                                            .toList());
                    h.assertTrue(
                            tailor.services.supplies.countItem(Items.WHITE_WOOL) == 0,
                            "Scheduler bypassed material cost");
                    f.cleanup();
                });
    }

    @GameTest(template = TEMPLATE)
    public static void millNeedsNoOvenAndBakerUsesFlourOnce(GameTestHelper h) {
        Fixture mill = fixture(h, BuildingType.MILL);
        mill.block(5, 2, 4, ModBlocks.MILLSTONE.get().defaultBlockState());
        mill.scan();
        var miller = mill.folk(Profession.MILLER, 4, 2, 4);
        miller.services.supplies.addItem(new ItemStack(Items.WHEAT, 6));
        for (int i = 0; i < 2; i++) run(h, new ProfessionWorkGoal(miller), 100);
        h.assertTrue(
                Shops.count(mill.level, mill.building, AgriculturalDemand::flour) == 8
                        && miller.services.supplies.isEmpty(),
                "No-oven mill did not put all flour on sale");
        mill.cleanup();
        Fixture b = fixture(h, BuildingType.BAKERY);
        b.block(5, 2, 4, Blocks.FURNACE.defaultBlockState());
        b.scan();
        var baker = b.folk(Profession.BAKER, 4, 2, 4);
        baker.services.supplies.addItem(new ItemStack(ModItems.FLOUR.get(), 3));
        baker.services.supplies.addItem(new ItemStack(Items.CHARCOAL));
        run(h, WorkGoals.create(baker, Profession.BAKER), 100);
        h.assertTrue(
                Shops.count(b.level, b.building, s -> s.is(Items.BREAD)) == 3
                        && baker.services.supplies.isEmpty(),
                "Baker did not commit flour and fuel together");
        b.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void kitchensShareTargetsAndRespectReadyMeals(GameTestHelper h) {
        var f = fixture(h, BuildingType.KITCHEN);
        f.block(5, 2, 4, Blocks.FURNACE.defaultBlockState());
        f.scan();
        var pos = f.at(9, 2, 5);
        var second =
                new Building(
                        BuildingType.KITCHEN,
                        pos,
                        pos,
                        Direction.NORTH,
                        new BoundingBox(pos),
                        true);
        f.block(9, 2, 5, Blocks.CHEST.defaultBlockState());
        second.containers.add(pos);
        second.workstations.add(f.at(5, 2, 4));
        f.village.buildings.put(pos.asLong(), second);
        f.village.invalidateCaches();
        var chef = f.folk(Profession.CHEF, 4, 2, 4);
        var other = f.folk(Profession.CHEF, 9, 2, 4);
        f.village.farms.assign(chef.getUUID(), f.building.framePos.asLong());
        f.village.farms.assign(other.getUUID(), pos.asLong());
        for (int i = 0; i < 50; i++) {
            var person = new ResidentRecord();
            person.id = UUID.randomUUID();
            f.village.roster.put(person.id, person);
        }
        h.assertTrue(
                AgriculturalDemand.mealTarget(f.level, f.village, f.building) == 32
                        && AgriculturalDemand.mealTarget(f.level, f.village, second) == 32,
                "Two kitchens doubled their target");
        f.chest.setItem(
                0, com.eli.townsfolk.component.ModComponents.mark(new ItemStack(Items.BREAD, 48)));
        h.assertTrue(
                AgriculturalDemand.mealTarget(f.level, f.village, second) == 16,
                "Kitchen ignored other stock");
        f.cleanup();
        h.succeed();
    }
}
