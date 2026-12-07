package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.BuildingType;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.network.chat.Component;

/** One instance per ledger. Only pending edits live on the client. */
final class BookBuildings {
    private static final UUID NONE = new UUID(0, 0);
    private final BookClinic clinic = new BookClinic();
    private static final String[] FILTERS = {
        "all", "wanted", "invited", "staffed", "closed", "blocked"
    };

    private record Position(long building, int role) {}

    private record Policy(int count, int priority) {}

    record Pen(int limit, int reserve, boolean breed, boolean buy, boolean sell, boolean milk) {}

    private Long site;
    private Position selected;
    private Policy proposed;
    private int filter;
    private String previousQuery = "";
    private boolean resetList;
    private long penId;
    private Pen draft;
    private BuildingType penType;
    private final BookBank bank = new BookBank();
    final GraveEditor cemetery = new GraveEditor();

    static String t(String key, Object... args) {
        return tr("village.book.places." + key, args);
    }

    static String ui(String key, Object... args) {
        return tr("village.upgrade.ui." + key, args);
    }

    private static String job(String key, Object... args) {
        return tr("village.hiring." + key, args);
    }

    static String pen(String key, Object... args) {
        return tr("village.pen." + key, args);
    }

    private static String role(JsonObject row) {
        return Text.fromJson(row.get("profession")).getString();
    }

    static long id(JsonObject b) {
        return b.get("id").getAsLong();
    }

    private static Position position(JsonObject row) {
        return new Position(row.get("building").getAsLong(), n(row, "role"));
    }

    private static JsonObject report(BookUi u) {
        return u.data.has("hiring") ? u.data.getAsJsonObject("hiring") : new JsonObject();
    }

    private static List<JsonObject> jobs(BookUi u) {
        var hiring = report(u);
        return hiring.has("rows")
                ? hiring.getAsJsonArray("rows").asList().stream()
                        .map(JsonElement::getAsJsonObject)
                        .toList()
                : List.of();
    }

    private static List<String> ids(JsonObject row, String key) {
        return row.has(key)
                ? row.getAsJsonArray(key).asList().stream().map(JsonElement::getAsString).toList()
                : List.of();
    }

    private static Map<String, JsonObject> people(BookUi u) {
        Map<String, JsonObject> map = new LinkedHashMap<>();
        for (var p : u.rows("residents")) map.put(str(p, "id"), p);
        return map;
    }

    private record Row(int height, Consumer<Box> paint) {}

    private record Metric(String title, String value, int color) {}

    /**
     * Measure before laying out so wrapped translations and long lists share a clipped hit area.
     */
    static final class Column {
        final BookUi u;
        final Box area;
        final List<Row> rows = new ArrayList<>();

        Column(BookUi u, Box area) {
            this.u = u;
            this.area = area;
        }

        void add(int height, Consumer<Box> paint) {
            rows.add(new Row(height, paint));
        }

        void line(String text, int color) {
            var lines = u.font.split(Component.literal(text), Math.max(12, area.w() - 7));
            add(
                    11 * lines.size() + 2,
                    b -> {
                        int y = b.y() + 1;
                        for (var line : lines) {
                            u.g.drawString(u.font, line, b.x() + 1, y, color, false);
                            y += 11;
                        }
                    });
        }

        void heading(String text) {
            add(
                    18,
                    b -> {
                        u.g.fill(b.x(), b.y() + 2, b.right(), b.y() + 3, LINE);
                        u.text(text, b.x() + 1, b.y() + 7, b.w() - 2, GOLD);
                    });
        }

        void person(JsonObject person, String description) {
            if (person == null) return;
            add(
                    23,
                    b -> {
                        if (u.hover(b)) u.g.fill(b.x(), b.y(), b.right(), b.bottom() - 1, HOVER);
                        u.face(person, b.x() + 3, b.y() + 3, 12);
                        u.text(str(person, "name"), b.x() + 21, b.y() + 2, b.w() - 33, INK);
                        u.text(description, b.x() + 21, b.y() + 12, b.w() - 33, MUTED);
                        u.text(">", b.right() - 8, b.y() + 7, 8, CYAN);
                        u.hit(b, () -> u.resident(str(person, "id")));
                    });
        }

        void step(String label, int value, int min, int max, IntConsumer change) {
            add(
                    20,
                    b -> {
                        int buttons = max > 4 ? 4 : 2;
                        int width = Math.min(23, (b.w() - 100) / buttons);
                        int start = b.right() - width * buttons;
                        u.text(label, b.x() + 1, b.y() + 5, start - b.x() - 2, INK);
                        int[] deltas = buttons == 4 ? new int[] {-5, -1, 1, 5} : new int[] {-1, 1};
                        for (int i = 0; i < deltas.length; i++) {
                            int d = deltas[i], next = Math.clamp(value + d, min, max);
                            u.button(
                                    new Box(start + i * width, b.y(), width - 1, 17),
                                    (d > 0 ? "+" : "") + d,
                                    false,
                                    !u.governs || next == value ? null : () -> change.accept(next));
                        }
                    });
        }

        void confirm(Runnable save, Runnable cancel) {
            add(
                    22,
                    b -> {
                        int mid = b.w() * 3 / 5;
                        u.button(new Box(b.x(), b.y() + 1, mid - 2, 18), pen("save"), true, save);
                        u.button(
                                new Box(b.x() + mid, b.y() + 1, b.w() - mid, 18),
                                tr("gui.cancel"),
                                false,
                                cancel);
                    });
        }

        void draw(String key) {
            int height = rows.stream().mapToInt(Row::height).sum();
            int y = area.y() - u.scroll(key, area, height);
            u.clip(area);
            for (var row : rows) {
                if (y < area.bottom() && y + row.height > area.y())
                    row.paint.accept(new Box(area.x(), y, area.w() - 4, row.height));
                y += row.height;
            }
            u.unclip();
        }
    }

    private static void metrics(BookUi u, Box box, List<Metric> values) {
        for (int i = 0; i < values.size(); i++) {
            var stat = values.get(i);
            int x = box.x() + i * box.w() / values.size(),
                    right = box.x() + (i + 1) * box.w() / values.size() - 1;
            u.g.fill(x, box.y(), right, box.bottom(), DARK);
            u.center(stat.title, new Box(x, box.y() + 1, right - x, 12), MUTED);
            u.center(stat.value, new Box(x, box.y() + 13, right - x, 13), stat.color);
        }
    }

    void detail(BookUi u, Box b, JsonObject place) {
        long key = id(place);
        var type = BuildingType.byKey(str(place, "type"));
        if (key != penId || type != penType) {
            penId = key;
            penType = type;
            draft = null;
        }
        var workers = new LinkedHashSet<String>();
        var inhabitants = new LinkedHashSet<String>();
        var residents = people(u);
        for (var person : residents.values()) {
            if (person.has("work") && person.get("work").getAsLong() == key)
                workers.add(str(person, "id"));
            if (person.has("dwelling") && person.get("dwelling").getAsLong() == key)
                inhabitants.add(str(person, "id"));
        }
        var vacancies = jobs(u).stream().filter(row -> position(row).building == key).toList();
        vacancies.forEach(row -> workers.addAll(ids(row, "employeeIds")));
        int target = vacancies.stream().mapToInt(row -> n(row, "target")).sum();
        u.panel(b);
        Box frame = b.inset(6);
        int x = frame.x(), y = frame.y();
        u.emblem(place, x, y, 23);
        int reach = frame.right() - (u.governs ? 84 : 0);
        u.text(label(place), x + 27, y + 2, reach - x - 29, GOLD);
        u.text(
                n(place, "doorX") + ", " + n(place, "doorY") + ", " + n(place, "doorZ"),
                x + 27,
                y + 13,
                reach - x - 29,
                MUTED);
        var emblem = new Box(x, y, 24, 24);
        u.hit(emblem, u::focus);
        u.tip(emblem, ui("focus"));
        if (u.governs) {
            var rename = new Box(frame.right() - 82, y + 2, 82, 18);
            u.button(rename, word("nameAction"), false, u::rename);
            u.tip(rename, t("rename"));
        }
        var c = new Column(u, new Box(x, y + 27, frame.w(), frame.h() - 27));
        if (place.has("parent")) {
            long parent = place.get("parent").getAsLong();
            c.add(
                    21,
                    r ->
                            u.button(
                                    new Box(r.x(), r.y(), r.w(), 18),
                                    "← "
                                            + label(u.place(parent))
                                            + " · "
                                            + word("storey", n(place, "storey")),
                                    false,
                                    () -> u.building(parent)));
        }
        if (type == BuildingType.APARTMENT_BLOCK) {
            var rooms =
                    u.rows("buildings").stream()
                            .filter(
                                    site ->
                                            site.has("parent")
                                                    && site.get("parent").getAsLong() == key)
                            .sorted(
                                    Comparator.comparingInt((JsonObject site) -> n(site, "storey"))
                                            .thenComparingInt(site -> n(site, "flatNumber"))
                                            .thenComparing(BookUi::label))
                            .toList();
            int flats = (int) rooms.stream().filter(r -> yes(r, "flat")).count();
            long taken = rooms.stream().filter(r -> yes(r, "flat") && n(r, "used") > 0).count();
            c.line(word("flats", taken, flats, rooms.size() - flats), CYAN);
            if (rooms.isEmpty()) c.line(word("emptyBlock"), MUTED);
            int level = 0;
            for (var room : rooms) {
                if (level != n(room, "storey")) {
                    level = n(room, "storey");
                    c.heading(word("storey", level));
                }
                c.add(
                        22,
                        r -> {
                            String seats =
                                    yes(room, "flat")
                                            ? "   " + n(room, "used") + "/" + n(room, "beds")
                                            : "";
                            u.button(
                                    new Box(r.x(), r.y(), r.w(), 19),
                                    label(room) + seats + "  ›",
                                    false,
                                    () -> u.building(id(room)));
                        });
            }
        }
        var stats = new ArrayList<Metric>();
        if (place.has("animals"))
            stats.add(
                    new Metric(
                            t("herd"),
                            n(place, "animals") + " / " + n(place, "animalLimit"),
                            GOLD));
        if (n(place, "beds") > 0)
            stats.add(new Metric(t("beds"), n(place, "used") + " / " + n(place, "beds"), CYAN));
        if (!workers.isEmpty()
                || target > 0
                || !vacancies.isEmpty() && type != BuildingType.LIBRARY)
            stats.add(
                    new Metric(
                            t("staff"),
                            target == 0 ? "" + workers.size() : workers.size() + " / " + target,
                            INK));
        if (n(place, "storageSlots") > 0)
            stats.add(
                    new Metric(
                            t("slots"),
                            n(place, "storageUsed") + " / " + n(place, "storageSlots"),
                            GREEN));
        if (!stats.isEmpty())
            c.add(30, row -> metrics(u, new Box(row.x(), row.y(), row.w(), 27), stats));
        if (!str(place, "customName").isEmpty()) c.line(type.displayName.getString(), MUTED);
        if (!yes(place, "loaded")) c.line(ui("unloaded"), GOLD);
        else if (!yes(place, "equipped") && !yes(place, "pending"))
            c.line(ui("needs_equipment"), RED);
        else if (!yes(place, "pending")) c.line(ui("equipped"), GREEN);
        if (type == BuildingType.HOSPITAL && place.has("clinic")) clinic.draw(c, place);
        if (type.isVenue()) BookAmenities.venue(c, place, type);
        if (type == BuildingType.BANK) bank.show(c, place);
        if (type == BuildingType.BARRACKS || type == BuildingType.GUARD_POST) {
            c.line(evening("watch", n(u.data, "watch")), n(u.data, "watch") == 0 ? GOLD : CYAN);
            var captain = residents.get(str(u.data, "captain"));
            if (captain != null) c.person(captain, evening("captain", str(captain, "name")));
        }
        if (type == BuildingType.JAIL) {
            if (place.has("rations"))
                c.line(
                        evening("rations", n(place, "rations")),
                        n(place, "rations") == 0 ? GOLD : GREEN);
            for (var inmate : array(place, "inmates")) {
                var person = residents.get(inmate.getAsString());
                if (person != null)
                    c.person(
                            person,
                            yes(person, "publicSentence")
                                    ? tr("village.justice.state.public")
                                    : yes(person, "life")
                                            ? tr("village.justice.state.life")
                                            : yes(person, "held")
                                                    ? tr("village.justice.state.held")
                                                    : person.has("release")
                                                            ? evening(
                                                                    "release",
                                                                    n(person, "release") + 1)
                                                            : evening(
                                                                    "served", n(person, "served")));
            }
        }
        if (type == BuildingType.COURT
                || type == BuildingType.GUARD_POST
                || type == BuildingType.JAIL) {
            for (var value : array(u.root, "cases")) {
                var entry = value.getAsJsonObject();
                if (type == BuildingType.GUARD_POST
                        ? !str(entry, "stateId").equals("wanted")
                        : type == BuildingType.JAIL
                                ? !str(entry, "stateId").equals("wait_cell")
                                : entry.get("source").getAsLong() != key) continue;
                c.line(str(entry, "name") + " · " + component(entry.get("state")), GOLD);
            }
        }
        BookAgriculture.harvest(c, place);
        if (yes(place, "pending"))
            c.add(
                    21,
                    row ->
                            u.button(
                                    new Box(row.x(), row.y(), row.w(), 18),
                                    pen("choose"),
                                    false,
                                    u.governs ? u::openPen : null));
        else if (place.has("animalLimit"))
            BookAgriculture.holding(c, place, type, draft, next -> draft = next);
        else {
            if (place.has("productionTarget"))
                c.line(
                        t("productionTarget", n(place, "productionTarget"), n(place, "foodNeed")),
                        INK);
            if (place.has("plots")) c.line(t("plots", n(place, "plots")), INK);
            if (place.has("fixtures")) {
                var parts = new ArrayList<String>();
                for (var entry : place.getAsJsonArray("fixtures")) {
                    var pair = entry.getAsJsonArray();
                    parts.add(tr(pair.get(0).getAsString()) + " × " + pair.get(1).getAsInt());
                }
                c.line(String.join(" · ", parts), INK);
            }
            if (place.has("churchFunds")) c.line(ui("church_funds", n(place, "churchFunds")), GOLD);
            if (type == BuildingType.LIBRARY && place.has("library_start"))
                BookAmenities.reading(c, place);
            if (type == BuildingType.CHURCH)
                c.line(ui("church_today", n(u.data, "donationsToday")), MUTED);
            if (type == BuildingType.CHURCH && place.has("churchChange")) {
                c.line(
                        parish("expense", n(place, "churchExpense"), coins(place, "churchChange")),
                        CYAN);
                c.line(
                        parish("meals", n(place, "churchMeals"), coins(place, "churchFoodCost")),
                        GREEN);
            }
            if (type == BuildingType.GRAVEYARD && place.has("graves")) cemetery.draw(c, place);
            if (place.has("inBed"))
                c.line(
                        ui(
                                str(place, "bedUse").equals("guest")
                                        ? "guest_occupancy"
                                        : "clinic_occupancy",
                                n(place, "beds") - n(place, "used"),
                                n(place, "used") - n(place, "inBed"),
                                n(place, "inBed")),
                        INK);
        }
        if (!workers.isEmpty() || !vacancies.isEmpty()) {
            c.heading(job("staff") + " · " + workers.size());
            if (!vacancies.isEmpty())
                c.add(
                        21,
                        row ->
                                u.button(
                                        new Box(row.x(), row.y(), row.w(), 18),
                                        ui("vacancies") + "   >",
                                        false,
                                        () -> u.hiring(key)));
            for (var who : workers)
                if (residents.containsKey(who))
                    c.person(residents.get(who), label(residents.get(who)));
            for (var row : vacancies)
                if (n(row, "target") > row.getAsJsonArray("employed").size())
                    c.line(role(row) + " · " + summary(row), GOLD);
        }
        if (!inhabitants.isEmpty()) {
            c.heading(t("tenants") + " · " + inhabitants.size());
            for (var who : inhabitants) c.person(residents.get(who), label(residents.get(who)));
        }
        c.heading(ui(yes(place, "manual") ? "manual_zone" : "legacy_zone"));
        c.line(
                ui(
                        "registered_points",
                        place.getAsJsonArray("entrances").size(),
                        n(place, "stations"),
                        n(place, "containers")),
                MUTED);
        if (n(place, "domestic") > 0) c.line(ui("domestic", n(place, "domestic")), MUTED);
        if (u.data.has("zoneRestriction"))
            c.line(Text.fromJson(u.data.get("zoneRestriction")).getString(), GOLD);
        c.draw("bookPlace" + key);
    }

    private static String parish(String key, Object... values) {
        return tr("village.parish." + key, values);
    }

    static String evening(String key, Object... args) {
        return tr("village.evening." + key, args);
    }

    static String coins(JsonObject row, String key) {
        return com.eli.townsfolk.village.economy.Economy.format(n(row, key));
    }

    static Box part(Box row, int i, int count) {
        int start = i * row.w() / count;
        return new Box(row.x() + start, row.y(), (i + 1) * row.w() / count - start - 2, 17);
    }

    void clearHiring() {
        site = null;
        selected = null;
        proposed = null;
        filter = 0;
        resetList = true;
    }

    void filterHiring(long buildingId) {
        clearHiring();
        site = buildingId;
    }

    private static int category(JsonObject row) {
        int target = n(row, "target");
        if (target == 0) return 4;
        if (n(row, "open") > 0) return 1;
        if (n(row, "reserved") > 0) return 2;
        if (row.getAsJsonArray("employed").size() >= target) return 3;
        return 5;
    }

    private static String summary(JsonObject row) {
        return switch (category(row)) {
            case 1 -> t("need", n(row, "open"));
            case 2 -> t("walking", n(row, "reserved"));
            case 3 -> t("staffed");
            case 4 -> t("closed");
            default -> job("status_" + str(row, "status"));
        };
    }

    private static int tone(JsonObject row) {
        return switch (category(row)) {
            case 1 -> GOLD;
            case 2 -> CYAN;
            case 3 -> GREEN;
            case 5 -> RED;
            default -> MUTED;
        };
    }

    private static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е').strip();
    }

    private static String workplace(JsonObject row, JsonObject b) {
        return (b == null ? Text.fromJson(row.get("name")).getString() : label(b))
                + " · "
                + str(row, "address");
    }

    private static boolean matches(String q, JsonObject row, JsonObject b) {
        if (q.isEmpty()) return true;
        if (normalize(role(row) + " " + workplace(row, b)).contains(q)) return true;
        for (var who : row.getAsJsonArray("employed"))
            if (normalize(who.getAsString()).contains(q)) return true;
        for (var who : row.getAsJsonArray("applicants"))
            if (normalize(who.getAsString()).contains(q)) return true;
        return false;
    }

    void hiring(BookUi u, Box b) {
        int split = b.w() * 58 / 100;
        Box left = new Box(b.x(), b.y(), split - 3, b.h()),
                right = new Box(b.x() + split + 3, b.y(), b.w() - split - 3, b.h());
        u.panel(left);
        u.panel(right);
        var data = report(u);
        var buildings = new LinkedHashMap<Long, JsonObject>();
        for (var place : u.rows("buildings")) buildings.put(id(place), place);
        if (site != null && !buildings.containsKey(site)) clearHiring();
        var rows = jobs(u);
        var invited = new LinkedHashMap<String, String>();
        for (var row : rows)
            for (String who : ids(row, "applicantIds")) invited.put(who, role(row));
        var queue = new LinkedHashSet<>(invited.keySet());
        queue.addAll(ids(data, "candidateIds"));
        long professions =
                rows.stream()
                        .filter(r -> n(r, "open") > 0)
                        .map(r -> n(r, "role"))
                        .distinct()
                        .count();

        var a = left.inset(6);
        int x = a.x(), y = a.y(), w = a.w();
        metrics(
                u,
                new Box(x, y, w, 27),
                List.of(
                        new Metric(t("queue"), "" + queue.size(), INK),
                        new Metric(t("roles"), "" + professions, CYAN),
                        new Metric(t("free"), "" + n(data, "open"), GOLD),
                        new Metric(t("travelling"), "" + n(data, "reserved"), GREEN)));
        u.tip(new Box(x, y, w, 27), t("summary_help"));
        y += 31;
        int toggleWidth = Math.min(138, w * 2 / 5);
        u.search(new Box(x, y, w - toggleWidth - 4, 18));
        u.button(
                new Box(a.right() - toggleWidth, y, toggleWidth, 18),
                job(yes(data, "enabled") ? "pause" : "resume"),
                false,
                u.governs && data.has("enabled") ? () -> u.send("hiring_toggle", NONE, 0) : null);
        y += 22;
        for (int i = 0; i < FILTERS.length; i++) {
            int value = i;
            var button = part(new Box(x, y, w, 17), i, FILTERS.length);
            u.button(
                    button,
                    t(FILTERS[i]),
                    filter == i,
                    () -> {
                        filter = value;
                        resetList = true;
                    });
        }
        y += 20;
        if (site != null) {
            u.button(
                    new Box(x, y, w, 17),
                    t("reset", label(buildings.get(site))),
                    false,
                    () -> {
                        clearHiring();
                        u.clearSearch();
                    });
            y += 20;
        }
        String q = normalize(u.query);
        if (resetList || !q.equals(previousQuery)) {
            previousQuery = q;
            u.resetScroll("hiringRows");
            u.resetScroll("hiringDetail");
            resetList = false;
        }
        var visible =
                rows.stream()
                        .filter(r -> site == null || position(r).building == site)
                        .filter(r -> filter == 0 || category(r) == filter)
                        .filter(r -> matches(q, r, buildings.get(position(r).building)))
                        .sorted(
                                Comparator.comparingInt(
                                        r ->
                                                switch (category(r)) {
                                                    case 5 -> 3;
                                                    case 3 -> 4;
                                                    case 4 -> 5;
                                                    default -> category(r);
                                                }))
                        .toList();
        JsonObject chosen =
                visible.stream()
                        .filter(r -> position(r).equals(selected))
                        .findFirst()
                        .orElse(visible.isEmpty() ? null : visible.getFirst());
        Position now = chosen == null ? null : position(chosen);
        if (!java.util.Objects.equals(selected, now)) {
            selected = now;
            proposed = null;
            u.resetScroll("hiringDetail");
        }

        var list = new Column(u, new Box(x, y, w, a.bottom() - y));
        for (var row : visible) {
            var pos = position(row);
            var building = buildings.get(pos.building);
            list.add(
                    31,
                    cell -> {
                        int cx = cell.x(), cy = cell.y(), cw = cell.w();
                        boolean current = pos.equals(selected);
                        if (current || u.hover(cell))
                            u.g.fill(
                                    cx,
                                    cy,
                                    cell.right(),
                                    cell.bottom() - 1,
                                    current ? SELECT : HOVER);
                        u.g.fill(cx, cell.bottom() - 1, cell.right(), cell.bottom(), LINE);
                        if (building != null) u.emblem(building, cx + 4, cy + 6, 17);
                        int leftWidth = (cw - 30) * 46 / 100, mid = cx + 25 + leftWidth;
                        u.text(role(row), cx + 25, cy + 5, leftWidth - 3, current ? GOLD : INK);
                        u.text(workplace(row, building), cx + 25, cy + 17, leftWidth - 3, MUTED);
                        u.text(
                                row.getAsJsonArray("employed").size() + " / " + n(row, "target"),
                                mid,
                                cy + 5,
                                45,
                                INK);
                        u.text(t("p" + n(row, "priority")), mid, cy + 17, 48, MUTED);
                        u.text(summary(row), mid + 52, cy + 11, cell.right() - mid - 55, tone(row));
                        u.hit(
                                cell,
                                () -> {
                                    selected = pos;
                                    proposed = null;
                                    u.resetScroll("hiringDetail");
                                });
                    });
        }
        if (visible.isEmpty()) {
            list.line(rows.isEmpty() ? job("empty") : ui("empty"), MUTED);
            if (!rows.isEmpty())
                list.add(
                        20,
                        cell ->
                                u.button(
                                        part(cell, 0, 1),
                                        t("clear"),
                                        false,
                                        () -> {
                                            clearHiring();
                                            u.clearSearch();
                                        }));
        }
        list.draw("hiringRows");

        var c = new Column(u, right.inset(6));
        var residents = people(u);
        if (chosen != null) vacancy(c, chosen, buildings.get(now.building), residents);
        else c.line(job("select"), MUTED);
        c.heading(t("queue") + " · " + queue.size());
        c.line(job("hours"), MUTED);
        if (queue.isEmpty()) c.line(t("empty"), MUTED);
        for (String who : queue)
            c.person(
                    residents.get(who),
                    invited.containsKey(who)
                            ? invited.get(who) + " · " + t("travelling")
                            : t("waiting"));
        c.draw("hiringDetail");
    }

    private void vacancy(
            Column c, JsonObject row, JsonObject building, Map<String, JsonObject> residents) {
        var u = c.u;
        long key = position(row).building;
        c.add(
                31,
                cell -> {
                    if (u.hover(cell))
                        u.g.fill(cell.x(), cell.y(), cell.right(), cell.bottom(), HOVER);
                    if (building != null) u.emblem(building, cell.x() + 2, cell.y() + 3, 23);
                    u.text(role(row), cell.x() + 30, cell.y() + 4, cell.w() - 40, GOLD);
                    u.text(
                            workplace(row, building),
                            cell.x() + 30,
                            cell.y() + 16,
                            cell.w() - 40,
                            CYAN);
                    u.text(">", cell.right() - 8, cell.y() + 10, 8, CYAN);
                    u.hit(cell, () -> u.building(key));
                });
        c.line(
                job(
                        "row",
                        row.getAsJsonArray("employed").size(),
                        n(row, "target"),
                        n(row, "open"),
                        n(row, "reserved")),
                INK);
        if (!str(row, "status").equals("ready")) c.line(job("status_" + str(row, "status")), GOLD);
        var original = new Policy(n(row, "target"), n(row, "priority"));
        var policy = proposed == null || !u.governs ? original : proposed;
        int capacity = n(row, "capacity");
        c.step(
                t("target", policy.count, capacity),
                policy.count,
                0,
                capacity,
                value -> proposed = new Policy(value, policy.priority));
        c.line(t("priority"), MUTED);
        c.add(
                21,
                cell -> {
                    for (int i = 0; i < 3; i++) {
                        int value = i;
                        u.button(
                                part(cell, i, 3),
                                t("p" + i),
                                i == policy.priority,
                                u.governs
                                        ? () -> proposed = new Policy(policy.count, value)
                                        : null);
                    }
                });
        if (!policy.equals(original))
            c.confirm(
                    () -> {
                        long bits =
                                ((long) n(row, "role") << 32)
                                        | ((long) policy.priority << 16)
                                        | policy.count;
                        u.send("hiring_config", new UUID(0, bits), key);
                        proposed = null;
                    },
                    () -> proposed = null);
        if (!row.getAsJsonArray("employed").isEmpty()) {
            c.heading(job("staff"));
            for (var who : ids(row, "employeeIds")) c.person(residents.get(who), role(row));
        }
    }
}
