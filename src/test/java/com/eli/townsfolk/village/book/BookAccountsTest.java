package com.eli.townsfolk.village.book;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.book.BookAccounts.Flow;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

class BookAccountsTest {
    private static Village village() {
        return new Village(UUID.randomUUID(), "Mossmere", BlockPos.ZERO);
    }

    private static JsonObject report(Village village, VillageClock clock) {
        JsonObject out = new JsonObject();
        BookAccounts.describe(clock, village, out);
        return out;
    }

    private static long amount(JsonArray rows, int index, Flow category) {
        return rows.get(index).getAsJsonArray().get(1 + category.ordinal()).getAsLong();
    }

    @Test
    void onlyPostedTransactionsAppearOnTheDayAndHourlyCharts() {
        Village v = village();
        VillageClock c = new VillageClock();
        c.setDay(41);
        c.advance(3999);
        v.economy.book.post(c, Flow.TAX, 152);
        v.economy.book.post(c, Flow.OTHER, 200);
        c.advance(1);
        v.economy.book.post(c, Flow.EXPORT, 88);
        v.economy.book.post(c, Flow.WAGES, 230);
        v.economy.book.post(c, Flow.ORDER, 65);
        v.economy.book.post(c, Flow.ADVANCE, 0);
        v.economy.book.post(c, Flow.OTHER, -20);
        UUID worker = UUID.randomUUID();
        v.payroll.account(worker).debt = 130;
        v.economy.account(worker).sales = 400;
        v.economy.account(worker).taxDue = 40;
        JsonObject out = report(v, c);
        assertEquals(440, out.get("earningToday").getAsLong());
        assertEquals(295, out.get("spendingToday").getAsLong());
        assertTrue(out.get("moneyTracked").getAsBoolean());
        assertEquals(3, out.get("cashStartHour").getAsInt());
        JsonArray hours = out.getAsJsonArray("cashHours");
        assertEquals(2, hours.size());
        assertEquals(3, hours.get(0).getAsJsonArray().get(0).getAsInt());
        assertEquals(152, amount(hours, 0, Flow.TAX));
        assertEquals(0, amount(hours, 0, Flow.WAGES));
        assertEquals(230, amount(hours, 1, Flow.WAGES));
        assertEquals(88, amount(hours, 1, Flow.EXPORT));
        assertEquals(0, amount(hours, 1, Flow.ADVANCE));
        assertEquals(out, report(v, c), "Reading a book must not replay income");
        assertEquals(out, report(Village.load(v.save()), c));
    }

    @Test
    void sleepAndYearBoundaryKeepPriorDayButResetHours() {
        Village v = village();
        VillageClock c = new VillageClock();
        c.setDay(Calendar.YEAR - 1);
        c.advance(16000);
        v.economy.book.post(c, Flow.REPAIR, 35);
        c.sleep();
        v.economy.book.post(c, Flow.FOOD, 40);
        JsonObject out = report(Village.load(v.save()), c);
        JsonArray days = out.getAsJsonArray("cashDays");
        assertEquals(2, days.size());
        assertEquals(35, amount(days, 0, Flow.REPAIR));
        assertEquals(0, amount(days, 1, Flow.REPAIR));
        assertEquals(40, amount(days, 1, Flow.FOOD));
        assertEquals(40, out.get("spendingToday").getAsInt());
        JsonArray hours = out.getAsJsonArray("cashHours");
        assertEquals(1, hours.size());
        assertEquals(40, amount(hours, 0, Flow.FOOD));
        assertEquals(0, amount(hours, 0, Flow.REPAIR));
    }

    @Test
    void rollingWindowSurvivesReloadFillsGapsAndDiscardsFutureOnRewind() {
        Village v = village();
        VillageClock c = new VillageClock();
        for (int day = 0; day < 33; day++) {
            c.setDay(day);
            v.economy.book.post(c, Flow.EXPORT, day + 1);
            if (day == 17) v = Village.load(v.save());
        }
        JsonArray days = report(v, c).getAsJsonArray("cashDays");
        assertEquals(30, days.size());
        for (int i = 0; i < days.size(); i++) {
            assertEquals(3 + i, days.get(i).getAsJsonArray().get(0).getAsLong());
            assertEquals(4 + i, amount(days, i, Flow.EXPORT));
        }
        c.setDay(35);
        days = report(v, c).getAsJsonArray("cashDays");
        assertEquals(30, days.size());
        assertEquals(33, amount(days, 26, Flow.EXPORT));
        assertEquals(0, amount(days, 27, Flow.EXPORT));
        assertEquals(0, amount(days, 29, Flow.EXPORT));
        c.setDay(5);
        days = report(v, c).getAsJsonArray("cashDays");
        assertEquals(1, days.size());
        assertEquals(0, amount(days, 0, Flow.EXPORT));
    }

    @Test
    void oldEconomyLoadsBalancesWithoutReconstructingReceiptsFromPersonalAccounts() {
        Village original = village();
        original.coffers = 16346;
        UUID id = UUID.randomUUID();
        original.economy.account(id).sales = 1700;
        original.economy.account(id).taxPaid = 170;
        original.payroll.account(id).debt = 230;
        var tag = original.save();
        tag.getCompound("Economy").remove("TreasuryFlow");
        Village upgraded = Village.load(tag);
        assertEquals(16346, upgraded.coffers);
        assertEquals(1700, upgraded.economy.account(id).sales);
        assertEquals(170, upgraded.economy.account(id).taxPaid);
        assertEquals(230, upgraded.payroll.totalDebt());
        assertTrue(upgraded.economy.book.save().getList("Days", Tag.TAG_COMPOUND).isEmpty());
        VillageClock clock = new VillageClock();
        clock.setDay(280);
        clock.advance(14000);
        JsonObject out = report(upgraded, clock);
        assertEquals(1, out.getAsJsonArray("cashDays").size());
        assertEquals(1, out.getAsJsonArray("cashHours").size());
        assertEquals(0, out.get("earningToday").getAsInt());
        assertFalse(out.get("moneyTracked").getAsBoolean());
    }

    @Test
    void narrowerHistoricalRowsKeepHourAndDayAlignment() {
        var tag = new CompoundTag();
        var rows = new ListTag();
        var row = new CompoundTag();
        row.putLong("Day", 41);
        row.putLongArray("Flow", new long[] {123, 46});
        rows.add(row);
        tag.put("Days", rows);
        tag.putInt("Start", 3);
        tag.putInt("Width", 2);
        long[] hours = new long[48];
        hours[3 * 2] = 123;
        hours[7 * 2 + 1] = 46;
        tag.putLongArray("Hours", hours);
        BookAccounts ledger = new BookAccounts();
        ledger.load(tag);
        var saved = ledger.save();
        int width = Flow.values().length;
        assertEquals(width, saved.getInt("Width"));
        long[] expected = new long[width];
        expected[Flow.TAX.ordinal()] = 123;
        expected[Flow.EXPORT.ordinal()] = 46;
        assertArrayEquals(
                expected,
                saved.getList("Days", Tag.TAG_COMPOUND).getCompound(0).getLongArray("Flow"));
        assertEquals(3, saved.getInt("Start"));
        assertEquals(123, saved.getLongArray("Hours")[3 * width + Flow.TAX.ordinal()]);
        assertEquals(46, saved.getLongArray("Hours")[7 * width + Flow.EXPORT.ordinal()]);
        assertEquals(0, saved.getLongArray("Hours")[7 * width + Flow.WAGES.ordinal()]);
    }
}
