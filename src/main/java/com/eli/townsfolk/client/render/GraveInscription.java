package com.eli.townsfolk.client.render;

import com.eli.townsfolk.block.GravestoneBlock;
import com.eli.townsfolk.block.GravestoneEntity;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.item.ModItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.world.item.ItemDisplayContext;

/**
 * Flat inscription on the actual plaque. Split long surnames instead of floating labels over the
 * yard.
 */
public final class GraveInscription implements BlockEntityRenderer<GravestoneEntity> {
    private final Font font;
    private final ItemRenderer items;

    public GraveInscription(BlockEntityRendererProvider.Context context) {
        font = context.getFont();
        items = context.getItemRenderer();
    }

    @Override
    public int getViewDistance() {
        return 12;
    }

    @Override
    public void render(
            GravestoneEntity stone,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        if (stone.who().isBlank()) return;
        var state = stone.getBlockState();
        if (!state.hasProperty(GravestoneBlock.FACING)) return;
        var facing = state.getValue(GravestoneBlock.FACING);
        pose.pushPose();
        pose.translate(.5, .36, .5);
        pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
        pose.translate(0, 0, .146);
        var contract = ModItems.CONTRACTS.get(Profession.byKey(stone.profession()));
        if (contract != null) {
            pose.pushPose();
            pose.translate(0, .091, .006);
            pose.scale(.135F, .135F, .015F);
            items.renderStatic(
                    contract.toStack(),
                    ItemDisplayContext.FIXED,
                    light,
                    overlay,
                    pose,
                    buffers,
                    stone.getLevel(),
                    0);
            pose.popPose();
        }
        String[] parts = stone.who().strip().split(" ", 2);
        for (int i = 0; i < parts.length; i++) {
            String name = parts[i];
            int width = font.width(name);
            float scale = Math.min(.0095F, .53F / Math.max(1, width));
            pose.pushPose();
            pose.translate(0, (contract == null ? .08 : .019) - i * .091, 0);
            pose.scale(scale, -scale, scale);
            font.drawInBatch(
                    name,
                    -width * .5F,
                    0,
                    0xfffcebc1,
                    false,
                    pose.last().pose(),
                    buffers,
                    Font.DisplayMode.NORMAL,
                    0,
                    light);
            pose.popPose();
        }
        pose.popPose();
    }
}
