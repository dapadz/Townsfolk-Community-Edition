package com.eli.townsfolk.client.screen.survey;

import static com.eli.townsfolk.client.screen.PanelUi.*;
import static com.eli.townsfolk.client.screen.survey.SurveyEditorScreen.s;
import static com.eli.townsfolk.client.screen.survey.SurveyEditorScreen.t;

import com.eli.townsfolk.client.SurveyOverlay;
import com.eli.townsfolk.client.screen.PanelUi;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Renders route checks, fixed spots and survey results for the current server draft. */
record SurveyInspector(
        SurveyEditorScreen editor,
        SurveyPlan plan,
        CompoundTag data,
        BuildingType type,
        List<BoundingBox> areas,
        List<Building.Entrance> doors,
        Map<String, Integer> offsets) {
    void stalls(PanelUi u, Box b) {
        int x = b.x(), y = b.y(), width = b.w();
        var spots = data.getLongArray("stallSpots");
        u.text(s(editor.markTitle(), spots.length, Building.MAX_STALL_SPOTS), x, y, width, GOLD);
        u.button(
                new Box(x, y + 17, width, 20),
                s("stall_place"),
                true,
                areas.isEmpty() ? null : () -> editor.arm("stall", 0));
        u.button(
                new Box(x, y + 40, width, 19),
                s("stall_auto"),
                spots.length == 0,
                spots.length == 0 ? null : () -> editor.send("auto_stalls", 0));
        instructions(
                u,
                b,
                y + 66,
                type == BuildingType.GRAVEYARD
                        ? "parish_note"
                        : spots.length == 0 ? "stall_empty" : "stall_note");
        var list = new Box(x, y + 133, width, b.bottom() - y - 133);
        int top = list.y() - u.scroll("stalls", list, spots.length * 22);
        u.clip(list);
        for (int i = 0; i < spots.length; i++, top += 22) {
            int index = i;
            BlockPos pos = BlockPos.of(spots[i]);
            u.button(
                    new Box(x, top, width - 27, 19),
                    (i + 1) + "   " + pos.toShortString(),
                    false,
                    () -> {
                        SurveyOverlay.floor = null;
                        plan.center(pos);
                    });
            var remove = new Box(x + width - 24, top, 19, 19);
            u.button(remove, "×", false, () -> editor.send("remove_stall", index));
            u.tip(remove, s("stall_remove"));
        }
        u.unclip();
    }

    void paths(PanelUi u, Box b) {
        int x = b.x(), y = b.y(), width = b.w();
        int num = data.getLongArray("routeHints").length;
        u.text(s("overlay"), x, y, width, GOLD);
        int half = (width - 3) / 2;
        u.button(
                new Box(x, y + 15, half, 17),
                s("borders"),
                SurveyOverlay.borders,
                () -> SurveyOverlay.borders = !SurveyOverlay.borders);
        u.button(
                new Box(x + half + 3, y + 15, half, 17),
                s("entrance_list"),
                SurveyOverlay.entries,
                () -> SurveyOverlay.entries = !SurveyOverlay.entries);
        u.button(
                new Box(x, y + 35, half, 17),
                s("hints"),
                SurveyOverlay.hints,
                () -> SurveyOverlay.hints = !SurveyOverlay.hints);
        u.button(
                new Box(x + half + 3, y + 35, half, 17),
                s("paths"),
                SurveyOverlay.routes,
                () -> SurveyOverlay.routes = !SurveyOverlay.routes);
        u.button(
                new Box(x, y + 58, width, 19),
                s("route_check"),
                true,
                () -> editor.arm("route", 0));
        boolean ready = type != null && !areas.isEmpty() && !doors.isEmpty();
        var all = new Box(x, y + 80, width, 19);
        u.button(all, s("walk_all"), false, ready ? () -> editor.arm("walk_all", 0) : null);
        if (!ready) u.tip(all, s("need_entry"));
        u.button(
                new Box(x, y + 102, width, 18), s("clear_paths"), false, SurveyOverlay::clearPaths);
        u.text(s("hints_count", num), x, y + 132, width, GOLD);
        u.button(
                new Box(x, y + 146, width, 19),
                s("add_hint"),
                false,
                areas.isEmpty() ? null : () -> editor.arm("hint", 0));
        u.button(
                new Box(x, y + 168, width, 19),
                s("remove_hint"),
                false,
                num == 0 ? null : () -> editor.send("unhint", 0));
        if (!editor.existing() && areas.isEmpty())
            u.button(
                    new Box(x, y + 194, width, 20),
                    s("auto_room"),
                    true,
                    () -> editor.arm("auto_room", 0));
    }

    void review(PanelUi u, Box b) {
        int x = b.x(), y = b.y(), width = b.w();
        u.text(s("review"), x, y, width, INK);
        u.text(s("hud.stats", areas.size(), doors.size()), x, y + 16, width, MUTED);
        if (editor.allowsMarks()) {
            int count = data.getLongArray("stallSpots").length;
            u.text(
                    count == 0
                            ? s("stall_auto")
                            : s(editor.markTitle(), count, Building.MAX_STALL_SPOTS),
                    x,
                    y + 30,
                    width,
                    GOLD);
        } else if (type == BuildingType.APARTMENT_BLOCK) {
            int count = 0;
            for (Tag tag : data.getList("buildings", Tag.TAG_COMPOUND)) {
                var child = (CompoundTag) tag;
                if (editor.existing() && child.getLong("id") == data.getLong("edit")) continue;
                if (BuildingZones.strictlyInside(
                        BuildingZones.loadAreas(child.getList("areas", Tag.TAG_INT_ARRAY)), areas))
                    count++;
            }
            u.text(s("merge", count), x, y + 30, width, GOLD);
        } else
            u.text(
                    type == null ? s("select_type") : s(type.enclosed ? "required" : "optional"),
                    x,
                    y + 30,
                    width,
                    GOLD);
        if (data.contains("problem")) {
            BlockPos problem = BlockPos.of(data.getLong("problem"));
            u.button(
                    new Box(x, y + 47, width, 20),
                    s("locate_error"),
                    true,
                    () -> {
                        SurveyOverlay.floor = null;
                        plan.center(problem);
                    });
            u.text(problem.toShortString(), x, y + 74, width, RED);
        } else {
            u.button(
                    new Box(x, y + 48, width, 20),
                    s("recheck"),
                    false,
                    () -> editor.send("check", 0));
        }
        if (editor.existing() && type != BuildingType.TOWN_HALL) {
            Box remove = new Box(x, b.bottom() - 18, width, 18);
            u.button(
                    remove,
                    tr("village.upgrade.ui.remove_zone"),
                    false,
                    () -> editor.confirm(true));
            u.fill(new Box(x, remove.y(), 2, 18), RED);
        }
    }

    void contents(PanelUi u, Box b, int y) {
        int x = b.x(), width = b.w();
        u.text(s("inside"), x, y + 6, width, INK);
        int[] points = data.getIntArray("points");
        if (points.length != 4) {
            instructions(u, b, y + 24, editor.failed() ? "fix_first" : "after_check");
            return;
        }
        y += 20;
        y = metric(u, b, y, "minecraft:red_bed", "beds", points[1], "bedPositions");
        y = metric(u, b, y, "minecraft:chest", "storage", points[2], "storagePositions");
        y =
                metric(
                        u,
                        b,
                        y,
                        type == BuildingType.FARM ? "minecraft:wheat" : "minecraft:crafting_table",
                        type == BuildingType.FARM ? "plots" : "work",
                        points[3],
                        "workPositions");
        metric(u, b, y, "minecraft:oak_door", "entrance_list", points[0], "entrances");
    }

    static void instructions(PanelUi u, Box b, int y, String key) {
        for (var line : u.font.split(t(key), b.w())) {
            u.g.drawString(u.font, line, b.x(), y, MUTED, false);
            y += 12;
        }
    }

    private int metric(
            PanelUi u, Box b, int y, String icon, String key, int count, String positions) {
        Box row = new Box(b.x(), y, b.w(), 20);
        if (count > 0) {
            if (u.hover(row)) u.fill(row, HOVER);
            u.tip(row, s("locate"));
            u.hit(
                    row,
                    () -> {
                        int i = offsets.getOrDefault(positions, 0);
                        if (positions.equals("entrances")) editor.focus(true, i % doors.size());
                        else {
                            long[] points = data.getLongArray(positions);
                            if (points.length == 0) return;
                            BlockPos p = BlockPos.of(points[i % points.length]);
                            plan.objects = true;
                            SurveyOverlay.floor = p.getY();
                            plan.center(p);
                        }
                        offsets.put(positions, i + 1);
                    });
        }
        u.item(icon, b.x() + 2, y + 3, 14);
        String value = "" + count;
        u.text(
                s(key),
                b.x() + 20,
                y + 6,
                b.w() - 28 - u.font.width(value),
                count > 0 ? INK : MUTED);
        u.text(value, b.right() - u.font.width(value) - 5, y + 6, b.w(), count > 0 ? CYAN : MUTED);
        return y + 21;
    }
}
