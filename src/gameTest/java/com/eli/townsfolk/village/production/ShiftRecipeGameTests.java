package com.eli.townsfolk.village.production;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class ShiftRecipeGameTests {
    @GameTest(template = "service_test", batch = "shift_recipes")
    public static void missedOrdersRespectMilkVesselsStockAndEquipment(GameTestHelper h) {
        var level = h.getLevel();
        var p = new BlockPos(2, 2, 2);
        h.setBlock(p, Blocks.BARREL);
        var pos = h.absolutePos(p);
        var chest = (Container) level.getBlockEntity(pos);
        var village = new Village(UUID.randomUUID(), "Work", pos);
        var site =
                new Building(
                        BuildingType.CHEESE_DAIRY,
                        pos,
                        pos,
                        Direction.NORTH,
                        BoundingBox.fromCorners(pos, pos.offset(3, 3, 3)),
                        true);
        site.containers.add(pos);
        var orders = ShiftRecipes.orders(level, village, site, Profession.CHEESEMAKER);
        var cheese =
                orders.stream()
                        .filter(
                                b ->
                                        b.product().is(ModItems.CHEESE.get())
                                                && b.empties().is(Items.BUCKET))
                        .findFirst()
                        .orElseThrow();
        h.assertTrue(
                cheese.product().getCount() == 3
                        && cheese.empties().getCount() == 1
                        && WorkSupplies.consume(
                                new SimpleContainer(new ItemStack(Items.MILK_BUCKET)),
                                cheese.inputs()),
                "A bucket must yield three cheese and one empty bucket");
        var bottle =
                BuiltInRegistries.ITEM.getOptional(
                        ResourceLocation.parse("farmersdelight:milk_bottle"));
        var bottled =
                orders.stream()
                        .filter(
                                b ->
                                        b.product().is(ModItems.CHEESE.get())
                                                && b.empties().is(Items.GLASS_BOTTLE))
                        .findFirst();
        h.assertTrue(
                bottle.isPresent() == bottled.isPresent(),
                "Milk bottle integration enabled incorrectly");
        bottled.ifPresent(
                batch -> {
                    var milk = bottle.orElseThrow();
                    h.assertTrue(
                            batch.empties().getCount() == 4
                                    && !WorkSupplies.consume(
                                            new SimpleContainer(new ItemStack(milk, 3)),
                                            batch.inputs())
                                    && WorkSupplies.consume(
                                            new SimpleContainer(new ItemStack(milk, 4)),
                                            batch.inputs()),
                            "Incorrect bottled milk ratio");
                });
        chest.setItem(0, ModComponents.mark(new ItemStack(ModItems.CHEESE.get(), 6)));
        h.assertTrue(
                ShiftRecipes.orders(level, village, site, Profession.CHEESEMAKER).stream()
                                .noneMatch(b -> b.product().is(ModItems.CHEESE.get()))
                        && chest.getItem(0).getCount() == 6,
                "Planning modified, or ignored, dairy stock");

        site.type = BuildingType.BAKERY;
        var bread =
                ShiftRecipes.orders(level, village, site, Profession.BAKER).stream()
                        .filter(b -> b.product().is(Items.BREAD))
                        .findFirst()
                        .orElseThrow();
        h.assertTrue(
                !WorkSupplies.consume(
                                new SimpleContainer(new ItemStack(ModItems.FLOUR.get(), 3)),
                                bread.inputs())
                        && WorkSupplies.consume(
                                new SimpleContainer(
                                        new ItemStack(ModItems.FLOUR.get(), 3),
                                        new ItemStack(Items.CHARCOAL)),
                                bread.inputs()),
                "A bakery batch requires flour and fuel");
        chest.setItem(1, ModComponents.mark(new ItemStack(Items.BREAD, 6)));
        h.assertTrue(
                ShiftRecipes.orders(level, village, site, Profession.BAKER).stream()
                        .noneMatch(b -> b.product().is(Items.BREAD)),
                "Small village bread limit ignored");
        site.type = BuildingType.WINERY;
        h.assertTrue(
                ShiftRecipes.orders(level, village, site, Profession.WINEMAKER).isEmpty()
                        == DrinkProduction.prefersWineStation(),
                "Basic wine cannot bypass a required native station");
        site.containers.clear();
        h.assertTrue(
                ShiftRecipes.orders(level, village, site, Profession.WINEMAKER).isEmpty(),
                "Wine without a barrel");
        h.succeed();
    }
}
