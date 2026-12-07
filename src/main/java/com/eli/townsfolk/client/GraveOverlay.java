package com.eli.townsfolk.client;

import com.eli.townsfolk.village.culture.GravePlan.Plot;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Transient server projection. The pinned preview replaces just one yard in the live debug layer.
 */
final class GraveOverlay {
    private static final int EMPTY = 0xff4aff8c,
            TAKEN = 0xff63caff,
            RESERVED = 0xffffdc42,
            MOVE = 0xffff8c30;
    private static final int MANUAL = 0xffd697ff, BLOCKED = 0xffff5252, PATH = 0xff72b9ad;
    private static final Map<Long, List<Mark>> sites = new HashMap<>();
    private static List<Mark> visible = List.of(), proposed = List.of();
    private static final Map<Plot, Integer> spans = new HashMap<>();
    private static JsonObject draft;
    private static long yard;

    private record Mark(
            Plot plot,
            int number,
            String status,
            boolean manual,
            boolean legacy,
            boolean reserved,
            int aisle,
            BlockPos from) {
        int color() {
            return switch (status) {
                case "vacant" -> manual ? MANUAL : EMPTY;
                case "occupied", "protected" -> TAKEN;
                case "reserved" -> RESERVED;
                case "move" -> MOVE;
                default -> BLOCKED;
            };
        }
    }

    private GraveOverlay() {}

    static void clear() {
        sites.clear();
        spans.clear();
        proposed = visible = List.of();
        draft = null;
    }

    static int count() {
        return visible.size();
    }

    static JsonObject preview(long key) {
        return key == yard ? draft : null;
    }

    static void pin(long key, JsonObject data) {
        yard = key;
        draft = data;
        proposed = data == null ? List.of() : read(data);
        rebuild();
    }

    static void resetSites() {
        sites.clear();
    }

    static void site(long key, String json) {
        sites.put(key, read(JsonParser.parseString(json).getAsJsonObject()));
    }

    static void rebuild() {
        var markers = new ArrayList<>(proposed);
        sites.forEach(
                (key, marks) -> {
                    if (draft == null || key != yard) markers.addAll(marks);
                });
        visible = markers;
        spans.clear();
        var rows = new HashSet<Plot>();
        for (var m : visible) if (!m.legacy && !m.manual && m.color() != BLOCKED) rows.add(m.plot);
        for (var p : rows) {
            var step = p.facing().getAxis() == Direction.Axis.Z ? Direction.EAST : Direction.SOUTH;
            for (int n = 1; n <= 4; n++)
                if (rows.contains(new Plot(p.head().relative(step, n), p.facing()))) {
                    spans.put(p, n);
                    break;
                }
        }
    }

    private static List<Mark> read(JsonObject data) {
        var result = new ArrayList<Mark>();
        boolean manual = data.get("marked").getAsBoolean();
        int aisle = data.get("aisle").getAsInt();
        for (String list : List.of("graves", "vacant", "obstacles"))
            for (var entry : data.getAsJsonArray(list)) {
                var row = entry.getAsJsonObject();
                var plot =
                        new Plot(
                                BlockPos.of(row.get("pos").getAsLong()),
                                Direction.from2DDataValue(row.get("facing").getAsInt()));
                var from = row.has("from") ? BlockPos.of(row.get("from").getAsLong()) : null;
                boolean legacy = row.has("legacy");
                boolean reserved = row.has("reserved") && row.get("reserved").getAsBoolean();
                String status =
                        row.has("reason")
                                ? row.get("reason").getAsString()
                                : legacy
                                        ? "protected"
                                        : from != null
                                                ? "move"
                                                : list.equals("vacant")
                                                        ? "vacant"
                                                        : reserved ? "reserved" : "occupied";
                result.add(
                        new Mark(
                                plot,
                                result.size() + 1,
                                status,
                                manual && !legacy,
                                legacy,
                                reserved,
                                aisle,
                                from));
            }
        return result;
    }

    private static AABB outline(
            BlockPos p, double width, double height, double depth, double raised) {
        return new AABB(
                p.getX() + .5 - width / 2,
                p.getY() + raised,
                p.getZ() + .5 - depth / 2,
                p.getX() + .5 + width / 2,
                p.getY() + height + raised,
                p.getZ() + .5 + depth / 2);
    }

    static void draw(SurveyOverlay.Outline view) {
        for (var m : visible) {
            var p = m.plot;
            Vec3 head = Vec3.atBottomCenterOf(p.head()).subtract(view.camera());
            if (head.lengthSqr() > 96 * 96) continue;
            boolean acrossX = p.facing().getAxis() == Direction.Axis.Z;
            int color = m.color();
            view.box(outline(p.head(), acrossX ? .86 : .40, .98, acrossX ? .40 : .86, .02), color);
            var dir = Vec3.atLowerCornerOf(p.facing().getNormal());
            if (head.lengthSqr() < 32 * 32) {
                // In an overhead view the upper edge of a near-side stone hides a label above it.
                var label =
                        head.y < -3 && head.y * head.y > head.lengthSqr() * .22
                                ? head.subtract(dir.scale(.92)).add(0, .35, 0)
                                : head.add(0, 1.42, 0);
                number(view, label, m.number, color);
            }
            if (m.legacy) continue;
            if (m.manual) view.box(outline(p.head(), .97, .055, .97, .01), MANUAL);
            view.box(outline(p.foot(), .87, .22, .87, .016), m.reserved ? RESERVED : color);
            var side = new Vec3(dir.z, 0, -dir.x).scale(.20);
            Vec3 start = head.add(0, .29, 0), tip = start.add(dir.scale(1.43));
            view.line(start, tip, color);
            view.chevron(tip, dir, side, color);
            view.box(outline(p.visitor(), .58, .045, .58, .045), color);
            if (!m.manual && color != BLOCKED) {
                var lane =
                        Vec3.atBottomCenterOf(p.visitor()).add(0, .041, 0).subtract(view.camera());
                Vec3 step = acrossX ? new Vec3(1, 0, 0) : new Vec3(0, 0, 1);
                var edge = lane.subtract(step.scale(.46)).subtract(dir.scale(.46));
                var end = edge.add(step.scale(.92 + spans.getOrDefault(p, 0)));
                var across = dir.scale(m.aisle - .08);
                view.line(edge, end, PATH);
                view.line(edge.add(across), end.add(across), PATH);
            }
            if (m.from != null) {
                Vec3 source = Vec3.atBottomCenterOf(m.from).add(0, .68, 0).subtract(view.camera());
                var target = head.add(0, .68, 0);
                if (!source.equals(target)) {
                    var offset = target.subtract(source).normalize();
                    var bend = source.lerp(target, .5).add(0, 1.2, 0);
                    var moveTip = target.subtract(offset.scale(.54));
                    view.line(source, bend, MOVE);
                    view.line(bend, moveTip, MOVE);
                    view.chevron(
                            moveTip,
                            moveTip.subtract(bend).normalize(),
                            new Vec3(offset.z, 0, -offset.x).scale(.18),
                            MOVE);
                }
            }
            if (color == BLOCKED) {
                var cross = head.add(dir.scale(.5)).add(0, 1.08, 0);
                view.line(cross.add(.32, 0, .32), cross.add(-.32, 0, -.32), color);
                view.line(cross.add(.32, 0, -.32), cross.add(-.32, 0, .32), color);
            }
        }
    }

    // Camera-facing digits use the existing line batch, so they also work with the survey tool and
    // shaders.
    private static final int[] SEGMENTS = {63, 6, 91, 79, 102, 109, 125, 7, 127, 111};
    private static final int[][] LINES = {
        {0, 0, 1, 0},
        {1, 0, 1, 1},
        {1, 1, 1, 2},
        {0, 2, 1, 2},
        {0, 1, 0, 2},
        {0, 0, 0, 1},
        {0, 1, 1, 1}
    };

    private static void number(SurveyOverlay.Outline view, Vec3 center, int value, int color) {
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        var right = new Vec3(camera.getLeftVector()).scale(-.16);
        var down = new Vec3(camera.getUpVector()).scale(-.17);
        var label = Integer.toString(value);
        var corner = center.subtract(right.scale(.5 + .8 * (label.length() - 1))).subtract(down);
        for (int i = 0; i < label.length(); i++) {
            int bits = SEGMENTS[label.charAt(i) - '0'];
            for (int j = 0; j < 7; j++)
                if ((bits & 1 << j) != 0) {
                    var s = LINES[j];
                    view.line(
                            corner.add(right.scale(s[0])).add(down.scale(s[1])),
                            corner.add(right.scale(s[2])).add(down.scale(s[3])),
                            color);
                }
            corner = corner.add(right.scale(1.6));
        }
    }

    static void hover(GuiGraphics g) {
        var mc = Minecraft.getInstance();
        if (mc.screen != null || mc.options.hideGui || mc.player == null) return;
        var camera = mc.gameRenderer.getMainCamera();
        var start = camera.getPosition();
        var end = start.add(new Vec3(camera.getLookVector()).scale(32));
        Mark hit = null;
        double best = Double.MAX_VALUE;
        for (var m : visible) {
            if (start.distanceToSqr(Vec3.atCenterOf(m.plot.head())) > 35 * 35) continue;
            var bounds =
                    new AABB(m.plot.head())
                            .minmax(new AABB(m.legacy ? m.plot.head() : m.plot.visitor()));
            var point = bounds.clip(start, end);
            if (point.isPresent() && point.get().distanceToSqr(start) < best) {
                best = point.get().distanceToSqr(start);
                hit = m;
            }
        }
        if (hit == null) return;
        var label =
                Component.literal("#" + hit.number + "  ")
                        .append(Component.translatable("village.graves." + hit.status));
        int x = g.guiWidth() / 2, y = g.guiHeight() / 2 + 16, w = mc.font.width(label) / 2 + 7;
        g.fill(x - w, y - 4, x + w, y + 12, 0xed09232b);
        g.drawCenteredString(mc.font, label, x, y, hit.color());
    }
}
