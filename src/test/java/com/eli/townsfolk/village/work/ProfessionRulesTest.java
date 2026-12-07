package com.eli.townsfolk.village.work;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
class ProfessionRulesTest {
    @Test
    void roleIndexPreservesKeysAndLegacyFallbacks() {
        for (Profession role : Profession.values()) {
            assertEquals(role.name().toLowerCase(java.util.Locale.ROOT), role.key());
            assertSame(role, Profession.byKey(role.key()));
        }
        assertSame(Profession.NURSE, Profession.byKey("doctor"));
        assertSame(Profession.UNEMPLOYED, Profession.byKey("missing_profession"));
        assertSame(Profession.UNEMPLOYED, Profession.byKey(null));
    }

    @Test
    void partialPaymentsUseTheOriginalValuationAndCannotChargeTwice() {
        ResourceLoan loan = new ResourceLoan(UUID.randomUUID(), "minecraft:wheat", 10, 12, 3);
        assertFalse(loan.overdue(9));
        assertTrue(loan.overdue(10));
        assertEquals(17, loan.payMoney(17));
        assertEquals(8, loan.payableItems(100));
        assertEquals(96, loan.payMoney(8 * loan.unitPrice));
        assertEquals(7, loan.balance);
        ResourceLoan restored = ResourceLoan.load(loan.save());
        assertEquals(7, restored.balance);
        assertEquals(10, restored.dueDay);
        restored.sentenced = true;
        assertFalse(ResourceLoan.load(restored.save()).overdue(999));
        assertEquals(7, restored.payMoney(500));
        assertEquals(0, restored.payMoney(500));
    }

    @Test
    void missingIngredientsDoNotPartiallyConsumeTheRecipe(MinecraftServer server) {
        SimpleContainer pack = new SimpleContainer(3);
        pack.setItem(0, new ItemStack(Items.WHEAT, 3));
        assertFalse(
                WorkSupplies.consume(
                        pack,
                        List.of(
                                WorkSupplies.Input.of(Items.WHEAT, 3),
                                WorkSupplies.Input.of(Items.COAL, 1))));
        assertEquals(3, pack.countItem(Items.WHEAT));
        pack.setItem(1, new ItemStack(Items.COAL));
        assertTrue(
                WorkSupplies.consume(
                        pack,
                        List.of(
                                WorkSupplies.Input.of(Items.WHEAT, 3),
                                WorkSupplies.Input.of(Items.COAL, 1))));
        assertTrue(pack.isEmpty());
    }

    @Test
    void overlappingInputsAndFullInventoriesCannotDuplicateItems(MinecraftServer server) {
        SimpleContainer pack = new SimpleContainer(1);
        pack.setItem(0, new ItemStack(Items.WHEAT, 64));
        assertFalse(WorkSupplies.room(pack, new ItemStack(ModItems.FLOUR.get())));
        assertFalse(
                WorkSupplies.consume(
                        pack,
                        List.of(
                                WorkSupplies.Input.of(Items.WHEAT, 40),
                                WorkSupplies.Input.of(Items.WHEAT, 40))));
        assertEquals(64, pack.countItem(Items.WHEAT));
    }

    @Test
    void serviceStateRoundTripsExactStacksAndExpiresProtection(MinecraftServer server) {
        ProfessionState state = new ProfessionState();
        state.supplies.addItem(new ItemStack(Items.BOW));
        state.supplies.getItem(0).setDamageValue(123);
        state.cargo.addItem(new ItemStack(ModItems.WINE.get(), 7));
        state.returningCargo = true;
        state.treatedUntil = 25000;
        state.lastTreatment = 1000;
        state.cellBed = new net.minecraft.core.BlockPos(7, 64, 9);
        state.escaping = true;
        ProfessionState restored = new ProfessionState();
        restored.load(state.save(server.registryAccess()), server.registryAccess());
        assertEquals(123, restored.supplies.getItem(0).getDamageValue());
        assertEquals(7, restored.cargo.countItem(ModItems.WINE.get()));
        assertTrue(restored.returningCargo);
        assertTrue(restored.escaping);
        assertEquals(state.cellBed, restored.cellBed);
        assertTrue(restored.protectedFromFever(24999));
        assertFalse(restored.protectedFromFever(25000));
        restored.load(new CompoundTag(), server.registryAccess());
        assertTrue(restored.supplies.isEmpty());
        assertTrue(restored.cargo.isEmpty());
        assertNull(restored.cellBed);
        assertFalse(restored.protectedFromFever(0));
    }

    @Test
    void oldVillageSavesRemainReadableAndNewLedgersRoundTrip(MinecraftServer server) {
        Village village =
                new Village(UUID.randomUUID(), "Test", new net.minecraft.core.BlockPos(0, 64, 0));
        var patient = UUID.randomUUID();
        var bed = new net.minecraft.core.BlockPos(2, 64, 3);
        village.medicalBeds.put(bed, patient);
        village.cellOwners.put(bed, patient);
        ResourceLoan loan = new ResourceLoan(patient, "minecraft:wheat", 3, 10, 8);
        village.resourceLoans.put(patient, loan);
        CompoundTag tag = village.save();
        Village loaded = Village.load(tag);
        assertEquals(patient, loaded.cellOwners.get(bed));
        assertEquals(patient, loaded.medicalBeds.get(bed));
        assertEquals(30, loaded.resourceLoans.get(patient).balance);
        tag.remove("CellOwners");
        tag.remove("MedicalBeds");
        tag.remove("ResourceLoans");
        loaded = Village.load(tag);
        assertTrue(loaded.cellOwners.isEmpty());
        assertTrue(loaded.medicalBeds.isEmpty());
        assertTrue(loaded.resourceLoans.isEmpty());
        assertFalse(BuildingType.HOSPITAL.isHousing());
        for (Profession p : Profession.values())
            if (p.hasServiceSupplies()) assertTrue(ModItems.CONTRACTS.containsKey(p));
    }
}
