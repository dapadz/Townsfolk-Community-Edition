package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.network.JusticePayload;
import com.eli.townsfolk.village.economy.Economy;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** The public docket keeps unresolved suspects anonymous and uses server-supplied decisions. */
final class BookCourt {
    private static final String[] FILTERS = {"active", "wanted", "court", "cells", "archive"};
    private int caseFilter;

    private static String text(String name, Object... args) {
        return tr("text.townsfolk.ledgerscreen." + name, args);
    }

    private static int group(JsonObject row) {
        return switch (str(row, "stateId")) {
            case "wanted", "escaped", "investigating" -> 1;
            case "review", "held", "public" -> 2;
            case "serving", "wait_cell", "life", "service" -> 3;
            default -> 4;
        };
    }

    static int active(BookUi u) {
        var cases = array(u.root, "cases");
        if (cases.isEmpty()) return array(u.root, "justice").size();
        return (int)
                cases.asList().stream().filter(row -> group(row.getAsJsonObject()) != 4).count();
    }

    void draw(BookUi u, Box b) {
        int left = (b.w() - 6) * 65 / 100;
        var panel =
                BookSafety.card(
                        u,
                        new Box(b.x(), b.y(), left, b.h()),
                        BookSafety.text("docket"),
                        "writable_book",
                        BookSafety.text("activeCases", active(u)),
                        null);
        justice(u, panel);
        var area =
                BookSafety.card(
                        u,
                        new Box(b.x() + left + 6, b.y(), b.w() - left - 6, b.h()),
                        BookSafety.text("courtStatus"),
                        "iron_bars",
                        BookSafety.text("laws"),
                        () -> u.screen.openSafety(BookSafety.LAWS, ""));
        int[] counts = new int[5];
        for (var raw : array(u.root, "cases")) counts[group(raw.getAsJsonObject())]++;
        var jails =
                u.rows("buildings").stream()
                        .filter(row -> "prisoner".equals(str(row, "bedUse")))
                        .toList();
        int beds = jails.stream().mapToInt(row -> n(row, "beds")).sum();
        int used = jails.stream().mapToInt(row -> n(row, "used")).sum();
        int h = Math.clamp((area.h() - 76) / 4, 20, 29);
        int y =
                area.y()
                        - u.scroll(
                                "courtStatus", area, 4 * h + 52 + 24 * Math.max(1, jails.size()));
        u.clip(area);
        for (int i = 1; i < FILTERS.length; i++) {
            int category = i;
            var line = new Box(area.x(), y, area.w() - 5, h - 2);
            u.fill(line, category == caseFilter ? SELECT : u.hover(line) ? HOVER : DARK);
            BookSafety.pair(
                    u, line.inset(4), law(FILTERS[i]), Integer.toString(counts[category]), INK);
            u.hit(line, () -> caseFilter = category);
            y += h;
        }
        y += 8;
        BookSafety.pair(
                u,
                new Box(area.x(), y, area.w() - 5, 19),
                BookSafety.text("cellCapacity"),
                used + " / " + beds,
                used >= beds ? GOLD : GREEN);
        y += 23;
        if (jails.isEmpty())
            u.text(BookSafety.text("noJail"), area.x(), y + 5, area.w() - 6, MUTED);
        for (var site : jails) {
            long id = site.get("id").getAsLong();
            u.button(
                    new Box(area.x(), y, area.w() - 5, 19),
                    label(site) + " · " + n(site, "used") + "/" + n(site, "beds"),
                    false,
                    () -> u.building(id));
            y += 24;
        }
        u.unclip();
    }

    private static String law(String key, Object... values) {
        return tr("village.evening." + key, values);
    }

    private static String amount(JsonObject row, String key) {
        return Economy.format(n(row, key));
    }

    private void justice(BookUi u, Box b) {
        if (array(u.root, "cases").isEmpty() && !array(u.root, "justice").isEmpty()) {
            legacyJustice(u, b);
            return;
        }
        var entries =
                array(u.root, "cases").asList().stream().map(JsonElement::getAsJsonObject).toList();
        int width = b.w() / FILTERS.length;
        for (int i = 0; i < FILTERS.length; i++) {
            int tab = i;
            var button = new Box(b.x() + width * i, b.y(), width - 2, 18);
            u.button(button, law(FILTERS[i]), caseFilter == i, () -> caseFilter = tab);
            u.tip(button, law(FILTERS[i]));
        }
        var rows =
                entries.stream()
                        .filter(
                                row -> {
                                    int group = group(row);
                                    return caseFilter == 0 ? group != 4 : group == caseFilter;
                                })
                        .toList();
        var area = new Box(b.x(), b.y() + 24, b.w(), b.h() - 24);
        int height = 0;
        for (var row : rows) height += !array(row, "decisions").isEmpty() && u.governs ? 102 : 80;
        int y = area.y() - u.scroll("courtCases" + caseFilter, area, height);
        u.clip(area);
        if (rows.isEmpty()) {
            String message =
                    entries.isEmpty() && caseFilter == 0
                            ? text("nobody_has_troubled_the_peace.881a2a")
                            : law("empty");
            u.center(message, area, MUTED);
        }
        for (var row : rows) {
            boolean decide = u.governs && !array(row, "decisions").isEmpty();
            int h = decide ? 102 : 80;
            if (y + h > area.y() && y < area.bottom()) {
                String id = str(row, "accused"),
                        who = yes(row, "hidden") ? tr("village.law.unknown") : str(row, "name");
                int x = area.x() + 5, w = area.w() - 16;
                var card = new Box(area.x(), y, area.w() - 5, h - 3);
                u.fill(card, DARK);
                var person = yes(row, "hidden") ? null : u.person(id);
                var title = new Box(x, y + 3, w, 22);
                if (person != null) {
                    if (u.hover(title)) u.fill(title, HOVER);
                    u.face(person, x + 2, y + 4, 18);
                    u.hit(title, () -> u.resident(id));
                }
                u.text(who + " · " + component(row.get("crime")), x + 26, y + 4, w - 26, INK);
                u.text(
                        law("when", n(row, "day") + 1, component(row.get("place"))),
                        x + 26,
                        y + 15,
                        w - 26,
                        MUTED);
                String stage = component(row.get("state"));
                boolean serving = str(row, "stateId").equals("serving");
                if (serving) stage += " · " + law("release", n(row, "until") + 1);
                if (yes(row, "hidden")) {
                    if (str(row, "stateId").equals("investigating"))
                        stage += " · " + tr("village.law.until", n(row, "until") + 1);
                } else if (str(row, "stateId").equals("service"))
                    stage += " · " + tr("village.law.shifts", n(row, "shifts"));
                else
                    stage +=
                            " · "
                                    + tr(
                                            "village.law.terms",
                                            n(row, "criminalTerms"),
                                            n(row, "served"));
                u.text(stage, x, y + 29, w, GOLD);
                var details = new java.util.ArrayList<String>();
                if (!str(row, "victimName").isBlank())
                    details.add(law("victim", str(row, "victimName")));
                if (!str(row, "officerName").isBlank())
                    details.add(law("officer", str(row, "officerName")));
                if (!str(row, "judge").isBlank()) details.add(law("judge", str(row, "judge")));
                if (yes(row, "hidden") || n(row, "searches") > 0) {
                    details.add(
                            tr("village.law.evidence", n(row, "witnesses"), n(row, "searches")));
                    if (yes(row, "dog")) details.add(tr("village.law.dog"));
                    if (yes(row, "patrol")) details.add(tr("village.law.patrol"));
                }
                String people = String.join(" · ", details);
                u.text(people, x, y + 41, w, CYAN);
                String money =
                        n(row, "fine") > 0 && n(row, "damage") > 0
                                ? law(
                                        "paid",
                                        amount(row, "paid"),
                                        amount(row, "fine"),
                                        amount(row, "repaid"),
                                        amount(row, "damage"))
                                : n(row, "fine") > 0
                                        ? law("fineOnly", amount(row, "paid"), amount(row, "fine"))
                                        : n(row, "damage") > 0
                                                ? law(
                                                        "damageOnly",
                                                        amount(row, "repaid"),
                                                        amount(row, "damage"))
                                                : "";
                if (yes(row, "hidden"))
                    money = law("damageOnly", amount(row, "repaid"), amount(row, "damage"));
                u.text(money, x, y + 53, w, INK);
                u.text(law("where", n(row, "x"), n(row, "y"), n(row, "z")), x, y + 65, w, MUTED);
                u.tip(
                        card,
                        who + " · " + stage + "\n" + people + "\n" + component(row.get("place")));
                if (decide)
                    u.button(
                            new Box(x, y + 77, w, 18),
                            tr("village.law.review"),
                            false,
                            () -> BookLaw.review(u, row));
            }
            y += h;
        }
        u.unclip();
    }

    private void legacyJustice(BookUi u, Box b) {
        var rows = array(u.root, "justice");
        u.item("minecraft:book", b.x(), b.y(), 17);
        u.text(text("law.a52d09") + " · " + rows.size(), b.x() + 22, b.y() + 4, b.w() - 24, GOLD);
        var area = new Box(b.x(), b.y() + 27, b.w(), b.h() - 27);
        int y = area.y() - u.scroll("court", area, rows.size() * 36);
        u.clip(area);
        if (rows.isEmpty())
            u.text(text("nobody_has_troubled_the_peace.881a2a"), b.x(), y + 10, b.w(), MUTED);
        for (var raw : rows) {
            var row = raw.getAsJsonArray();
            if (y + 36 > area.y() && y < area.bottom()) {
                String id = row.get(0).getAsString(), name = row.get(1).getAsString();
                boolean decide = u.governs && row.get(4).getAsBoolean();
                var person = u.person(id);
                var link = new Box(area.x(), y, area.w() - (decide ? 159 : 5), 33);
                u.fill(link, person != null && u.hover(link) ? HOVER : DARK);
                if (person != null) {
                    u.face(person, link.x() + 4, y + 5, 21);
                    u.hit(link, () -> u.resident(id));
                }
                u.text(name, link.x() + 31, y + 6, link.w() - 35, INK);
                String state = tr("text.townsfolk.ledger.state." + row.get(2).getAsString());
                u.text(
                        state + " · " + component(row.get(3)),
                        link.x() + 31,
                        y + 19,
                        link.w() - 35,
                        decide ? GOLD : MUTED);
                if (decide)
                    for (boolean pardon : new boolean[] {true, false}) {
                        String title = text(pardon ? "pardon.649925" : "condemn.2f034d");
                        u.button(
                                new Box(link.right() + (pardon ? 4 : 80), y + 6, 73, 20),
                                title,
                                false,
                                () -> confirm(u, id, name, pardon, title));
                    }
            }
            y += 36;
        }
        u.unclip();
    }

    private void confirm(BookUi u, String id, String name, boolean pardon, String title) {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(
                new ConfirmScreen(
                        ok -> {
                            mc.setScreen(u.screen);
                            if (ok && mc.getConnection() != null)
                                PacketDistributor.sendToServer(
                                        new JusticePayload(
                                                u.screen.village, UUID.fromString(id), pardon));
                        },
                        Component.literal(title + "?"),
                        Component.literal(name)));
    }
}
