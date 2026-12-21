package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;

/** Draws one ledger map frame. The parent owns navigation, selection and persistent toggles. */
final class BookMapLayers {
    private final BookMap map;
    private final Box viewport;
    private final List<Integer> levels;
    private final JsonObject structure;
    private final List<JsonObject> selectable;
    private final int left, top, split, bottom;
    private final Integer mapFloor;
    private final double zoom;

    BookMapLayers(
            BookMap map,
            Box viewport,
            List<Integer> levels,
            JsonObject structure,
            List<JsonObject> selectable) {
        this.map = map;
        this.viewport = viewport;
        this.levels = levels;
        this.structure = structure;
        this.selectable = selectable;
        left = viewport.x();
        top = viewport.y();
        split = viewport.right();
        bottom = viewport.bottom();
        var view = map.view();
        mapFloor = view.floor();
        zoom = view.zoom();
    }

    void paint(BookUi u, JsonObject selected, boolean mini) {
        var g = u.g;
        boolean full = u.screen.tab == 1,
                people = full && map.showsPeople(),
                sites = mini || !full || map.showsBuildings();
        boolean person = selected != null && selected.has("profession");
        selectable.clear();
        u.fill(viewport, 0xff253b40);
        u.clip(viewport);
        map.terrain(g);
        boolean safety = mini && u.screen.tab == BookSafety.TAB;
        if ((full && map.showsWatch() && !mini || safety) && u.data.has("security")) security(u);
        if (full && map.showsClaims()) {
            int hx = n(u.data, "hallX"), hz = n(u.data, "hallZ");
            claim(g, hx, hz, hx, hz, 96, 0x453cbf80);
            for (JsonElement raw : array(u.data, "claims")) {
                JsonArray a = raw.getAsJsonArray();
                claim(
                        g,
                        a.get(0).getAsInt(),
                        a.get(1).getAsInt(),
                        a.get(2).getAsInt(),
                        a.get(3).getAsInt(),
                        64,
                        0x303cbf80);
            }
        }
        JsonObject chosen = null;
        if (sites)
            for (var place : u.rows("buildings")) {
                boolean active =
                        !person && selected != null && str(place, "id").equals(str(selected, "id"));
                if (place.has("parent")
                        && (mini
                                || !str(place, "parent").equals(str(structure, "id"))
                                || mapFloor == null && levels.size() > 1)) continue;
                if (full
                        && !active
                        && !place.has("parent")
                        && !u.screen.residents.matches(u, place)) continue;
                if (active) chosen = place;
                else site(u, place, false, mini);
            }
        if (chosen != null) site(u, chosen, true, mini);
        boolean mark = person && (!full || map.showsPeople()) && map.visible(n(selected, "y"));
        if (person && (!full || map.showsPaths())) {
            // A dark continuous underlay keeps the pale dashes readable on sand and paths.
            for (boolean outline : new boolean[] {true, false}) {
                int a = map.sx(n(selected, "x") + .5),
                        b = map.sz(n(selected, "z") + .5),
                        offset = 0;
                int height = n(selected, "y");
                for (JsonElement raw : array(selected, "path")) {
                    var pt = raw.getAsJsonArray();
                    int x = map.sx(pt.get(0).getAsInt() + .5),
                            z = map.sz(pt.get(1).getAsInt() + .5);
                    int next = pt.size() > 2 ? pt.get(2).getAsInt() : height;
                    if (map.visible(height) && map.visible(next))
                        offset += drawPath(g, a, b, x, z, outline, offset);
                    else if (!outline && map.visible(height) != map.visible(next)) {
                        int tx = map.visible(height) ? a : x, tz = map.visible(height) ? b : z;
                        if (viewport.has(tx, tz)) {
                            var step = new Box(tx - 6, tz - 6, 13, 13);
                            int dest = map.visible(height) ? next : height;
                            u.fill(step, DARK);
                            u.center(
                                    dest > (map.visible(height) ? height : next) ? "↑" : "↓",
                                    step,
                                    CYAN);
                            if (!levels.isEmpty()) u.hit(step, () -> map.selectFloor(dest));
                        }
                    }
                    height = next;
                    a = x;
                    b = z;
                }
            }
            if (selected.has("targetX") && map.visible(n(selected, "targetY")))
                flag(
                        u,
                        n(selected, "targetX"),
                        n(selected, "targetZ"),
                        "minecraft:target",
                        word("destination"),
                        GOLD);
        }
        if (people || mini && !safety)
            for (var p : u.rows("residents")) {
                if (mark && str(p, "id").equals(str(selected, "id"))) continue;
                if (!map.visible(n(p, "y")) || full && !u.screen.residents.matches(u, p)) continue;
                portrait(u, p, false, mini, false);
            }
        if (full && map.showsWatch() && !mini || safety) {
            if (person && selected.has("watchRole")) patrol(u, selected);
            for (var raw : array(u.root, "cases")) {
                var incident = raw.getAsJsonObject();
                if (!map.visible(n(incident, "y"))) continue;
                if (!Set.of("wanted", "review", "wait_cell", "investigating")
                        .contains(str(incident, "stateId"))) continue;
                flag(
                        u,
                        n(incident, "x"),
                        n(incident, "z"),
                        "minecraft:red_banner",
                        word(
                                "crimeScene",
                                component(incident.get("crime")),
                                yes(incident, "hidden")
                                        ? tr("village.law.unknown")
                                        : str(incident, "name")),
                        RED);
            }
            if (safety || map.showsPeople())
                for (var guard : u.rows("residents")) {
                    if (!yes(guard, "onWatch")
                            || !safety && !u.screen.residents.matches(u, guard)
                            || !map.visible(n(guard, "y"))) continue;
                    flag(
                            u,
                            n(guard, "x"),
                            n(guard, "z"),
                            "minecraft:shield",
                            word("onPatrol", str(guard, "name")),
                            CYAN);
                }
        }
        if (mark) {
            if (!full)
                for (var p : BookResidents.kin(u, selected))
                    if (map.visible(n(p, "y"))) portrait(u, p, false, false, true);
            if (selected.has("bedX") && map.visible(n(selected, "bedY")))
                flag(
                        u,
                        n(selected, "bedX"),
                        n(selected, "bedZ"),
                        "minecraft:blue_bed",
                        word("bed"),
                        0xff9ccfff);
            var job = map.work(u, selected);
            if (job != null && map.visible(n(job, "doorY")))
                flag(
                        u,
                        (n(job, "x0") + n(job, "x1")) / 2,
                        (n(job, "z0") + n(job, "z1")) / 2,
                        selected.has("school") ? "minecraft:book" : "minecraft:iron_pickaxe",
                        label(job),
                        GOLD);
            portrait(u, selected, true, false, false);
        }
        if (!mini) {
            u.fill(new Box(left + 4, top + 4, 23, 14), 0xcf102128);
            u.text("N ↑", left + 8, top + 7, 20, INK);
        }
        u.unclip();
    }

    /** The colours represent footsteps and sightings during the last game day. */
    private void security(BookUi u) {
        Set<Long> visited = new HashSet<>();
        for (var raw : array(u.data, "security")) {
            var cell = raw.getAsJsonArray();
            int x = cell.get(0).getAsInt(),
                    z = cell.get(1).getAsInt(),
                    kind = cell.get(2).getAsInt();
            if (kind == 2) {
                flag(u, x, z, "minecraft:bell", BookWatch.labelFor("alarm"), RED);
                continue;
            }
            if (kind == 0) visited.add(net.minecraft.core.BlockPos.asLong(x, 0, z));
            int a = map.sx(x - 4), b = map.sz(z - 4), c = map.sx(x + 4), d = map.sz(z + 4);
            if (c < left || a >= split || d < top || b >= bottom) continue;
            Box area = new Box(a, b, Math.max(1, c - a), Math.max(1, d - b));
            u.fill(area, kind == 0 ? 0x503ccd99 : 0x99de5249);
            u.tip(area, BookWatch.labelFor(kind == 0 ? "covered" : "risk"));
        }
        for (var site : u.rows("buildings")) {
            if (site.has("parent") || !map.visible(n(site, "doorY"))) continue;
            int x = n(site, "doorX"), z = n(site, "doorZ");
            if (!viewport.has(map.sx(x), map.sz(z))) continue;
            int cx = (x & ~7) + 4, cz = (z & ~7) + 4;
            boolean covered = false;
            for (int i = -8; i <= 8 && !covered; i += 8)
                for (int j = -8; j <= 8; j += 8)
                    if (visited.contains(net.minecraft.core.BlockPos.asLong(cx + i, 0, cz + j))) {
                        covered = true;
                        break;
                    }
            if (!covered) {
                var marker = new Box(map.sx(x) - 4, map.sz(z) - 5, 9, 11);
                u.fill(marker, DARK);
                u.center("!", marker, GOLD);
                u.tip(marker, BookWatch.labelFor("gap"));
            }
        }
    }

    private void patrol(BookUi u, JsonObject guard) {
        if (guard.has("watchFocus")) {
            var at = array(guard, "watchFocus");
            int x = at.get(0).getAsInt(), z = at.get(2).getAsInt();
            claim(u.g, x, z, x, z, 18, 0x55ffe58e);
            flag(u, x, z, "minecraft:shield", BookWatch.labelFor("district"), GOLD);
        }
        var points = array(guard, "watchPoints");
        for (int i = 0; i < points.size(); ++i) {
            var point = points.get(i).getAsJsonArray();
            int x = point.get(0).getAsInt(), z = point.get(2).getAsInt();
            int a = map.sx(x + .5), b = map.sz(z + .5);
            if (!viewport.has(a, b)) continue;
            var mark = new Box(a - 8, b - 6, 16, 13);
            boolean blocked = (n(guard, "watchBlocked") & (1 << i)) != 0;
            u.fill(mark, blocked ? RED : n(guard, "watchPoint") == i + 1 ? CYAN : GOLD);
            u.center(Integer.toString(i + 1), mark, DARK);
            u.tip(
                    mark,
                    BookWatch.labelFor("point", i + 1)
                            + " · "
                            + x
                            + ", "
                            + point.get(1).getAsInt()
                            + ", "
                            + z);
        }
    }

    private void site(BookUi u, JsonObject b, boolean selected, boolean mini) {
        List<int[]> outlines = map.outlines(b);
        if (outlines.isEmpty()) return;
        boolean cutaway =
                !mini
                        && "apartment_block".equals(str(b, "type"))
                        && str(b, "id").equals(str(structure, "id"))
                        && (mapFloor != null || levels.size() == 1);
        if (!cutaway && !mini && u.screen.tab != 2) selectable.add(b);
        long id = b.get("id").getAsLong();
        int i = 0;
        for (var area : outlines) {
            int x = map.sx(area[0]),
                    z = map.sz(area[1]),
                    x1 = Math.max(x + 3, map.sx(area[2] + 1)),
                    z1 = Math.max(z + 3, map.sz(area[3] + 1));
            if (x1 < left || x >= split || z1 < top || z >= bottom) continue;
            int colour = n(b, "colour") & 0xffffff;
            if (!cutaway) u.g.fill(x, z, x1, z1, (selected ? 0x66 : 0x30) << 24 | colour);
            border(u.g, x, z, x1, z1, selected ? GOLD : 0xaa000000 | colour);
            if (!mini) u.tip(new Box(x, z, x1 - x, z1 - z), label(b));
            if (i++ > 0 || u.screen.tab == 2 || cutaway) continue;
            int size = mini ? 9 : selected ? 20 : zoom < 1.6 ? 11 : 15;
            Box marker = new Box((x + x1 - size) / 2, (z + z1 - size) / 2, size, size);
            boolean showVenue = map.showsWatch() && !mini && u.screen.tab == 1 && b.has("tavern");
            boolean ready =
                    showVenue
                            && yes(b, "open")
                            && yes(b, "equipped")
                            && n(b, "occupied") < n(b, "places");
            u.fill(marker, selected ? GOLD : showVenue ? (ready ? GREEN : RED) : 0xffbdc8b7);
            u.fill(marker.inset(1), DARK);
            u.emblem(b, marker.x() + 1, marker.y() + 1, size - 2);
            if (!mini) {
                String hint = label(b);
                if (showVenue) {
                    int booked = n(b.getAsJsonObject("tavern"), "banquetGuests");
                    hint +=
                            " · "
                                    + tr(
                                            "village.evening."
                                                    + (yes(b, "open") ? "open" : "closed"),
                                            n(b, "occupied"),
                                            n(b, "places"),
                                            n(b.getAsJsonObject("tavern"), "reputation"));
                    if (booked > 0) hint += " · " + tr("village.evening.booking", booked);
                }
                u.tip(marker, hint);
                u.hit(marker, () -> map.selectSite(id));
            }
        }
        if (!mini && zoom >= 3 && mapFloor != null)
            for (var p : array(b, "fixtures")) {
                var f = p.getAsJsonArray();
                if (!map.visible(f.get(1).getAsInt())) continue;
                int x = map.sx(f.get(0).getAsInt() + .5), z = map.sz(f.get(2).getAsInt() + .5);
                String icon =
                        switch (f.get(3).getAsInt()) {
                            case 0 -> "blue_bed";
                            case 1 -> "lime_dye";
                            case 2 -> "chest";
                            default -> "oak_stairs";
                        };
                u.item("minecraft:" + icon, x - 4, z - 4, 8);
            }
        if (selected || zoom >= 4)
            for (JsonElement raw : array(b, "entrances")) {
                JsonArray entry = raw.getAsJsonArray();
                if (!map.visible(entry.get(1).getAsInt())) continue;
                int x = map.sx(entry.get(0).getAsInt() + .5),
                        z = map.sz(entry.get(2).getAsInt() + .5);
                u.fill(new Box(x - 2, z - 2, 5, 5), DARK);
                u.fill(new Box(x - 1, z - 1, 3, 3), INK);
            }
    }

    private void portrait(BookUi u, JsonObject p, boolean selected, boolean mini, boolean family) {
        int x = map.sx(n(p, "x") + .5), z = map.sz(n(p, "z") + .5);
        int size = mini ? 4 : selected ? 18 : family ? 13 : zoom < 1.8 ? 7 : 11;
        Box b = new Box(x - size / 2, z - size / 2, size, size);
        if (!viewport.has(x, z)) return;
        u.fill(b, selected ? GOLD : family ? CYAN : yes(p, "present") ? LIGHT : 0xff8a9b9e);
        u.fill(b.inset(1), DARK);
        boolean present = yes(p, "present");
        if (size >= 10) u.face(p, b.x() + 1, b.y() + 1, size - 2);
        else if (present) u.fill(b.inset(1), yes(p, "problem") ? RED : INK);
        if (mini) return;
        String name = str(p, "name");
        if (selected) {
            int w = Math.min(u.font.width(name) + 6, viewport.w() / 2);
            Box flag =
                    new Box(
                            Math.clamp(x - w / 2, left + 1, split - w - 1),
                            z < top + 25 ? z + 11 : z - 24,
                            w,
                            13);
            u.fill(flag, LIGHT);
            u.text(name, flag.x() + 3, flag.y() + 3, w - 6, DARK);
        }
        u.tip(b, name + (present ? "" : " · " + word("lastPosition")));
        if (!selected) u.hit(b, () -> map.selectPerson(u, str(p, "id")));
    }

    private void flag(BookUi u, int x, int z, String icon, String hover, int color) {
        int a = map.sx(x + .5), b = map.sz(z + .5);
        if (!viewport.has(a, b)) return;
        var marker = new Box(a - 7, b - 17, 15, 15);
        u.fill(marker, color);
        u.fill(marker.inset(1), DARK);
        u.fill(new Box(a - 1, b - 2, 3, 3), color);
        u.item(icon, marker.x() + 1, marker.y() + 1, 13);
        u.tip(marker, hover + " · " + x + ", " + z);
    }

    private void border(GuiGraphics g, int x0, int y0, int x1, int y1, int colour) {
        if (x1 <= x0) x1 = x0 + 1;
        if (y1 <= y0) y1 = y0 + 1;
        g.fill(x0, y0, x1, y0 + 1, colour);
        g.fill(x0, y1 - 1, x1, y1, colour);
        g.fill(x0, y0, x0 + 1, y1, colour);
        g.fill(x1 - 1, y0, x1, y1, colour);
    }

    private void claim(
            GuiGraphics g, double x0, double z0, double x1, double z1, int radius, int colour) {
        int y0 = Math.max(top, map.sz(z0 - radius)), y1 = Math.min(bottom, map.sz(z1 + radius));
        for (int y = y0; y < y1; y += 2) {
            double z = map.wz(y), dz = Math.max(0, Math.max(z0 - z, z - z1));
            double dx = Math.sqrt(Math.max(0, (double) radius * radius - dz * dz));
            int a = Math.max(left, map.sx(x0 - dx)), b = Math.min(split - 4, map.sx(x1 + dx));
            if (a < b) g.fill(a, y, b, Math.min(y + 2, y1), colour);
        }
    }

    private int drawPath(
            GuiGraphics g, int x1, int z1, int x2, int z2, boolean outline, int offset) {
        int steps = Math.clamp(Math.max(Math.abs(x2 - x1), Math.abs(z2 - z1)), 1, 2048);
        for (int i = 0; i <= steps; i++) {
            int x = x1 + (x2 - x1) * i / steps, z = z1 + (z2 - z1) * i / steps;
            if (x < left || x >= split || z < top || z >= bottom) continue;
            if (outline) g.fill(x - 1, z - 1, x + 3, z + 3, 0xff33313b);
            else if ((offset + i) % 7 < 4) g.fill(x, z, x + 2, z + 2, 0xfffff8dd);
        }
        return steps;
    }
}
