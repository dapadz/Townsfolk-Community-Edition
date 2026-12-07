package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.network.chat.Component;

/** The calendar uses absolute village days internally. Only display labels are one-based. */
final class BookCalendar {
    private static final String[] FILTERS = {"all", "people", "buildings", "celebrations", "other"};
    private static final String AGENDA = "book.agenda", NEWS = "book.news", STORY = "book.story";
    private static final int PAPER = 0xfffce5a5, SELECTED = 0xff203539;

    private static String t(String key, Object... args) {
        return tr("village.book.dates." + key, args);
    }

    private static String agenda(String key) {
        return tr("village.agenda." + key);
    }

    private static String date(long day) {
        return t("date", Calendar.dayOfYear(day) + 1, Calendar.year(day));
    }

    private static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace('\u0451', '\u0435').strip();
    }

    private static String time(int tick) {
        return VillageAgenda.time(tick);
    }

    private record Entry(
            String kind,
            int start,
            int end,
            String title,
            String place,
            String resident,
            Long site) {
        Entry(String kind, int start, int end, String title, String place, String resident) {
            this(kind, start, end, title, place, resident, null);
        }

        static Entry from(JsonObject row) {
            return new Entry(
                    str(row, "kind"),
                    n(row, "start"),
                    n(row, "end"),
                    Text.fromJson(row.get("title")).getString(),
                    Text.fromJson(row.get("place")).getString(),
                    str(row, "resident"),
                    row.has("site") ? row.get("site").getAsLong() : null);
        }

        String line() {
            return time(start) + "–" + time(end) + " · " + title + " · " + place;
        }
    }

    private record Story(long day, VillageEvent.Kind kind, String title) {
        int category() {
            return switch (kind) {
                case WEDDING, BIRTH, BIRTHDAY, DEATH -> 1;
                case BUILDING -> 2;
                case FESTIVAL -> 3;
                default -> 4;
            };
        }
    }

    private JsonObject snapshot;
    private long today, day = -1, filterDay = -1;
    private int tick, category, requested = -1;
    private String previousSearch = "";
    private boolean festivalList, showDuties;
    private Story selected;
    private final Map<Long, List<Entry>> specials = new HashMap<>();
    private final List<Story> stories = new ArrayList<>();
    private final Map<Long, List<Story>> history = new HashMap<>();
    private final Map<String, List<Long>> sites = new HashMap<>();
    private final List<JsonObject> venues = new ArrayList<>();
    private final Map<Integer, List<JsonObject>> birthdays = new HashMap<>();
    private final List<Entry> routine = new ArrayList<>();
    private final int[] daysOff = new int[22],
            dayWatch = new int[22],
            nightWatch = new int[22],
            makeup = new int[22];

    private int dutyIndex(long date) {
        return date == today ? 0 : 1 + Math.floorMod(date - today - 1, 21);
    }

    private void update(BookUi u) {
        if (snapshot == u.root) return;
        snapshot = u.root;
        var header = u.root.getAsJsonArray("header");
        boolean follow = day < 0 || day == today;
        today = header.get(1).getAsLong();
        if (follow) day = today;
        tick = u.data.has("dateTick") ? n(u.data, "dateTick") : -1;
        stories.clear();
        history.clear();
        if (u.root.has("history"))
            for (var raw : u.root.getAsJsonArray("history")) {
                var row = raw.getAsJsonArray();
                VillageEvent.Kind kind;
                try {
                    kind = VillageEvent.Kind.valueOf(row.get(1).getAsString());
                } catch (IllegalArgumentException unknown) {
                    kind = VillageEvent.Kind.NOTE;
                }
                Story story =
                        new Story(
                                row.get(0).getAsLong(),
                                kind,
                                Text.fromJson(row.get(2)).getString());
                stories.add(story);
                history.computeIfAbsent(story.day, ignored -> new ArrayList<>()).add(story);
            }
        sites.clear();
        venues.clear();
        for (var site : u.rows("buildings")) {
            var type = BuildingType.byKey(str(site, "type"));
            if (type != null && type.isVenue()) venues.add(site);
        }
        birthdays.clear();
        specials.clear();
        for (var b : u.rows("buildings"))
            sites.computeIfAbsent(str(b, "type"), ignored -> new ArrayList<>())
                    .add(b.get("id").getAsLong());
        java.util.Arrays.fill(daysOff, 0);
        java.util.Arrays.fill(makeup, 0);
        java.util.Arrays.fill(dayWatch, 0);
        java.util.Arrays.fill(nightWatch, 0);
        for (var person : u.rows("residents")) {
            String duty = str(person, "duties");
            for (int i = 0; i < Math.min(duty.length(), daysOff.length); i++) {
                switch (duty.charAt(i)) {
                    case 'o' -> daysOff[i]++;
                    case 'c', 'm' -> makeup[i]++;
                    case 'd' -> dayWatch[i]++;
                    case 'n' -> nightWatch[i]++;
                }
            }
            if (person.has("age") && person.get("age").getAsLong() >= 0) {
                int birthday = Calendar.dayOfYear(today - person.get("age").getAsLong());
                birthdays.computeIfAbsent(birthday, ignored -> new ArrayList<>()).add(person);
            }
        }
        routine.clear();
        int start = header.get(7).getAsInt(), end = header.get(8).getAsInt();
        int lunch = Schedule.breakStart(start, end), resume = Schedule.breakEnd(start, end);
        regular("breakfast", 0, start, "home");
        regular("work", start, lunch, "workplace");
        regular("lunch", lunch, resume, sites.containsKey("park") ? "parks" : "square");
        regular("work", resume, end, "workplace");
        regular("leisure", end, Schedule.SLEEP_START, "leisure_places");
        regular("homeward", Schedule.SLEEP_START, 24000, "home");
        if (sites.containsKey("guard_kitchen")) {
            regular("guard_lunch", lunch, resume, null);
            if (u.data.has("nightLunch")) {
                var night = u.data.getAsJsonArray("nightLunch");
                regular("guard_lunch", night.get(0).getAsInt(), night.get(1).getAsInt(), null);
            }
        }
    }

    private void regular(String label, int start, int end, String place) {
        if (start < end)
            routine.add(
                    new Entry(
                            label,
                            start,
                            end,
                            agenda(label),
                            place == null
                                    ? BuildingType.GUARD_KITCHEN.displayName.getString()
                                    : agenda(place),
                            ""));
    }

    private static Entry recurring(BookUi u, VillageAgenda.Slot slot, String title, String place) {
        var hours = u.data.getAsJsonArray("hours");
        if (hours == null || hours.size() <= slot.ordinal())
            return new Entry(
                    slot.name(), slot.defaults.start(), slot.defaults.end(), title, place, "");
        var window = hours.get(slot.ordinal()).getAsJsonArray();
        return new Entry(
                slot.name(), window.get(0).getAsInt(), window.get(1).getAsInt(), title, place, "");
    }

    private List<Entry> entries(BookUi u, long d) {
        return specials.computeIfAbsent(
                d,
                key -> {
                    List<Entry> result = new ArrayList<>();
                    if (d == today && u.data.has("todayEvents")) {
                        for (var row : u.rows("todayEvents")) result.add(Entry.from(row));
                        return result;
                    }
                    var festival = Calendar.festivalOn(d);
                    if (festival != null) {
                        result.add(
                                recurring(
                                        u,
                                        VillageAgenda.Slot.FESTIVAL,
                                        festival.displayName.getString(),
                                        agenda(
                                                "place."
                                                        + festival.where
                                                                .name()
                                                                .toLowerCase(Locale.ROOT))));
                    } else if (Calendar.isMarketDay(d)) {
                        result.add(
                                recurring(
                                        u,
                                        VillageAgenda.Slot.MARKET,
                                        agenda("market"),
                                        agenda("square")));
                    } else if (Calendar.isSunday(d) && sites.containsKey("church")) {
                        result.add(
                                recurring(
                                        u,
                                        VillageAgenda.Slot.SERVICE,
                                        agenda("service"),
                                        BuildingType.CHURCH.displayName.getString()));
                    }
                    for (var row : u.rows("datePlans"))
                        if (row.get("day").getAsLong() == d) result.add(Entry.from(row));
                    if (d > today && u.data.has("birthdayHours")) {
                        JsonArray hours = u.data.getAsJsonArray("birthdayHours");
                        int i = festival == null ? 0 : 2;
                        for (var p : birthdays.getOrDefault(Calendar.dayOfYear(d), List.of())) {
                            result.add(
                                    new Entry(
                                            "BIRTHDAY",
                                            hours.get(i).getAsInt(),
                                            hours.get(i + 1).getAsInt(),
                                            t("birthday") + " · " + str(p, "name"),
                                            agenda(yes(p, "home") ? "home" : "place.bell"),
                                            str(p, "id")));
                        }
                    }
                    if (!venues.isEmpty()) {
                        String where =
                                venues.size() == 1
                                        ? label(venues.getFirst())
                                        : tr("village.evening.venues");
                        result.add(
                                recurring(u, VillageAgenda.Slot.TAVERN, agenda("tavern"), where));
                        String occasion = Celebrations.occasion(d);
                        if (d > today
                                && !occasion.isEmpty()
                                && result.stream().noneMatch(e -> e.kind.equals("BANQUET"))) {
                            var hours = recurring(u, VillageAgenda.Slot.TAVERN, "", "");
                            result.add(
                                    new Entry(
                                            "OCCASION",
                                            hours.start,
                                            hours.end,
                                            tr("village.evening.party_" + occasion),
                                            tr("village.evening.tentative"),
                                            ""));
                        }
                    }
                    result.sort(Comparator.comparingInt(Entry::start));
                    return result;
                });
    }

    private static String icon(String kind, long date) {
        return switch (kind) {
            case "FESTIVAL" ->
                    Calendar.festivalOn(date) == null
                            ? "townsfolk:sun_charm"
                            : switch (Calendar.festivalOn(date)) {
                                case NEW_YEAR -> "minecraft:firework_rocket";
                                case EASTER -> "townsfolk:painted_egg";
                                case SPRING_FAIR -> "townsfolk:grapes";
                                case MIDSUMMER -> "townsfolk:sun_charm";
                                case HARVEST -> "townsfolk:harvest_loaf";
                                case ALL_SOULS -> "minecraft:candle";
                                case CHRISTMAS -> "minecraft:spruce_sapling";
                            };
            case "SERVICE" -> "townsfolk:emblem_church";
            case "WEDDING" -> "minecraft:red_tulip";
            case "BIRTHDAY" -> "minecraft:cake";
            case "BIRTH" -> "minecraft:pink_bed";
            case "DEATH", "FUNERAL" -> "minecraft:white_candle";
            case "MARKET" -> "townsfolk:emblem_general_store";
            case "CLOSED" -> "minecraft:barrier";
            case "BANQUET", "OCCASION" -> "minecraft:cake";
            case "JUDGEMENT" -> "townsfolk:emblem_court";
            case "TAVERN" -> "townsfolk:emblem_tavern";
            case "BUILDING" -> "townsfolk:emblem_house_medium";
            case "CRIME" -> "townsfolk:emblem_jail";
            case "breakfast" -> "townsfolk:fried_egg";
            case "work" -> "minecraft:iron_hoe";
            case "lunch", "guard_lunch" -> "townsfolk:harvest_loaf";
            case "rest" -> "minecraft:blue_bed";
            case "watch", "absent" -> "minecraft:shield";
            case "leisure" -> "minecraft:poppy";
            case "homeward" -> "minecraft:red_bed";
            default -> "townsfolk:village_ledger";
        };
    }

    private void choose(BookUi u, long value) {
        day = Math.max(0, value);
        festivalList = false;
        u.resetScroll(AGENDA);
    }

    private String relative(long d) {
        if (d == today) return t("today");
        if (d == today - 1) return t("yesterday");
        if (d == today + 1) return t("tomorrow");
        return Calendar.weekdayName(d).getString();
    }

    void calendar(BookUi u, Box b) {
        update(u);
        int w = b.w() * 60 / 100;
        Box panel = new Box(b.x(), b.y(), w, b.h());
        u.panel(panel);
        Box left = panel.inset(7);
        long origin = day - Calendar.dayOfYear(day);
        int lead = (Calendar.dayOfWeek(origin) + 6) % 7;
        long first = origin - lead + ((Calendar.dayOfYear(day) + lead) / 35) * 35L;
        long from = Math.max(origin, first), to = Math.min(origin + Calendar.YEAR - 1, first + 34);
        int y = left.y(), mid = left.x() + left.w() / 2;
        u.item("minecraft:clock", left.x(), y + 1, 16);
        u.text(t("year", Calendar.year(day)), left.x() + 21, y + 5, left.w() / 2 - 96, GOLD);
        u.button(
                new Box(mid - 70, y, 20, 18),
                "<",
                false,
                from <= 0 ? null : () -> choose(u, from - 1));
        u.center(
                t("range", Calendar.dayOfYear(from) + 1, Calendar.dayOfYear(to) + 1),
                new Box(mid - 49, y, 98, 18),
                INK);
        u.button(new Box(mid + 50, y, 20, 18), ">", false, () -> choose(u, to + 1));
        u.button(
                new Box(left.right() - 72, y, 72, 18),
                t("today"),
                day == today,
                () -> choose(u, today));

        Box main = new Box(left.x(), y + 22, left.w(), left.h() - 45);
        if (festivalList) holidays(u, main, origin);
        else grid(u, main, first, origin);

        var next = Calendar.nextFestival(day);
        long target = day + Calendar.daysUntil(day, next);
        Box footer = new Box(left.x(), left.bottom() - 18, left.w() - 112, 18);
        if (u.hover(footer)) u.fill(footer, HOVER);
        u.item(icon("FESTIVAL", target), footer.x() + 1, footer.y() + 1, 16);
        u.text(
                t("next")
                        + " · "
                        + next.displayName.getString()
                        + " · "
                        + t("day", next.dayOfYear + 1),
                footer.x() + 22,
                footer.y() + 5,
                footer.w() - 24,
                GOLD);
        u.tip(footer, Calendar.describe(target).getString() + " · " + next.blurb.getString());
        u.hit(footer, () -> choose(u, target));
        u.button(
                new Box(left.right() - 109, footer.y(), 109, 18),
                festivalList ? t("calendar") : t("festivals"),
                festivalList,
                () -> {
                    festivalList = !festivalList;
                    u.resetScroll("book.holidays");
                });
        schedule(u, new Box(panel.right() + 6, b.y(), b.w() - w - 6, b.h()));
    }

    private void grid(BookUi u, Box b, long first, long origin) {
        for (int c = 0; c < 7; c++) {
            u.center(
                    t("short_" + (c + 1)),
                    new Box(b.x() + b.w() * c / 7, b.y(), b.w() / 7, 14),
                    c >= 5 ? GOLD : MUTED);
        }
        int h = b.h() - 15;
        for (int i = 0; i < 35; i++) {
            int c = i % 7, r = i / 7;
            int x = b.x() + c * b.w() / 7, y = b.y() + 15 + r * h / 5;
            Box cell =
                    new Box(
                            x,
                            y,
                            b.x() + (c + 1) * b.w() / 7 - x - 1,
                            b.y() + 15 + (r + 1) * h / 5 - y - 1);
            long d = first + i;
            if (d < origin || d >= origin + Calendar.YEAR) {
                u.fill(cell, DARK);
                continue;
            }
            boolean on = d == day;
            List<Entry> marks =
                    entries(u, d).stream().filter(e -> !e.kind.equals("TAVERN")).toList();
            int accent = c >= 5 ? GOLD : INK;
            if (!marks.isEmpty())
                accent =
                        switch (marks.getFirst().kind) {
                            case "MARKET" -> GREEN;
                            case "CLOSED" -> RED;
                            case "SERVICE" -> CYAN;
                            default -> GOLD;
                        };
            u.fill(cell, d == today ? GOLD : on ? PAPER : LINE);
            u.fill(cell.inset(1), on ? PAPER : u.hover(cell) ? HOVER : PANEL);
            if (d == today)
                u.fill(new Box(x + 2, cell.bottom() - 4, cell.w() - 4, 3), on ? SELECTED : GOLD);
            u.text("" + (Calendar.dayOfYear(d) + 1), x + 4, y + 4, 18, on ? SELECTED : accent);
            if (showDuties && day >= today && d >= today) {
                int slot = dutyIndex(d);
                int ink = on ? SELECTED : CYAN;
                int resting = daysOff[slot] + (d - today <= 21 ? makeup[slot] : 0);
                if (cell.w() >= 39) u.item("minecraft:blue_bed", cell.right() - 17, y + 1, 14);
                if (cell.h() >= 28)
                    u.center(
                            tr("village.life.off_count", resting),
                            new Box(x + 2, y + 16, cell.w() - 4, 10),
                            ink);
                if (cell.h() >= 41) {
                    if (cell.w() >= 44) u.item("minecraft:shield", x + 3, y + 27, 12);
                    u.center(
                            dayWatch[slot] + " / " + nightWatch[slot],
                            new Box(x + 10, y + 28, cell.w() - 11, 10),
                            on
                                    ? SELECTED
                                    : dayWatch[slot] == 0 || nightWatch[slot] == 0 ? RED : INK);
                }
                u.tip(
                        cell,
                        Calendar.describe(d).getString()
                                + "\n"
                                + tr(
                                        "village.life.summary",
                                        resting,
                                        dayWatch[slot],
                                        nightWatch[slot]));
                u.hit(cell, () -> choose(u, d));
                continue;
            }
            int icons = Math.min(marks.size(), Math.max(1, (cell.w() - 21) / 15));
            int size =
                    Math.min(Math.min(21, cell.h() - 16), (cell.w() - 21) / Math.max(1, icons) - 1);
            for (int j = 0; j < icons; j++) {
                Entry e = marks.get(j);
                u.item(icon(e.kind, d), cell.right() - 4 - (icons - j) * (size + 1), y + 3, size);
            }
            if (!marks.isEmpty() && cell.h() >= 39) {
                Entry e = marks.getFirst();
                String caption =
                        switch (e.kind) {
                            case "BIRTHDAY" -> t("birthday");
                            case "MARKET", "CLOSED" -> agenda("market");
                            case "WEDDING" -> VillageEvent.Kind.WEDDING.displayName.getString();
                            case "SERVICE" -> BuildingType.CHURCH.displayName.getString();
                            default -> e.title;
                        };
                int width = cell.w() - 8;
                if (u.font.width(caption) > width && !caption.contains(" ") && cell.h() >= 39) {
                    float scale = Math.max(.80f, (float) width / u.font.width(caption));
                    var pose = u.g.pose();
                    pose.pushPose();
                    pose.translate(x + cell.w() / 2f, cell.bottom() - 15, 0);
                    pose.scale(scale, scale, 1);
                    int half = (int) (width / scale / 2);
                    u.center(
                            caption,
                            new Box(-half - 2, 0, 2 * half + 4, 10),
                            on ? SELECTED : accent);
                    pose.popPose();
                } else if (u.font.width(caption) > width && cell.h() >= 51) {
                    var lines = u.font.split(Component.literal(caption), width);
                    for (int j = 0; j < Math.min(2, lines.size()); j++) {
                        var line = lines.get(j);
                        u.g.drawString(
                                u.font,
                                line,
                                x + (cell.w() - u.font.width(line)) / 2,
                                cell.bottom() - 26 + j * 10,
                                on ? SELECTED : accent,
                                false);
                    }
                } else if (u.font.width(caption) <= width) {
                    u.center(
                            caption,
                            new Box(x + 2, cell.bottom() - 16, cell.w() - 4, 11),
                            on ? SELECTED : accent);
                }
            } else if (marks.size() > icons) {
                u.text(
                        "+" + (marks.size() - icons),
                        x + 4,
                        cell.bottom() - 15,
                        cell.w() - 7,
                        on ? SELECTED : accent);
            }
            var archive = history.get(d);
            if (archive != null && marks.isEmpty()) {
                var firstStory = archive.getFirst();
                u.item(icon(firstStory.kind.name(), d), cell.right() - size - 4, y + 3, size);
                String caption = firstStory.kind.displayName.getString();
                if (cell.h() >= 39 && u.font.width(caption) <= cell.w() - 8)
                    u.center(
                            caption,
                            new Box(x + 2, cell.bottom() - 16, cell.w() - 4, 11),
                            on ? SELECTED : CYAN);
            }
            if (u.hover(cell)) {
                String tip = Calendar.describe(d).getString();
                for (Entry e : marks) tip += "\n" + e.line();
                if (archive != null) tip += "\n" + t("day_news", archive.size());
                u.tip(cell, tip);
            }
            u.hit(cell, () -> choose(u, d));
        }
    }

    private void holidays(BookUi u, Box b, long origin) {
        var days = new ArrayList<Long>();
        for (long d = origin; d < origin + Calendar.YEAR; d++)
            if (Calendar.festivalOn(d) != null || !Celebrations.occasion(d).isEmpty()) days.add(d);
        int step = Math.clamp(b.h() / days.size(), 29, 44);
        int y = b.y() - u.scroll("book.holidays", b, step * days.size());
        u.clip(b);
        for (long d : days) {
            var f = Calendar.festivalOn(d);
            String name =
                    f != null
                            ? f.displayName.getString()
                            : tr("village.evening.party_" + Celebrations.occasion(d));
            String blurb = f != null ? f.blurb.getString() : tr("village.evening.partyInfo");
            Box row = new Box(b.x(), y, b.w() - 5, step - 1);
            if (u.hover(row) || d == day) u.fill(row, d == day ? SELECT : HOVER);
            int top = y + (step - 21) / 2;
            u.item(icon(f != null ? "FESTIVAL" : "OCCASION", d), b.x() + 3, top, 20);
            u.text(t("day", Calendar.dayOfYear(d) + 1), b.x() + 30, top + 1, 64, GOLD);
            u.text(name, b.x() + 97, top + 1, b.w() - 111, INK);
            u.text(blurb, b.x() + 30, top + 12, b.w() - 42, MUTED);
            u.tip(row, blurb);
            u.hit(row, () -> choose(u, d));
            y += step;
        }
        u.unclip();
    }

    private Runnable link(BookUi u, Entry e) {
        if (!e.resident.isEmpty()) return () -> u.resident(e.resident);
        if (e.site != null && venues.stream().anyMatch(row -> row.get("id").getAsLong() == e.site))
            return () -> u.building(e.site);
        if (e.kind.equals("TAVERN"))
            return venues.size() == 1
                    ? () -> u.building(venues.getFirst().get("id").getAsLong())
                    : null;
        String site =
                switch (e.kind) {
                    case "guard_lunch" -> "guard_kitchen";
                    case "SERVICE", "WEDDING" -> "church";
                    case "FUNERAL" -> "graveyard";
                    default -> "";
                };
        var targets = sites.get(site);
        return targets != null && targets.size() == 1 ? () -> u.building(targets.getFirst()) : null;
    }

    private List<Entry> duties(BookUi u) {
        List<Entry> rows = new ArrayList<>();
        int offset = dutyIndex(day);
        for (var p : u.rows("residents")) {
            String duty = str(p, "duties");
            if (offset >= duty.length()) continue;
            char shift = duty.charAt(offset);
            if (shift == '-') continue;
            if (shift == 'c') shift = day - today <= 21 ? 'o' : 'r';
            if (shift == 'm') {
                if (day - today > 21) continue;
                shift = 'o';
            }
            String name = str(p, "name"), id = str(p, "id");
            if (shift == 's') {
                var header = u.root.getAsJsonArray("header");
                rows.add(
                        new Entry(
                                "work",
                                header.get(7).getAsInt(),
                                header.get(8).getAsInt(),
                                name,
                                tr("village.life.substitute") + " · " + label(p),
                                id));
            } else if (shift == 'u') {
                rows.add(
                        new Entry(
                                "absent",
                                0,
                                24000,
                                name,
                                tr("village.life.absent") + " · " + label(p),
                                id));
            } else if (shift == 'o') {
                rows.add(
                        new Entry(
                                "rest",
                                0,
                                24000,
                                name,
                                tr("village.life.rest") + " · " + label(p),
                                id));
            } else {
                int start = shift == 'd' ? 0 : shift == 'n' ? 12000 : 11000;
                int end = shift == 'd' ? 12000 : shift == 'n' ? 24000 : 16000;
                String role = tr("village.life.watch_" + shift);
                rows.add(new Entry("watch", start, end, name, role, id));
            }
        }
        rows.sort(
                Comparator.comparing(Entry::kind)
                        .reversed()
                        .thenComparingInt(Entry::start)
                        .thenComparing(Entry::title));
        return rows;
    }

    private void schedule(BookUi u, Box panel) {
        u.panel(panel);
        Box a = panel.inset(7);
        int x = a.x(), y = a.y();
        u.text(
                t(
                        "calendar_info",
                        Calendar.weekdayName(day).getString(),
                        Calendar.dayOfYear(day) + 1),
                x,
                y + 1,
                a.w() - 47,
                GOLD);
        String subtitle =
                day == today && tick >= 0
                        ? t("today") + " · " + time(tick)
                        : (day > today ? t("plan") : t("schedule"))
                                + " · "
                                + t("year", Calendar.year(day));
        u.text(subtitle, x, y + 14, a.w() - 47, MUTED);
        u.button(
                new Box(a.right() - 43, y + 2, 20, 18),
                "<",
                false,
                day == 0 ? null : () -> choose(u, day - 1));
        u.button(new Box(a.right() - 20, y + 2, 20, 18), ">", false, () -> choose(u, day + 1));
        int half = (a.w() - 3) / 2;
        boolean canPlan = day >= today;
        boolean staff = showDuties && canPlan;
        u.button(
                new Box(x, y + 27, half, 17),
                t("schedule"),
                !staff,
                () -> {
                    showDuties = false;
                    u.resetScroll(AGENDA);
                });
        u.button(
                new Box(x + half + 3, y + 27, a.w() - half - 3, 17),
                tr("village.life.watches"),
                staff,
                canPlan
                        ? () -> {
                            showDuties = true;
                            u.resetScroll(AGENDA);
                        }
                        : null);
        Box body = new Box(x, y + 48, a.w(), a.h() - 71);
        List<Entry> rows = staff ? duties(u) : new ArrayList<>(entries(u, day));
        if (!staff) {
            rows.addAll(routine);
            rows.sort(Comparator.comparingInt(Entry::start));
        } else if (rows.isEmpty()) {
            u.center(tr("village.life.no_duties"), body, MUTED);
        }
        int step = Math.clamp(body.h() / Math.max(1, rows.size()), 25, 39);
        int top = body.y() - u.scroll(AGENDA, body, rows.size() * step);
        u.clip(body);
        for (Entry e : rows) {
            Box row = new Box(x, top, body.w() - 5, step - 1);
            top += step;
            if (row.bottom() < body.y() || row.y() >= body.bottom()) continue;
            boolean closed = e.kind.equals("CLOSED") || e.kind.equals("absent");
            boolean now =
                    !closed
                            && !e.kind.equals("rest")
                            && day == today
                            && e.start <= tick
                            && tick < e.end;
            Runnable action = link(u, e);
            if (now || u.hover(row)) u.fill(row, now ? SELECT : HOVER);
            int lineY = row.y() + (step - 20) / 2;
            int tint =
                    now
                            ? GREEN
                            : closed ? RED : Character.isUpperCase(e.kind.charAt(0)) ? GOLD : INK;
            u.fill(new Box(x, row.y() + 2, 2, step - 5), now ? GREEN : LINE);
            if (e.kind.equals("rest") || e.kind.equals("absent")) {
                u.text(tr("village.life.all_day"), x + 6, lineY + 5, 34, MUTED);
            } else {
                u.text(time(e.start), x + 6, lineY, 34, tint);
                u.text(time(e.end), x + 6, lineY + 11, 34, MUTED);
            }
            u.item(icon(e.kind, day), x + 41, lineY + 1, 17);
            u.text(e.title, x + 63, lineY, row.w() - 74, tint);
            u.text(e.place, x + 63, lineY + 11, row.w() - 74, MUTED);
            if (action != null) {
                u.text(">", row.right() - 9, lineY + 6, 8, CYAN);
                u.hit(row, action);
            }
            if (u.hover(row)) u.tip(row, e.line());
        }
        u.unclip();

        int count = history.getOrDefault(day, List.of()).size();
        boolean hours = u.governs && u.data.has("hours");
        u.button(
                new Box(x, a.bottom() - 18, a.w() - (hours ? 98 : 0), 18),
                count > 0 ? t("day_news", count) : t("all_news"),
                false,
                () -> {
                    u.tab(6);
                    resetNews(u);
                    filterDay = count > 0 ? day : -1;
                });
        if (hours)
            u.button(new Box(a.right() - 94, a.bottom() - 18, 94, 18), t("hours"), false, u::hours);
    }

    void selectNews(int index) {
        requested = index;
        category = 0;
        filterDay = -1;
        selected = null;
    }

    private void resetNews(BookUi u) {
        selectNews(-1);
        u.clearSearch();
        u.resetScroll(NEWS);
        u.resetScroll(STORY);
    }

    private boolean matches(Story story, String query) {
        if (filterDay >= 0 && story.day != filterDay
                || category != 0 && story.category() != category) return false;
        return query.isEmpty()
                || normalize(
                                story.title
                                        + " "
                                        + story.kind.displayName.getString()
                                        + " "
                                        + date(story.day)
                                        + " "
                                        + relative(story.day))
                        .contains(query);
    }

    void events(BookUi u, Box b) {
        update(u);
        int width = b.w() * 60 / 100;
        Box panel = new Box(b.x(), b.y(), width, b.h());
        u.panel(panel);
        Box left = panel.inset(7);
        int y = left.y(), x = left.x(), w = left.w();
        u.item("minecraft:writable_book", x, y + 1, 16);
        u.text(t("news"), x + 21, y + 5, w / 2 - 24, GOLD);
        u.search(new Box(x + w / 2, y, w - w / 2, 18));
        y += 23;
        String query = normalize(u.query);
        if (requested >= 0) {
            if (requested < stories.size()) selected = stories.get(requested);
            requested = -1;
            query = "";
            u.clearSearch();
            u.resetScroll(NEWS);
            u.resetScroll(STORY);
        }
        if (!query.equals(previousSearch)) {
            previousSearch = query;
            u.resetScroll(NEWS);
        }
        for (int i = 0; i < FILTERS.length; i++) {
            int index = i;
            int start = x + i * (w + 3) / FILTERS.length,
                    end = x + (i + 1) * (w + 3) / FILTERS.length - 3;
            u.button(
                    new Box(start, y, end - start, 17),
                    t(FILTERS[i]),
                    category == index,
                    () -> {
                        category = index;
                        u.resetScroll(NEWS);
                    });
        }
        y += 21;
        if (filterDay >= 0) {
            u.button(
                    new Box(x, y, w, 17),
                    t("date_filter", Calendar.dayOfYear(filterDay) + 1, Calendar.year(filterDay)),
                    true,
                    () -> {
                        filterDay = -1;
                        u.resetScroll(NEWS);
                    });
            y += 21;
        }

        List<Story> rows = new ArrayList<>();
        long last = -1;
        int groups = 0;
        for (var s : stories)
            if (matches(s, query)) {
                if (s.day != last) groups++;
                rows.add(s);
                last = s.day;
            }
        Box body = new Box(x, y, w, left.bottom() - y);
        if (rows.isEmpty()) {
            selected = null;
            u.center(stories.isEmpty() ? t("empty") : t("no_matches"), body, MUTED);
            if (!stories.isEmpty())
                u.button(
                        new Box(x + w / 2 - 72, y + body.h() / 2 + 12, 144, 18),
                        t("reset"),
                        false,
                        () -> resetNews(u));
        } else {
            if (selected == null || !rows.contains(selected)) {
                selected = rows.getFirst();
                u.resetScroll(STORY);
            }
            int step = Math.clamp(body.h() / 7, 28, 40);
            y -= u.scroll(NEWS, body, groups * 18 + step * rows.size());
            u.clip(body);
            last = -1;
            boolean marked = false;
            for (Story story : rows) {
                if (story.day != last) {
                    last = story.day;
                    u.text(relative(last) + " · " + date(last), x + 2, y + 5, w - 10, GOLD);
                    y += 18;
                }
                boolean on = !marked && story.equals(selected);
                if (on) marked = true;
                Box row = new Box(x, y, w - 6, step - 1);
                y += step;
                if (row.bottom() < body.y() || row.y() >= body.bottom()) continue;
                if (on || u.hover(row)) u.fill(row, on ? SELECT : HOVER);
                if (on) u.fill(new Box(row.x(), row.y(), 2, row.h()), GOLD);
                int top = row.y() + (step - 21) / 2;
                u.item(icon(story.kind.name(), story.day), x + 6, top + 1, 18);
                u.text(
                        story.kind.displayName.getString(),
                        x + 30,
                        top,
                        row.w() - 40,
                        on ? GOLD : CYAN);
                u.text(story.title, x + 30, top + 12, row.w() - 41, INK);
                u.tip(row, story.title);
                u.hit(
                        row,
                        () -> {
                            selected = story;
                            u.resetScroll(STORY);
                        });
            }
            u.unclip();
        }
        detail(u, new Box(panel.right() + 6, b.y(), b.w() - width - 6, b.h()), rows);
    }

    private void detail(BookUi u, Box panel, List<Story> rows) {
        u.panel(panel);
        Box b = panel.inset(9);
        if (selected == null) {
            u.center(t("count", rows.size()), b, MUTED);
            return;
        }
        Story s = selected;
        int size = Math.min(b.h() / 6, 44);
        u.item(icon(s.kind.name(), s.day), b.x(), b.y(), size);
        int x = b.x() + size + 8, y = b.y() + size / 2;
        u.text(s.kind.displayName.getString(), x, y - 11, b.right() - x, GOLD);
        u.text(Calendar.describe(s.day).getString(), x, y + 3, b.right() - x, MUTED);
        u.fill(new Box(b.x(), b.y() + size + 7, b.w(), 1), LINE);
        Box content = new Box(b.x(), b.y() + size + 17, b.w(), b.h() - size - 45);
        var lines = u.font.split(Component.literal(s.title), content.w() - 7);
        var others = rows.stream().filter(o -> o.day == s.day && !o.equals(s)).toList();
        int extra = others.isEmpty() ? 0 : 32 + others.size() * 39;
        int top = content.y() - u.scroll(STORY, content, lines.size() * 14 + extra);
        u.clip(content);
        for (var line : lines) {
            u.g.drawString(u.font, line, content.x(), top, INK, false);
            top += 14;
        }
        if (!others.isEmpty()) {
            u.fill(new Box(b.x(), top + 9, b.w() - 6, 1), LINE);
            u.text(t("day_news", others.size() + 1), b.x(), top + 17, b.w() - 6, GOLD);
            top += 32;
            for (Story story : others) {
                Box row = new Box(b.x(), top, b.w() - 6, 38);
                top += 39;
                if (row.bottom() < content.y() || row.y() >= content.bottom()) continue;
                u.fill(row, u.hover(row) ? HOVER : DARK);
                u.item(icon(story.kind.name(), story.day), row.x() + 4, row.y() + 9, 19);
                u.text(
                        story.kind.displayName.getString(),
                        row.x() + 28,
                        row.y() + 4,
                        row.w() - 35,
                        CYAN);
                var caption = u.font.split(Component.literal(story.title), row.w() - 36);
                for (int line = 0; line < Math.min(2, caption.size()); line++)
                    u.g.drawString(
                            u.font,
                            caption.get(line),
                            row.x() + 28,
                            row.y() + 15 + line * 10,
                            INK,
                            false);
                u.tip(row, story.title);
                u.hit(
                        row,
                        () -> {
                            selected = story;
                            u.resetScroll(STORY);
                        });
            }
        }
        u.unclip();
        u.button(
                new Box(b.x(), b.bottom() - 18, b.w(), 18),
                t("open"),
                false,
                () -> {
                    choose(u, s.day);
                    u.tab(7);
                });
    }
}
