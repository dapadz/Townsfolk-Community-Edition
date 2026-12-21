package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookPatrol.label;
import static com.eli.townsfolk.client.screen.book.BookUi.*;

import java.util.ArrayList;
import net.minecraft.core.BlockPos;

/** Map camera, drag gestures and terrain projection for the patrol editor. */
final class PatrolMap {
    private final BookMap map = new BookMap();
    private final BookPatrol editor;
    private Box viewport;
    private int requested = -1;
    private boolean labels = true, down, dragging;
    private int held = -1;
    private double lastX, lastY;
    private int floor;

    PatrolMap(BookPatrol editor) {
        this.editor = editor;
    }

    void fit() {
        map.fitNext();
        down = dragging = false;
        held = -1;
    }

    void reveal(BlockPos p) {
        if (viewport != null && !viewport.inset(12).has(x(p), z(p))) map.pin(p.getX(), p.getZ());
    }

    private int x(BlockPos pos) {
        return map.sx(pos.getX() + .5);
    }

    private int z(BlockPos pos) {
        return map.sz(pos.getZ() + .5);
    }

    private Box pin(BlockPos p) {
        return new Box(x(p) - 7, z(p) - 7, 15, 15);
    }

    private BlockPos position(double x, double y) {
        return BlockPos.containing(map.wx(x), floor, map.wz(y));
    }

    private void zoom(double steps) {
        map.wheel(viewport.x() + viewport.w() / 2d, viewport.y() + viewport.h() / 2d, steps);
    }

    void draw(BookUi u, Box area, String status, int color) {
        var points = editor.draft.points();
        var box =
                BookSafety.card(
                        u,
                        area,
                        editor.draft.name() + (editor.dirty() ? " *" : ""),
                        "filled_map",
                        editor.length() > 0 ? label("distance", editor.length()) : "",
                        null);
        int y = box.bottom() - 18;
        viewport = new Box(box.x(), box.y(), box.w(), box.h() - 22);
        floor =
                points.isEmpty()
                        ? n(u.data, "hallY")
                        : points.get(Math.clamp(editor.point, 0, points.size() - 1)).getY();
        u.fill(viewport, 0xff274342);
        u.clip(viewport);
        map.patrolView(u, viewport, points);
        if (u.screen.ticks - requested >= 2) {
            requested = u.screen.ticks;
            map.request();
        }
        buildings(u);
        int target = editor.point;
        // A return leg can share the entire outward street. Always draw the selected leg last.
        int selected = points.isEmpty() ? -1 : Math.floorMod(target - 1, points.size());
        for (int i = 0; i < editor.legs.size(); i++) if (i != selected) leg(u, i, false);
        if (selected >= 0 && selected < editor.legs.size()) leg(u, selected, true);
        int hover = dragging ? held : nearest(u.mx, u.my);
        for (int i = 0; i < points.size(); i++)
            if (i != target && i != hover) drawPoint(u, i, false);
        if (!points.isEmpty() && target != hover) drawPoint(u, target, false);
        if (hover >= 0) drawPoint(u, hover, true);
        if (u.hover(viewport) && editor.placing() && !dragging) {
            u.fill(new Box(u.mx - 6, u.my, 13, 1), CYAN);
            u.fill(new Box(u.mx, u.my - 6, 1, 13), CYAN);
        }
        if (!status.isBlank()) {
            var hint =
                    new Box(
                            viewport.x() + 4,
                            viewport.bottom() - 20,
                            Math.min(viewport.w() - 8, u.font.width(status) + 12),
                            16);
            u.fill(hint, 0xe3071d23);
            u.center(status, hint, color);
            u.tip(hint, status);
        }
        u.unclip();
        int tool = box.right() - 19;
        u.button(new Box(tool, y, 19, 18), "+", false, () -> zoom(1.7));
        u.button(new Box(tool - 21, y, 19, 18), "−", false, () -> zoom(-1.7));
        u.button(new Box(tool - 67, y, 44, 18), label("fit"), false, this::fit);
        u.button(new Box(tool - 126, y, 57, 18), label("labels"), labels, () -> labels = !labels);
        var key = new Box(box.x(), y, box.w() - 151, 18);
        String legend = label("legend");
        if (u.hover(viewport))
            legend = position(u.mx, u.my).getX() + "  /  " + position(u.mx, u.my).getZ();
        u.text(legend, key.x() + 1, y + 5, key.w() - 1, MUTED);
        u.tip(key, label("mapHelp"));
    }

    private void leg(BookUi u, int index, boolean selected) {
        var leg = editor.legs.get(index);
        for (int j = 1; j < leg.size(); j++) segment(u, leg.get(j - 1), leg.get(j), selected);
    }

    /** At low zoom the pins overlap. Highlight and drag the same, closest centre. */
    private int nearest(double mouseX, double mouseY) {
        if (!viewport.has(mouseX, mouseY)) return -1;
        double distance = Double.POSITIVE_INFINITY;
        int closest = -1;
        var points = editor.draft.points();
        for (int i = 0; i < points.size(); i++) {
            var p = points.get(i);
            if (!viewport.has(x(p), z(p)) || !pin(p).has(mouseX, mouseY)) continue;
            double d = Math.hypot(mouseX - x(p), mouseY - z(p));
            if (d < distance || d == distance && i == editor.point) {
                distance = d;
                closest = i;
            }
        }
        return closest;
    }

    private void drawPoint(BookUi u, int i, boolean hover) {
        var p = editor.draft.points().get(i);
        var mark = held == i && dragging ? new Box(u.mx - 7, u.my - 7, 15, 15) : pin(p);
        if (!viewport.has(mark.x() + 7, mark.y() + 7)) return;
        int accent = editor.failed == i ? RED : editor.point == i ? CYAN : GOLD;
        boolean bright = editor.point == i || hover;
        u.fill(mark, accent);
        if (!bright) u.fill(mark.inset(1), DARK);
        u.center(Integer.toString(i + 1), mark, bright ? DARK : accent);
        if (hover) u.tip(mark, BookWatch.labelFor("point", i + 1) + " · " + p.toShortString());
    }

    private void buildings(BookUi u) {
        var badges = new ArrayList<Box>();
        for (var site : u.rows("buildings")) {
            if (site.has("parent")) continue;
            int x = map.sx((n(site, "x0") + n(site, "x1") + 1) / 2d);
            int y = map.sz((n(site, "z0") + n(site, "z1") + 1) / 2d);
            for (var area : map.outlines(site)) {
                int a = map.sx(area[0]),
                        b = map.sz(area[1]),
                        w = map.sx(area[2] + 1) - a,
                        h = map.sz(area[3] + 1) - b;
                if (w < 2
                        || h < 2
                        || a > viewport.right()
                        || b > viewport.bottom()
                        || a + w < viewport.x()
                        || b + h < viewport.y()) continue;
                u.fill(new Box(a, b, w, h), 0x36302a1d);
                u.g.renderOutline(a, b, w, h, 0x990c2022);
            }
            if (!labels || !viewport.inset(9).has(x, y)) continue;
            String name = BookUi.label(site);
            int w = Math.min(91, u.font.width(name) + 22);
            if (map.view().zoom() < 2.8) w = 18;
            Box marker = new Box(x - w / 2, y - 9, w, 17);
            if (badges.stream()
                    .anyMatch(
                            old -> {
                                var r = old.intersect(marker);
                                return r.w() > 0 && r.h() > 0;
                            })) continue;
            badges.add(marker);
            u.fill(marker, 0xd8092228);
            u.emblem(site, marker.x() + 1, marker.y() + 1, 15);
            if (w > 18) u.text(name, marker.x() + 18, marker.y() + 5, w - 20, INK);
            u.tip(marker, name);
        }
    }

    /** Only contiguous positions returned by the server can produce a stroke. */
    private void segment(BookUi u, BlockPos from, BlockPos to, boolean selected) {
        int a = x(from), b = z(from), c = x(to), d = z(to), dx = c - a, dz = d - b;
        int n = Math.max(Math.abs(dx), Math.abs(dz));
        if (n == 0 || n > 16) return;
        for (int i = 0; i < n; i++) {
            int px = a + dx * i / n, py = b + dz * i / n;
            if (!viewport.has(px, py)) continue;
            if (!selected && Math.floorMod(px + py, 6) > 3) continue;
            u.fill(new Box(px - 1, py - 1, 3, 3), 0x99121d21);
            u.fill(new Box(px, py, 2, 2), selected ? CYAN : GOLD);
        }
    }

    boolean click(double x, double y, int button) {
        if (viewport == null || !viewport.has(x, y)) return false;
        if (button == 1) {
            editor.cancel();
            return true;
        }
        if (button != 0) return false;
        held = nearest(x, y);
        dragging = false;
        if (held >= 0) editor.select(held);
        if (held < 0 && editor.placing()) {
            editor.place(position(x, y), -1);
            return true;
        }
        down = true;
        lastX = x;
        lastY = y;
        if (held < 0) map.press(x, y);
        return true;
    }

    boolean drag(double x, double y, int button) {
        if (!down || button != 0) return false;
        if (!dragging && Math.hypot(x - lastX, y - lastY) < 3) return true;
        dragging = true;
        if (held < 0) map.drag(x - lastX, y - lastY);
        lastX = x;
        lastY = y;
        return true;
    }

    boolean release(double x, double y, int button) {
        if (!down || button != 0) return false;
        if (dragging && held >= 0 && viewport.has(x, y)) editor.place(position(x, y), held);
        map.release();
        down = dragging = false;
        held = -1;
        return true;
    }

    boolean scroll(double x, double y, double delta) {
        return map.wheel(x, y, delta);
    }
}
