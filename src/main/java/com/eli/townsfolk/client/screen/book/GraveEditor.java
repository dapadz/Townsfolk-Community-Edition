package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.client.VillageDebugOverlay;
import com.eli.townsfolk.village.book.VillageDebugData;
import com.eli.townsfolk.village.culture.GraveSettings;
import com.google.gson.JsonObject;
import java.util.UUID;
import net.minecraft.client.Minecraft;

/**
 * A draft is local until previewed. The pinned preview can be reopened after walking the grounds.
 */
final class GraveEditor {
    private UUID village;
    private long yard;
    private int axis, target, style, gap, aisle, order, mode, allowed;
    private boolean family, entrance, dirty;
    private String confirm = "", feedback = "";
    private UUID requested;
    private GraveSettings original;

    private static String t(String key, Object... values) {
        return tr("village.graves." + key, values);
    }

    private static String parish(String key, Object... values) {
        return tr("village.parish." + key, values);
    }

    private GraveSettings draft() {
        return new GraveSettings(
                axis, target, style, gap, aisle, order, family, entrance, mode, allowed);
    }

    private void set(GraveSettings s) {
        axis = s.axis();
        target = s.target();
        style = s.style();
        gap = s.gap();
        aisle = s.aisle();
        order = s.order();
        family = s.family();
        entrance = s.entrance();
        mode = s.mode();
        allowed = s.allowed();
    }

    private void reset() {
        dirty = false;
        confirm = feedback = "";
        requested = null;
        if (VillageDebugOverlay.gravePreview(village, yard) != null)
            VillageDebugOverlay.gravePreview(village, yard, null);
    }

    private void change(Runnable edit) {
        reset();
        edit.run();
        dirty = true;
    }

    void receive(JsonObject data) {
        if (village == null
                || !village.toString().equals(str(data, "village"))
                || data.get("gravePreview").getAsLong() != yard) return;
        if (data.has("settings")) {
            if (requested == null
                    || !requested.toString().equals(str(data, "settings"))
                    || !requested.equals(draft().packet())) return;
            VillageDebugOverlay.gravePreview(village, yard, data);
            requested = null;
            confirm = feedback = "";
        } else {
            reset();
            if (data.has("done")) {
                feedback = str(data, "done");
                dirty =
                        feedback.equals("refreshed")
                                && !draft().equals(original.withModels(draft()));
                if (!dirty) original = null;
            } else {
                dirty = true;
                feedback = str(data, "error");
            }
        }
    }

    private void button(BookBuildings.Column c, String title, boolean highlight, Runnable action) {
        c.add(21, r -> c.u.button(new Box(r.x(), r.y(), r.w(), 18), title, highlight, action));
    }

    private void option(BookBuildings.Column c, String title, Runnable change) {
        button(c, title, false, () -> change(change));
    }

    private void commit(BookBuildings.Column c, String action, JsonObject report, boolean ready) {
        boolean second = confirm.equals(action);
        button(
                c,
                t(second ? ("confirm_" + action) : action),
                second,
                ready
                        ? () -> {
                            if (!second) confirm = action;
                            else c.u.send(action, UUID.fromString(str(report, "token")), yard);
                        }
                        : null);
    }

    private void options(BookBuildings.Column c, int marks) {
        option(c, parish("axis" + axis), () -> axis = (axis + 1) % (marks == 0 ? 3 : 7));
        if (marks == 0) {
            c.step(parish("limit", target), target, 1, 64, value -> change(() -> target = value));
            c.step(
                    t("gap", gap == 0 ? t("auto") : gap),
                    gap,
                    0,
                    3,
                    value -> change(() -> gap = value));
            c.step(t("aisle", aisle), aisle, 1, 4, value -> change(() -> aisle = value));
            option(c, t(entrance ? "alignedGate" : "alignedCenter"), () -> entrance = !entrance);
        } else c.line(parish("marked", marks), 0xffd697ff);
        option(c, t("order" + order), () -> order = (order + 1) % 3);
        option(c, t(family ? "together" : "apart"), () -> family = !family);
        c.heading(t("models"));
        option(c, t("mode" + mode), () -> mode = (mode + 1) % 3);
        if (mode == 0) {
            option(c, parish("style", parish("style" + style)), () -> style = (style + 1) % 6);
        } else {
            c.line(t(mode == 1 ? "mix" : "biography"), MUTED);
            for (int pair = 0; pair < 3; pair++) {
                int first = pair * 2;
                c.add(
                        21,
                        r -> {
                            int w = r.w() / 2;
                            for (int j = 0; j < 2; j++) {
                                int index = first + j, bit = 1 << index;
                                var box = new Box(r.x() + w * j, r.y(), w - 2, 18);
                                String name = parish("style" + index);
                                c.u.button(
                                        box,
                                        name,
                                        (allowed & bit) != 0,
                                        allowed == bit ? null : () -> change(() -> allowed ^= bit));
                                if (allowed == bit) c.u.tip(box, t("last"));
                            }
                        });
            }
        }
        c.line(parish("safe"), MUTED);
    }

    void draw(BookBuildings.Column c, JsonObject b) {
        var u = c.u;
        long key = b.get("id").getAsLong();
        int marks = n(b, "markedGraves");
        var packet =
                new UUID(
                        n(b, "graveOptions"),
                        (long) n(b, "axis") << 16
                                | (long) n(b, "targetGraves") << 8
                                | n(b, "graveStyle"));
        var live = GraveSettings.decode(packet, marks > 0);
        if (live == null) live = GraveSettings.DEFAULT;
        var preview = VillageDebugOverlay.gravePreview(u.screen.village, key);
        if (key != yard || !u.screen.village.equals(village)) {
            village = u.screen.village;
            yard = key;
            confirm = feedback = "";
            requested = null;
            original = live;
            var pinned =
                    preview == null
                            ? null
                            : GraveSettings.decode(
                                    UUID.fromString(str(preview, "settings")), marks > 0);
            dirty = pinned != null;
            set(dirty ? pinned : live);
        } else if (original == null || !original.equals(live)) {
            original = live;
            if (!dirty && preview == null) set(live);
        }
        if (marks == 0 && axis > 2) change(() -> axis = 0);
        var graves = array(b, "graves");
        int free = array(b, "vacant").size();
        c.heading(parish("capacity", graves.size(), free));
        if (graves.size() + free > 0) c.add(102, row -> GraveDiagram.draw(u, row, b));
        c.line(parish("legend"), MUTED);
        if (u.governs) {
            boolean active = VillageDebugOverlay.active(village, VillageDebugData.GRAVES);
            button(
                    c,
                    tr("village.debug.graves")
                            + " · "
                            + tr("village.debug." + (active ? "on" : "off")),
                    active,
                    () -> VillageDebugOverlay.toggle(village, VillageDebugData.GRAVES));
            c.heading(t("layout"));
            options(c, marks);
            button(
                    c,
                    t("preview"),
                    preview == null,
                    () -> {
                        requested = draft().packet();
                        u.send("grave_preview", requested, yard);
                    });
            if (!feedback.isBlank())
                c.line(
                        t(feedback),
                        feedback.equals("applied") || feedback.equals("refreshed") ? GREEN : RED);
            if (preview != null) {
                c.heading(t("preview"));
                c.add(112, row -> GraveDiagram.draw(u, row, preview));
                c.line(t("legend"), MUTED);
                c.line(parish("axis" + n(preview, "direction")), CYAN);
                c.line(
                        t(
                                "summary",
                                n(preview, "occupied"),
                                n(preview, "reserved"),
                                n(preview, "old")),
                        INK);
                c.line(
                        t("capacity", n(preview, "capacity"), n(preview, "moved")),
                        yes(preview, "fits") ? GREEN : RED);
                c.line(t("changes", n(preview, "changed"), n(preview, "personal")), GOLD);
                if (yes(preview, "damaged")) c.line(t("damaged"), RED);
                else if (!yes(preview, "fits")) c.line(t("insufficient"), RED);
                button(
                        c,
                        tr("village.debug.world"),
                        false,
                        () -> Minecraft.getInstance().setScreen(null));
                commit(c, "grave_apply", preview, yes(preview, "fits"));
                commit(c, "grave_refresh", preview, !yes(preview, "damaged"));
            }
            button(
                    c,
                    t("cancel"),
                    false,
                    dirty || preview != null || requested != null
                            ? () -> {
                                reset();
                                set(original);
                            }
                            : null);
        }
        for (var entry : graves) {
            var grave = entry.getAsJsonObject();
            button(
                    c,
                    (yes(grave, "reserved") ? "◷ " : "† ") + str(grave, "name"),
                    false,
                    () -> u.send("grave_card", UUID.fromString(str(grave, "id")), 0));
        }
    }
}
