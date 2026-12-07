package com.eli.townsfolk.client.text;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Keeps narrow ledger/settings rows readable without losing the full sentence. */
public final class ReadableText {
    private int mouseX, mouseY;
    private String hovered;

    public void begin(int mouseX, int mouseY) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        this.hovered = null;
    }

    public void draw(GuiGraphics gui, Font font, String text, int x, int y, int color, int width) {
        width = Math.max(12, width);
        boolean clipped = font.width(text) > width;
        gui.drawString(
                font,
                clipped ? font.plainSubstrByWidth(text, width - font.width("…")) + "…" : text,
                x,
                y,
                color);
        if (clipped
                && mouseX >= x
                && mouseX < x + width
                && mouseY >= y
                && mouseY < y + font.lineHeight + 1) hovered = text;
    }

    public void tooltip(GuiGraphics gui, Font font, int screenWidth) {
        if (hovered != null)
            gui.renderTooltip(
                    font,
                    font.split(Component.literal(hovered), Math.min(300, screenWidth - 24)),
                    mouseX,
                    mouseY);
    }
}
