package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookSafety.*;
import static com.eli.townsfolk.client.screen.book.BookUi.*;
import static com.eli.townsfolk.client.screen.book.BookWatch.labelFor;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.UUID;

/** Preview today's coverage before enabling automatic assignments for the town. */
final class BookDeployment {
    private static final String[] SHIFTS = {"day", "relief", "night"};
    private static final String[] HOURS = {"06:00 – 18:00", "17:00 – 22:00", "18:00 – 06:00"};
    private String shift;
    private int nextChange;

    BookDeployment(BookUi u, JsonObject guard) {
        shift = str(guard, "shift");
        if (shift.isEmpty()) shift = "day";
        u.resetScroll("dutyList");
        u.resetScroll("dutyPoints");
    }

    void draw(BookUi u, Box b, BookGuards guards) {
        boolean enabled = yes(u.data, "watchDistributed");
        var area =
                card(
                        u,
                        b,
                        text("deployment") + " · " + text(enabled ? "deployed" : "preview"),
                        "shield",
                        tr("gui.back"),
                        () -> guards.select(guards.selected));
        var all = u.rows("watchDeployment");
        int width = (area.w() + 4) / 3;
        for (int i = 0; i < SHIFTS.length; i++) {
            String key = SHIFTS[i];
            long count = all.stream().filter(r -> key.equals(str(r, "shift"))).count();
            String label = labelFor("shift." + key) + "   " + HOURS[i] + "   ·   " + count;
            u.button(
                    new Box(area.x() + i * width, area.y(), width - 4, 20),
                    label,
                    key.equals(shift),
                    () -> {
                        shift = key;
                        u.resetScroll("dutyList");
                        u.resetScroll("dutyPoints");
                    });
        }
        var rows = all.stream().filter(r -> shift.equals(str(r, "shift"))).toList();
        var body = new Box(area.x(), area.y() + 25, area.w(), area.h() - 50);
        if (rows.isEmpty()) {
            u.center(text("noWatch"), body, MUTED);
        } else {
            var chosen =
                    rows.stream()
                            .filter(r -> guards.selected.equals(str(r, "id")))
                            .findFirst()
                            .orElse(rows.getFirst());
            guards.selected = str(chosen, "id");
            int left = body.w() * 43 / 100;
            var list = new Box(body.x(), body.y(), left, body.h());
            roster(u, list, rows, chosen, guards);
            route(u, new Box(list.right() + 6, body.y(), body.w() - left - 6, body.h()), chosen);
        }
        var apply = new Box(area.right() - 168, area.bottom() - 20, 168, 20);
        u.text(text("deploymentHelp"), area.x() + 3, apply.y() + 6, area.w() - 178, MUTED);
        u.button(
                apply,
                text(enabled ? "endDistribution" : "distribute"),
                !enabled && u.governs,
                u.governs && u.screen.ticks >= nextChange
                        ? () -> {
                            // A rapid second click would fall inside the server's book cooldown.
                            nextChange = u.screen.ticks + 8;
                            u.send("watch_distribute", new UUID(0, 0), enabled ? 0 : 1);
                        }
                        : null);
        u.tip(apply, text(enabled ? "restoreHelp" : "distributeHelp"));
    }

    private static String detail(BookUi u, JsonObject row, JsonObject person) {
        String duty = str(row, "duty");
        String label = text("duty." + duty);
        if (row.has("at")) return label + " · " + str(row, "at");
        if (duty.equals("manual"))
            for (var route : u.rows("patrolRoutes"))
                if (n(route, "id") == n(person, "watchRoute"))
                    return label + " · " + str(route, "name");
        return label;
    }

    private static void roster(
            BookUi u, Box list, List<JsonObject> rows, JsonObject chosen, BookGuards guards) {
        int y = list.y() - u.scroll("dutyList", list, rows.size() * 37);
        u.clip(list);
        for (var row : rows) {
            var cell = new Box(list.x(), y, list.w() - 4, 35);
            y += 37;
            var visible = cell.intersect(list);
            if (visible.h() <= 0) continue;
            var person = u.person(str(row, "id"));
            if (person == null) continue;
            boolean selected = row == chosen;
            u.fill(cell, selected ? SELECT : u.hover(cell) ? HOVER : DARK);
            u.fill(new Box(cell.x(), cell.y(), 2, cell.h()), selected ? CYAN : LINE);
            u.face(person, cell.x() + 6, cell.y() + 5, 25);
            int x = cell.x() + 36;
            u.text(str(person, "name"), x, cell.y() + 6, cell.w() - 41, selected ? CYAN : INK);
            u.text(detail(u, row, person), x, cell.y() + 20, cell.w() - 41, MUTED);
            u.screen.controls.control(
                    visible,
                    str(person, "name"),
                    () -> {
                        guards.selected = str(row, "id");
                        u.resetScroll("dutyPoints");
                    });
        }
        u.unclip();
    }

    private static void route(BookUi u, Box b, JsonObject row) {
        String id = str(row, "id");
        var person = u.person(id);
        if (person == null) return;
        var area =
                card(
                        u,
                        b,
                        str(person, "name"),
                        "",
                        text("card"),
                        () -> u.screen.openSafety(GUARDS, id));
        boolean manual = str(row, "duty").equals("manual");
        var source = manual ? person : row;
        var points = array(source, "watchPoints");
        int current = n(source, "watchPoint"), blocked = n(source, "watchBlocked");
        u.text(detail(u, row, person), area.x(), area.y() + 3, area.w(), GOLD);
        var list = new Box(area.x(), area.y() + 16, area.w(), area.h() - 40);
        if (points.isEmpty()) {
            u.center(text(manual ? "districtWatch" : "onShift"), list, MUTED);
        } else {
            int y = list.y() - u.scroll("dutyPoints", list, points.size() * 18);
            u.clip(list);
            for (int i = 0; i < points.size(); i++, y += 18) {
                var point = points.get(i).getAsJsonArray();
                boolean issue = (blocked & (1 << i)) != 0;
                boolean active = current == i + 1;
                int color = issue ? RED : active ? CYAN : INK;
                var cell = new Box(list.x(), y, list.w() - 4, 17);
                u.fill(cell, active ? SELECT : DARK);
                u.center(Integer.toString(i + 1), new Box(cell.x(), y, 22, 17), color);
                String at = point.get(0) + ", " + point.get(1) + ", " + point.get(2);
                u.text(at, cell.x() + 25, y + 4, cell.w() / 2 - 25, color);
                if (issue || active)
                    u.text(
                            text(issue ? "skipped" : "watchTarget"),
                            cell.x() + cell.w() / 2,
                            y + 4,
                            cell.w() / 2,
                            color);
            }
            u.unclip();
        }
        int width = mayObserve(u) ? (area.w() - 4) / 2 : area.w();
        u.button(
                new Box(area.x(), area.bottom() - 19, width, 19),
                text(manual && !points.isEmpty() ? "viewRoute" : "routesLink"),
                false,
                () -> u.screen.openSafety(PATROLS, id));
        if (mayObserve(u))
            u.button(
                    new Box(area.right() - width, area.bottom() - 19, width, 19),
                    text("observe"),
                    false,
                    () -> observe(u, id));
    }
}
