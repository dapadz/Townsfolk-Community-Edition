package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.family.FamilyHousingGameTests;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.google.gson.JsonObject;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Exercises real purses, vendor stock and treasury holds on the game server. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class CivicBudgetGameTests {
    @GameTest(template = "service_test", batch = "civic_forge")
    public static void oneReserveCoversAllWorkshopBarrels(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.FORGE);
        var level = h.getLevel();
        var town = scene.v;
        var hall =
                new Building(
                        BuildingType.TOWN_HALL,
                        town.townHallFrame,
                        town.townHallFrame,
                        Direction.WEST,
                        scene.home.bounds,
                        true);
        town.buildings.put(hall.framePos.asLong(), hall);
        scene.person(Profession.TRADER, true);
        var smith = scene.person(Profession.BLACKSMITH, false);
        town.farms.assignHire(smith.getUUID(), scene.home.framePos.asLong());
        for (int x = 5; x <= 6; x++) {
            var barrel = new BlockPos(x, 2, 4);
            h.setBlock(barrel, Blocks.BARREL);
            var source = h.absolutePos(barrel);
            scene.home.containers.add(source);
            StorageAccess.container(level, source)
                    .setItem(0, ModComponents.mark(new ItemStack(Items.GOLD_INGOT, 5)));
        }
        town.economy.exportSurplus(level);
        h.assertTrue(
                Shops.count(level, scene.home, s -> s.is(Items.GOLD_INGOT)) == 6,
                "The smith's sales floor must apply once to all stock of this item");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "civic_month_export")
    public static void fourWeeksOfRealExportsCanFundTheSamePublicPayroll(GameTestHelper h) {
        simulateMonth(h, true);
    }

    @GameTest(template = "service_test", batch = "civic_month_closed")
    public static void fourWeeksOfSalaryTaxesAloneCannotFinanceTheTown(GameTestHelper h) {
        simulateMonth(h, false);
    }

    /**
     * Fixed production and full shifts isolate the treasury from random AI decisions and harvests.
     */
    private static void simulateMonth(GameTestHelper h, boolean trade) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.BAKERY);
        var level = h.getLevel();
        var town = scene.v;
        var hall =
                new Building(
                        BuildingType.TOWN_HALL,
                        town.townHallFrame,
                        town.townHallFrame,
                        Direction.WEST,
                        scene.home.bounds,
                        true);
        town.buildings.put(hall.framePos.asLong(), hall);
        scene.person(Profession.TRADER, true);
        var baker = scene.person(Profession.BAKER, false);
        town.farms.assignHire(baker.getUUID(), scene.home.framePos.asLong());
        var staff =
                java.util.List.of(
                        scene.person(Profession.GUARD, false),
                        scene.person(Profession.GUARD, true),
                        scene.person(Profession.PHYSICIAN, true),
                        scene.person(Profession.BATH_ATTENDANT, false));
        var barrel = new BlockPos(6, 2, 4);
        h.setBlock(barrel, Blocks.BARREL);
        var source = h.absolutePos(barrel);
        scene.home.containers.add(source);
        var store = StorageAccess.container(level, source);
        var clock = VillageClock.get(level);
        long start = clock.day();
        int progress = clock.progress();
        town.coffers = 6400;
        town.exportLevel = trade ? 4 : 0;
        town.taxRate = 5;
        long opening = town.coffers + scene.people.stream().mapToLong(f -> f.getPurse()).sum();
        try {
            long first = Math.ceilDiv(start, 7L) * 7;
            for (int day = 0; day < 28; day++) {
                clock.setDay(first + day);
                town.economy.collectTaxes(level);
                town.payroll.settle(level);
                store.setItem(0, ModComponents.mark(new ItemStack(Items.BREAD, 64)));
                store.setItem(1, ModComponents.mark(new ItemStack(Items.PUMPKIN_PIE, 64)));
                for (int i = 0; i < 4; i++) town.economy.exportSurplus(level);
                for (var worker : staff)
                    town.payroll.invoice(worker, VillagePayroll.rate(worker.getProfession()));
                h.assertTrue(town.wealth(level) >= 0, "Paid an unfunded expense");
            }
            clock.setDay(first + 28);
            town.economy.collectTaxes(level);
            town.payroll.settle(level);
            long closing =
                    town.wealth(level) + scene.people.stream().mapToLong(f -> f.getPurse()).sum();
            h.assertTrue(
                    town.economy.forecast(level).observedDays() == 28, "Lost a day in the report");
            if (trade) {
                h.assertTrue(
                        town.payroll.totalDebt() == 0
                                && town.wealth(level) > 6400
                                && closing > opening,
                        "A full export quota failed to support four full-time shifts");
            } else {
                h.assertTrue(
                        town.payroll.totalDebt() > 0 && closing == opening,
                        "A closed town created money or erased unpaid wages");
            }
        } finally {
            clock.setDay(start);
            clock.advance(progress);
        }
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "civic_passes")
    public static void bathPassSettlesOnceWithoutChargingChildrenOrMealMoney(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.BATHHOUSE);
        var level = h.getLevel();
        var town = scene.v;
        var attendant = scene.person(Profession.BATH_ATTENDANT, true);
        town.farms.assignHire(attendant.getUUID(), scene.home.framePos.asLong());
        var guest = scene.person(Profession.FARMER, false);
        var child = scene.person(Profession.CHILD, false);
        var poor = scene.person(Profession.UNEMPLOYED, true);
        var water = new BlockPos(6, 2, 5);
        h.setBlock(water, Blocks.WATER_CAULDRON);
        scene.home.workstations.add(h.absolutePos(water));
        town.coffers = 100;
        guest.clearPurse();
        guest.credit(200);
        poor.clearPurse();
        poor.credit(140);
        child.clearPurse();
        child.credit(500);
        int before = attendant.getPurse();
        var receipts = town.economy.services;
        receipts.bathe(level, scene.home, guest);
        receipts.bathe(level, scene.home, guest);
        receipts.bathe(level, scene.home, child);
        receipts.bathe(level, scene.home, poor);
        h.assertTrue(
                guest.getPurse() == 175 && child.getPurse() == 500 && poor.getPurse() == 140,
                "Repeated admission or a fee against protected money");
        h.assertTrue(
                town.coffers == 123 && attendant.getPurse() == before + 2,
                "Incorrect bath fee or bonus");
        var report = new JsonObject();
        Village.load(town.save()).economy.services.describe(Calendar.day(level), report);
        var row = report.getAsJsonArray("municipalSites").get(0).getAsJsonArray();
        h.assertTrue(
                row.get(2).getAsInt() == 3
                        && row.get(3).getAsInt() == 25
                        && row.get(5).getAsInt() == 2,
                "Service report did not survive a reload");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "civic_reserve")
    public static void taxesRespectDeliveryHoldsAndDefenceProtectsPayroll(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.SCHOOL);
        var town = scene.v;
        var level = h.getLevel();
        scene.person(Profession.TEACHER, true);
        var seller = scene.person(Profession.BLACKSMITH, false);
        seller.clearPurse();
        seller.credit(400);
        seller.services.deliveryCarrier = UUID.randomUUID();
        seller.services.deliveryFee = 200;
        seller.services.deliveryUntil = Long.MAX_VALUE;
        var account = town.economy.account(seller.getUUID());
        account.taxDue = 300;
        town.taxRate = 5;
        town.coffers = 1000;
        int morale = seller.getHappiness();
        town.economy.collectTaxes(level);
        h.assertTrue(
                account.taxPaid == 80 && town.coffers == 1080 && seller.getPurse() == 320,
                "Treasury received more than was available after food and delivery");
        seller.services.deliveryCarrier = null;
        town.economy.collectTaxes(level);
        h.assertTrue(
                account.taxPaid == 280 && seller.getPurse() == 120 && town.coffers == 1280,
                "Arrears were not settled from freed cash");
        h.assertTrue(seller.getHappiness() == Math.max(0, morale - 2), "Repeated tax penalties");
        int budget = town.economy.discretionaryCash(level);
        h.assertTrue(budget > 0 && budget < 1280, "Teaching salaries were not reserved");
        h.assertTrue(
                !town.economy.payDefense(level, seller, budget + 1), "Order consumed the reserve");
        h.assertTrue(
                town.economy.payDefense(level, seller, budget)
                        && town.coffers == 1280 - budget
                        && seller.getPurse() == 120 + budget,
                "Defense order did not settle exactly once");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "civic_trade")
    public static void emptyExportCanRetryButCannotExceedTheQuota(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.BAKERY);
        var level = h.getLevel();
        var town = scene.v;
        var hall =
                new Building(
                        BuildingType.TOWN_HALL,
                        town.townHallFrame,
                        town.townHallFrame,
                        Direction.WEST,
                        scene.home.bounds,
                        true);
        town.buildings.put(hall.framePos.asLong(), hall);
        scene.person(Profession.TRADER, true);
        var baker = scene.person(Profession.BAKER, false);
        town.farms.assignHire(baker.getUUID(), scene.home.framePos.asLong());
        var barrel = new BlockPos(6, 2, 4);
        h.setBlock(barrel, Blocks.BARREL);
        var source = h.absolutePos(barrel);
        scene.home.containers.add(source);
        var store = StorageAccess.container(level, source);
        town.coffers = 100;
        int purse = baker.getPurse();
        town.economy.exportSurplus(level);
        h.assertTrue(town.coffers == 100, "An empty workshop generated income");
        store.setItem(0, ModComponents.mark(new ItemStack(Items.BREAD, 64)));
        for (int i = 0; i < 6; i++) town.economy.exportSurplus(level);
        int expected = town.economy.exports.quota() / 2;
        h.assertTrue(
                store.countItem(Items.BREAD) == 64 - expected
                        && town.coffers > 100
                        && baker.getPurse() > purse,
                "Late stock was ignored, payment was lost or the product quota was exceeded");
        h.assertTrue(
                Village.load(town.save()).economy.exports.allowance("minecraft:bread") == 0,
                "Reload opened the product quota");
        scene.finish();
    }
}
