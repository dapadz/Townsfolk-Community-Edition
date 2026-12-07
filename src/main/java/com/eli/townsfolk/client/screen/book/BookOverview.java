package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.function.Consumer;

/** The overview uses the same server snapshot and target IDs as the detailed pages. */
final class BookOverview {
    private static String t(String key, Object... values) {
        return tr("village.book.over." + key, values);
    }

    private static String ui(String key, Object... values) {
        return tr("village.upgrade.ui." + key, values);
    }

    private static long key(JsonObject b) {
        return b.get("id").getAsLong();
    }

    private static String money(long value) {
        long amount = Math.abs(value);
        return (value < 0 ? "-" : "")
                + amount / 100
                + (amount % 100 < 10 ? ".0" : ".")
                + amount % 100;
    }

    private record Metric(
            String title, String value, String note, int tint, String icon, int destination) {}

    private record Entry(
            String title,
            String note,
            String suffix,
            int tint,
            String item,
            JsonObject subject,
            Consumer<BookUi> open) {}

    private JsonObject snapshot;
    private List<Entry> problems, requests, events, stories;
    private List<Metric> metrics;
    private int[] counts;
    private int families, present;

    private void update(BookUi u) {
        if (snapshot == u.root) return;
        snapshot = u.root;
        var people = u.rows("residents");
        var places = u.rows("buildings");
        problems = new ArrayList<>();
        requests = new ArrayList<>();
        var residents = new HashMap<String, JsonObject>();
        for (var person : people) residents.put(str(person, "id"), person);
        families = 0;
        for (var couple : u.rows("couples")) {
            if (yes(couple, "married")) families++;
            if (!couple.has("request")) continue;
            var a = residents.get(str(couple, "a"));
            var other = residents.get(str(couple, "b"));
            String names =
                    str(a, "name") + (a != null && other != null ? " · " : "") + str(other, "name");
            requests.add(
                    new Entry(
                            component(couple.get("request")),
                            names,
                            ">",
                            GOLD,
                            "minecraft:red_bed",
                            a != null ? a : other,
                            ui -> {
                                if (a != null || other != null)
                                    ui.resident(str(a != null ? a : other, "id"));
                                else ui.families();
                            }));
        }

        int houses = 0;
        for (var place : places) {
            if (str(place, "type").startsWith("house_")) houses++;
            String issue = problem(place);
            if (!issue.isEmpty())
                problems.add(
                        new Entry(
                                issue,
                                label(place),
                                ">",
                                RED,
                                "",
                                place,
                                ui -> ui.building(key(place))));
        }
        if (n(u.data, "missingGuards") > 0) {
            requests.add(
                    new Entry(
                            tr("village.life.hire", n(u.data, "missingGuards")),
                            tr("village.life.rotation"),
                            ">",
                            GOLD,
                            "minecraft:shield",
                            null,
                            ui -> ui.tab(8)));
        }
        if (n(u.data, "watchShortage") > 0) {
            problems.add(
                    new Entry(
                            tr("village.life.shortage"),
                            tr("village.life.fill", n(u.data, "watchShortage")),
                            ">",
                            RED,
                            "minecraft:shield",
                            null,
                            ui -> ui.tab(8)));
        }
        int warnings = problems.size();
        var bySite = new HashMap<Long, JsonObject>();
        for (var place : places) bySite.put(key(place), place);
        counts = new int[4];
        present = 0;
        for (var person : people) {
            if (yes(person, "present")) {
                counts[group(person)]++;
                present++;
            }
            String name = str(person, "name"), uuid = str(person, "id");
            Consumer<BookUi> open = ui -> ui.resident(uuid);
            if (!yes(person, "home") || yes(person, "problem")) {
                problems.add(new Entry(personIssue(person), name, ">", RED, "", person, open));
            }
            if (!yes(person, "present")) continue;
            JsonObject workplace =
                    person.has("work") ? bySite.get(person.get("work").getAsLong()) : null;
            String request = need(person, workplace);
            if (!request.isEmpty())
                requests.add(new Entry(request, name, ">", GOLD, "", person, open));
        }

        var hiring = u.data.getAsJsonObject("hiring");
        for (var value : array(hiring, "rows")) {
            var job = value.getAsJsonObject();
            if (n(job, "open") == 0) continue;
            long id = job.get("building").getAsLong();
            var place = bySite.get(id);
            if (place == null) continue;
            requests.add(
                    new Entry(
                            t("hire", component(job.get("profession")), n(job, "open")),
                            label(place),
                            ">",
                            GOLD,
                            "",
                            place,
                            ui -> ui.hiring(id)));
        }

        var date = array(u.root, "header");
        long balance =
                u.data.has("earningToday")
                        ? u.data.get("earningToday").getAsLong()
                                - u.data.get("spendingToday").getAsLong()
                        : 0;
        int from = n(u.data, "cashStartHour");
        String delta = (balance > 0 ? "+" : "") + money(balance);
        String daily =
                !yes(u.data, "moneyTracked")
                        ? "—"
                        : from == 0
                                ? t("net", delta)
                                : t("since", VillageAgenda.time(from * 1000), delta);
        metrics =
                List.of(
                        new Metric(
                                ui("residents"),
                                "" + n(u.data, "population"),
                                t("present", present),
                                MUTED,
                                "townsfolk:village_ledger",
                                2),
                        new Metric(
                                t("beds"),
                                n(u.data, "free") + " / " + n(u.data, "beds"),
                                t("houses", houses),
                                MUTED,
                                "minecraft:blue_bed",
                                3),
                        new Metric(
                                ui("buildings"),
                                "" + places.size(),
                                t("attention", warnings),
                                warnings > 0 ? GOLD : MUTED,
                                "townsfolk:emblem_house_medium",
                                3),
                        new Metric(
                                ui("vacancies"),
                                "" + n(hiring, "open"),
                                t("reserved", n(hiring, "reserved")),
                                MUTED,
                                "townsfolk:contract_farmer",
                                8),
                        new Metric(
                                t("treasury"),
                                money(
                                        date.size() > 10
                                                ? date.get(10).getAsLong()
                                                : n(u.data, "publicCash")),
                                daily,
                                balance < 0 ? RED : balance > 0 ? GREEN : MUTED,
                                "minecraft:emerald",
                                5));
        events = today(u);
        stories = news(u);
    }

    void overview(BookUi u, Box b) {
        update(u);
        int gap = b.w() > 880 ? 7 : 5, head = b.h() > 410 ? 23 : 17, size = b.h() > 410 ? 49 : 41;
        var date = array(u.root, "header");
        u.text(t("title"), b.x() + 1, b.y() + (head - 10) / 2, b.w() / 3, GOLD);
        if (date.size() > 4) {
            String today = Calendar.describe(date.get(1).getAsLong()).getString() + "  >";
            int width = Math.min(b.w() / 3 - 2, u.font.width(today) + 2);
            var button = new Box(b.right() - width, b.y(), width, head);
            u.text(
                    today,
                    button.x(),
                    b.y() + (head - 10) / 2,
                    width,
                    u.hover(button) ? CYAN : MUTED);
            u.hit(button, () -> u.tab(7));
        }

        for (int i = 0; i < metrics.size(); i++) {
            int x = b.x() + i * (b.w() + gap) / 5;
            drawMetric(
                    u,
                    new Box(x, b.y() + head, b.x() + (i + 1) * (b.w() + gap) / 5 - gap - x, size),
                    metrics.get(i));
        }

        int side = (b.w() - 2 * gap) * 32 / 100;
        int y = b.y() + head + size + gap, height = b.bottom() - y;
        int half = (height - gap) / 2, lower = y + half + gap;
        int right = b.right() - side;
        list(
                u,
                new Box(b.x(), y, side, half),
                "problems",
                "minecraft:redstone_torch",
                problems,
                null,
                null);
        list(
                u,
                new Box(b.x(), lower, side, b.bottom() - lower),
                "requests",
                "minecraft:writable_book",
                requests,
                null,
                null);
        list(
                u,
                new Box(right, y, side, half),
                "today",
                "minecraft:clock",
                events,
                t("calendar"),
                () -> u.tab(7));
        list(
                u,
                new Box(right, lower, side, b.bottom() - lower),
                "news",
                "minecraft:paper",
                stories,
                t("events"),
                () -> u.tab(6));

        int chart = Math.clamp(height / 3, 66, 103);
        int centerX = b.x() + side + gap, centerWidth = right - gap - centerX;
        var map = new Box(centerX, y, centerWidth, height - chart - gap);
        u.panel(map);
        heading(u, map, "minecraft:filled_map", t("map"), t("full"), () -> u.tab(1));
        u.miniMap(new Box(map.x() + 5, map.y() + 22, map.w() - 10, map.h() - 27));
        activity(
                u,
                new Box(centerX, b.bottom() - chart, centerWidth, chart),
                counts,
                present,
                families);
    }

    private static String problem(JsonObject b) {
        if (yes(b, "pending")) return tr("village.pen.choose");
        if (!yes(b, "loaded")) return "";
        if (!yes(b, "equipped")) return ui("needs_equipment");
        if (yes(b, "waterProblem")) return tr("village.book.places.dry");
        if (n(b, "animals") > n(b, "animalLimit")) return t("excess");
        if (n(b, "storageSlots") > 0 && n(b, "storageUsed") == n(b, "storageSlots"))
            return t("full_storage");
        if (n(b, "feeders") > 0 && n(b, "animals") > 0 && n(b, "rations") == 0)
            return t("empty_feed");
        return "";
    }

    private static String personIssue(JsonObject p) {
        if (!yes(p, "home")) return ui("no_home");
        if (p.has("hunger") && n(p, "hunger") < 12) return t("hungry");
        String state = str(p, "state");
        if (state.equals("idle")
                || state.equals("work")
                || state.equals("rest")
                || state.equals("travel")
                || state.equals("duty")
                || state.equals("search")) return t("care");
        String detail = component(p.get("status"));
        return detail.isBlank() ? tr("village.upgrade.state." + state) : detail;
    }

    private static String need(JsonObject p, JsonObject b) {
        if (!yes(p, "home")) return t("find_home");
        if (n(p, "hunger") < 12) return t("food");
        // A dry trough can already have a keeper on the way. Only report an actual supply request
        // below.
        if (n(b, "feeders") > 0 && n(b, "animals") > 0 && n(b, "rations") == 0) return t("feed");
        return switch (str(p, "state")) {
            case "no_tool" -> t("tool");
            case "supplies" -> component(p.get("status"));
            case "no_workplace" -> t("workplace");
            default -> "";
        };
    }

    private static int group(JsonObject p) {
        String state = str(p, "state");
        if (yes(p, "walking") || p.has("path") || state.equals("travel")) return 1;
        var activity = p.get("activity");
        String kind =
                activity != null && activity.isJsonObject()
                        ? str(activity.getAsJsonObject(), "translate")
                        : "";
        if (kind.equals("text.townsfolk.townsfolkentity.at_school.aa3cad")) return 2;
        return state.equals("work")
                        || state.equals("duty")
                        || kind.equals("text.townsfolk.townsfolkentity.s_at_work.ae3035")
                ? 0
                : 3;
    }

    private static String icon(String kind) {
        return switch (kind) {
            case "BANQUET" -> "minecraft:cake";
            case "JUDGEMENT" -> "townsfolk:emblem_court";
            case "TAVERN" -> "townsfolk:emblem_tavern";
            case "MARKET", "CLOSED" -> "townsfolk:emblem_general_store";
            case "SERVICE" -> "townsfolk:emblem_church";
            case "BIRTHDAY" -> "townsfolk:honey_cake";
            case "BIRTH" -> "townsfolk:painted_egg";
            case "WEDDING" -> "minecraft:poppy";
            case "FUNERAL", "DEATH" -> "townsfolk:emblem_graveyard";
            case "FESTIVAL" -> "townsfolk:sun_charm";
            case "BUILDING" -> "townsfolk:emblem_house_medium";
            case "CRIME" -> "townsfolk:emblem_jail";
            default -> "minecraft:paper";
        };
    }

    private static List<Entry> today(BookUi u) {
        int now = n(u.data, "dateTick");
        var entries = new ArrayList<Entry>();
        var events = new ArrayList<>(u.rows("todayEvents"));
        events.sort(Comparator.comparing(e -> n(e, "end") <= now));
        for (var e : events) {
            String kind = str(e, "kind");
            boolean past = now >= n(e, "end"),
                    active = now >= n(e, "start") && !past && !kind.equals("CLOSED");
            String time = active ? t("until", str(e, "until")) : str(e, "time");
            entries.add(
                    new Entry(
                            component(e.get("title")),
                            component(e.get("place")),
                            time,
                            active ? GREEN : past || kind.equals("CLOSED") ? MUTED : GOLD,
                            icon(kind),
                            null,
                            ui -> ui.tab(7)));
        }
        return entries;
    }

    private static List<Entry> news(BookUi u) {
        var entries = new ArrayList<Entry>();
        var history = array(u.root, "history");
        for (int i = 0; i < history.size(); i++) {
            var row = history.get(i).getAsJsonArray();
            VillageEvent.Kind kind;
            try {
                kind = VillageEvent.Kind.valueOf(row.get(1).getAsString());
            } catch (IllegalArgumentException ex) {
                kind = VillageEvent.Kind.NOTE;
            }
            int index = i;
            long day = row.get(0).getAsLong();
            String date = t("date", Calendar.dayOfYear(day) + 1, Calendar.year(day));
            entries.add(
                    new Entry(
                            component(row.get(2)),
                            date + " · " + kind.displayName.getString(),
                            ">",
                            CYAN,
                            icon(kind.name()),
                            null,
                            ui -> ui.news(index)));
        }
        return entries;
    }

    private static void drawMetric(BookUi u, Box b, Metric metric) {
        u.panel(b);
        boolean hover = u.hover(b);
        if (hover) u.fill(b.inset(1), HOVER);
        int icon = b.w() >= 160 ? 20 : 16;
        int tx = b.x() + icon + 8, tw = b.right() - tx - 10, y = b.y() + b.h() / 2;
        u.item(metric.icon, b.x() + 4, y - icon / 2, icon);
        u.text(metric.title, tx, y - 16, tw, INK);
        int scale = b.h() > 44 && u.font.width(metric.value) * 1.45f <= tw ? 145 : 116;
        float zoom =
                Math.max(
                        1f,
                        Math.min(
                                scale / 100f,
                                tw / (float) Math.max(1, u.font.width(metric.value))));
        var pose = u.g.pose();
        pose.pushPose();
        pose.translate(tx, y - 5, 0);
        pose.scale(zoom, zoom, 1);
        u.g.drawString(u.font, metric.value, 0, 0, GOLD, false);
        pose.popPose();
        u.text(metric.note, tx, y + 8, tw + 6, metric.tint);
        u.text(">", b.right() - 9, y - 4, 8, hover ? CYAN : MUTED);
        u.hit(b, () -> u.tab(metric.destination));
    }

    private static void heading(
            BookUi u, Box box, String item, String title, String action, Runnable onClick) {
        var band = new Box(box.x() + 1, box.y() + 1, box.w() - 2, 19);
        if (onClick != null) {
            if (u.hover(band)) u.fill(band, HOVER);
            u.hit(band, onClick);
        }
        u.item(item, box.x() + 5, box.y() + 4, 13);
        int tail = 0;
        if (action != null) {
            String target = action + " >";
            tail = Math.min(box.w() / 2, u.font.width(target) + 6);
            u.text(target, box.right() - tail, box.y() + 6, tail - 3, CYAN);
        }
        u.text(title, box.x() + 22, box.y() + 6, box.w() - tail - 26, INK);
        u.fill(new Box(box.x() + 5, box.y() + 20, box.w() - 10, 1), LINE);
    }

    private static void list(
            BookUi u,
            Box b,
            String name,
            String icon,
            List<Entry> entries,
            String action,
            Runnable onClick) {
        u.panel(b);
        heading(
                u,
                b,
                icon,
                t(name) + (action == null ? " · " + entries.size() : ""),
                action,
                onClick);
        var body = new Box(b.x() + 4, b.y() + 22, b.w() - 8, b.h() - 25);
        if (entries.isEmpty()) {
            u.center(t("empty_" + name), body, MUTED);
            return;
        }
        int height = Math.clamp(body.h() / 3, 23, 37);
        int offset = u.scroll("over_" + name, body, entries.size() * height);
        u.clip(body);
        for (int i = offset / height; i < entries.size(); i++) {
            int y = body.y() + i * height - offset;
            if (y >= body.bottom()) break;
            var row = new Box(body.x(), y, body.w() - 4, height);
            Entry e = entries.get(i);
            if (u.hover(row)) u.fill(row, HOVER);
            if (i > 0) u.fill(new Box(row.x(), y, row.w(), 1), LINE);
            int size = height > 29 ? 17 : 14;
            int x = row.x() + 4, cy = y + (height - size) / 2;
            if (e.subject == null) u.item(e.item, x, cy, size);
            else if (e.subject.has("type")) u.emblem(e.subject, x, cy, size);
            else u.face(e.subject, x, cy, size);
            int tail = Math.min(u.font.width(e.suffix) + 3, row.w() / 3);
            int start = x + size + 5, width = row.right() - tail - start - 4;
            u.text(e.title, start, y + height / 2 - 9, width, INK);
            u.text(e.note, start, y + height / 2 + 2, width, MUTED);
            u.text(e.suffix, row.right() - tail, y + height / 2 - 4, tail, e.tint);
            if (u.font.width(e.title) > width || u.font.width(e.note) > width)
                u.tip(row, e.title + " · " + e.note);
            u.hit(row, () -> e.open.accept(u));
        }
        u.unclip();
    }

    private static void activity(BookUi u, Box b, int[] counts, int total, int families) {
        u.panel(b);
        heading(
                u,
                b,
                "townsfolk:emblem_town_hall",
                t("now", total),
                t("families", families),
                u::families);
        var body = new Box(b.x() + 7, b.y() + 25, b.w() - 14, b.h() - 28);
        int[] colors = {GREEN, GOLD, 0xff94cafa, 0xffc7a6ed};
        int bar = Math.clamp(body.h() / 7, 4, 8);
        u.fill(new Box(body.x(), body.y(), body.w(), bar), DARK);
        int sum = 0;
        for (int i = 0; i < counts.length; i++) {
            if (total > 0 && counts[i] > 0) {
                int left = body.x() + sum * body.w() / total;
                sum += counts[i];
                u.fill(
                        new Box(
                                left,
                                body.y(),
                                Math.max(1, body.x() + sum * body.w() / total - left - 1),
                                bar),
                        colors[i]);
            }
            int x = body.x() + i % 2 * body.w() / 2;
            int y = body.y() + bar + (body.h() - bar) * (i / 2 * 2 + 1) / 4 - 4;
            String value = String.valueOf(counts[i]);
            int end = x + body.w() / 2 - 4 - u.font.width(value);
            u.fill(new Box(x, y + 1, 5, 5), colors[i]);
            u.text(t("activity" + i), x + 9, y, end - x - 12, INK);
            u.text(value, end, y, u.font.width(value) + 1, colors[i]);
        }
        u.hit(body, () -> u.tab(2));
    }
}
