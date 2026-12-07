package com.eli.townsfolk.client.render;

import com.eli.townsfolk.client.model.TownsfolkModel;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Attach a visual basket to the free hand without touching the entity's equipment or inventory. */
final class ShoppingBasket extends RenderLayer<TownsfolkEntity, TownsfolkModel> {
    private static final ResourceLocation BASKET =
            ResourceLocation.fromNamespaceAndPath("farmersdelight", "wooden_basket");

    ShoppingBasket(RenderLayerParent<TownsfolkEntity, TownsfolkModel> parent) {
        super(parent);
    }

    @Override
    public void render(
            PoseStack stack,
            MultiBufferSource buffers,
            int light,
            TownsfolkEntity folk,
            float walk,
            float speed,
            float partial,
            float age,
            float yaw,
            float pitch) {
        if (folk.isInvisible()
                || folk.isSleeping()
                || folk.isPassenger()
                || !folk.isAlive()
                || !folk.getOffhandItem().isEmpty()
                || !(folk.getWorkStatus().getContents() instanceof TranslatableContents text)
                || !text.getKey().equals("village.home.unloading")) return;
        var basket =
                BuiltInRegistries.BLOCK
                        .getOptional(BASKET)
                        .orElse(Blocks.BARREL)
                        .defaultBlockState();
        if (basket.hasProperty(BlockStateProperties.FACING))
            basket = basket.setValue(BlockStateProperties.FACING, Direction.UP);
        stack.pushPose();
        try {
            getParentModel().translateToHand(folk.getMainArm().getOpposite(), stack);
            stack.translate(folk.getMainArm() == HumanoidArm.RIGHT ? .11 : -.11, .65, 0);
            stack.mulPose(Axis.XP.rotationDegrees(180));
            stack.scale(.37F, .37F, .37F);
            stack.translate(-.5, -1, -.5);
            Minecraft.getInstance()
                    .getBlockRenderer()
                    .renderSingleBlock(
                            basket,
                            stack,
                            buffers,
                            light,
                            OverlayTexture.NO_OVERLAY,
                            net.neoforged.neoforge.client.model.data.ModelData.EMPTY,
                            null);
        } finally {
            stack.popPose();
        }
    }
}
