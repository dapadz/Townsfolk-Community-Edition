package com.eli.townsfolk.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

/**
 * Camera-facing label backplate in font pixels. Keep it behind the glyphs with depth testing on.
 */
public final class WorldLabel {
    private WorldLabel() {}

    public static void background(
            PoseStack pose, MultiBufferSource buffers, float halfWidth, float top, float bottom) {
        var buffer = buffers.getBuffer(RenderType.textBackground());
        var matrix = pose.last().pose();
        int color = 0xe5091e25;
        buffer.addVertex(matrix, -halfWidth, bottom, -1)
                .setColor(color)
                .setLight(LightTexture.FULL_BRIGHT);
        buffer.addVertex(matrix, halfWidth, bottom, -1)
                .setColor(color)
                .setLight(LightTexture.FULL_BRIGHT);
        buffer.addVertex(matrix, halfWidth, top, -1)
                .setColor(color)
                .setLight(LightTexture.FULL_BRIGHT);
        buffer.addVertex(matrix, -halfWidth, top, -1)
                .setColor(color)
                .setLight(LightTexture.FULL_BRIGHT);
    }
}
