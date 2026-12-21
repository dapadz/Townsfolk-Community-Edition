package com.eli.townsfolk.client;

import static com.eli.townsfolk.client.WatchDisplay.*;

import com.eli.townsfolk.client.render.WorldLabel;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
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
        var points = p.getLongArray("points");
        for (int i = 0; i < points.length; i++) {
            var pos = BlockPos.of(points[i]);
            int color = color(p, i);
            if ((!POINTS.enabled() && color != RED) || !near(view, pos, 52)) continue;
            marker(view, pos, color);
        }
        if (PROBLEM.enabled() && p.contains("failed") && p.getInt("failedIndex") == 0) {
            var pos = BlockPos.of(p.getLong("failed"));
            if (near(view, pos, 52)) marker(view, pos, RED);
        }
    }

    private static int color(CompoundTag patrol, int index) {
        if (PROBLEM.enabled() && (patrol.getInt("blocked") & (1 << index)) != 0) return RED;
        return index + 1 == patrol.getInt("index") ? CYAN : GOLD;
    }

    /** Street nodes are rounded to whole block heights. Follow slabs, path blocks and carpets. */
    private static Vec3 surface(SurveyOverlay.Outline view, BlockPos pos) {
        var level = Minecraft.getInstance().level;
        var center = Vec3.atBottomCenterOf(pos).subtract(view.camera());
        if (level == null || !LoadedChunks.contains(level, pos)) return center;
        var above = level.getBlockState(pos).getCollisionShape(level, pos);
        if (!above.isEmpty()) return center.add(0, above.max(Direction.Axis.Y), 0);
        var below = pos.below();
        var support = level.getBlockState(below).getCollisionShape(level, below);
        if (support.isEmpty()) return center;
        return center.add(0, support.max(Direction.Axis.Y) - 1, 0);
    }

    private static void marker(SurveyOverlay.Outline view, BlockPos pos, int color) {
        var center = surface(view, pos).add(0, .055, 0);
        double r = color == CYAN ? .44 : .34;
        var a = center.add(-r, 0, -r);
        var b = center.add(r, 0, -r);
        var c = center.add(r, 0, r);
        var d = center.add(-r, 0, r);
        view.line(a, b, color);
        view.line(b, c, color);
        view.line(c, d, color);
        view.line(d, a, color);
        if (color == RED) {
            view.line(a, c, color);
            view.line(b, d, color);
        }
        view.line(center, center.add(0, .64, 0), color);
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
            double height = dashed ? .07 : .14;
            Vec3 from = surface(view, a).add(0, height, 0);
            Vec3 to = surface(view, b).add(0, height, 0);
            var dir = new Vec3(to.x - from.x, 0, to.z - from.z).normalize();
            var side = new Vec3(dir.z, 0, -dir.x);
            if (dashed) {
                // Outbound and return legs may share a narrow street. Keep each on its own side.
                from = from.add(side.scale(.12));
                to = to.add(side.scale(.12));
            }
            int color = dashed ? GOLD : CYAN;
            Vec3 start = dashed ? from.add(dir.scale(.13)) : from;
            Vec3 end = dashed ? to.subtract(dir.scale(.13)) : to;
            if (Math.abs(to.y - from.y) > .2) {
                // A slope drawn straight through a step disappears inside the higher block.
                Vec3 middle = from.lerp(to, .5);
                Vec3 low = new Vec3(middle.x, from.y, middle.z);
                Vec3 high = new Vec3(middle.x, to.y, middle.z);
                view.line(start, low, color);
                view.line(low, high, color);
                view.line(high, end, color);
            } else {
                view.line(start, end, color);
                if (i % 4 == 1) view.chevron(end, dir, side.scale(.16), color);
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
            Vec3 center = surface(view, pos).add(0, .99, 0);
            float size = (float) Math.clamp(center.length() * .0026, .036, .089);
            pose.pushPose();
            pose.translate(center.x, center.y, center.z);
            pose.mulPose(client.getEntityRenderDispatcher().cameraOrientation());
            pose.scale(size, -size, size);
            WorldLabel.background(pose, buffers, font.width(name) / 2f + 2, -6, 6);
            font.drawInBatch(
                    name,
                    -font.width(name) / 2f,
                    -4,
                    color(p, i),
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
            int failed = p.getInt("failedIndex");
            if (failed > 0)
                reason = Text.t("village.watch.point", failed).getString() + " · " + reason;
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
