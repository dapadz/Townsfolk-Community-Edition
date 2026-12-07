package com.eli.townsfolk.client.render;

import com.eli.townsfolk.client.model.TownsfolkModel;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** A keepsake of the former job and a walking stick. Neither occupies a real equipment slot. */
final class RetirementLayer extends RenderLayer<TownsfolkEntity, TownsfolkModel> {
    RetirementLayer(RenderLayerParent<TownsfolkEntity, TownsfolkModel> parent) {
        super(parent);
    }

    @Override
    public void render(
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            TownsfolkEntity folk,
            float walk,
            float speed,
            float partial,
            float age,
            float yaw,
            float pitch) {
        if (folk.getProfession() != Profession.PENSIONER
                || folk.isInvisible()
                || folk.isSleeping()
                || folk.isBathing()
                || folk.inWeddingDress()
                || folk.getCostume() != 0) return;
        var model = getParentModel();
        var emblem = ModItems.CONTRACTS.get(folk.formerTrade());
        if (emblem != null) {
            pose.pushPose();
            try {
                model.root().translateAndRotate(pose);
                model.armourBody().translateAndRotate(pose);
                pose.translate(.142, .235, -.218);
                pose.mulPose(Axis.XP.rotationDegrees(180));
                pose.scale(.135F, .135F, .02F);
                Minecraft.getInstance()
                        .getItemRenderer()
                        .renderStatic(
                                emblem.toStack(),
                                ItemDisplayContext.FIXED,
                                light,
                                OverlayTexture.NO_OVERLAY,
                                pose,
                                buffers,
                                folk.level(),
                                0);
            } finally {
                pose.popPose();
            }
        }
        if (!TownsfolkModel.usesCane(folk)) return;
        pose.pushPose();
        try {
            model.root().translateAndRotate(pose);
            var arm = model.armourRightArm();
            arm.translateAndRotate(pose);
            pose.translate(-.0625, .565, 0);
            pose.mulPose(Axis.XP.rotation(-arm.xRot));
            double length = 1.5 - model.root().y / 16.0 - .125 - .565 * Math.cos(arm.xRot);
            piece(pose, buffers, light, Blocks.DARK_OAK_PLANKS, -.034, 0, -.035, .068, length, .07);
            piece(
                    pose,
                    buffers,
                    light,
                    Blocks.STRIPPED_SPRUCE_LOG,
                    -.045,
                    -.025,
                    -.18,
                    .09,
                    .08,
                    .28);
            piece(pose, buffers, light, Blocks.GOLD_BLOCK, -.04, .095, -.04, .08, .05, .08);
            piece(pose, buffers, light, Blocks.DEEPSLATE, -.04, length - .07, -.04, .08, .07, .08);
        } finally {
            pose.popPose();
        }
    }

    private static void piece(
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            Block block,
            double x,
            double y,
            double z,
            double w,
            double h,
            double d) {
        pose.pushPose();
        try {
            pose.translate(x, y, z);
            pose.scale((float) w, (float) h, (float) d);
            Minecraft.getInstance()
                    .getBlockRenderer()
                    .renderSingleBlock(
                            block.defaultBlockState(),
                            pose,
                            buffers,
                            light,
                            OverlayTexture.NO_OVERLAY,
                            net.neoforged.neoforge.client.model.data.ModelData.EMPTY,
                            null);
        } finally {
            pose.popPose();
        }
    }
}
