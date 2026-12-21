package com.eli.townsfolk.client.render;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.network.resident.StreetTalkPayload;
import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Only the nearest visible conversation gets subtitles. Other speakers get a small indicator. */
public final class StreetTalk {
    private StreetTalk() {}

    private enum Mode {
        NEARBY,
        ICONS,
        OFF
    }

    private record Line(StreetTalkPayload packet, long until) {}

    private static Mode mode = Mode.NEARBY;
    private static final LinkedHashMap<Integer, Line> lines = new LinkedHashMap<>();
    private static WeakReference<ClientLevel> world = new WeakReference<>(null);
    private static long checked = Long.MIN_VALUE;
    private static int nearest = -1;

    public static String label() {
        return Component.translatable(
                        switch (mode) {
                            case NEARBY -> "village.street.nearby";
                            case ICONS -> "village.street.icons";
                            case OFF -> "village.street.off";
                        })
                .getString();
    }

    public static void cycle() {
        mode = Mode.values()[(mode.ordinal() + 1) % Mode.values().length];
        checked = Long.MIN_VALUE;
    }

    public static void receive(StreetTalkPayload turn) {
        var level = Minecraft.getInstance().level;
        if (level == null || turn.speaker() == turn.listener()) return;
        if (world.get() != level) {
            lines.clear();
            world = new WeakReference<>(level);
        }
        lines.remove(turn.listener());
        lines.put(
                turn.speaker(),
                new Line(turn, level.getGameTime() + Math.clamp(turn.duration(), 1, 100)));
        if (lines.size() > 32) lines.pollFirstEntry();
        checked = Long.MIN_VALUE;
    }

    private static boolean chatting(TownsfolkEntity f) {
        return f.isAlive()
                && !f.isInvisible()
                && !f.isSleeping()
                && f.getAction() == TownsfolkEntity.Action.CHAT;
    }

    private static void select(Minecraft mc, ClientLevel level) {
        long now = level.getGameTime();
        if (checked == now) return;
        checked = now;
        nearest = -1;
        lines.values().removeIf(line -> now >= line.until());
        if (mc.player == null || mode != Mode.NEARBY) return;
        double best = StreetTalkPayload.RANGE * StreetTalkPayload.RANGE;
        for (var line : lines.values()) {
            var p = line.packet();
            if (!(level.getEntity(p.speaker()) instanceof TownsfolkEntity a)
                    || !chatting(a)
                    || !(level.getEntity(p.listener()) instanceof TownsfolkEntity b)
                    || !chatting(b)
                    || a.distanceToSqr(b) > 16) continue;
            double distance = mc.player.distanceToSqr(a);
            if (distance <= best && mc.player.hasLineOfSight(a)) {
                best = distance;
                nearest = p.speaker();
            }
        }
    }

    static boolean draw(TownsfolkEntity speaker, PoseStack stack, MultiBufferSource buffers) {
        if (mode == Mode.OFF || lines.isEmpty()) return false;
        var mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || mc.level == null || world.get() != mc.level)
            return false;
        select(mc, mc.level);
        var active = lines.get(speaker.getId());
        if (active == null
                || !chatting(speaker)
                || mc.player.distanceToSqr(speaker)
                        > StreetTalkPayload.RANGE * StreetTalkPayload.RANGE
                || !(mc.level.getEntity(active.packet().listener())
                        instanceof TownsfolkEntity other)
                || !chatting(other)
                || speaker.distanceToSqr(other) > 16) return false;
        stack.pushPose();
        try {
            stack.translate(0, speaker.getBbHeight() + 0.9, 0);
            stack.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            stack.scale(.022f, -.022f, .022f);
            var font = mc.font;
            if (speaker.getId() == nearest) {
                var text = font.split(active.packet().line(), 145);
                var name =
                        Component.literal(font.plainSubstrByWidth(speaker.getFolkName(), 145))
                                .getVisualOrderText();
                int width = font.width(name);
                for (var line : text) width = Math.max(width, font.width(line));
                int y = -text.size() * 11;
                WorldLabel.background(stack, buffers, width / 2f + 5, y - 15, 2);
                drawLine(font, stack, buffers, name, y - 11, 0xffffd681);
                for (var line : text) {
                    drawLine(font, stack, buffers, line, y, 0xfff0f3ea);
                    y += 11;
                }
            } else {
                WorldLabel.background(stack, buffers, 9, -2, 10);
                drawLine(
                        font,
                        stack,
                        buffers,
                        Component.literal(" … ").getVisualOrderText(),
                        0,
                        0xff98e1dc);
            }
        } finally {
            stack.popPose();
        }
        return true;
    }

    private static void drawLine(
            Font font,
            PoseStack stack,
            MultiBufferSource buffers,
            FormattedCharSequence line,
            int y,
            int color) {
        font.drawInBatch(
                line,
                -font.width(line) / 2f,
                y,
                color,
                false,
                stack.last().pose(),
                buffers,
                Font.DisplayMode.NORMAL,
                0,
                LightTexture.FULL_BRIGHT);
    }
}
