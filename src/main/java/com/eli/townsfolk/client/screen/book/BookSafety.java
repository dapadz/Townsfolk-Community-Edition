package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.economy.Economy;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;

/** One server snapshot covers the watch, patrol editor, defence orders and court docket. */
final class BookSafety {
    static final int TAB = 10;
    static final int SUMMARY = 0,
            GUARDS = 1,
            PATROLS = 2,
            DEFENDERS = 3,
            SUPPLIES = 4,
            COURT = 5,
            LAWS = 6;
    private static final String[] PAGES = {
        "summary", "guards", "patrols", "defenders", "supplies", "court", "laws"
    };
    private static final String[] COUNTERS = {
        "officers", "threats", "slain", "arrests", "injured", "died", "shots", "shields"
    };
    private final BookCourt court = new BookCourt();
    private final BookGuards guards = new BookGuards();
    private final BookSupplies supplies = new BookSupplies();
    private int section;

    static String text(String key, Object... args) {
        return tr("village.safety." + key, args);
    }

    int section() {
        return section;
    }

    String guardId() {
        return guards.selected;
    }

    void guardId(String id) {
        guards.select(id);
    }

    void open(int page, String guardId) {
        if (page < 0 || page >= PAGES.length) return;
        section = page;
        if (!guardId.isBlank()) guards.select(guardId);
    }

    static boolean mayObserve(BookUi u) {
        return u.governs || yes(u.data, "mayDebug");
    }

    static void observe(BookUi u, String guardId) {
        if (mayObserve(u))
            Minecraft.getInstance().setScreen(new WatchOptionsScreen(u.screen, guardId));
    }

    static JsonObject defense(BookUi u) {
        return u.data.has("defense") ? u.data.getAsJsonObject("defense") : new JsonObject();
    }

    static List<JsonObject> officers(BookUi u) {
        return u.rows("residents").stream().filter(row -> row.has("watchRole")).toList();
    }

    /** Return the content rectangle below a fixed, non-scrolling title strip. */
    static Box card(BookUi u, Box b, String title, String icon) {
        return card(u, b, title, icon, "", null);
    }

    static Box card(BookUi u, Box b, String title, String icon, String link, Runnable action) {
        u.panel(b);
        var bar = new Box(b.x() + 1, b.y() + 1, b.w() - 2, 22);
        u.fill(bar, 0xff1d3c44);
        int start = bar.x() + 7;
        if (!icon.isEmpty()) {
            u.item("minecraft:" + icon, start, bar.y() + 3, 16);
            start += 22;
        }
        int end = bar.right() - 5;
        if (!link.isEmpty()) {
            int w = Math.min(bar.w() / 2, u.font.width(link) + 10);
            var button = new Box(end - w, bar.y() + 2, w, 18);
            if (action == null) u.center(link, button, MUTED);
            else {
                if (u.hover(button)) u.fill(button, SELECT);
                u.center(link, button, CYAN);
                u.screen.controls.control(button, link, action);
            }
            end = button.x() - 4;
        }
        u.text(title, start, bar.y() + 7, end - start, INK);
        return new Box(b.x() + 6, b.y() + 28, b.w() - 12, b.h() - 34);
    }

    static void pair(BookUi u, Box b, String title, String value, int color) {
        int valueWidth = Math.min(b.w() * 3 / 5, u.font.width(value));
        int y = b.y() + (b.h() - 8) / 2;
        u.text(title, b.x(), y, b.w() - valueWidth - 5, MUTED);
        u.text(value, b.right() - valueWidth, y, valueWidth, color);
    }

    /** Allocate the same logical coordinates to the patrol map and its pointer events. */
    void draw(BookUi u, Box b) {
        int head = b.h() < 325 ? 20 : 26;
        var header = array(u.root, "header");
        u.item("minecraft:shield", b.x() + 5, b.y() + (head - 18) / 2, 18);
        int y = b.y() + (head - 8) / 2;
        u.text(VillageOverviewScreen.t("safety").getString(), b.x() + 28, y, b.w() / 3, GOLD);
        String date = Calendar.describe(header.get(1).getAsLong()).getString();
        int dateWidth = Math.min(b.w() / 3, u.font.width(date));
        u.text(date, b.right() - dateWidth - 4, y, dateWidth, MUTED);
        String name = header.get(0).getAsString();
        int nameWidth = Math.min(b.w() / 4, u.font.width(name));
        u.text(name, b.right() - dateWidth - 20 - nameWidth, y, nameWidth, GOLD);
        int navHeight = head + 1;
        var bar = new Box(b.x(), b.y() + head, b.w(), navHeight);
        u.fill(bar, DARK);
        int left = bar.x();
        for (int i = 0; i < PAGES.length; i++) {
            int page = i;
            String title = text(PAGES[i]);
            int width =
                    Math.min(bar.w() / 8, u.font.width(title) + Math.clamp(bar.w() / 36, 16, 36));
            var cell = new Box(left, bar.y(), width, bar.h());
            if (i == section || u.hover(cell)) u.fill(cell, i == section ? SELECT : HOVER);
            if (i == section) u.fill(new Box(left, bar.bottom() - 2, width, 2), CYAN);
            u.center(title, cell, i == section ? CYAN : INK);
            u.screen.controls.control(cell, title, () -> open(page, ""));
            left += width;
        }
        String world = BookWatch.labelFor("trace");
        var watch = new Box(bar.right() - 82, bar.y() + 1, 80, bar.h() - 2);
        if (mayObserve(u)) {
            if (u.hover(watch)) u.fill(watch, HOVER);
            u.item("minecraft:spyglass", watch.x() + 3, watch.y() + (watch.h() - 14) / 2, 14);
            u.center(world, new Box(watch.x() + 16, watch.y(), 62, watch.h()), GOLD);
            u.screen.controls.control(watch, world, () -> observe(u, guardId()));
        } else u.center(text("readOnly"), watch, MUTED);
        var body = new Box(b.x(), bar.bottom() + 5, b.w(), b.bottom() - bar.bottom() - 5);
        // A tab change renders immediately, before the server replaces the previous snapshot.
        // Never allow an order based on an empty roster or a target inferred from missing fields.
        if (!u.data.has("defense") || !u.data.has("patrolRoutes")) {
            u.center(tr("village.patrol.loading"), body, MUTED);
            return;
        }
        switch (section) {
            case SUMMARY -> summary(u, body);
            case GUARDS -> guards.draw(u, body);
            case PATROLS -> u.screen.patrol.draw(u, body);
            case DEFENDERS -> BookDefense.draw(u, body);
            case SUPPLIES -> supplies.draw(u, body);
            case COURT -> court.draw(u, body);
            case LAWS -> BookLaw.draw(u, body);
        }
    }

    private void summary(BookUi u, Box b) {
        var data = defense(u);
        var roster = officers(u);
        int h = Math.clamp(b.h() / 6, 37, 52);
        int w = (b.w() + 6) / 4;
        metric(
                u,
                new Box(b.x(), b.y(), w - 6, h),
                "shield",
                text("onDuty"),
                n(u.data, "watch") + " / " + roster.size(),
                () -> open(GUARDS, ""));
        metric(
                u,
                new Box(b.x() + w, b.y(), w - 6, h),
                "wolf_armor",
                text("dogs"),
                Integer.toString(n(data, "dogCount")),
                () -> open(DEFENDERS, ""));
        metric(
                u,
                new Box(b.x() + 2 * w, b.y(), w - 6, h),
                "iron_block",
                text("golems"),
                Integer.toString(n(data, "golemCount")),
                () -> open(DEFENDERS, ""));
        metric(
                u,
                new Box(b.x() + 3 * w, b.y(), b.w() - 3 * w, h),
                "iron_sword",
                text(yes(data, "partial") ? "threatsNow" : "threatsLast"),
                data.has("threats") ? Integer.toString(n(data, "threats")) : "—",
                u.screen::openWatchMap);
        int y = b.y() + h + 6;
        int left = (b.w() - 6) * 53 / 100;
        var map =
                card(
                        u,
                        new Box(b.x(), y, left, b.bottom() - y),
                        text("coverage"),
                        "filled_map",
                        text("routesLink"),
                        () -> open(PATROLS, ""));
        u.miniMap(new Box(map.x(), map.y(), map.w(), map.h() - 17));
        u.text(BookWatch.labelFor("security"), map.x(), map.bottom() - 11, map.w(), MUTED);
        var report =
                card(
                        u,
                        new Box(b.x() + left + 6, y, b.w() - left - 6, b.bottom() - y),
                        BookDefense.t(yes(data, "partial") ? "current" : "report"),
                        "writable_book");
        report(u, report, data, roster);
    }

    private void metric(
            BookUi u, Box box, String icon, String label, String value, Runnable action) {
        u.panel(box);
        if (u.hover(box)) u.fill(box.inset(1), HOVER);
        int size = Math.min(26, box.h() - 12);
        u.item("minecraft:" + icon, box.x() + 8, box.y() + (box.h() - size) / 2, size);
        int x = box.x() + size + 16;
        int y = box.y() + (box.h() - 22) / 2;
        u.text(label, x, y, box.right() - x - 5, MUTED);
        u.text(value, x, y + 13, box.right() - x - 5, GOLD);
        u.screen.controls.control(box, label + " " + value, action);
    }

    private record Advice(String label, Runnable target) {}

    private void report(BookUi u, Box area, JsonObject data, List<JsonObject> roster) {
        var advice = new ArrayList<Advice>();
        if (n(u.data, "watchShortage") > 0 || n(u.data, "missingGuards") > 0)
            advice.add(new Advice(BookDefense.t("hire"), () -> u.tab(8)));
        if (n(data, "unarmed") > 0)
            advice.add(
                    new Advice(
                            BookDefense.t("weapons", n(data, "unarmed")), () -> open(GUARDS, "")));
        if (n(data, "missingArmor") > 0)
            advice.add(
                    new Advice(
                            BookDefense.t("armor", n(data, "missingArmor")),
                            () -> open(SUPPLIES, "")));
        if (yes(data, "lowAmmo"))
            advice.add(new Advice(BookDefense.t("ammo"), () -> open(SUPPLIES, "")));
        if (data.has("runway") && n(data, "runway") >= 0 && n(data, "runway") <= 14)
            advice.add(new Advice(BookDefense.t("runway", n(data, "runway")), () -> u.tab(5)));
        if (n(data, "threats") > n(data, "slain"))
            advice.add(new Advice(BookDefense.t("map"), u.screen::openWatchMap));
        if (advice.isEmpty())
            advice.add(new Advice(BookDefense.t("steady"), () -> open(PATROLS, "")));
        int h = Math.clamp((area.h() - 50 - 21 * advice.size()) / 6, 14, 21);
        int y = area.y() - u.scroll("watchLog", area, 6 * h + 50 + 21 * advice.size());
        var body = new Box(area.x(), y, area.w() - 5, area.h());
        u.clip(area);
        for (int i = 0; i < COUNTERS.length; i++) {
            int width = (body.w() - 10) / 2;
            String field = COUNTERS[i];
            var cell = new Box(body.x() + (i % 2) * (width + 10), y + (i / 2) * h, width, h);
            pair(u, cell, BookDefense.t(field), data.has(field) ? str(data, field) : "—", INK);
        }
        y += 4 * h + 3;
        u.button(
                new Box(body.x(), y, body.w(), 18),
                text("activeCases", BookCourt.active(u)),
                false,
                () -> open(COURT, ""));
        y += 21;
        for (var item : advice) {
            u.button(new Box(body.x(), y, body.w(), 18), item.label(), false, item.target());
            y += 21;
        }
        u.text(text("upkeep"), body.x(), y + 5, body.w(), GOLD);
        y += 17;
        int arrears = roster.stream().mapToInt(row -> n(row, "debt")).sum();
        pair(
                u,
                new Box(body.x(), y, body.w(), h),
                text("wageDebt"),
                Economy.format(arrears),
                arrears > 0 ? RED : GREEN);
        u.button(
                new Box(body.x(), y + h + 2, body.w(), 18),
                BookDefense.t(
                        "funds",
                        Economy.format(n(data, "spendable")),
                        Economy.format(n(data, "reserved"))),
                false,
                () -> u.tab(5));
        u.unclip();
    }
}
