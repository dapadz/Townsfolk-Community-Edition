package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;
import static com.eli.townsfolk.client.screen.book.VillageOverviewScreen.t;

import com.eli.townsfolk.client.screen.VillageChoiceScreen;
import com.google.gson.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Coordinates are world X/Z. Only the server samples terrain, and only from loaded chunks. */
final class BookMap {
    record View(
            double x,
            double z,
            double zoom,
            boolean fitted,
            Integer floor,
            boolean tracking,
            boolean wide,
            String focus) {}

    private final Map<TerrainCache.Key, Integer> terrainRequests = new HashMap<>();
    private final Map<Integer, View> views = new HashMap<>();
    private final Minecraft minecraft = Minecraft.getInstance();
    private VillageOverviewScreen screen;
    private UUID village;
    private boolean showWatch,
            showPeople = true,
            showBuildings = true,
            showClaims,
            showPaths = true,
            loaded;
    boolean wide;
    private int left, split, top, bottom;
    private double centerX, centerZ, zoom = 1;

    boolean showsPaths() {
        return showPaths;
    }

    private boolean fitted, dragging, tracking;
    private Integer mapFloor;
    private String focusKey = "";
    private List<Integer> levels = List.of();
    private JsonObject structure;

    private void floors(BookUi u, JsonObject selected, boolean person) {
        JsonObject site = selected;
        if (person) {
            site = null;
            int x = n(selected, "x"), z = n(selected, "z"), y = n(selected, "y");
            for (var b : u.rows("buildings")) {
                if (array(b, "levels").size() < 2
                        || x < n(b, "x0")
                        || x > n(b, "x1")
                        || z < n(b, "z0")
                        || z > n(b, "z1")) continue;
                if (array(b, "areas").asList().stream()
                        .map(JsonElement::getAsJsonArray)
                        .anyMatch(
                                a ->
                                        x >= a.get(0).getAsInt()
                                                && x <= a.get(3).getAsInt()
                                                && z >= a.get(2).getAsInt()
                                                && z <= a.get(5).getAsInt()
                                                && y >= a.get(1).getAsInt()
                                                && y <= a.get(4).getAsInt())) {
                    site = b;
                    break;
                }
            }
        }
        structure =
                site != null && site.has("parent") ? u.place(site.get("parent").getAsLong()) : site;
        levels = array(structure, "levels").asList().stream().map(JsonElement::getAsInt).toList();
        String key = str(structure, "id") + "/" + str(selected, "id");
        if (person && levels.size() > 1) key += "/" + nearestFloor(n(selected, "y"));
        if (!focusKey.equals(key)
                || !levels.isEmpty() && mapFloor != null && !levels.contains(mapFloor)) {
            focusKey = key;
            mapFloor = levels.size() < 2 ? null : nearestFloor(n(selected, person ? "y" : "doorY"));
        }
    }

    private int nearestFloor(int y) {
        int result = levels.getFirst();
        for (int level : levels) if (Math.abs(y - level) < Math.abs(y - result)) result = level;
        return result;
    }

    boolean visible(int y) {
        return mapFloor == null
                || (levels.isEmpty()
                        ? Math.abs(mapFloor - y) <= 1
                        : nearestFloor(y) == mapFloor
                                && y >= levels.getFirst() - 1
                                && y <= levels.getLast() + 2);
    }

    private void floorBar(BookUi u, int x, int y, int width) {
        int current = mapFloor == null ? -1 : levels.indexOf(mapFloor);
        String label =
                current < 0
                        ? t("all_floors").getString()
                        : word("floorCount", current + 1, levels.size());
        int w = Math.min(140, width - 44);
        u.button(
                new Box(x, y, 18, 16),
                "▼",
                false,
                current == 0
                        ? null
                        : () ->
                                mapFloor =
                                        levels.get(current < 0 ? levels.size() - 1 : current - 1));
        var center = new Box(x + 21, y, w, 16);
        u.button(
                center,
                label,
                current >= 0,
                () -> mapFloor = current < 0 ? levels.getFirst() : null);
        u.tip(center, word("floorsHint"));
        u.button(
                new Box(x + 24 + w, y, 18, 16),
                "▲",
                false,
                current == levels.size() - 1 ? null : () -> mapFloor = levels.get(current + 1));
        int available = width - 48 - w;
        if (available >= 55) u.text(BookUi.label(structure), x + w + 48, y + 4, available, CYAN);
    }

    private Box viewport;
    private final List<JsonObject> selectable = new ArrayList<>();

    private List<JsonObject> rows(String key) {
        return screen.rows(key);
    }

    void init(VillageOverviewScreen s) {
        screen = s;
        village = s.village;
        if (!loaded) {
            loadLayers();
            loaded = true;
        }
        viewport = null;
        dragging = false;
    }

    void switchView(int next) {
        if (screen.tab <= 3) views.put(screen.tab, view());
        restore(views.get(next));
        viewport = null;
    }

    View view() {
        return new View(centerX, centerZ, zoom, fitted, mapFloor, tracking, wide, focusKey);
    }

    void restore(View view) {
        dragging = false;
        mapFloor = null;
        focusKey = "";
        fitted = false;
        tracking = false;
        wide = false;
        if (view != null) {
            centerX = view.x;
            centerZ = view.z;
            zoom = view.zoom;
            fitted = view.fitted;
            mapFloor = view.floor;
            tracking = view.tracking;
            wide = view.wide;
            focusKey = view.focus;
        }
    }

    void shareLevel(View saved) {
        mapFloor = saved.floor();
        focusKey = saved.focus();
    }

    void fitNext() {
        fitted = false;
    }

    void focus() {
        fitNext();
    }

    void showObject(boolean person) {
        if (person) showPeople = true;
        else showBuildings = true;
        focusKey = "";
        mapFloor = null;
    }

    void pin(int x, int z) {
        centerX = x + .5;
        centerZ = z + .5;
        zoom = Math.max(zoom, 4);
        mapFloor = null;
        fitted = true;
        tracking = false;
    }

    /** Reuse the terrain cache and coordinate transforms with an independent editor camera. */
    void patrolView(BookUi u, Box area, List<net.minecraft.core.BlockPos> anchors) {
        if (screen != u.screen) init(u.screen);
        bounds(area);
        if (!fitted) {
            if (anchors.isEmpty()) fit(u, null);
            else {
                var x =
                        anchors.stream()
                                .mapToInt(net.minecraft.core.BlockPos::getX)
                                .summaryStatistics();
                var z =
                        anchors.stream()
                                .mapToInt(net.minecraft.core.BlockPos::getZ)
                                .summaryStatistics();
                centerX = (x.getMin() + x.getMax() + 1) / 2d;
                centerZ = (z.getMin() + z.getMax() + 1) / 2d;
                zoom =
                        Math.clamp(
                                Math.min(
                                        (area.w() - 30d)
                                                / Math.max(28, x.getMax() - x.getMin() + 8),
                                        (area.h() - 30d)
                                                / Math.max(28, z.getMax() - z.getMin() + 8)),
                                .025,
                                10);
                fitted = true;
            }
        }
        terrain(u.g);
    }

    private void bounds(Box b) {
        viewport = b;
        left = b.x();
        split = b.right();
        top = b.y();
        bottom = b.bottom();
    }

    private void fit(BookUi u, JsonObject target) {
        var points =
                new IntSummaryStatistics[] {new IntSummaryStatistics(), new IntSummaryStatistics()};
        java.util.function.BiConsumer<Integer, Integer> include =
                (x, z) -> {
                    points[0].accept(x);
                    points[1].accept(z);
                };
        if (target == null) {
            include.accept(n(u.data, "hallX"), n(u.data, "hallZ"));
            for (JsonObject b : u.rows("buildings")) {
                include.accept(n(b, "x0"), n(b, "z0"));
                include.accept(n(b, "x1"), n(b, "z1"));
            }
        } else if (target.has("profession")) {
            include.accept(n(target, "x"), n(target, "z"));
            if (target.has("targetX")) include.accept(n(target, "targetX"), n(target, "targetZ"));
            if (target.has("bedX")) include.accept(n(target, "bedX"), n(target, "bedZ"));
            JsonObject w = work(u, target);
            if (w != null) include.accept(n(w, "doorX"), n(w, "doorZ"));
            for (JsonObject relative : BookResidents.kin(u, target)) {
                if (yes(relative, "present")
                        && Math.hypot(
                                        n(relative, "x") - n(target, "x"),
                                        n(relative, "z") - n(target, "z"))
                                <= 100) include.accept(n(relative, "x"), n(relative, "z"));
            }
            for (var pt : array(target, "path"))
                include.accept(
                        pt.getAsJsonArray().get(0).getAsInt(),
                        pt.getAsJsonArray().get(1).getAsInt());
        } else {
            include.accept(n(target, "x0"), n(target, "z0"));
            include.accept(n(target, "x1"), n(target, "z1"));
            include.accept(n(target, "doorX"), n(target, "doorZ"));
        }
        var x = points[0];
        var z = points[1];
        centerX = (x.getMin() + x.getMax() + 1) / 2d;
        centerZ = (z.getMin() + z.getMax() + 1) / 2d;
        int pad = target == null ? 14 : 22;
        zoom =
                Math.clamp(
                        Math.min(
                                (split - left - pad * 2d)
                                        / Math.max(34, x.getMax() - x.getMin() + 12),
                                (bottom - top - pad * 2d)
                                        / Math.max(34, z.getMax() - z.getMin() + 12)),
                        .025,
                        7);
        fitted = true;
        tracking = target != null && target.has("profession");
    }

    JsonObject work(BookUi u, JsonObject p) {
        return p.has("work")
                ? u.place(p.get("work").getAsLong())
                : p.has("school") ? u.place(p.get("school").getAsLong()) : null;
    }

    void mini(BookUi u, Box b) {
        bounds(b);
        fit(u, null);
        paint(u, null, true);
        u.hit(b, u.screen.tab == BookSafety.TAB ? u.screen::openWatchMap : () -> u.tab(1));
    }

    void draw(BookUi u, Box outer, JsonObject selected) {
        u.panel(outer);
        Box b = outer.inset(6);
        boolean full = screen.tab == 1, person = selected != null && selected.has("profession");
        floors(u, selected, person);
        int x = b.x(), y = b.y();
        u.item("minecraft:filled_map", x, y, 14);
        if (full) {
            var layer = new Box(b.right() - 149, y, 74, 16);
            u.button(
                    layer,
                    word("watchLayer"),
                    showWatch,
                    () -> {
                        showWatch = !showWatch;
                        saveLayers();
                    });
            u.tip(layer, word("watchHint") + " · " + BookWatch.labelFor("open"));
        }
        if (!full || b.w() > 243)
            u.text(
                    word(full ? "mapTitle" : person ? "where" : "site"),
                    x + 18,
                    y + 4,
                    b.w() - (full ? 172 : 94),
                    INK);
        u.button(
                new Box(b.right() - 72, y, 72, 16),
                word(full && wide ? "collapse" : "expand"),
                false,
                full
                        ? () -> {
                            wide = !wide;
                            fitNext();
                        }
                        : selected == null ? () -> u.tab(1) : () -> screen.expandMap(selected));
        y += 20;
        if (full) {
            int count = structure == null ? 5 : 4;
            int width = (b.w() - count * 3) / count;
            String[] labels = {
                word("boundary"),
                t("buildings").getString(),
                t("residents").getString(),
                word("paths"),
                floorLabel().getString()
            };
            boolean[] active = {showClaims, showBuildings, showPeople, showPaths, mapFloor != null};
            for (int i = 0; i < count; i++) {
                int k = i;
                u.button(
                        new Box(x + i * (width + 3), y, width, 16),
                        labels[i],
                        active[i],
                        () -> {
                            switch (k) {
                                case 0 -> showClaims = !showClaims;
                                case 1 -> showBuildings = !showBuildings;
                                case 2 -> showPeople = !showPeople;
                                case 3 -> showPaths = !showPaths;
                                case 4 -> cycleFloor();
                            }
                            if (k < 4) saveLayers();
                        });
            }
            y += 20;
        }
        if (levels.size() > 1) {
            floorBar(u, x, y, b.w());
            y += 20;
        }
        boolean editWatch = showWatch && BookWatch.editable(screen, selected);
        bounds(new Box(x, y, b.w(), b.bottom() - y - (full ? 28 : 40) - (editWatch ? 54 : 0)));
        // Preserve manual panning and zoom. Recapture a moving resident only when a marker is about
        // to leave the view.
        if (!fitted
                || tracking
                        && person
                        && (!inside(selected, "x", "z")
                                || selected.has("targetX")
                                        && !inside(selected, "targetX", "targetZ")))
            fit(u, selected);
        paint(u, selected, false);
        int right = split - 20;
        u.button(new Box(right, top + 4, 16, 16), "+", false, () -> zoom(1.35, centerX, centerZ));
        u.button(
                new Box(right, top + 22, 16, 16),
                "−",
                false,
                () -> zoom(1 / 1.35, centerX, centerZ));
        u.button(
                new Box(right - 39, top + 40, 55, 16),
                t("fit").getString(),
                false,
                () -> fit(u, null));
        int end = bottom + 5;
        if (editWatch) {
            BookWatch.controls(u, selected, new Box(x, end, b.w(), 52));
            end += 54;
        }
        if (levels.size() > 1 && bottom - top >= 108) {
            int current = mapFloor == null ? -1 : levels.indexOf(mapFloor);
            int count = Math.min(levels.size(), (bottom - top - 62) / 18);
            int first = Math.clamp(current - count / 2, 0, levels.size() - count);
            for (int i = 0; i < count; i++) {
                int index = first + count - 1 - i;
                u.button(
                        new Box(right, top + 59 + 18 * i, 16, 16),
                        String.valueOf(index + 1),
                        current == index,
                        () -> mapFloor = levels.get(index));
            }
        }
        if (selected == null) {
            u.text(t("map_hint").getString(), x, end + 2, b.w(), MUTED);
            if (full)
                u.text(
                        showWatch ? BookWatch.labelFor("security") : word("mapLegend"),
                        x,
                        end + 13,
                        b.w(),
                        MUTED);
            return;
        }
        String pos =
                person
                        ? n(selected, "x") + ", " + n(selected, "y") + ", " + n(selected, "z")
                        : n(selected, "doorX")
                                + ", "
                                + n(selected, "doorY")
                                + ", "
                                + n(selected, "doorZ");
        if (full) {
            if (person) u.face(selected, x, end + 2, 16);
            else u.emblem(selected, x, end + 2, 16);
            u.text(person ? str(selected, "name") : label(selected), x + 21, end, b.w() - 184, INK);
            u.text(
                    pos
                            + "  ·  "
                            + (person
                                    ? component(selected.get("status"))
                                    : component(selected.get("label"))),
                    x + 21,
                    end + 11,
                    b.w() - 184,
                    MUTED);
            u.button(
                    new Box(split - 160, end, 68, 19),
                    word("center"),
                    false,
                    () -> fit(u, selected));
            u.button(
                    new Box(split - 89, end, 89, 19),
                    word(person ? "dossier" : "siteCard"),
                    false,
                    () -> {
                        if (person) u.resident(str(selected, "id"));
                        else u.building(selected.get("id").getAsLong());
                    });
        } else {
            String live =
                    person
                            ? word(yes(selected, "present") ? "position" : "lastPosition")
                            : word("entry");
            String status = live + "  " + pos;
            if (person && selected.has("targetX"))
                status +=
                        "  →  "
                                + n(selected, "targetX")
                                + ", "
                                + n(selected, "targetY")
                                + ", "
                                + n(selected, "targetZ");
            if (person && screen.ticks < screen.noRouteUntil) status = t("no_route").getString();
            u.text(
                    status,
                    x,
                    end + 1,
                    b.w(),
                    screen.ticks < screen.noRouteUntil && person ? GOLD : MUTED);
            int w = person ? (b.w() - 8) / 4 : (b.w() - 4) / 2;
            u.button(new Box(x, end + 14, w, 17), word("center"), false, () -> fit(u, selected));
            u.button(
                    new Box(x + w + 4, end + 14, person ? b.w() - 2 * w - 8 : w, 17),
                    t(person ? "show_route" : "show_zone").getString(),
                    false,
                    person
                            ? screen::requestRoute
                            : () ->
                                    u.send(
                                            "show_zone",
                                            new UUID(0, 0),
                                            selected.get("id").getAsLong()));
            if (person) {
                var world = new Box(b.right() - w, end + 14, w, 17);
                u.button(world, word("worldRoute"), false, () -> screen.requestRoute(true));
                u.tip(world, word("worldRouteHint"));
            }
        }
    }

    private boolean inside(JsonObject person, String x, String z) {
        return viewport.inset(12).has(sx(n(person, x) + .5), sz(n(person, z) + .5));
    }

    private void paint(BookUi u, JsonObject selected, boolean mini) {
        new BookMapLayers(this, viewport, levels, structure, selectable).paint(u, selected, mini);
    }

    void selectPerson(BookUi u, String id) {
        if (screen.tab == 2) u.resident(id);
        else {
            screen.selectResident(id);
            screen.residents.reveal = true;
            fitted = true;
            tracking = false;
        }
    }

    void selectFloor(int y) {
        if (!levels.isEmpty()) mapFloor = nearestFloor(y);
    }

    boolean showsClaims() {
        return showClaims;
    }

    /** Enable the layer for a link from the watch report, without changing saved preferences. */
    void revealWatch() {
        showWatch = true;
    }

    boolean showsWatch() {
        return showWatch;
    }

    boolean showsPeople() {
        return showPeople;
    }

    boolean showsBuildings() {
        return showBuildings;
    }

    boolean order(double x, double y, boolean district) {
        return showWatch
                && viewport != null
                && viewport.has(x, y)
                && BookWatch.point(
                        screen,
                        (int) Math.floor(wx(x)),
                        (int) Math.floor(wz(y)),
                        mapFloor,
                        district);
    }

    void selectSite(long id) {
        screen.selectBuilding(id);
        screen.residents.reveal = true;
        if (screen.tab == 1) {
            fitted = false;
            tracking = false;
        }
    }

    boolean press(double x, double y) {
        if (viewport == null || !viewport.has(x, y) || screen.tab == 0) return false;
        int a = (int) Math.floor(wx(x)), b = (int) Math.floor(wz(y));
        List<JsonObject> under =
                selectable.stream()
                        .filter(
                                place ->
                                        outlines(place).stream()
                                                .anyMatch(
                                                        r ->
                                                                a >= r[0] && b >= r[1] && a <= r[2]
                                                                        && b <= r[3]))
                        .toList();
        if (under.size() == 1) selectSite(under.getFirst().get("id").getAsLong());
        else if (under.size() > 1) {
            var choices =
                    under.stream()
                            .map(
                                    place ->
                                            new VillageChoiceScreen.Choice(
                                                    Component.literal(screen.buildingName(place)),
                                                    () -> selectSite(place.get("id").getAsLong())))
                            .toList();
            minecraft.setScreen(new VillageChoiceScreen(screen, t("select_building"), choices));
        } else dragging = true;
        return true;
    }

    boolean drag(double dx, double dy) {
        if (!dragging) return false;
        centerX -= dx / zoom;
        centerZ -= dy / zoom;
        fitted = true;
        tracking = false;
        return true;
    }

    void release() {
        dragging = false;
    }

    boolean wheel(double x, double y, double delta) {
        if (viewport == null || !viewport.has(x, y) || screen.tab == 0) return false;
        zoom(Math.pow(1.2, delta), wx(x), wz(y));
        return true;
    }

    private void zoom(double ratio, double x, double z) {
        double next = Math.clamp(zoom * ratio, .025, 12);
        centerX = x + (centerX - x) * zoom / next;
        centerZ = z + (centerZ - z) * zoom / next;
        zoom = next;
        fitted = true;
        tracking = false;
    }

    private java.nio.file.Path layersFile() {
        return minecraft.gameDirectory.toPath().resolve("config/townsfolk-map.properties");
    }

    private void loadLayers() {
        var props = new Properties();
        try (var in = java.nio.file.Files.newInputStream(layersFile())) {
            props.load(in);
        } catch (java.io.IOException missing) {
            return;
        }
        showClaims = Boolean.parseBoolean(props.getProperty("territory", "false"));
        showBuildings = Boolean.parseBoolean(props.getProperty("buildings", "true"));
        showPeople = Boolean.parseBoolean(props.getProperty("residents", "true"));
        showWatch = Boolean.parseBoolean(props.getProperty("watch", "false"));
        showPaths = Boolean.parseBoolean(props.getProperty("paths", "true"));
    }

    private void saveLayers() {
        var file = layersFile();
        var props = new Properties();
        props.setProperty("territory", Boolean.toString(showClaims));
        props.setProperty("buildings", Boolean.toString(showBuildings));
        props.setProperty("residents", Boolean.toString(showPeople));
        props.setProperty("watch", Boolean.toString(showWatch));
        props.setProperty("paths", Boolean.toString(showPaths));
        try {
            java.nio.file.Files.createDirectories(file.getParent());
            try (var out = java.nio.file.Files.newOutputStream(file)) {
                props.store(out, null);
            }
        } catch (java.io.IOException failure) {
            com.eli.townsfolk.Townsfolk.LOGGER.warn("Could not save Townsfolk map layers", failure);
        }
    }

    void request() {
        if (viewport == null || minecraft.getConnection() == null) return;
        int tx = (int) Math.floor(centerX / 32), tz = (int) Math.floor(centerZ / 32);
        for (int r = 0; r <= 8; r++)
            for (int x = tx - r; x <= tx + r; x++)
                for (int z = tz - r; z <= tz + r; z++) {
                    if (Math.max(Math.abs(x - tx), Math.abs(z - tz)) != r
                            || sx((x + 1) * 32) < left
                            || sx(x * 32) > split
                            || sz((z + 1) * 32) < top
                            || sz(z * 32) > bottom) continue;
                    var key = new TerrainCache.Key(village, x, z);
                    if (screen.ticks - terrainRequests.getOrDefault(key, -10000) < 400) continue;
                    terrainRequests.put(key, screen.ticks);
                    PacketDistributor.sendToServer(
                            new com.eli.townsfolk.network.book.VillageTerrainRequest(
                                    village, x, z, screen.tab == BookSafety.TAB && zoom >= 2));
                    return;
                }
    }

    void terrain(GuiGraphics g) {
        for (var e : TerrainCache.tiles.entrySet())
            if (e.getKey().village().equals(village)) {
                int x = e.getKey().x() * 32, z = e.getKey().z() * 32;
                if (sx(x + 32) < left || sx(x) > split || sz(z + 32) < top || sz(z) > bottom)
                    continue;
                int side = e.getValue().length == 1024 ? 32 : 16, step = 32 / side;
                int stride = step == 1 && zoom < 1 ? 2 : 1;
                for (int i = 0; i < side * side; i += stride) {
                    if (stride == 2 && (i / side) % 2 == 1) continue;
                    int c = e.getValue()[i];
                    if (c == 0) continue;
                    int wx = x + i % side * step, wz = z + i / side * step;
                    int a = sx(wx), b = sz(wz);
                    if (a > split
                            || b > bottom
                            || sx(wx + step * stride) < left
                            || sz(wz + step * stride) < top) continue;
                    g.fill(
                            a,
                            b,
                            Math.max(a + 1, sx(wx + step * stride)),
                            Math.max(b + 1, sz(wz + step * stride)),
                            c);
                }
            }
    }

    int sx(double x) {
        return (int) Math.round((left + split) / 2.0 + (x - centerX) * zoom);
    }

    int sz(double z) {
        return (int) Math.round((top + bottom) / 2.0 + (z - centerZ) * zoom);
    }

    private Component floorLabel() {
        return mapFloor == null ? t("all_floors") : t("floor", mapFloor);
    }

    private void cycleFloor() {
        var floors = new TreeSet<Integer>();
        for (JsonObject building : rows("buildings"))
            if (building.has("areas"))
                for (JsonElement raw : building.getAsJsonArray("areas")) {
                    JsonArray area = raw.getAsJsonArray();
                    floors.add(Math.min(area.get(1).getAsInt() + 1, area.get(4).getAsInt()));
                }
        mapFloor =
                floors.isEmpty()
                        ? null
                        : mapFloor == null ? floors.first() : floors.higher(mapFloor);
    }

    List<int[]> outlines(JsonObject building) {
        if (mapFloor != null
                && building.has("parent")
                && levels.size() > 1
                && n(building, "storey") != levels.indexOf(mapFloor) + 1
                && array(building, "areas").size() == 1) return List.of();
        if (!building.has("areas"))
            return List.of(
                    new int[] {
                        n(building, "x0"), n(building, "z0"), n(building, "x1"), n(building, "z1")
                    });
        List<int[]> visible = new ArrayList<>();
        for (JsonElement raw : building.getAsJsonArray("areas")) {
            JsonArray a = raw.getAsJsonArray();
            if (mapFloor == null
                    || mapFloor >= a.get(1).getAsInt() - 1 && mapFloor <= a.get(4).getAsInt())
                visible.add(
                        new int[] {
                            a.get(0).getAsInt(),
                            a.get(2).getAsInt(),
                            a.get(3).getAsInt(),
                            a.get(5).getAsInt()
                        });
        }
        return visible;
    }

    double wx(double x) {
        return centerX + (x - (left + split) / 2.0) / zoom;
    }

    double wz(double z) {
        return centerZ + (z - (top + bottom) / 2.0) / zoom;
    }
}
