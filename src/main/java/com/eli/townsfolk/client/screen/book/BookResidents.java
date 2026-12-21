package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.client.screen.VillageChoiceScreen;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** The roster is shared by the map, the resident dossier and the building inspector. */
final class BookResidents {
    boolean byFamily, wallet, reveal;
    final BookFamilyTree tree = new BookFamilyTree();
    private static final String[] RELATIONS = {"spouse", "partner", "mother", "father", "guardian"};
    private static final String[][] STATES = {
        {},
        {"allStates", "problems", "present", "away"},
        {
            "allStates",
            "homeless",
            "renting",
            "problems",
            "present",
            "away",
            "expedition",
            "unemployed"
        },
        {"allStates", "problems", "loaded", "unloaded", "freeBeds", "occupied", "livestock"}
    };
    private final String[] types = {"", "", "", ""};
    private final int[] state = new int[4];
    private final String[] lastQuery = {"", "", "", ""};
    private final Map<Integer, Set<String>> external = new HashMap<>();
    private int mapKind, slot = -1;
    private final int[] sorting = new int[4];
    private String inventoryOwner = "";

    private static String t(String key, Object... args) {
        return tr("village.book.people." + key, args);
    }

    private static String stateTitle(String key) {
        return key.equals("renting") ? tr("village.lodging.renting") : t(key);
    }

    private static String id(JsonObject o) {
        return str(o, "id");
    }

    private static boolean person(JsonObject o) {
        return o.has("profession");
    }

    private static String name(JsonObject o) {
        return person(o) ? str(o, "name") : label(o);
    }

    private static String norm(String text) {
        return text.strip().toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    private static String coords(JsonObject o, String x, String z) {
        return n(o, x) + ", " + n(o, z);
    }

    private static String presence(JsonObject o) {
        return t(yes(o, "expedition") ? "expedition" : yes(o, "present") ? "present" : "away");
    }

    private static boolean issue(JsonObject o) {
        return person(o)
                ? yes(o, "problem")
                : yes(o, "pending") || yes(o, "loaded") && o.has("equipped") && !yes(o, "equipped");
    }

    void clearFilters(int tab) {
        if (tab < 1 || tab > 3) return;
        types[tab] = "";
        state[tab] = 0;
        external.remove(tab);
        if (tab == 1) mapKind = 0;
    }

    boolean matches(BookUi u, JsonObject o) {
        int tab = u.screen.tab;
        if (tab < 1 || tab > 3) return true;
        boolean resident = person(o);
        if (tab == 1 && mapKind != 0 && resident != (mapKind == 1)) return false;
        String type = resident ? "profession" : "type";
        if (!types[tab].isEmpty() && !types[tab].equals(str(o, type))) return false;
        if (!u.query.isBlank()) {
            String text =
                    resident
                            ? name(o) + " " + label(o) + " " + component(o.get("status"))
                            : name(o)
                                    + " "
                                    + component(o.get("label"))
                                    + " "
                                    + coords(o, "doorX", "doorZ");
            if (!norm(text).contains(norm(u.query))) return false;
        }
        return switch (STATES[tab][state[tab]]) {
            case "homeless" -> !yes(o, "home") && !o.has("tenancy");
            case "renting" -> o.has("tenancy");
            case "problems" -> issue(o);
            case "expedition" -> yes(o, "expedition");
            case "unemployed" -> "unemployed".equals(str(o, "profession"));
            case "present", "loaded" -> yes(o, resident ? "present" : "loaded");
            case "away", "unloaded" -> !yes(o, resident ? "present" : "loaded");
            case "freeBeds" -> n(o, "beds") > n(o, "used");
            case "occupied" -> n(o, "used") > 0;
            case "livestock" -> o.has("animalLimit");
            default -> true;
        };
    }

    private void choose(
            BookUi u, String title, Map<String, String> labels, Consumer<String> action) {
        List<VillageChoiceScreen.Choice> choices = new ArrayList<>();
        labels.forEach(
                (key, label) ->
                        choices.add(
                                new VillageChoiceScreen.Choice(
                                        Component.literal(label),
                                        () -> {
                                            action.accept(key);
                                            external.remove(u.screen.tab);
                                            u.resetScroll("roster" + u.screen.tab);
                                        })));
        Minecraft.getInstance()
                .setScreen(new VillageChoiceScreen(u.screen, Component.literal(title), choices));
    }

    private int filters(BookUi u, Box b, int tab) {
        int y = b.y(), half = b.w() / 2;
        if (tab == 2) {
            for (int i = 0; i < 2; i++) {
                boolean grouped = i == 1;
                u.button(
                        new Box(b.x() + half * i, y, half - 2, 18),
                        t(grouped ? "families" : "people"),
                        byFamily == grouped,
                        () -> {
                            byFamily = grouped;
                            u.resetScroll("roster2");
                        });
            }
            y += 22;
            if (byFamily) {
                u.button(
                        new Box(b.x(), y, b.w(), 18),
                        t("archive"),
                        false,
                        () -> tree.open(u.screen, "", 0));
                y += 22;
            }
        } else if (tab == 1) {
            for (int i = 0; i < 3; i++) {
                int mode = i;
                u.button(
                        new Box(b.x() + i * b.w() / 3, y, b.w() / 3 - 2, 18),
                        t(i == 0 ? "all" : i == 1 ? "people" : "buildings"),
                        mapKind == mode,
                        () -> {
                            mapKind = mode;
                            types[1] = "";
                            external.remove(1);
                            u.resetScroll("roster1");
                        });
            }
            y += 22;
        }
        u.search(new Box(b.x(), y, b.w() - 22, 18));
        Box order = new Box(b.right() - 20, y, 20, 18);
        u.button(
                order,
                "↕",
                sorting[tab] != 0,
                () -> {
                    var options = new LinkedHashMap<String, String>();
                    options.put("0", word("orderDefault"));
                    options.put("1", VillageOverviewScreen.t("sort_name").getString());
                    options.put(
                            "2",
                            tab == 2
                                    ? VillageOverviewScreen.t("sort_profession").getString()
                                    : word("orderType"));
                    choose(
                            u,
                            word("sort"),
                            options,
                            selected -> sorting[tab] = Integer.parseInt(selected));
                });
        u.tip(order, word("sort"));
        y += 22;
        boolean hasType = tab != 1 || mapKind != 0;
        if (hasType) {
            boolean jobs = tab == 2 || tab == 1 && mapKind == 1;
            var labels = new LinkedHashMap<String, String>();
            String title = t(jobs ? "roles" : "types");
            labels.put("", title);
            for (JsonObject row : u.rows(jobs ? "residents" : "buildings")) {
                String key = str(row, jobs ? "profession" : "type");
                if (!labels.containsKey(key)) labels.put(key, component(row.get("label")));
            }
            var box = new Box(b.x(), y, half - 2, 17);
            String current = labels.getOrDefault(types[tab], title);
            u.button(
                    box,
                    current + " ▾",
                    !types[tab].isEmpty(),
                    () -> choose(u, title, labels, s -> types[tab] = s));
            u.tip(box, current);
        }
        String title = stateTitle(STATES[tab][state[tab]]);
        var box = new Box(hasType ? b.x() + half : b.x(), y, hasType ? b.w() - half : b.w(), 17);
        u.button(
                box,
                title + " ▾",
                state[tab] != 0,
                () -> {
                    var labels = new LinkedHashMap<String, String>();
                    for (int i = 0; i < STATES[tab].length; i++)
                        labels.put(Integer.toString(i), stateTitle(STATES[tab][i]));
                    choose(u, t("allStates"), labels, s -> state[tab] = Integer.parseInt(s));
                });
        u.tip(box, title);
        return y + 22;
    }

    /**
     * Relationship labels are relative to the selected person. Never infer family from a surname.
     */
    private static String relation(JsonObject p, JsonObject other) {
        String self = id(p), who = id(other);
        if (self.isEmpty() || self.equals(who) || who.isEmpty()) return "";
        boolean female = yes(other, "female");
        if (who.equals(str(p, "spouse")) || self.equals(str(other, "spouse")))
            return female ? "wife" : "husband";
        if (who.equals(str(p, "partner"))) return female ? "bride" : "groom";
        if (who.equals(str(p, "guardian"))
                && !who.equals(str(p, "mother"))
                && !who.equals(str(p, "father"))) return "guardian";
        if (self.equals(str(other, "guardian"))
                && !self.equals(str(other, "mother"))
                && !self.equals(str(other, "father"))) return "ward";
        if (who.equals(str(p, "mother"))) return "mother";
        if (who.equals(str(p, "father"))) return "father";
        if (self.equals(str(other, "mother")) || self.equals(str(other, "father")))
            return female ? "daughter" : "son";
        for (String key : List.of("mother", "father"))
            if (p.has(key) && str(p, key).equals(str(other, key)) && !str(p, key).isEmpty())
                return female ? "sister" : "brother";
        return "";
    }

    static List<JsonObject> kin(BookUi u, JsonObject person) {
        if (person == null || !person.has("profession")) return List.of();
        List<JsonObject> result = new ArrayList<>();
        for (JsonObject p : u.rows("residents")) if (!relation(person, p).isEmpty()) result.add(p);
        result.sort(
                Comparator.comparingInt(
                        p ->
                                switch (relation(person, p)) {
                                    case "wife", "husband", "bride", "groom" -> 0;
                                    case "daughter", "son" -> 1;
                                    case "mother", "father" -> 2;
                                    default -> 3;
                                }));
        return result;
    }

    // Group complete connected families before applying search, so hidden relatives still connect a
    // household.
    private Map<String, String> families(List<JsonObject> people) {
        Map<String, List<String>> graph = new HashMap<>();
        for (var p : people)
            for (String key : RELATIONS) {
                String other = str(p, key);
                if (other.isEmpty()) continue;
                graph.computeIfAbsent(id(p), k -> new ArrayList<>()).add(other);
                graph.computeIfAbsent(other, k -> new ArrayList<>()).add(id(p));
            }
        Map<String, String> groups = new HashMap<>();
        for (var p : people) {
            if (groups.containsKey(id(p)) || !graph.containsKey(id(p))) continue;
            var queue = new ArrayDeque<String>();
            queue.add(id(p));
            while (!queue.isEmpty()) {
                String next = queue.remove();
                if (groups.putIfAbsent(next, id(p)) == null) queue.addAll(graph.get(next));
            }
        }
        return groups;
    }

    private record Entry(JsonObject row, String caption, int start, int height) {}

    int roster(BookUi u, Box b) {
        u.panel(b);
        int tab = u.screen.tab;
        Box inner = b.inset(6);
        int y = filters(u, inner, tab);
        Box area = new Box(inner.x(), y, inner.w(), inner.bottom() - y);
        String scroll = "roster" + tab;
        int height = Math.clamp(b.h() / 10, 29, 44);
        List<JsonObject> all = new ArrayList<>();
        if (tab != 3) all.addAll(u.rows("residents"));
        if (tab != 2)
            for (var site : u.rows("buildings")) {
                if (site.has("parent")
                        && u.query.isBlank()
                        && types[tab].isEmpty()
                        && state[tab] == 0
                        && !external.containsKey(tab)
                        && (u.screen.selectedBuilding == null
                                || u.screen.selectedBuilding != site.get("id").getAsLong()))
                    continue;
                all.add(site);
            }
        JsonObject chosen = u.screen.selected();
        List<JsonObject> visible = new ArrayList<>();
        if (!lastQuery[tab].equals(u.query)) {
            external.remove(tab);
            lastQuery[tab] = u.query;
        }
        // Keep a relative opened from a filtered list visible across refreshes and nested back
        // navigation.
        if (chosen != null && !matches(u, chosen)) {
            if (reveal) external.computeIfAbsent(tab, key -> new HashSet<>()).add(id(chosen));
            if (external.getOrDefault(tab, Set.of()).contains(id(chosen))) visible.add(chosen);
        }
        if (sorting[tab] != 0) {
            Comparator<JsonObject> cmp = Comparator.comparing(o -> norm(name(o)));
            if (sorting[tab] == 2)
                cmp =
                        Comparator.comparing((JsonObject o) -> norm(component(o.get("label"))))
                                .thenComparing(cmp);
            all.sort(cmp);
        }
        for (JsonObject row : all) if (matches(u, row)) visible.add(row);
        if (tab == 1 && visible.isEmpty()) {
            u.screen.selectedResident = "";
            u.screen.selectedBuilding = null;
            chosen = null;
        }
        if (chosen != null && !visible.contains(chosen)) {
            if (person(chosen)) u.screen.selectedResident = "";
            else u.screen.selectedBuilding = null;
            chosen = null;
            u.resetScroll("profile");
            wallet = false;
        }
        if (tab != 1 && !visible.isEmpty() && chosen == null) {
            chosen = visible.getFirst();
            if (tab == 2) u.screen.selectResident(id(chosen));
            else u.screen.selectBuilding(chosen.get("id").getAsLong());
        }
        List<Entry> entries = new ArrayList<>();
        int cursor = 0, selectedY = -1;
        Map<String, List<JsonObject>> groups = new LinkedHashMap<>();
        boolean grouped = tab == 2 && byFamily;
        Map<String, String> family = grouped ? families(all) : Map.of();
        for (JsonObject o : visible) {
            String group = grouped ? family.getOrDefault(id(o), "") : "";
            groups.computeIfAbsent(group, k -> new ArrayList<>()).add(o);
        }
        for (var group : groups.entrySet()) {
            if (grouped) {
                String heading = t("single");
                if (!group.getKey().isEmpty()) {
                    String who = name(group.getValue().getFirst());
                    heading = t("familyName", who.substring(who.lastIndexOf(' ') + 1));
                }
                entries.add(new Entry(null, heading + " · " + group.getValue().size(), cursor, 17));
                cursor += 17;
            }
            for (JsonObject o : group.getValue()) {
                if (chosen != null && id(chosen).equals(id(o))) selectedY = cursor;
                entries.add(new Entry(o, "", cursor, height));
                cursor += height;
            }
        }
        if (reveal && selectedY >= 0)
            u.screen.setScroll(scroll, Math.max(0, selectedY - area.h() / 2 + height / 2));
        reveal = false;
        int offset = u.scroll(scroll, area, cursor);
        u.clip(area);
        for (var entry : entries) {
            int top = y + entry.start() - offset;
            if (top + entry.height() <= y) continue;
            if (top >= area.bottom()) break;
            Box line = new Box(area.x(), top, area.w() - 3, entry.height() - 1);
            if (entry.row() == null)
                u.text(entry.caption(), line.x() + 3, top + 4, line.w() - 5, GOLD);
            else
                rosterLine(
                        u, line, entry.row(), chosen != null && id(chosen).equals(id(entry.row())));
        }
        if (entries.isEmpty()) u.center(t("none"), area, MUTED);
        u.unclip();
        return y;
    }

    private void rosterLine(BookUi u, Box b, JsonObject o, boolean active) {
        boolean person = person(o);
        int fg = active ? DARK : INK, sub = active ? 0xff345058 : MUTED;
        if (active || u.hover(b)) u.fill(b, active ? LIGHT : HOVER);
        else u.g.fill(b.x(), b.bottom() - 1, b.right(), b.bottom(), LINE);
        int icon = Math.min(23, b.h() - 8);
        if (person) u.face(o, b.x() + 3, b.y() + (b.h() - icon) / 2, icon);
        else u.emblem(o, b.x() + 3, b.y() + (b.h() - icon) / 2, icon);
        int x = b.x() + icon + 8, width = b.right() - x - 10;
        String detail = person ? label(o) : coords(o, "doorX", "doorZ");
        u.text(name(o), x, b.y() + b.h() / 2 - 10, width, fg);
        u.text(detail, x, b.y() + b.h() / 2 + 2, width, sub);
        boolean present = yes(o, person ? "present" : "loaded");
        if (issue(o))
            u.text("!", b.right() - 8, b.y() + b.h() / 2 - 4, 8, active ? 0xff973d20 : RED);
        else if (o.has("targetX"))
            u.text("→", b.right() - 10, b.y() + b.h() / 2 - 4, 10, active ? DARK : GOLD);
        else
            u.g.fill(
                    b.right() - 8,
                    b.y() + b.h() / 2 - 2,
                    b.right() - 4,
                    b.y() + b.h() / 2 + 2,
                    present ? (active ? 0xff317352 : GREEN) : MUTED);
        if (u.font.width(name(o)) > width || u.font.width(detail) > width || issue(o))
            u.tip(
                    b,
                    name(o)
                            + " · "
                            + detail
                            + (issue(o) && person ? " · " + component(o.get("status")) : ""));
        u.hit(
                b,
                () -> {
                    if (person) u.screen.selectResident(id(o));
                    else u.screen.selectBuilding(o.get("id").getAsLong());
                });
    }

    private static String cash(JsonObject p, String key) {
        if (!p.has(key)) return key.equals("loan") ? "0.00" : "—";
        long amount = p.get(key).getAsLong();
        long cents = Math.abs(amount % 100);
        return (amount < 0 ? "-" : "")
                + Math.abs(amount / 100)
                + "."
                + (cents < 10 ? "0" : "")
                + cents;
    }

    static String hp(int tenths) {
        return tenths % 10 == 0 ? Integer.toString(tenths / 10) : tenths / 10 + "." + tenths % 10;
    }

    private static String clock(JsonArray row) {
        return VillageAgenda.time(row.get(0).getAsInt());
    }

    private static String activity(JsonArray row) {
        return component(row.get(1));
    }

    private static JsonArray plan(BookUi u, JsonObject p) {
        var plans = array(u.data, "plans");
        int idx = n(p, "plan");
        if (!p.has("plan") || idx < 0 || idx >= plans.size()) return new JsonArray();
        return plans.get(idx).getAsJsonArray();
    }

    private static int current(JsonArray plan, int tick) {
        int current = -1;
        for (int i = 0; i < plan.size(); i++)
            if (plan.get(i).getAsJsonArray().get(0).getAsInt() <= tick) current = i;
        return current;
    }

    private static void icon(BookUi u, String key, Box box) {
        int size = Math.min(box.w(), box.h()) - 4;
        u.item(
                "minecraft:" + key,
                box.x() + (box.w() - size) / 2,
                box.y() + (box.h() - size) / 2,
                size);
    }

    private static void rule(BookUi u, Box b) {
        u.g.fill(b.x(), b.bottom() - 1, b.right(), b.bottom(), LINE);
    }

    private static void pin(BookUi u, Box box, int x, int z, String caption) {
        u.fill(box, u.hover(box) ? HOVER : LINE);
        icon(u, "compass", box);
        u.hit(box, () -> u.screen.pin(x, z));
        u.tip(box, caption + " · " + x + ", " + z);
    }

    private int identity(BookUi u, Box b, JsonObject p) {
        int size = Math.clamp(b.w() / 8, 29, 44);
        int x = b.x() + 3, y = b.y() + 2;
        u.fill(new Box(x - 1, y - 1, size + 2, size + 3), 0xff806945);
        u.fill(new Box(x, y, size, size + 1), DARK);
        u.face(p, x, y, size);
        int start = x + size + 9, width = b.right() - start;
        String title = name(p);
        float zoom =
                Math.clamp(
                        (float) (width - 2) / Math.max(1, u.font.width(title)),
                        1f,
                        b.w() < 290 ? 1.2f : 1.36f);
        var pose = u.g.pose();
        pose.pushPose();
        pose.translate(start, y + size / 2 - 12, 0);
        pose.scale(zoom, zoom, 1);
        u.text(title, 0, 0, (int) (width / zoom), INK);
        pose.popPose();
        String subtitle = label(p) + " · " + presence(p);
        int statusY = y + size / 2 + 4;
        u.text(subtitle, start, statusY, width, yes(p, "present") ? CYAN : MUTED);
        Box titleBox = new Box(b.x(), b.y(), b.w(), size + 4);
        String age = n(p, "age") < 0 ? "" : " · " + t("age", n(p, "age"));
        String traits = p.has("traits") ? "\n" + component(p.get("traits")) : "";
        u.tip(titleBox, title + age + " · " + subtitle + traits);
        u.hit(titleBox, u::focus);
        y += size + 5;
        int walletWidth = Math.clamp(b.w() / 3, 74, 128);
        int segment = (b.w() - walletWidth) / 3;
        String health = p.has("hp") ? hp(n(p, "hp")) + "/" + hp(n(p, "maxHp")) : "—";
        String[] stats = {
            health,
            p.has("hunger") ? n(p, "hunger") + "%" : "—",
            p.has("mood") ? n(p, "mood") + "%" : "—"
        };
        String[] symbols = {"♥", "", "☺"}, labels = {"health", "satiety", "mood"};
        int[] colors = {RED, GOLD, GREEN};
        int cursor = b.x(), extra = Math.min(13, Math.max(0, u.font.width(health) + 15 - segment));
        for (int i = 0; i < 3; i++) {
            int sw = segment + (i == 0 ? extra : i == 1 ? -extra / 2 : -(extra - extra / 2));
            Box stat = new Box(cursor, y, sw, 18);
            if (i == 1) icon(u, "wheat", new Box(cursor - 1, y + 1, 16, 16));
            else u.text(symbols[i], cursor + 1, y + 5, 12, colors[i]);
            u.text(stats[i], cursor + 13, y + 5, sw - 14, INK);
            u.tip(stat, t(labels[i]) + " · " + stats[i]);
            cursor += sw;
        }
        Box funds = new Box(b.right() - walletWidth, y, walletWidth, 18);
        u.fill(funds, u.hover(funds) || wallet ? 0xff396653 : 0xff204535);
        icon(u, "emerald", new Box(funds.x(), y, 17, 17));
        String amount = cash(p, "purse");
        String text = t("wallet") + " " + amount;
        u.text(
                u.font.width(text) <= funds.w() - 31 ? text : amount,
                funds.x() + 18,
                y + 5,
                funds.w() - 31,
                GREEN);
        u.text(wallet ? "−" : "+", funds.right() - 11, y + 5, 10, GREEN);
        u.tip(funds, text);
        u.hit(
                funds,
                () -> {
                    wallet = !wallet;
                    u.resetScroll("profile");
                });
        return y + 23;
    }

    private record Row(int height, Consumer<Box> draw) {}

    /** Measure once before drawing. The face, needs and wallet stay in view when scrolling. */
    private static final class Profile {
        final BookUi ui;
        final Box area;
        final int line;
        final List<Row> rows = new ArrayList<>();

        Profile(BookUi ui, Box b) {
            this.ui = ui;
            area = b;
            line = Math.clamp(b.w() / 14, 17, 24);
        }

        void add(int height, Consumer<Box> render) {
            rows.add(new Row(height, render));
        }

        void note(String text) {
            add(16, b -> ui.text(text, b.x() + 3, b.y() + 3, b.w() - 8, MUTED));
        }

        void wrapped(String text) {
            for (var line : ui.font.split(Component.literal(text), Math.max(14, area.w() - 8)))
                add(13, b -> ui.g.drawString(ui.font, line, b.x() + 3, b.y() + 2, MUTED, false));
        }

        void section(String key, String icon, String count) {
            add(
                    line + 4,
                    b -> {
                        ui.g.fill(b.x(), b.y() + 1, b.right(), b.y() + 2, LINE);
                        icon(ui, icon, new Box(b.x(), b.y() + 4, 16, 16));
                        String title = t(key);
                        ui.text(title, b.x() + 19, b.y() + 8, b.w() - 22, INK);
                        ui.text(
                                count,
                                b.x() + 25 + ui.font.width(title),
                                b.y() + 8,
                                b.w() - 26 - ui.font.width(title),
                                MUTED);
                    });
        }

        void draw() {
            int total = rows.stream().mapToInt(Row::height).sum();
            int y = area.y() - ui.scroll("profile", area, total);
            ui.clip(area);
            for (Row r : rows) {
                if (y >= area.bottom()) break;
                if (y + r.height() > area.y())
                    r.draw().accept(new Box(area.x(), y, area.w() - 5, r.height()));
                y += r.height();
            }
            ui.unclip();
        }
    }

    void detail(BookUi u, Box b, JsonObject p) {
        u.panel(b);
        Box frame = b.inset(Math.clamp(b.w() / 34, 7, 13));
        int top = identity(u, frame, p);
        Profile body = new Profile(u, new Box(frame.x(), top, frame.w(), frame.bottom() - top));
        JsonArray plan = plan(u, p);
        int now = current(plan, n(u.data, "dateTick"));
        if (wallet) finances(body, p);
        body.add(Math.max(34, body.line * 2), area -> action(u, area, p, plan, now));
        if (p.has("drink")) body.note(component(p.get("drink")));
        if (yes(p, "captain")) body.note(tr("village.evening.captain", name(p)));
        if (p.has("shift")) body.note(tr("village.evening." + str(p, "shift")));
        if (n(p, "served") > 0)
            body.note(
                    p.has("criminalTerms")
                            ? tr("village.law.terms", n(p, "criminalTerms"), n(p, "served"))
                            : tr("village.evening.served", n(p, "served")));
        if (yes(p, "automatic") && n(p, "criminalTerms") == 5)
            body.note(tr("village.evening.last"));
        if (yes(p, "publicSentence")) body.note(tr("village.justice.state.public"));
        else if (yes(p, "life")) body.note(tr("village.justice.state.life"));
        else if (yes(p, "held")) body.note(tr("village.justice.state.held"));
        else if (p.has("release")) body.note(tr("village.evening.release", n(p, "release") + 1));
        body.add(body.line + 3, area -> address(u, area, p, true));
        if (p.has("roomStatus")) body.wrapped(component(p.get("roomStatus")));
        if (p.has("rentLine")) body.wrapped(component(p.get("rentLine")));
        body.add(body.line + 3, area -> address(u, area, p, false));
        var relatives = kin(u, p);
        body.section("family", "golden_apple", Integer.toString(relatives.size()));
        body.add(
                22,
                box ->
                        u.button(
                                new Box(box.x(), box.y(), box.w(), 18),
                                t("tree"),
                                false,
                                () -> tree.open(u.screen, id(p), -1)));
        if (p.has("familyStatus")) body.wrapped(component(p.get("familyStatus")));
        else if (p.has("housingRequest")) body.note(component(p.get("housingRequest")));
        if (yes(p, "moving")) body.note(t("waitingMove"));
        if (p.has("guardian") && u.person(str(p, "guardian")) != null)
            body.note(t("custody", name(u.person(str(p, "guardian")))));
        if (p.has("familyCash")) body.note(t("familyBalance", cash(p, "familyCash")));
        for (JsonObject r : relatives) {
            String role = t(relation(p, r));
            body.add(body.line + 9, area -> relative(u, area, r, role));
        }
        if (relatives.isEmpty()) body.note(t("noFamily"));
        inventory(body, p);
        body.section("plan", "clock", "");
        if (plan.isEmpty()) body.note(t("unknown"));
        for (int i = 0; i < plan.size(); i++) {
            int idx = i;
            var event = plan.get(i).getAsJsonArray();
            body.add(
                    Math.max(15, body.line - 1),
                    area -> {
                        int y = area.y() + (area.h() - 9) / 2;
                        if (idx == now) u.fill(area, SELECT);
                        u.text(clock(event), area.x() + 4, y, 36, idx == now ? GOLD : CYAN);
                        u.text(
                                activity(event),
                                area.x() + 44,
                                y,
                                area.w() - 49,
                                idx == now ? GOLD : INK);
                    });
        }
        var friends =
                array(p, "friends").asList().stream()
                        .map(JsonElement::getAsJsonArray)
                        .sorted(
                                Comparator.comparingInt((JsonArray f) -> f.get(1).getAsInt())
                                        .reversed())
                        .toList();
        body.section("friends", "poppy", Integer.toString(friends.size()));
        if (p.has("meeting") && !component(p.get("meeting")).isEmpty())
            body.note(component(p.get("meeting")));
        for (var item : array(p, "habits")) body.wrapped(component(item));
        if (friends.isEmpty()) body.note(t(p.has("friends") ? "noFriends" : "unknown"));
        for (var link : friends)
            body.add(
                    body.line + 9,
                    area -> {
                        var friend = u.person(link.get(0).getAsString());
                        if (friend != null)
                            relative(u, area, friend, t("friendship", link.get(1).getAsInt()));
                    });
        var cases =
                array(u.root, "cases").asList().stream()
                        .map(JsonElement::getAsJsonObject)
                        .filter(row -> str(p, "id").equals(str(row, "accused")))
                        .toList();
        if (!cases.isEmpty()) {
            body.section("court", "book", Integer.toString(cases.size()));
            for (var entry : cases)
                body.note(component(entry.get("crime")) + " · " + component(entry.get("state")));
        }
        body.draw();
    }

    private void finances(Profile body, JsonObject p) {
        BookUi u = body.ui;
        if (p.has("familyCash")) body.note(t("familyBalance", cash(p, "familyCash")));
        for (String field : List.of("savings", "totalSavings"))
            if (p.has(field)) body.note(t(field) + " · " + cash(p, field));
        for (String field : List.of("pensionRate", "pensionPaid", "pensionDebt"))
            if (p.has(field)) body.note(tr("village.book.eco." + field) + " · " + cash(p, field));
        for (String[] pair :
                new String[][] {
                    {"sales", "supplies"},
                    {"wages", "taxPaid"},
                    {"loan", "taxDue"},
                    {"debt", "pending"}
                }) {
            if (pair[0].equals("debt") && n(p, "debt") == 0 && n(p, "pending") == 0) continue;
            body.add(
                    17,
                    b -> {
                        u.fill(b, 0xff15372f);
                        for (int i = 0; i < 2; i++) {
                            int x = b.x() + i * b.w() / 2 + 5;
                            String amount = cash(p, pair[i]);
                            int w = b.w() / 2 - 11, aw = Math.min(w / 2, u.font.width(amount));
                            u.text(t(pair[i]), x, b.y() + 4, w - aw - 4, MUTED);
                            u.text(
                                    amount,
                                    x + w - aw,
                                    b.y() + 4,
                                    aw,
                                    i == 0 && !pair[i].equals("loan") ? GREEN : INK);
                        }
                        u.tip(b, t("totals"));
                    });
        }
        body.add(4, b -> {});
    }

    private void action(BookUi u, Box box, JsonObject p, JsonArray plan, int now) {
        Box b = new Box(box.x(), box.y(), box.w(), box.h() - 3);
        u.fill(b, u.hover(b) ? HOVER : 0xff1a3842);
        String status = component(p.get("status"));
        String main = yes(p, "present") ? component(p.get("activity")) : presence(p);
        if (main.isBlank()) main = status;
        String next = "";
        if (!plan.isEmpty()) {
            var after = plan.get((now + 1) % plan.size()).getAsJsonArray();
            next = t("next", clock(after), activity(after));
        }
        String sub =
                !status.isBlank() && !status.equals(main) && (issue(p) || next.isBlank())
                        ? status
                        : next;
        int y = b.y() + b.h() / 2;
        icon(
                u,
                issue(p) ? "redstone_torch" : p.has("targetX") ? "leather_boots" : "clock",
                new Box(b.x() + 3, y - 10, 20, 20));
        u.text(main, b.x() + 26, y - (sub.isEmpty() ? 4 : 10), b.w() - 41, GOLD);
        if (!sub.isBlank()) u.text(sub, b.x() + 26, y + 2, b.w() - 42, issue(p) ? RED : MUTED);
        u.text("›", b.right() - 10, y - 4, 9, CYAN);
        if (!status.isBlank() && !status.equals(main))
            u.tip(b, main + " · " + status + (next.isBlank() ? "" : " · " + next));
        u.hit(
                b,
                () -> {
                    if (p.has("targetX")) u.screen.pin(n(p, "targetX"), n(p, "targetZ"));
                    else u.focus();
                });
    }

    private void address(BookUi u, Box b, JsonObject p, boolean home) {
        boolean child = "child".equals(str(p, "profession"));
        String key = home ? (p.has("tenancy") ? "tenancy" : "dwelling") : child ? "school" : "work";
        JsonObject site = p.has(key) ? u.place(p.get(key).getAsLong()) : null;
        String title = t(home ? "home" : "child".equals(str(p, "profession")) ? "school" : "work");
        if (home && p.has("manualHome")) title = tr("village.housing.pinned");
        if (home && p.has("tenancy")) title = tr("village.lodging.rent");
        boolean bed = home && p.has("bedX");
        String value =
                site != null
                        ? name(site)
                        : bed
                                ? coords(p, "bedX", "bedZ")
                                : t(home ? "noBed" : child ? "noSchool" : "noJob");
        Box target = new Box(b.x(), b.y(), b.w() - 22, b.h() - 1);
        int y = b.y() + (b.h() - 9) / 2;
        if (site != null) {
            if (u.hover(target)) u.fill(target, HOVER);
            u.hit(target, () -> u.building(site.get("id").getAsLong()));
        }
        if (site != null) u.emblem(site, b.x() + 1, y - 3, 15);
        else icon(u, home ? "red_bed" : "crafting_table", new Box(b.x(), y - 5, 18, 18));
        u.text(title, b.x() + 19, y, 49, MUTED);
        int start =
                Math.max(
                        b.x() + 25 + Math.min(49, u.font.width(title)),
                        target.right() - 4 - u.font.width(value));
        u.text(
                value,
                start,
                y,
                target.right() - start - 2,
                site != null ? INK : bed ? CYAN : MUTED);
        if (bed || site != null) {
            boolean tenant = home && p.has("roomX");
            JsonObject pos = bed || tenant ? p : site;
            String field = bed ? "bed" : tenant ? "room" : "door";
            int x = n(pos, field + "X"), z = n(pos, field + "Z");
            pin(
                    u,
                    new Box(b.right() - 18, y - 4, 17, 17),
                    x,
                    z,
                    t(bed || tenant ? "bed" : "locate"));
            u.tip(target, value + " · " + x + ", " + n(pos, field + "Y") + ", " + z);
        }
        if (home) rule(u, b);
    }

    private static String whereabouts(BookUi u, JsonObject p) {
        if (!yes(p, "present")) return presence(p);
        int x = n(p, "x"), y = n(p, "y"), z = n(p, "z");
        for (JsonObject place : u.rows("buildings")) {
            if (x < n(place, "x0")
                    || x > n(place, "x1")
                    || z < n(place, "z0")
                    || z > n(place, "z1")) continue;
            for (JsonElement area : array(place, "areas")) {
                var box = area.getAsJsonArray();
                if (x >= box.get(0).getAsInt()
                        && x <= box.get(3).getAsInt()
                        && y >= box.get(1).getAsInt()
                        && y <= box.get(4).getAsInt()
                        && z >= box.get(2).getAsInt()
                        && z <= box.get(5).getAsInt()) return label(place);
            }
        }
        return coords(p, "x", "z");
    }

    private void relative(BookUi u, Box b, JsonObject p, String role) {
        Box link = new Box(b.x(), b.y(), b.w() - 21, b.h() - 1);
        if (u.hover(link)) u.fill(link, HOVER);
        int y = b.y() + b.h() / 2;
        u.face(p, b.x() + 2, y - 10, 19);
        u.text(name(p), b.x() + 27, y - 10, link.w() - 38, INK);
        String where = whereabouts(u, p);
        u.text(role + " · " + where, b.x() + 27, y + 2, link.w() - 38, MUTED);
        u.text("›", link.right() - 9, y - 4, 8, CYAN);
        u.hit(link, () -> u.resident(id(p)));
        pin(
                u,
                new Box(b.right() - 18, y - 9, 17, 17),
                n(p, "x"),
                n(p, "z"),
                name(p) + " · " + presence(p));
    }

    private void inventory(Profile body, JsonObject p) {
        BookUi u = body.ui;
        JsonArray items = array(p, "inventory");
        body.section("inventory", "chest", p.has("inventory") ? items.size() + " / 8" : "");
        if (!p.has("inventory")) {
            body.note(t("unknown"));
            return;
        }
        JsonArray[] slots = new JsonArray[8];
        int first = -1;
        for (JsonElement raw : items) {
            var stack = raw.getAsJsonArray();
            int i = stack.get(0).getAsInt();
            if (i >= 0 && i < slots.length) {
                slots[i] = stack;
                if (first < 0) first = i;
            }
        }
        if (!inventoryOwner.equals(id(p)) || slot < 0 || slots[slot] == null) {
            inventoryOwner = id(p);
            slot = first;
        }
        int size = Math.min(39, (body.area.w() - 5) / 8);
        body.add(
                size + 3,
                b -> {
                    for (int i = 0; i < 8; i++) {
                        int index = i;
                        Box rect =
                                new Box(b.x() + i * b.w() / 8, b.y() + 1, b.w() / 8 - 2, size - 1);
                        var stack = slots[i];
                        u.fill(rect, index == slot ? GOLD : u.hover(rect) ? CYAN : LINE);
                        u.fill(rect.inset(1), index == slot ? SELECT : DARK);
                        if (stack == null) continue;
                        int icon = Math.min(23, rect.h() - 6);
                        u.item(
                                stack.get(1).getAsString(),
                                rect.x() + (rect.w() - icon) / 2,
                                rect.y() + 2,
                                icon);
                        String count = stack.get(2).getAsString();
                        u.g.drawString(
                                u.font,
                                count,
                                rect.right() - u.font.width(count) - 2,
                                rect.bottom() - 10,
                                INK,
                                true);
                        u.tip(rect, component(stack.get(3)) + " × " + count);
                        u.hit(rect, () -> slot = index);
                    }
                });
        body.note(
                slot < 0
                        ? t("emptyBag")
                        : component(slots[slot].get(3)) + " × " + slots[slot].get(2).getAsString());
    }
}
