package com.eli.townsfolk.client;

import static com.eli.townsfolk.client.WatchDisplay.*;

import com.eli.townsfolk.text.Text;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Only the guard named in the HUD is drawn. Server path nodes and planned legs are separate. */
final class WatchOverlay {
    private static final int GOLD = 0xffffce64, CYAN = 0xff6effe2, RED = 0xffff7969;
    private static final UUID NEAREST = new UUID(0, 0);
    private static final List<CompoundTag> patrols = new ArrayList<>();

    private WatchOverlay() {}

    static void clear() {
        patrols.clear();
    }

    static int count(UUID focus) {
        return (int)
                patrols.stream()
                        .filter(p -> focus.equals(NEAREST) || focus.equals(p.getUUID("guard")))
                        .count();
    }

    static void receive(CompoundTag data) {
        clear();
        for (Tag row : data.getList("patrols", Tag.TAG_COMPOUND)) patrols.add((CompoundTag) row);
    }

    private static CompoundTag selected(UUID focus) {
        var player = Minecraft.getInstance().player;
        if (player == null) return null;
        CompoundTag best = null;
        double score = Double.MAX_VALUE;
        for (var p : patrols) {
            if (!focus.equals(NEAREST)) {
                if (focus.equals(p.getUUID("guard"))) return p;
                continue;
            }
            double d = BlockPos.of(p.getLong("at")).distSqr(player.blockPosition());
            if (!p.contains("mode")) d += 1e9;
            if (d < score) {
                score = d;
                best = p;
            }
        }
        return best;
    }

    static void draw(SurveyOverlay.Outline view, UUID focus) {
        var p = selected(focus);
        if (p == null || !p.contains("mode")) return;
        if (PLAN.enabled()) {
            var legs = p.getList("plan", Tag.TAG_LONG_ARRAY);
            for (int i = 0; i < legs.size(); i++) path(view, legs.getLongArray(i), true);
        }
        if (PATH.enabled()) path(view, p.getLongArray("path"), false);
        if (POINTS.enabled()) {
            var points = p.getLongArray("points");
            for (int i = 0; i < points.length; i++) {
                var pos = BlockPos.of(points[i]);
                if (!near(view, pos, 52)) continue;
                int color = i + 1 == p.getInt("index") ? CYAN : GOLD;
                view.box(
                        new AABB(
                                pos.getX() + .19,
                                pos.getY() + .05,
                                pos.getZ() + .19,
                                pos.getX() + .81,
                                pos.getY() + .12,
                                pos.getZ() + .81),
                        color);
            }
        }
        if (PROBLEM.enabled() && p.contains("failed")) {
            var pos = BlockPos.of(p.getLong("failed"));
            if (near(view, pos, 52)) view.box(new AABB(pos).deflate(.08), RED);
        }
    }

    private static boolean near(SurveyOverlay.Outline view, BlockPos pos, int range) {
        return Vec3.atCenterOf(pos).distanceToSqr(view.camera()) <= range * range;
    }

    /** Reject discontinuities, including cursor jumps after a teleport or a path replacement. */
    private static void path(SurveyOverlay.Outline view, long[] nodes, boolean dashed) {
        for (int i = 1; i < nodes.length; i++) {
            BlockPos a = BlockPos.of(nodes[i - 1]), b = BlockPos.of(nodes[i]);
            if (a.equals(b)
                    || !near(view, b, 64)
                    || Math.abs(a.getX() - b.getX()) > 1
                    || Math.abs(a.getZ() - b.getZ()) > 1
                    || Math.abs(a.getY() - b.getY()) > 1) continue;
            double height = dashed ? .105 : .16;
            Vec3 from = Vec3.atBottomCenterOf(a).add(0, height, 0).subtract(view.camera());
            Vec3 to = Vec3.atBottomCenterOf(b).add(0, height, 0).subtract(view.camera());
            if (dashed) view.line(from.lerp(to, .18), from.lerp(to, .77), GOLD);
            else {
                view.line(from, to, CYAN);
                if (i % 4 == 1) {
                    var dir = to.subtract(from).normalize();
                    view.chevron(to, dir, new Vec3(dir.z, 0, -dir.x).scale(.18), CYAN);
                }
            }
        }
    }

    /**
     * Flush text after the line batch so font rendering cannot invalidate the shared line buffer.
     */
    static void labels(
            SurveyOverlay.Outline view, UUID focus, MultiBufferSource.BufferSource buffers) {
        if (!POINTS.enabled()) return;
        var p = selected(focus);
        if (p == null) return;
        long[] points = p.getLongArray("points");
        var client = Minecraft.getInstance();
        var font = client.font;
        var pose = view.pose();
        boolean written = false;
        for (int i = 0; i < points.length; i++) {
            BlockPos pos = BlockPos.of(points[i]);
            if (!near(view, pos, 40)) continue;
            String name = Integer.toString(i + 1);
            Vec3 center = Vec3.atBottomCenterOf(pos).add(0, .63, 0).subtract(view.camera());
            float size = (float) Math.clamp(center.length() * .0026, .036, .089);
            pose.pushPose();
            pose.translate(center.x, center.y, center.z);
            pose.mulPose(client.getEntityRenderDispatcher().cameraOrientation());
            pose.scale(size, -size, size);
            font.drawInBatch(
                    name,
                    -font.width(name) / 2f,
                    -4,
                    i + 1 == p.getInt("index") ? CYAN : GOLD,
                    true,
                    pose.last().pose(),
                    buffers,
                    Font.DisplayMode.NORMAL,
                    0,
                    LightTexture.FULL_BRIGHT);
            pose.popPose();
            written = true;
        }
        if (written) buffers.endBatch();
    }

    static void hud(GuiGraphics g, UUID focus) {
        var client = Minecraft.getInstance();
        if (client.player == null || client.screen != null || client.options.hideGui) return;
        var p = selected(focus);
        if (p == null) return;
        var font = client.font;
        var lines = new ArrayList<String>();
        lines.add(p.getString("name"));
        String state = Text.load(p, "state").getString().strip();
        int index = p.getInt("index"), total = p.getInt("total");
        boolean active = index > 0 && index <= total;
        if (active) state = p.getString("route");
        if (state.isBlank())
            state = Text.t(active ? "village.patrol.active" : "village.patrol.rest").getString();
        if (active) {
            String progress =
                    " · " + Text.t("village.watch.point", index).getString() + "/" + total;
            state =
                    font.plainSubstrByWidth(
                                    state,
                                    Math.max(
                                            0,
                                            Math.min(266, g.guiWidth() - 24)
                                                    - font.width(progress)))
                            + progress;
        }
        lines.add(state);
        if (p.contains("goal")) {
            var goal = BlockPos.of(p.getLong("goal"));
            if (!COMPACT.enabled()) {
                int d = (int) Math.round(Math.sqrt(goal.distSqr(BlockPos.of(p.getLong("at")))));
                lines.add(Text.t("village.patrol.distance", d).getString());
            }
            if (COORDS.enabled()) lines.add(goal.toShortString());
        }
        boolean issue = PROBLEM.enabled() && p.contains("failed");
        if (issue) {
            String reason = Text.t("village.watch.reason." + p.getString("reason")).getString();
            if (COORDS.enabled())
                reason += " · " + BlockPos.of(p.getLong("failed")).toShortString();
            lines.add(reason);
        }
        int width =
                Math.min(
                        g.guiWidth() - 24,
                        Math.min(266, lines.stream().mapToInt(font::width).max().orElse(0)));
        int h = lines.size() * 11 + 6, y = LOW.enabled() ? Math.max(6, g.guiHeight() - h - 57) : 6;
        g.fill(6, y, width + 19, y + h, 0xd8092228);
        g.fill(6, y, 8, y + h, issue ? RED : CYAN);
        for (int i = 0; i < lines.size(); i++) {
            int color =
                    i == 0
                            ? GOLD
                            : issue && i == lines.size() - 1 ? RED : i == 1 ? CYAN : 0xffe6f4f3;
            g.drawString(
                    font,
                    font.plainSubstrByWidth(lines.get(i), width),
                    13,
                    y + 4 + i * 11,
                    color,
                    false);
        }
    }
}
