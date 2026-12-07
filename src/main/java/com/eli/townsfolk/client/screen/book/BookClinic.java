package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.client.screen.book.BookBuildings.Column;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.health.Clinic;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.UUID;

/** Part of the existing building page, with the same permissions and clipped scroll area. */
final class BookClinic {
    private static final String[] TABS = {"patients", "staff", "medicine", "policy"};
    private static final String[] SETTINGS = {
        "mode",
        "share",
        "child",
        "elder",
        "poor",
        "urgent",
        "employer",
        "exam",
        "follow",
        "house",
        "ordinary",
        "trauma",
        "day",
        "complex"
    };
    private int tab;

    private static String h(String key, Object... args) {
        return tr("village.health." + key, args);
    }

    void draw(Column c, JsonObject b) {
        var data = b.getAsJsonObject("clinic");
        var u = c.u;
        c.add(
                42,
                row -> {
                    int w = row.w() / 2;
                    for (int i = 0; i < TABS.length; i++) {
                        int choice = i;
                        u.button(
                                new Box(row.x() + i % 2 * w, row.y() + i / 2 * 20, w - 2, 18),
                                h(TABS[i]),
                                tab == i,
                                () -> tab = choice);
                    }
                });
        switch (tab) {
            case 0 -> patients(c, data);
            case 1 -> staff(c, data);
            case 2 -> medicine(c, data);
            case 3 -> settings(c, data, b.get("id").getAsLong());
            default -> {}
        }
        var stats = array(data, "week");
        if (stats.size() < 9) return;
        c.heading(h("week"));
        c.line(
                h(
                        "services",
                        stats.get(0).getAsInt(),
                        stats.get(1).getAsInt(),
                        stats.get(2).getAsInt(),
                        stats.get(3).getAsInt(),
                        stats.get(8).getAsInt()),
                INK);
        c.line(h("payments", money(stats, 4), money(stats, 5), money(stats, 6)), CYAN);
        if (stats.get(7).getAsLong() > 0) c.line(h("unpaid", money(stats, 7)), GOLD);
    }

    private static String money(JsonArray stats, int index) {
        return Economy.format(Math.clamp(stats.get(index).getAsLong(), 0, Integer.MAX_VALUE));
    }

    private static void person(Column c, JsonArray row, String description) {
        var resident = c.u.person(row.get(0).getAsString());
        if (resident != null) c.person(resident, description);
        else c.line(row.get(1).getAsString() + " · " + description, INK);
    }

    private static void patients(Column c, JsonObject data) {
        c.line(h("summary", n(data, "queue"), n(data, "home"), n(data, "calls")), CYAN);
        if (array(data, "patients").isEmpty()) c.line(h("empty"), MUTED);
        for (var entry : array(data, "patients")) {
            var row = entry.getAsJsonArray();
            int stage = row.get(3).getAsInt();
            person(
                    c,
                    row,
                    h(row.get(4).getAsString())
                            + " · "
                            + component(row.get(2))
                            + (stage > 0 ? " " + stage + "/3" : ""));
            String assigned = row.get(5).getAsString();
            if (!assigned.isEmpty()) c.line(h("assigned", assigned), GREEN);
            else if (stage == 3) c.line(h("pending"), GOLD);
        }
    }

    private static void staff(Column c, JsonObject data) {
        if (array(data, "staff").isEmpty()) c.line(tr("village.clinic.no_nurse"), GOLD);
        for (var entry : array(data, "staff")) {
            var row = entry.getAsJsonArray();
            person(c, row, component(row.get(2)));
            String work = component(row.get(3));
            if (!work.isBlank()) c.line(work, MUTED);
        }
    }

    private static void medicine(Column c, JsonObject data) {
        if (!data.has("stock")) {
            c.line(tr("village.upgrade.ui.unloaded"), MUTED);
            return;
        }
        c.line(h("stock", n(data, "count"), n(data, "food")), CYAN);
        c.line(n(data, "days") < 0 ? h("unknown") : h("days", n(data, "days")), MUTED);
        for (var entry : array(data, "stock")) {
            var pair = entry.getAsJsonArray();
            int count = pair.get(1).getAsInt();
            c.line(component(pair.get(0)) + " × " + count, count == 0 ? GOLD : INK);
        }
    }

    private static void settings(Column c, JsonObject data, long id) {
        var u = c.u;
        var values = array(data, "settings");
        if (values.size() < SETTINGS.length) return;
        int mode = values.get(Clinic.MODE).getAsInt();
        c.add(
                21,
                r ->
                        u.button(
                                new Box(r.x(), r.y(), r.w(), 18),
                                h("mode" + mode),
                                true,
                                u.governs
                                        ? () ->
                                                u.send(
                                                        "clinic_settings",
                                                        new UUID(Clinic.MODE, (mode + 1) % 3),
                                                        id)
                                        : null));
        for (int i = Clinic.SHARE; i < SETTINGS.length; i++) {
            int field = i, amount = values.get(i).getAsInt();
            if (i == Clinic.EXAM) {
                c.heading(h("prices"));
                c.line(h("priceNote"), MUTED);
            }
            if (i == Clinic.SHARE && mode != Clinic.MIXED) continue;
            if (i >= Clinic.CHILD && i <= Clinic.EMPLOYER) {
                c.add(
                        21,
                        r ->
                                u.button(
                                        new Box(r.x(), r.y(), r.w(), 18),
                                        h(SETTINGS[field])
                                                + " · "
                                                + tr(amount == 1 ? "options.on" : "options.off"),
                                        amount == 1,
                                        u.governs
                                                ? () ->
                                                        u.send(
                                                                "clinic_settings",
                                                                new UUID(field, 1 - amount),
                                                                id)
                                                : null));
            } else {
                c.line(h(SETTINGS[field]), INK);
                c.step(
                        i == Clinic.SHARE ? amount + "%" : Economy.format(amount),
                        amount,
                        0,
                        i == Clinic.SHARE ? 100 : 10000,
                        next -> u.send("clinic_settings", new UUID(field, next), id));
            }
        }
    }
}
