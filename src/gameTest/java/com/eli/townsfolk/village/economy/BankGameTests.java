package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.culture.Funeral;
import com.eli.townsfolk.village.family.FamilyHousingGameTests.Scene;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class BankGameTests {
    private static Scene counter(GameTestHelper h) {
        var scene = new Scene(h, BuildingType.BANK);
        var desk = h.absolutePos(new BlockPos(4, 2, 4));
        var chest = desk.east();
        var level = h.getLevel();
        level.setBlockAndUpdate(desk, Blocks.LECTERN.defaultBlockState());
        level.setBlockAndUpdate(chest, Blocks.BARREL.defaultBlockState());
        scene.home.workstations.add(desk);
        scene.home.containers.add(chest);
        scene.v.invalidateCaches();
        scene.person(Profession.BANKER, false);
        return scene;
    }

    @GameTest(template = "service_test", batch = "bank")
    public static void treatmentUsesSavingsThenOnlyTheShortfallAndKeepsChange(GameTestHelper h) {
        var s = counter(h);
        var patient = s.person(Profession.FARMER, true);
        patient.setHealth(patient.getMaxHealth() / 2);
        patient.patientRecord.quote = 175;
        patient.patientRecord.quoteUntil = h.getLevel().getGameTime() + 1200;
        patient.clearPurse();
        patient.credit(125);
        s.v.bankAccounts.deposit(patient, 100);
        var chest = Shops.chests(h.getLevel(), s.home).getFirst();
        h.assertTrue(
                Bank.visitDesk(patient, true, 2.5) == null,
                "Private deposits funded an unsecured cash advance");
        chest.setItem(0, new ItemStack(Items.EMERALD));
        var id = s.home.framePos.asLong();
        h.assertTrue(
                s.v.bankAccounts.configure(id, "bank_term", 5)
                        && s.v.bankAccounts.configure(id, "bank_fee", 10),
                "Valid loan settings refused");
        var desk = Bank.visitDesk(patient, true, 2.5);
        h.assertTrue(
                desk != null && Bank.visitCounter(patient, true, desk, 2.5),
                "The patient could not use the counter");
        var loan = s.v.resourceLoans.get(patient.getUUID());
        h.assertTrue(
                patient.getPurse() == 175
                        && s.v.bankAccounts.savings(patient.getUUID()) == 0
                        && loan.kind == ResourceLoan.Kind.CARE
                        && loan.balance == 55
                        && loan.dueDay == loan.issuedDay + 5,
                "The credit included existing savings or ignored the contract");
        s.v.bankAccounts.configure(id, "bank_fee", 0);
        var stored = Village.load(s.v.save());
        var branch = stored.bankAccounts.branch(id);
        h.assertTrue(
                branch.change == 50
                        && branch.issued == 50
                        && branch.commission == 0
                        && branch.term == 5
                        && stored.resourceLoans.get(patient.getUUID()).fee == 5
                        && chest.isEmpty(),
                "Change or signed terms lost on reload");
        h.assertTrue(
                !Bank.visitCounter(patient, true, desk, 2.5), "The clinic bill was financed twice");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "bank")
    public static void productionLoanNeedsAnAvailableItemAndDoesNotDuplicateGoods(
            GameTestHelper h) {
        var s = counter(h);
        var miller = s.person(Profession.MILLER, true);
        miller.clearPurse();
        var level = h.getLevel();
        var reserve = Shops.chests(level, s.home).getFirst();
        reserve.setItem(0, new ItemStack(Items.EMERALD, 4));
        var shelf = h.absolutePos(new BlockPos(1, 2, 5));
        level.setBlockAndUpdate(shelf, Blocks.BARREL.defaultBlockState());
        var shop =
                new Building(
                        BuildingType.GENERAL_STORE,
                        shelf,
                        shelf,
                        Direction.NORTH,
                        BoundingBox.fromCorners(shelf.offset(-1, -1, -1), shelf.offset(0, 3, 2)),
                        true);
        shop.containers.add(shelf);
        s.v.buildings.put(shelf.asLong(), shop);
        s.v.invalidateCaches();
        var seller = s.person(Profession.SHOPKEEPER, false);
        s.v.shopOwners.put(shelf, seller.getUUID());
        var desk = new Bank.Desk(s.home, h.absolutePos(new BlockPos(4, 2, 4)), null);
        h.assertTrue(
                Bank.supply(miller, stack -> stack.is(Items.WHEAT), 3, desk, 2.5)
                        == Bank.Result.NONE,
                "A missing offer created a debt");
        var supply = StorageAccess.container(level, shelf);
        supply.setItem(0, ModComponents.mark(new ItemStack(Items.WHEAT, 10)));
        int price = VillageEconomy.price(supply.getItem(0), 3, 10);
        h.assertTrue(
                Bank.supply(miller, stack -> stack.is(Items.WHEAT), 3, desk, 2.5)
                                == Bank.Result.CASH
                        && miller.getPurse() == price
                        && supply.countItem(Items.WHEAT) == 10
                        && miller.inventory.isEmpty()
                        && s.v.resourceLoans.get(miller.getUUID()).kind == ResourceLoan.Kind.WORK,
                "The shop purchase was bypassed, duplicated, or incorrectly financed");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "bank")
    public static void orphanedSavingsGoToChildrenThenTreasuryOnce(GameTestHelper h) {
        var s = counter(h);
        var parent = s.person(Profession.FARMER, true);
        var first = s.person(Profession.MILLER, true);
        var second = s.person(Profession.MILLER, false);
        parent.getChildren().add(first.getUUID());
        parent.getChildren().add(second.getUUID());
        parent.clearPurse();
        first.clearPurse();
        second.clearPurse();
        parent.credit(135);
        s.v.bankAccounts.deposit(parent, 70);
        Funeral.hold(h.getLevel(), s.v, parent, Component.literal("test"));
        Funeral.hold(h.getLevel(), s.v, parent, Component.literal("repeat"));
        h.assertTrue(
                first.getPurse() + second.getPurse() == 135
                        && Math.abs(first.getPurse() - second.getPurse()) == 1,
                "Personal savings were duplicated or rounded away");
        int before = s.v.coffers;
        int amount = first.getPurse();
        s.v.bankAccounts.deposit(first, 22);
        Funeral.hold(h.getLevel(), s.v, first, Component.literal("test"));
        var row = new JsonObject();
        s.v.bankAccounts.describe(h.getLevel(), s.home, row);
        h.assertTrue(
                s.v.coffers == before + amount && row.getAsJsonArray("bankTransfers").size() == 2,
                "Heirless money or the inheritance record was lost");
        s.finish();
    }
}
