package com.eli.townsfolk.client.render;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;

/** Visual freight only. Farm & Charm still owns the wagon, including its private inventory. */
final class CourierCargo {
    private CourierCargo() {}

    static void render(
            TownsfolkEntity courier,
            float partial,
            PoseStack stack,
            MultiBufferSource buffers,
            int light) {
        var cart = courier.level().getEntity(courier.courierCartId());
        boolean wagon =
                cart != null
                        && cart.distanceToSqr(courier) < 225
                        && BuiltInRegistries.ENTITY_TYPE
                                .getKey(cart.getType())
                                .toString()
                                .equals("farm_and_charm:cart");
        if (!wagon && courier.isPassenger()) return;
        stack.pushPose();
        try {
            if (wagon) {
                var offset = cart.getPosition(partial).subtract(courier.getPosition(partial));
                stack.translate(offset.x, offset.y + .79, offset.z);
                stack.mulPose(
                        Axis.YP.rotationDegrees(-Mth.rotLerp(partial, cart.yRotO, cart.getYRot())));
                int crates = (courier.courierLoad() + 7) / 8;
                for (int i = 0; i < crates; i++)
                    crate(stack, buffers, light, (i % 2 - .5) * .46, (i / 2 - .5) * .46, .44F);
            } else {
                stack.mulPose(
                        Axis.YP.rotationDegrees(
                                -Mth.rotLerp(partial, courier.yBodyRotO, courier.yBodyRot)));
                stack.translate(0, .90, .43);
                crate(stack, buffers, light, 0, 0, .41F);
            }
        } finally {
            stack.popPose();
        }
    }

    private static void crate(
            PoseStack stack, MultiBufferSource buffers, int light, double x, double z, float size) {
        stack.pushPose();
        stack.translate(x - size / 2, 0, z - size / 2);
        stack.scale(size, size, size);
        Minecraft.getInstance()
                .getBlockRenderer()
                .renderSingleBlock(
                        Blocks.BARREL.defaultBlockState(),
                        stack,
                        buffers,
                        light,
                        OverlayTexture.NO_OVERLAY,
                        net.neoforged.neoforge.client.model.data.ModelData.EMPTY,
                        null);
        stack.popPose();
    }
}
