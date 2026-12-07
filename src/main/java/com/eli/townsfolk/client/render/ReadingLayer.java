package com.eli.townsfolk.client.render;

import com.eli.townsfolk.client.model.TownsfolkModel;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.BookModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.EnchantTableRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/** A display-only book. Choosing a book can never replace an item in the resident's hand. */
final class ReadingLayer extends RenderLayer<TownsfolkEntity, TownsfolkModel> {
    private final BookModel book;

    ReadingLayer(RenderLayerParent<TownsfolkEntity, TownsfolkModel> owner, BookModel book) {
        super(owner);
        this.book = book;
    }

    @Override
    public void render(
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            TownsfolkEntity folk,
            float limb,
            float stride,
            float partial,
            float age,
            float yaw,
            float pitch) {
        if (folk.isInvisible()
                || folk.isSleeping()
                || folk.getAction() != TownsfolkEntity.Action.STUDY) return;
        pose.pushPose();
        try {
            getParentModel().root().translateAndRotate(pose);
            pose.translate(0, .39F, -.55F);
            pose.mulPose(Axis.XP.rotationDegrees(56));
            pose.mulPose(Axis.YP.rotationDegrees(-90));
            pose.scale(.8F, .8F, .8F);
            float turning = Mth.clamp((age % 120 - 100) / 18, 0, 1);
            book.setupAnim(age, .05F + .9F * turning, .95F, 1.03F);
            book.render(
                    pose,
                    EnchantTableRenderer.BOOK_LOCATION.buffer(buffers, RenderType::entitySolid),
                    light,
                    OverlayTexture.NO_OVERLAY,
                    -1);
        } finally {
            pose.popPose();
        }
    }
}
