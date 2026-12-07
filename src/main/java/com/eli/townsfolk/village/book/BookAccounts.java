package com.eli.townsfolk.village.book;

import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.economy.BudgetForecast;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Arrays;
import java.util.TreeMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;

/**
 * Treasury cash flow, in hundredths of an emerald. The market journal contains private trades too.
 */
public final class BookAccounts {
    // Append only: indices are stored in saved games.
    public enum Flow {
        TAX(true),
        EXPORT(true),
        OTHER(true),
        WAGES(false),
        ORDER(false),
        FOOD(false),
        REPAIR(false),
        ADVANCE(false),
        OUT(false),
        FINE(true),
        RESTITUTION(true),
        EVENT(false),
        PENSION(false),
        BATH(true),
        CLINIC(true),
        STALL(true),
        STABLE(true),
        LODGING(true),
        BONUS(false),
        DEFENSE(false),
        CONTRACT(true);
        public final boolean income;

        Flow(boolean income) {
            this.income = income;
        }
    }

    private static final int COLUMNS = Flow.values().length;
    private static final int DAYS = 30;
    private final TreeMap<Long, long[]> totals = new TreeMap<>();
    private final long[] hours = new long[24 * COLUMNS];
    private long day = -1;
    private long firstFullDay = -1;
    private int firstHour;

    /** Keep periods before installation unknown, distinct from observed zeroes. */
    public void observe(ServerLevel level) {
        observe(VillageClock.get(level));
    }

    private void observe(VillageClock clock) {
        long now = clock.day();
        if (day == now) return;
        // An administrative calendar rewind starts a new accounting timeline.
        if (day > now) {
            totals.clear();
            day = -1;
        }
        firstHour = day < 0 ? clock.progress() / 1000 : 0;
        if (day < 0) firstFullDay = now + (clock.progress() == 0 ? 0 : 1);
        long from = day < 0 ? now : Math.max(day + 1, now - DAYS + 1);
        for (int back = (int) (now - from); back >= 0; back--)
            totals.put(now - back, new long[COLUMNS]);
        totals.headMap(now - DAYS + 1).clear();
        Arrays.fill(hours, 0);
        day = now;
    }

    public void post(ServerLevel level, Flow kind, int amount) {
        if (amount > 0) post(VillageClock.get(level), kind, amount);
    }

    public void post(VillageClock clock, Flow kind, int amount) {
        if (amount <= 0) return;
        observe(clock);
        totals.get(day)[kind.ordinal()] += amount;
        hours[clock.progress() / 1000 * COLUMNS + kind.ordinal()] += amount;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        var rows = new ListTag();
        totals.forEach(
                (date, values) -> {
                    var row = new CompoundTag();
                    row.putLong("Day", date);
                    row.putLongArray("Flow", values);
                    rows.add(row);
                });
        tag.put("Days", rows);
        tag.putInt("Start", firstHour);
        tag.putLong("FirstFullDay", firstFullDay);
        tag.putLongArray("Hours", hours);
        tag.putInt("Width", COLUMNS);
        return tag;
    }

    public void load(CompoundTag tag) {
        totals.clear();
        for (Tag entry : tag.getList("Days", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            totals.put(row.getLong("Day"), Arrays.copyOf(row.getLongArray("Flow"), COLUMNS));
            if (totals.size() > DAYS) totals.pollFirstEntry();
        }
        day = totals.isEmpty() ? -1 : totals.lastKey();
        firstFullDay =
                tag.contains("FirstFullDay")
                        ? tag.getLong("FirstFullDay")
                        : totals.isEmpty() ? -1 : totals.firstKey() + 1;
        firstHour = Math.clamp(tag.getInt("Start"), 0, 23);
        long[] saved = tag.getLongArray("Hours");
        int width = tag.getInt("Width");
        Arrays.fill(hours, 0);
        if (width > 0 && width <= saved.length / 24) {
            for (int h = 0; h < 24; h++)
                System.arraycopy(saved, h * width, hours, h * COLUMNS, Math.min(width, COLUMNS));
        }
    }

    /**
     * Project recurring cash flow. A one-time capital purchase or fine must not repeat every week.
     */
    public BudgetForecast forecast(VillageClock clock, long available, long commitments) {
        observe(clock);
        long weekly = 0, monthly = 0, weeklyReceipts = 0, monthlyReceipts = 0;
        int history = Math.clamp(day - firstFullDay, 0, DAYS - 1);
        int paymentWindow = Math.max(7, history / 7 * 7);
        int days = 0;
        for (var entry : totals.descendingMap().entrySet()) {
            if (entry.getKey() >= day || entry.getKey() < firstFullDay) continue;
            long net = 0;
            for (Flow category : Flow.values()) {
                if (category == Flow.DEFENSE
                        || category == Flow.ADVANCE
                        || category == Flow.FINE
                        || category == Flow.RESTITUTION
                        || category == Flow.OTHER
                        || category == Flow.OUT) continue;
                long amount = entry.getValue()[category.ordinal()];
                if (category == Flow.TAX || category == Flow.CONTRACT) {
                    if (days < 7) weeklyReceipts += amount;
                    if (days < paymentWindow) monthlyReceipts += amount;
                    continue;
                }
                net += category.income ? amount : -amount;
            }
            if (days < 7) weekly += net;
            monthly += net;
            days++;
        }
        // A weekly collection in a short observation period must not be multiplied by seven.
        double recentRate =
                days == 0
                        ? -commitments
                        : weekly / (double) Math.min(days, 7) + weeklyReceipts / 7.0;
        double longerRate =
                days == 0
                        ? -commitments
                        : monthly / (double) days + monthlyReceipts / (double) paymentWindow;
        return BudgetForecast.fromDailyRates(available, recentRate, longerRate, days);
    }

    private static JsonArray row(long period, long[] values, int start) {
        var row = new JsonArray();
        row.add(period);
        for (int i = 0; i < COLUMNS; i++) row.add(values[start + i]);
        return row;
    }

    public static void describe(ServerLevel level, Village village, JsonObject out) {
        describe(VillageClock.get(level), village, out);
    }

    static void describe(VillageClock clock, Village village, JsonObject out) {
        var ledger = village.economy.book;
        ledger.observe(clock);
        var daily = new JsonArray();
        var hourly = new JsonArray();
        ledger.totals.forEach((date, values) -> daily.add(row(date, values, 0)));
        int hour = clock.progress() / 1000;
        for (int h = ledger.firstHour; h <= hour; h++)
            hourly.add(row(h, ledger.hours, h * COLUMNS));
        out.add("cashDays", daily);
        out.add("cashHours", hourly);
        long[] today = ledger.totals.get(ledger.day);
        long earned = 0, spent = 0;
        for (Flow category : Flow.values()) {
            if (category.income) earned += today[category.ordinal()];
            else spent += today[category.ordinal()];
        }
        out.addProperty("earningToday", earned);
        out.addProperty("spendingToday", spent);
        out.addProperty("moneyTracked", ledger.firstHour == 0 || earned > 0 || spent > 0);
        out.addProperty("cashStartHour", ledger.firstHour);
    }
}
