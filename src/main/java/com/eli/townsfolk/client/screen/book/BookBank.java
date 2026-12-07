package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.client.screen.book.BookBuildings.Column;
import com.eli.townsfolk.village.building.BuildingType;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Renders account and loan details for the bank section of the book. */
final class BookBank {
    private static final List<String> TABS = List.of("savers", "debts", "estates", "settings");
    private int tab;

    private static String t(String key, Object... args) {
        return tr("village.bank." + key, args);
    }

    private static String money(JsonObject row, String key) {
        if (!row.has(key)) return "—";
        long amount = row.get(key).getAsLong();
        return String.format(Locale.ROOT, "%d.%02d", amount / 100, amount % 100);
    }

    void show(Column c, JsonObject bank) {
        if (!bank.has("bankLimit")) return;
        c.heading(t("office"));
        c.line(t("reserve", money(bank, "bankReserve")), GREEN);
        c.line(t("saved", money(bank, "bankSaved"), n(bank, "bankAccounts")), CYAN);
        int late = n(bank, "bankLate");
        c.line(t("active", n(bank, "bankActive"), late), late > 0 ? GOLD : INK);
        c.line(t("volume", money(bank, "bankIssued")), INK);
        c.line(t("week", money(bank, "bankWeek")), GREEN);
        if (!c.u.governs) return;
        for (int i = 0; i < TABS.size(); i += 2) {
            int start = i;
            c.add(
                    20,
                    b -> {
                        int width = b.w() / 2;
                        for (int j = 0; j < 2; j++) {
                            int selected = start + j;
                            c.u.button(
                                    new Box(b.x() + j * width, b.y(), width - 2, 18),
                                    t(TABS.get(selected)),
                                    tab == selected,
                                    () -> tab = selected);
                        }
                    });
        }
        switch (tab) {
            case 0 -> {
                c.line(t("savingsHint"), MUTED);
                for (var raw : array(bank, "bankSavers")) {
                    var row = raw.getAsJsonObject();
                    c.line(str(row, "name") + " · " + money(row, "amount"), CYAN);
                }
                if (n(bank, "bankAccounts") == 0) c.line(t("empty"), MUTED);
            }
            case 1 -> {
                for (var raw : array(bank, "bankDebts")) {
                    var row = raw.getAsJsonObject();
                    c.line(str(row, "name") + " · " + money(row, "amount"), INK);
                    boolean paused = yes(row, "paused"), overdue = yes(row, "late");
                    c.line(
                            t(
                                    paused ? "pause" : overdue ? "overdue" : "due",
                                    t(str(row, "purpose")),
                                    n(row, "due") + 1),
                            paused ? CYAN : overdue ? RED : MUTED);
                }
                if (n(bank, "bankActive") == 0) c.line(t("empty"), MUTED);
            }
            case 2 -> {
                if (array(bank, "bankTransfers").isEmpty()) c.line(t("empty"), MUTED);
                for (var raw : array(bank, "bankTransfers")) {
                    var row = raw.getAsJsonObject();
                    String heir =
                            switch (n(row, "count")) {
                                case 0 -> t("treasury");
                                case 1 -> str(row, "heir");
                                default -> t("children", n(row, "count"));
                            };
                    c.line(
                            t(
                                    "estate",
                                    n(row, "day") + 1,
                                    str(row, "name"),
                                    heir,
                                    money(row, "amount")),
                            INK);
                }
            }
            case 3 -> {
                c.line(t("settingsHint"), MUTED);
                setting(c, bank, "bankLimit", "limit", 1, 32);
                setting(c, bank, "bankTerm", "term", 1, 28);
                setting(c, bank, "bankFee", "fee", 0, 20);
            }
        }
    }

    private static void setting(
            Column c, JsonObject bank, String field, String action, int min, int max) {
        int value = n(bank, field);
        c.step(
                t(action, value),
                value,
                min,
                max,
                next ->
                        c.u.send(
                                "bank_" + action,
                                new UUID(BuildingType.BANK.ordinal(), next),
                                bank.get("id").getAsLong()));
    }
}
