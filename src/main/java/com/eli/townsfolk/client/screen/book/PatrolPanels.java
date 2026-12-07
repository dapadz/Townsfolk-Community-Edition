package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookPatrol.label;
import static com.eli.townsfolk.client.screen.book.BookUi.*;
import static com.eli.townsfolk.network.book.PatrolEdit.Operation.*;

import com.eli.townsfolk.village.security.PatrolRoutes;
import com.eli.townsfolk.village.security.WatchOrders;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Locale;

/** Clipped route and stop lists with fixed action bars, even at the smallest book scale. */
final class PatrolPanels {
    private final BookPatrol editor;
    boolean reveal;

    PatrolPanels(BookPatrol editor) {
        this.editor = editor;
    }

    void routes(BookUi u, Box b, List<JsonObject> rows) {
        var box = BookSafety.card(u, b, label("routes"), "", Integer.toString(rows.size()), null);
        int h = Math.clamp(box.h() / 6, 30, 44);
        var list = new Box(box.x(), box.y(), box.w(), box.h() - 49);
        var draft = editor.draft;
        boolean personal = draft.id() == 0;
        int y = list.y() - u.scroll("patrolRoutes", list, h * (rows.size() + (personal ? 1 : 0)));
        u.clip(list);
        if (personal) {
            route(u, list, y, h, draft, true);
            y += h;
        }
        for (var row : rows) {
            boolean current = draft.id() == n(row, "id");
            if (y + h > list.y() && y < list.bottom()) {
                route(u, list, y, h, current ? draft : PatrolDraft.from(row), current);
                if (current && editor.dirty() && !editor.locked()) {
                    var target = new Box(list.x(), y, list.w() - 4, h - 2).intersect(list);
                    if (target.h() > 0)
                        u.screen.controls.control(
                                target, draft.name(), () -> editor.choose(PatrolDraft.from(row)));
                }
            }
            y += h;
        }
        u.unclip();
        boolean edit = editor.canEdit();
        int half = (box.w() - 4) / 2;
        u.button(
                new Box(box.x(), box.bottom() - 44, half, 18),
                label("rename"),
                false,
                edit ? () -> editor.name(false) : null);
        u.button(
                new Box(box.x() + half + 4, box.bottom() - 44, box.w() - half - 4, 18),
                label("delete"),
                false,
                edit && !personal ? editor::delete : null);
        u.button(
                new Box(box.x(), box.bottom() - 21, box.w(), 21),
                label("create"),
                false,
                edit && rows.size() < PatrolRoutes.CAPACITY ? () -> editor.name(true) : null);
    }

    private void route(BookUi u, Box list, int y, int h, PatrolDraft route, boolean active) {
        var line = new Box(list.x(), y, list.w() - 4, h - 2);
        var visible = line.intersect(list);
        if (visible.h() <= 0) return;
        u.fill(line, active ? SELECT : u.hover(line) ? HOVER : DARK);
        if (active) u.fill(new Box(list.x(), y, 2, line.h()), CYAN);
        int x = list.x() + 25, top = y + (line.h() - 21) / 2;
        u.item(
                route.id() == 0
                        ? "minecraft:writable_book"
                        : route.points().size() == 1 ? "minecraft:shield" : "minecraft:map",
                list.x() + 5,
                y + (line.h() - 16) / 2,
                16);
        u.text(route.name(), x, top, line.right() - x - 3, active ? CYAN : INK);
        String shift = BookWatch.labelFor("shift." + route.shift().name().toLowerCase(Locale.ROOT));
        String count = route.id() == 0 ? label("draft") : Integer.toString(route.points().size());
        u.text(count + " · " + shift, x, top + 12, line.right() - x - 3, MUTED);
        if (!active && !editor.locked())
            u.screen.controls.control(visible, route.name(), () -> editor.choose(route));
    }

    void points(BookUi u, Box b) {
        var route = editor.draft;
        var points = route.points();
        int count = points.size();
        var box =
                BookSafety.card(u, b, label("stops"), "", count + " / " + WatchOrders.LIMIT, null);
        int x = box.x(), w = box.w(), y = box.y(), half = (w - 4) / 2;
        boolean edit = editor.canEdit();
        u.text(label("shift"), x, y + 5, half - 2, MUTED);
        u.button(
                new Box(x + half, y, w - half, 18),
                BookWatch.labelFor("shift." + route.shift().name().toLowerCase(Locale.ROOT)),
                false,
                edit ? editor::shift : null);
        Box list = new Box(x, y + 21, w, box.h() - 94);
        int h = Math.clamp(list.h() / 6, 18, 29);
        if (reveal) {
            u.screen.setScroll("patrolStops", Math.max(0, editor.point * h - (list.h() - h) / 2));
            reveal = false;
        }
        y = list.y() - u.scroll("patrolStops", list, count * h);
        u.clip(list);
        if (points.isEmpty()) u.center(label("noPoints"), list, MUTED);
        for (int i = 0; i < count; i++, y += h) {
            if (y + h <= list.y() || y >= list.bottom()) continue;
            int k = i;
            var p = points.get(i);
            boolean selected = i == editor.point;
            var row = new Box(x, y, w - 4, h - 1);
            u.fill(row, selected ? SELECT : u.hover(row) ? HOVER : DARK);
            var index = new Box(x + 3, y + (h - 14) / 2, 15, 13);
            u.fill(index, editor.failed == i ? RED : selected ? CYAN : GOLD);
            u.center(Integer.toString(i + 1), index, DARK);
            int tools = row.right() - 52;
            var target = new Box(x, y, tools - x - 1, h - 1);
            u.text(p.getX() + ", " + p.getZ(), x + 23, y + (h - 9) / 2, target.w() - 24, INK);
            u.tip(target, p.toShortString());
            u.screen.controls.control(
                    target.intersect(list), p.toShortString(), () -> editor.center(k));
            var up = new Box(tools, y + (h - 16) / 2, 16, 15);
            var down = new Box(tools + 17, up.y(), 16, 15);
            var remove = new Box(tools + 34, up.y(), 16, 15);
            u.button(up, "↑", false, edit && i > 0 ? () -> editor.order(k, -1) : null);
            u.button(down, "↓", false, edit && i + 1 < count ? () -> editor.order(k, 1) : null);
            u.button(remove, "×", false, edit ? () -> editor.order(k, 0) : null);
            u.tip(remove, label("removePoint", k + 1));
        }
        u.unclip();
        y = box.bottom() - 68;
        u.button(
                new Box(x, y, half, 19),
                editor.adding() ? tr("gui.cancel") : label("add"),
                editor.adding(),
                edit && count < WatchOrders.LIMIT ? editor::add : null);
        u.button(
                new Box(x + half + 4, y, w - half - 4, 19),
                editor.moving() ? tr("gui.cancel") : label("move"),
                editor.moving(),
                edit && count > 0 ? editor::move : null);
        y += 23;
        var undo = new Box(x, y, 29, 19);
        var redo = new Box(x + 32, y, 29, 19);
        u.button(undo, "←", false, editor.canUndo() ? () -> editor.history(true) : null);
        u.button(redo, "→", false, editor.canRedo() ? () -> editor.history(false) : null);
        u.tip(undo, label("undo"));
        u.tip(redo, label("redo"));
        u.button(
                new Box(x + 66, y, w - 66, 19),
                label("check"),
                false,
                count > 0 && !editor.locked() ? () -> editor.send(CHECK) : null);
        var save = new Box(x, y + 23, w, 22);
        u.button(
                save,
                label("save"),
                edit && count > 0,
                edit && count > 0 ? () -> editor.send(SAVE) : null);
        u.tip(save, label("saveHelp"));
    }
}
