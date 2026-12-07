package com.eli.townsfolk.village.work;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.production.ShiftRecipes;
import com.eli.townsfolk.village.production.ShiftStock;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
class MissedShiftsTest {
    @Test
    void shiftsRespectActualElapsedTimeLunchAndLeave() {
        assertEquals(0, MissedShifts.opportunities(0, 5, 1000, 1000, 11000, d -> false));
        assertEquals(0, MissedShifts.opportunities(2000, 5, 6000, 1000, 11000, d -> false));
        assertEquals(0, MissedShifts.opportunities(14000, 5, 11000, 1000, 11000, d -> false));
        assertEquals(1, MissedShifts.opportunities(4000, 5, 1000, 1000, 11000, d -> false));
        assertEquals(2, MissedShifts.opportunities(48000, 5, 1000, 1000, 11000, d -> d == 6));
        assertEquals(
                12,
                MissedShifts.opportunities(Long.MAX_VALUE, 0, 13000, 1000, 11000, d -> d % 7 == 3));
    }

    @Test
    void rejectsMissingIngredientsAndMaintainsOwnershipAndCost(MinecraftServer server) {
        var supply = new SimpleContainer(2);
        var store = new SimpleContainer(4);
        var order =
                new ShiftRecipes.Batch(
                        new ItemStack(Items.IRON_INGOT, 4),
                        ItemStack.EMPTY,
                        List.of(
                                WorkSupplies.Input.of(Items.RAW_IRON, 4),
                                WorkSupplies.Input.of(Items.COAL, 1)));
        supply.setItem(0, WorkSupplies.withCost(new ItemStack(Items.RAW_IRON, 2), 4000));
        store.setItem(0, new ItemStack(Items.RAW_IRON, 2));
        var stock = new ShiftStock(List.of(supply), List.of(store), false);
        assertFalse(stock.tryMake(order));
        assertEquals(2, supply.countItem(Items.RAW_IRON));
        assertEquals(2, store.countItem(Items.RAW_IRON));
        store.setItem(1, ModComponents.mark(new ItemStack(Items.COAL)));
        assertFalse(new ShiftStock(List.of(supply), List.of(store), false).tryMake(order));
        store.setItem(1, new ItemStack(Items.COAL));
        assertTrue(new ShiftStock(List.of(supply), List.of(store), false).tryMake(order));
        assertEquals(4, store.countItem(Items.IRON_INGOT));
        assertEquals(0, store.countItem(Items.COAL));
        assertTrue(supply.isEmpty());
        assertTrue(ModComponents.isMarked(store.getItem(0)));
        assertEquals(4000, WorkSupplies.cost(store.getItem(0)));
        assertFalse(new ShiftStock(List.of(supply), List.of(store), false).tryMake(order));
    }

    @Test
    void duplicateOrUnwritableContainersCannotConsumeOrCreateStock(MinecraftServer server) {
        var supply = new SimpleContainer(new ItemStack(Items.WHEAT, 2));
        var regular = new SimpleContainer(1);
        var bread =
                new ShiftRecipes.Batch(
                        new ItemStack(Items.BREAD),
                        ItemStack.EMPTY,
                        List.of(WorkSupplies.Input.of(Items.WHEAT, 3)));
        assertFalse(
                new ShiftStock(List.of(supply, supply), List.of(regular), false).tryMake(bread));
        supply.getItem(0).grow(1);
        var old = new ShiftStock(List.of(supply), List.of(regular), false);
        supply.getItem(0).grow(1);
        assertFalse(old.tryMake(bread));
        assertTrue(regular.isEmpty());
        var blocked =
                new SimpleContainer(1) {
                    @Override
                    public void setItem(int i, ItemStack stack) {}
                };
        assertFalse(new ShiftStock(List.of(supply), List.of(blocked), false).tryMake(bread));
        assertEquals(4, supply.countItem(Items.WHEAT));
        assertTrue(blocked.isEmpty());
    }

    @Test
    void productAndVesselMustBothFit(MinecraftServer server) {
        var store = new SimpleContainer(1);
        store.setItem(0, new ItemStack(Items.MILK_BUCKET));
        var input = WorkSupplies.Input.of(Items.MILK_BUCKET, 1);
        var order =
                new ShiftRecipes.Batch(
                        new ItemStack(Items.CAKE), new ItemStack(Items.BUCKET), List.of(input));
        assertFalse(new ShiftStock(List.of(), List.of(store), false).tryMake(order));
        assertEquals(1, store.countItem(Items.MILK_BUCKET));
        var extra = new SimpleContainer(1);
        assertTrue(new ShiftStock(List.of(), List.of(store, extra), false).tryMake(order));
        assertEquals(1, store.countItem(Items.CAKE));
        assertEquals(1, extra.countItem(Items.BUCKET));
    }
}
