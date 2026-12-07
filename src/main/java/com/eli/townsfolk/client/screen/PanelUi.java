package com.eli.townsfolk.client.screen;

import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Coordinates, drawing and input share the same logical pixels, including clipped lists. */
public class PanelUi {
    public static final int INK = 0xfff0f3ea,
            MUTED = 0xffb0c5c6,
            GOLD = 0xffffd681,
            GREEN = 0xffa3e695,
            RED = 0xffff9981,
            CYAN = 0xff98e1dc,
            LINE = 0xff3d565f,
            PANEL = 0xff142831,
            SELECT = 0xff304e54,
            HOVER = 0xff26444d,
            DARK = 0xff0a1a21,
            LIGHT = 0xffdeebe1;

    public record Box(int x, int y, int w, int h) {
        public int right() {
            return x + w;
        }

        public int bottom() {
            return y + h;
        }

        public Box inset(int d) {
            return new Box(x + d, y + d, w - d * 2, h - d * 2);
        }

        public boolean has(double px, double py) {
            return px >= x && px < right() && py >= y && py < bottom();
        }

        public Box intersect(Box b) {
            int a = Math.max(x, b.x), c = Math.max(y, b.y);
            return new Box(
                    a, c, Math.min(right(), b.right()) - a, Math.min(bottom(), b.bottom()) - c);
        }
    }

    private record Action(Box rect, Runnable action) {}

    private record Region(String key, Box rect, int limit) {}

    public final GuiGraphics g;
    public final Font font;
    public final int mx, my;
    private final float scale;

    @FunctionalInterface
    public interface Controls {
        void add(Box rect, String title, Runnable action);
    }

    private final Controls controls;
    private final Map<String, Integer> offsets;
    private final ArrayList<Action> clicks = new ArrayList<>();
    private final ArrayList<Region> regions = new ArrayList<>();
    private final Deque<Box> clips = new ArrayDeque<>();
    public String tooltip = "";

    public PanelUi(
            GuiGraphics g,
            Font font,
            int mx,
            int my,
            Map<String, Integer> positions,
            float scale,
            Controls controls) {
        this.g = g;
        this.font = font;
        this.mx = mx;
        this.my = my;
        offsets = positions;
        this.scale = scale;
        this.controls = controls;
    }

    public static String tr(String key, Object... args) {
        return Text.t(key, args).getString();
    }

    public void panel(Box b) {
        fill(b, LINE);
        fill(b.inset(1), PANEL);
    }

    public void fill(Box b, int color) {
        if (b.w > 0 && b.h > 0) g.fill(b.x, b.y, b.right(), b.bottom(), color);
    }

    public void text(String text, int x, int y, int maxWidth, int color) {
        if (maxWidth < 4 || text.isEmpty()) return;
        if (!clips.isEmpty() && (y + 10 < clips.peek().y || y >= clips.peek().bottom())) return;
        String s = text;
        if (font.width(text) > maxWidth) {
            tip(new Box(x, y, maxWidth, 10), text);
            s = font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("…"))) + "…";
        }
        g.drawString(font, s, x, y, color, false);
    }

    public void center(String s, Box b, int color) {
        text(s, b.x + Math.max(2, (b.w - font.width(s)) / 2), b.y + (b.h - 8) / 2, b.w - 4, color);
    }

    public void button(Box b, String s, boolean active, Runnable onClick) {
        boolean enabled = onClick != null, over = enabled && hover(b);
        fill(b, over ? CYAN : active ? LIGHT : LINE);
        fill(b.inset(1), active ? LIGHT : over ? HOVER : enabled ? 0xff213941 : DARK);
        center(s, b, active ? DARK : enabled ? INK : MUTED);
        Box visible = clips.isEmpty() ? b : b.intersect(clips.peek());
        if (visible.w() > 0 && visible.h() > 0) controls.add(visible, s, onClick);
    }

    public void hit(Box b, Runnable onClick) {
        if (!clips.isEmpty()) b = b.intersect(clips.peek());
        if (b.w > 0 && b.h > 0 && onClick != null) clicks.add(new Action(b, onClick));
    }

    public boolean click(double x, double y) {
        for (int i = clicks.size() - 1; i >= 0; i--) {
            Action a = clicks.get(i);
            if (a.rect.has(x, y)) {
                a.action.run();
                return true;
            }
        }
        return false;
    }

    public boolean hover(Box b) {
        return b.has(mx, my) && (clips.isEmpty() || clips.peek().has(mx, my));
    }

    public void tip(Box b, String s) {
        if (hover(b)) tooltip = s;
    }

    public void clip(Box b) {
        clips.push(clips.isEmpty() ? b : b.intersect(clips.peek()));
        // Minecraft 1.21.1 applies the window GUI scale, but not the current pose, to scissor
        // bounds.
        g.enableScissor(
                Math.round(b.x * scale),
                Math.round(b.y * scale),
                Math.round(b.right() * scale),
                Math.round(b.bottom() * scale));
    }

    public void unclip() {
        g.disableScissor();
        clips.pop();
    }

    public int scroll(String key, Box b, int content) {
        int limit = Math.max(0, content - b.h);
        int y = Math.clamp(offsets.getOrDefault(key, 0), 0, limit);
        if (limit > 0) {
            regions.add(new Region(key, b, limit));
            int h = Math.max(6, b.h * b.h / content), top = b.y + (b.h - h) * y / limit;
            g.fill(b.right() - 2, top, b.right(), top + h, hover(b) ? CYAN : 0xff708e92);
        }
        offsets.put(key, y);
        return y;
    }

    public void resetScroll(String key) {
        offsets.remove(key);
    }

    public boolean wheel(double x, double y, double delta) {
        for (var region : regions.reversed())
            if (region.rect.has(x, y)) {
                offsets.compute(
                        region.key,
                        (k, v) ->
                                Math.clamp(
                                        (v == null ? 0 : v) - (int) Math.round(24 * delta),
                                        0,
                                        region.limit));
                return true;
            }
        return false;
    }

    private void icon(ItemStack item, int x, int y, int size) {
        if (item.isEmpty()
                || !clips.isEmpty() && (y + size <= clips.peek().y || y >= clips.peek().bottom()))
            return;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(size / 16f, size / 16f, 1);
        g.renderItem(item, 0, 0);
        pose.popPose();
    }

    public void item(String key, int x, int y, int size) {
        ResourceLocation resource = ResourceLocation.tryParse(key);
        if (resource != null)
            icon(BuiltInRegistries.ITEM.get(resource).getDefaultInstance(), x, y, size);
    }

    public void emblem(BuildingType type, int x, int y, int size) {
        var item = type == null ? null : ModItems.EMBLEMS.get(type);
        if (item != null) icon(item.toStack(), x, y, size);
        else item("minecraft:oak_door", x, y, size);
    }
}
