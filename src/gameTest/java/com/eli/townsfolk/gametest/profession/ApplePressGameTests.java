package com.eli.townsfolk.gametest.profession;

import static com.eli.townsfolk.gametest.profession.Fixture.TEMPLATE;
import static com.eli.townsfolk.gametest.profession.Fixture.fixture;
import static com.eli.townsfolk.gametest.profession.Fixture.run;
import static com.eli.townsfolk.gametest.profession.Fixture.tickMachine;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.entity.ai.work.ProfessionWorkGoal;
import com.eli.townsfolk.village.building.Building;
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
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks apple sourcing, press access, cider production and apple wine. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class ApplePressGameTests {
    private static Fixture appleWinery(GameTestHelper h, boolean cellar) {
        Fixture f = fixture(h, BuildingType.WINERY);
        var press = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("vinery:apple_press"));
        var lower = f.at(5, 2, 4);
        // A stationary worker on the west side needs sight of the lower block, past the upper
        // posts.
        var state =
                press.defaultBlockState()
                        .setValue(
                                net.minecraft.world.level.block.state.properties
                                        .BlockStateProperties.HORIZONTAL_FACING,
                                Direction.WEST);
        f.block(5, 2, 4, state);
        press.setPlacedBy(f.level, lower, state, null, new ItemStack(press));
        if (cellar)
            f.block(
                    4,
                    2,
                    5,
                    BuiltInRegistries.BLOCK
                            .get(ResourceLocation.parse("vinery:fermentation_barrel"))
                            .defaultBlockState());
        f.scan();
        h.assertTrue(
                f.building.workstations.contains(lower)
                        && !f.building.workstations.contains(lower.above())
                        && !f.building.containers.contains(lower)
                        && !f.building.containers.contains(lower.above()),
                "The apple press needs exactly one workstation and no shop slots");
        return f;
    }

    private static void pressOneApple(Fixture f) {
        var pos = f.at(5, 2, 4);
        var machine = f.level.getBlockEntity(pos);
        var press = (Container) machine;
        var bottle = BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:wine_bottle"));
        f.helper.assertTrue(
                press.getItem(0).is(Items.APPLE)
                        && press.getItem(2).is(bottle)
                        && press.getItem(3).isEmpty(),
                "Expected an apple and a real wine bottle in the press, got "
                        + machine.saveWithoutMetadata(f.level.registryAccess()));
        tickMachine(f, pos, machine.getType(), () -> !press.getItem(1).isEmpty());
        f.helper.assertTrue(
                press.getItem(0).isEmpty()
                        && press.getItem(1)
                                .is(
                                        BuiltInRegistries.ITEM.get(
                                                ResourceLocation.parse("vinery:apple_mash")))
                        && press.getItem(2).is(bottle),
                "Missing native apple mash");
        tickMachine(f, pos, machine.getType(), () -> !press.getItem(3).isEmpty());
        f.helper.assertTrue(
                press.getItem(1).isEmpty()
                        && press.getItem(2).isEmpty()
                        && press.getItem(3)
                                .is(
                                        BuiltInRegistries.ITEM.get(
                                                ResourceLocation.parse("vinery:apple_juice"))),
                "Native press did not turn the mash and bottle into apple juice");
    }

    @GameTest(template = TEMPLATE)
    public static void vineryBuysApplesFromGardenerAndStocksRealJuice(GameTestHelper h) {
        if (!DrinkProduction.prefersWineStation()) {
            h.succeed();
            return;
        }
        Fixture f = appleWinery(h, false);
        var frame = f.at(3, 2, 7);
        var shop = f.at(4, 2, 5);
        Building orchard =
                new Building(
                        BuildingType.ORCHARD,
                        frame,
                        frame,
                        Direction.NORTH,
                        BoundingBox.fromCorners(f.at(3, 1, 5), f.at(4, 3, 7)),
                        true);
        f.village.buildings.put(frame.asLong(), orchard);
        f.block(4, 2, 5, Blocks.BARREL.defaultBlockState());
        orchard.containers.add(shop);
        var store = (Container) f.level.getBlockEntity(shop);
        store.setItem(
                0, com.eli.townsfolk.component.ModComponents.mark(new ItemStack(Items.APPLE)));
        var gardener = f.folk(Profession.GARDENER, 4, 2, 6);
        f.village.farms.assignHire(gardener.getUUID(), frame.asLong());
        var maker = f.folk(Profession.WINEMAKER, 4, 2, 4);
        maker.services.supplies.addItem(
                new ItemStack(
                        BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:wine_bottle"))));
        int cash = maker.getPurse(), sales = gardener.getPurse();
        run(h, new ProfessionWorkGoal(maker), 100);
        h.assertTrue(
                !new ProfessionWorkGoal(maker).canUse() && store.countItem(Items.APPLE) == 1,
                "Fruit must not disappear before the supply trip");
        run(h, new FetchSupplyGoal(maker), 10);
        h.assertTrue(
                store.isEmpty()
                        && maker.inventory.countItem(Items.APPLE) == 1
                        && cash > maker.getPurse()
                        && gardener.getPurse() > sales,
                "No payment to the orchard");
        run(h, new ProfessionWorkGoal(maker), 100);
        pressOneApple(f);
        run(h, new ProfessionWorkGoal(maker), 100);
        h.assertTrue(
                Shops.count(f.level, f.building, DrinkProduction::juice) == 1
                        && maker.services.supplies.isEmpty(),
                "A winery without a barrel should sell the actual juice");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void vineryApplePressFeedsCiderBarrel(GameTestHelper h) {
        if (!DrinkProduction.prefersWineStation()) {
            h.succeed();
            return;
        }
        fermentApples(h, true);
    }

    @GameTest(template = TEMPLATE)
    public static void vineryUsesSecondJuiceForAppleWineWithoutSugar(GameTestHelper h) {
        if (!DrinkProduction.prefersWineStation()) {
            h.succeed();
            return;
        }
        fermentApples(h, false);
    }

    @GameTest(template = TEMPLATE)
    public static void winemakerRoutesAroundApplePressSupport(GameTestHelper h) {
        if (!DrinkProduction.prefersWineStation()) {
            h.succeed();
            return;
        }
        var f = appleWinery(h, false);
        var pos = f.at(5, 2, 4);
        var maker = f.folk(Profession.WINEMAKER, 4, 2, 4);
        var facing =
                net.minecraft.world.level.block.state.properties.BlockStateProperties
                        .HORIZONTAL_FACING;
        var press = (Container) f.level.getBlockEntity(pos);
        var bottle = BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:wine_bottle"));
        for (var side : Direction.Plane.HORIZONTAL) {
            for (var part : List.of(pos, pos.above()))
                f.level.setBlockAndUpdate(part, f.level.getBlockState(part).setValue(facing, side));
            BlockPos wall = pos.relative(side);
            f.level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
            f.level.setBlockAndUpdate(wall.above(), Blocks.STONE.defaultBlockState());
            BlockPos start = pos.relative(side.getClockWise());
            maker.moveTo(start.getX() + .5, start.getY(), start.getZ() + .5, 0, 0);
            var path =
                    com.eli.townsfolk.entity.ai.nav.NavigationTargets.interactionPath(
                            maker, pos, f.building, 2.8);
            h.assertTrue(
                    path != null && path.canReach(),
                    "No route around the press with front blocked " + side);
            BlockPos end = path.getEndNode().asBlockPos();
            maker.moveTo(end.getX() + .5, end.getY(), end.getZ() + .5, 0, 0);
            maker.services.supplies.addItem(new ItemStack(Items.APPLE));
            maker.services.supplies.addItem(new ItemStack(bottle));
            run(h, new ProfessionWorkGoal(maker), 100);
            run(h, new ProfessionWorkGoal(maker), 100);
            h.assertTrue(
                    press.getItem(0).is(Items.APPLE) && press.getItem(2).is(bottle),
                    "The route did not end at a usable lower press face " + side);
            press.removeItem(0, 1);
            press.removeItem(2, 1);
            f.level.removeBlock(wall.above(), false);
            f.level.removeBlock(wall, false);
        }
        f.cleanup();
        h.succeed();
    }

    private static void fermentApples(GameTestHelper h, boolean cider) {
        Fixture f = appleWinery(h, true);
        var maker = f.folk(Profession.WINEMAKER, 4, 2, 4);
        var juice = BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:apple_juice"));
        var bottle = BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:wine_bottle"));
        var product =
                BuiltInRegistries.ITEM.get(
                        ResourceLocation.parse(cider ? "vinery:apple_cider" : "vinery:apple_wine"));
        var pos = f.at(4, 2, 5);
        var machine = f.level.getBlockEntity(pos);
        var barrel = (Container) machine;
        int count = cider ? 1 : 2;
        maker.services.supplies.addItem(new ItemStack(Items.APPLE, count));
        maker.services.supplies.addItem(new ItemStack(bottle, count));
        if (cider) maker.services.supplies.addItem(new ItemStack(Items.SUGAR));
        for (int i = 0; i < count; i++) {
            run(h, new ProfessionWorkGoal(maker), 100);
            run(h, new ProfessionWorkGoal(maker), 100);
            pressOneApple(f);
            run(h, new ProfessionWorkGoal(maker), 100);
            h.assertTrue(
                    maker.services.supplies.countItem(juice) == 1
                            && Shops.count(f.level, f.building, DrinkProduction::juice) == 0,
                    "Reserved juice went to the sales counter");
            if (i == 0) {
                run(h, new ProfessionWorkGoal(maker), 100);
                h.assertTrue(
                        barrel.getItem(0).is(juice), "Apple juice was not delivered to the barrel");
                tickMachine(f, pos, machine.getType(), () -> barrel.getItem(0).isEmpty());
            }
        }
        run(h, new ProfessionWorkGoal(maker), 100);
        h.assertTrue(
                barrel.getItem(1).is(cider ? Items.SUGAR : juice)
                        && barrel.getItem(4).is(bottle)
                        && barrel.getItem(5).isEmpty(),
                "Wrong fermentation ingredients");
        tickMachine(f, pos, machine.getType(), () -> !barrel.getItem(5).isEmpty());
        h.assertTrue(barrel.getItem(5).is(product), "Wrong native apple fermentation result");
        run(h, new ProfessionWorkGoal(maker), 100);
        h.assertTrue(
                Shops.count(f.level, f.building, stack -> stack.is(product)) == 1
                        && barrel.countItem(bottle) == (cider ? 0 : 1)
                        && maker.services.supplies.isEmpty(),
                "Duplicate or missing bottles");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void applePressLeavesPlayerHoneyBatchAlone(GameTestHelper h) {
        if (!DrinkProduction.prefersWineStation()) {
            h.succeed();
            return;
        }
        Fixture f = appleWinery(h, false);
        var maker = f.folk(Profession.WINEMAKER, 4, 2, 4);
        var bottle = BuiltInRegistries.ITEM.get(ResourceLocation.parse("vinery:wine_bottle"));
        var press = (Container) f.level.getBlockEntity(f.at(5, 2, 4));
        maker.services.supplies.addItem(new ItemStack(Items.APPLE));
        h.assertTrue(
                DrinkWork.next(maker, f.building) == null && press.isEmpty(),
                "No bottle should stall the batch safely");
        maker.services.supplies.addItem(new ItemStack(bottle));
        var delivery = DrinkWork.next(maker, f.building);
        h.assertTrue(delivery != null, "Press was not reserved");
        press.setItem(0, new ItemStack(Items.HONEYCOMB));
        delivery.perform();
        h.assertTrue(
                DrinkWork.next(maker, f.building) == null
                        && press.getItem(0).is(Items.HONEYCOMB)
                        && press.getItem(2).isEmpty()
                        && maker.services.supplies.countItem(bottle) == 1
                        && maker.services.supplies.countItem(Items.APPLE) == 1,
                "The worker changed a player's honeycomb batch");
        f.cleanup();
        h.succeed();
    }
}
