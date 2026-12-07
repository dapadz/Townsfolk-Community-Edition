package com.eli.townsfolk.village.economy;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.book.BookAccounts.Flow;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.CivicPolicy.Setting;
import com.eli.townsfolk.village.hospitality.InnRooms;
import com.google.gson.JsonObject;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

class CivicBudgetTest {
    private static Village town() {
        return new Village(UUID.randomUUID(), "Oak Hollow", BlockPos.ZERO);
    }

    @Test
    void firstTaxDayIsNotTreatedAsDailyIncome() {
        var book = town().economy.book;
        var clock = new VillageClock();
        clock.setDay(7);
        book.post(clock, Flow.TAX, 630);
        book.post(clock, Flow.CONTRACT, 70);
        book.post(clock, Flow.WAGES, 120);
        clock.setDay(8);
        var result = book.forecast(clock, 400, 0);
        assertEquals(-140, result.weeklyNet());
        assertEquals(-600, result.monthlyNet());
        assertEquals(20, result.runwayDays());
    }

    @Test
    void limitsAndServerSideValidationSurviveRoundTrip() {
        var town = town();
        var policy = town.economy.policy;
        assertEquals(2, policy.get(Setting.RESERVE));
        assertEquals(25, policy.get(Setting.BATH));
        assertFalse(policy.configure(Long.MAX_VALUE, 0));
        assertFalse(policy.configure(Setting.BATH.ordinal(), -1));
        assertFalse(policy.configure(Setting.BATH.ordinal(), 19));
        assertFalse(policy.configure(Setting.RESERVE.ordinal(), 8));
        assertFalse(policy.configure(Setting.BONUS.ordinal(), 35));
        assertTrue(policy.configure(Setting.RESERVE.ordinal(), 0));
        assertTrue(policy.configure(Setting.BATH.ordinal(), 55));
        var after = Village.load(town.save());
        assertEquals(0, after.economy.policy.get(Setting.RESERVE));
        assertEquals(55, after.economy.policy.get(Setting.BATH));
        var legacy = town.save();
        legacy.getCompound("Economy").remove("CivicPolicy");
        assertEquals(2, Village.load(legacy).economy.policy.get(Setting.RESERVE));
    }

    @Test
    void fourWeeksOfCashFlowExcludePartialDaysAndOneOffOrders() {
        var town = town();
        var clock = new VillageClock();
        clock.advance(6000);
        town.economy.book.post(clock, Flow.OTHER, 100000);
        var fresh = town.economy.book.forecast(clock, 6400, 1300);
        assertEquals(0, fresh.observedDays());
        assertEquals(-9100, fresh.weeklyNet());
        assertEquals(4, fresh.runwayDays());
        for (int day = 1; day <= 28; day++) {
            clock.setDay(day);
            var ledger = town.economy.book;
            ledger.post(clock, Flow.WAGES, 1300);
            ledger.post(clock, Flow.BATH, 200);
            ledger.post(clock, Flow.BONUS, 20);
            ledger.post(clock, Flow.EXPORT, 430);
            if (day % 7 == 0) ledger.post(clock, Flow.TAX, 2730);
            if (day == 17) {
                ledger.post(clock, Flow.DEFENSE, 3000);
                ledger.post(clock, Flow.FINE, 1000);
                town = Village.load(town.save());
            }
        }
        clock.setDay(29);
        town.economy.book.post(clock, Flow.WAGES, 99999);
        var outlook = town.economy.book.forecast(clock, 1500, 1300);
        assertEquals(28, outlook.observedDays());
        assertEquals(-2100, outlook.weeklyNet());
        assertEquals(-9000, outlook.monthlyNet());
        assertEquals(5, outlook.runwayDays());
        assertEquals(outlook, Village.load(town.save()).economy.book.forecast(clock, 1500, 1300));
    }

    @Test
    void productCapsAndOneTimePremiumSurviveReloadAndCalendarRewind() {
        var town = town();
        var office = town.economy.exports;
        assertTrue(office.open(7));
        assertTrue(office.open(7), "An empty search must not close the day");
        assertEquals(16, office.quota());
        assertEquals(0, office.accept("grain", 2, 8, 400));
        assertEquals(0, office.allowance("grain"));
        town = Village.load(town.save());
        office = town.economy.exports;
        assertFalse(office.open(6));
        assertTrue(office.open(7));
        assertEquals(0, office.allowance("grain"));
        assertEquals(200, office.accept("timber", 3, 8, 400));
        assertFalse(office.open(7));
        office = Village.load(town.save()).economy.exports;
        assertTrue(office.open(8));
        assertEquals(8, office.allowance("grain"));
        assertEquals(0, office.accept("grain", 2, 8, 400));
        assertTrue(office.open(14));
        var out = new JsonObject();
        office.describe(14, out);
        assertEquals(0, out.get("delivered").getAsInt());
        assertEquals(0, out.get("premium").getAsInt());
    }

    @Test
    void specialtyContractCountsOnlyMatchingGoodsAndAwardsOnlyTheRequestedQuantity() {
        var town = town();
        var office = town.economy.exports;
        town.economy.policy.configure(Setting.CONTRACT.ordinal(), 2);
        office.open(1);
        assertEquals(0, office.accept("bricks", 3, 8, 1200));
        assertEquals(0, office.accept("bread", 2, 6, 300));
        office.open(2);
        town.economy.policy.configure(Setting.CONTRACT.ordinal(), 3);
        assertEquals(0, office.accept("bricks", 3, 8, 1200));
        assertEquals(0, office.accept("fish", 2, 8, 400));
        office.open(3);
        assertEquals(400, office.accept("bread", 2, 8, 400));
        assertEquals(0, office.accept("fish", 2, 8, 400));
        var legacy = new CompoundTag();
        legacy.putLong("ExportDay", 5);
        var restored = town().economy.exports;
        restored.load(legacy);
        assertFalse(restored.open(5));
        assertTrue(restored.open(6));
    }

    @Test
    void municipalOwnershipCoversTheSuiteAndCannotBeSetForAnUnrelatedBed() {
        var town = town();
        var inn =
                new Building(
                        BuildingType.INN,
                        BlockPos.ZERO,
                        BlockPos.ZERO,
                        Direction.WEST,
                        BoundingBox.fromCorners(BlockPos.ZERO, new BlockPos(12, 12, 10)),
                        true);
        town.buildings.put(inn.framePos.asLong(), inn);
        for (int i = 1; i <= 3; i++) {
            var bed = new BlockPos(i * 2, 0, 3);
            inn.beds.add(bed);
            if (i < 3)
                assertTrue(
                        InnRooms.edit(
                                town,
                                inn,
                                "room_grade",
                                bed.asLong(),
                                InnRooms.Grade.FAMILY.ordinal()));
        }
        assertFalse(InnRooms.edit(town, inn, "room_municipal", BlockPos.ZERO.asLong(), 1));
        assertTrue(InnRooms.edit(town, inn, "room_municipal", inn.beds.getFirst().asLong(), 1));
        var restored = Building.load(inn.save()).venuePolicy.rooms;
        assertTrue(restored.municipal(inn.beds.getFirst()));
        assertTrue(restored.municipal(inn.beds.get(1)));
        assertFalse(restored.municipal(inn.beds.getLast()));
    }
}
