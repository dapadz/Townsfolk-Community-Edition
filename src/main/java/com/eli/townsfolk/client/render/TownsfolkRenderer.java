package com.eli.townsfolk.client.render;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.ModModelLayers;
import com.eli.townsfolk.client.ThoughtBubble;
import com.eli.townsfolk.client.model.TownsfolkModel;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.PoseStack.Pose;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider.Context;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Composes resident models, clothing and equipment for rendering. */
public final class TownsfolkRenderer extends MobRenderer<TownsfolkEntity, TownsfolkModel> {
    private static final ResourceLocation[][] SKINS = new ResourceLocation[2][4];
    private static final double ICON_RANGE_SQ = 784.0;
    private static boolean thoughtsDisabled;

    public TownsfolkRenderer(Context context) {
        super(context, new TownsfolkModel(context.bakeLayer(ModModelLayers.TOWNSFOLK)), 0.5F);
        this.addLayer(
                new OutfitLayer(
                        this,
                        new TownsfolkModel(context.bakeLayer(ModModelLayers.TOWNSFOLK_OUTFIT))));
        this.addLayer(new ShoppingBasket(this));
        this.addLayer(new RetirementLayer(this));
        this.addLayer(
                new ReadingLayer(
                        this,
                        new net.minecraft.client.model.BookModel(
                                context.bakeLayer(
                                        net.minecraft.client.model.geom.ModelLayers.BOOK))));
        this.addLayer(new ArmourLayer(this, context.getModelSet()));
        this.addLayer(new ItemInHandLayer<>(this, context.getItemInHandRenderer()));
    }

    public void render(
            TownsfolkEntity resident,
            float factor,
            float factor2,
            PoseStack pose,
            MultiBufferSource multiBufferSource,
            int count) {
        super.render(resident, factor, factor2, pose, multiBufferSource, count);
        if (resident.courierLoad() > 0 && !resident.isInvisible())
            CourierCargo.render(resident, factor2, pose, multiBufferSource, count);
        if (StreetTalk.draw(resident, pose, multiBufferSource)) return;
        if (!thoughtsDisabled) {
            try {
                this.renderThought(resident, factor2, pose, multiBufferSource);
            } catch (Throwable throwable) {
                thoughtsDisabled = true;
                Townsfolk.LOGGER.error(
                        "Townsfolk: thought-bubble rendering failed and has been switched off for this session. Everything else about the villagers is unaffected. Please report this with the stack trace below.",
                        throwable);
            }
        }
    }

    private void renderThought(
            TownsfolkEntity resident,
            float partialTick,
            PoseStack stack,
            MultiBufferSource buffers) {
        Minecraft client = Minecraft.getInstance();
        if (resident.isInvisible()
                || resident.isSleeping()
                || client.getCameraEntity() == null
                || client.getCameraEntity().distanceToSqr(resident) > ICON_RANGE_SQ) return;
        var bubble = ThoughtBubble.of(resident);
        if (bubble == null) return;
        float bob = Mth.sin((resident.tickCount + partialTick) * 0.09F) * 0.035F;
        // Leave room for the name tag when the player points at this resident.
        float lift = shouldShowName(resident) ? 0.88F : 0.51F;
        stack.pushPose();
        try {
            stack.translate(0.0F, resident.getBbHeight() + lift + bob, 0.0F);
            stack.mulPose(client.getEntityRenderDispatcher().cameraOrientation());
            stack.scale(0.58F, -0.58F, 0.58F);
            Pose pose = stack.last();
            VertexConsumer buffer =
                    buffers.getBuffer(RenderType.entityCutoutNoCull(bubble.texture()));
            icon(buffer, pose, -0.5F, -0.5F, 0, 0);
            icon(buffer, pose, -0.5F, 0.5F, 0, 1);
            icon(buffer, pose, 0.5F, 0.5F, 1, 1);
            icon(buffer, pose, 0.5F, -0.5F, 1, 0);
        } finally {
            stack.popPose();
        }
    }

    private static void icon(VertexConsumer buffer, Pose pose, float x, float y, float u, float v) {
        buffer.addVertex(pose.pose(), x, y, 0.0F)
                .setColor(-1)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0.0F, 0.0F, 1.0F);
    }

    public ResourceLocation getTextureLocation(TownsfolkEntity resident) {
        int count = resident.isFemale() ? 1 : 0;
        int quantity = Math.floorMod(resident.getSkin(), 4);
        return SKINS[count][quantity];
    }

    protected void scale(TownsfolkEntity resident, PoseStack pose, float factor) {
        float factor2 = resident.isChild() ? 0.58F : 0.9375F;
        pose.scale(factor2, factor2, factor2);
    }

    static {
        for (int index = 0; index < 2; index++) {
            for (int index2 = 0; index2 < 4; index2++) {
                SKINS[index][index2] =
                        Townsfolk.id(
                                "textures/entity/townsfolk/base_"
                                        + (index == 0 ? "male" : "female")
                                        + "_"
                                        + index2
                                        + ".png");
            }
        }
    }
}
