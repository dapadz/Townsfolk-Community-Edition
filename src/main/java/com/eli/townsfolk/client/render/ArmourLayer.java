package com.eli.townsfolk.client.render;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.ModModelLayers;
import com.eli.townsfolk.client.model.TownsfolkModel;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ArmorMaterial.Layer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;

/** Renders equipped armor on the resident model. */
public class ArmourLayer extends RenderLayer<TownsfolkEntity, TownsfolkModel> {
    private static final EquipmentSlot[] WORN =
            new EquipmentSlot[] {
                EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD
            };
    private final HumanoidModel<TownsfolkEntity> inner;
    private final HumanoidModel<TownsfolkEntity> outer;
    private static boolean disabled;

    public ArmourLayer(
            RenderLayerParent<TownsfolkEntity, TownsfolkModel> renderLayerParent,
            EntityModelSet entityModelSet) {
        super(renderLayerParent);
        this.inner =
                new HumanoidModel<>(
                        entityModelSet.bakeLayer(ModModelLayers.TOWNSFOLK_ARMOUR_INNER));
        this.outer =
                new HumanoidModel<>(
                        entityModelSet.bakeLayer(ModModelLayers.TOWNSFOLK_ARMOUR_OUTER));
    }

    public static LayerDefinition createArmourLayer(float factor) {
        MeshDefinition meshDefinition = HumanoidModel.createMesh(new CubeDeformation(factor), 0.0F);
        meshDefinition
                .getRoot()
                .addOrReplaceChild(
                        "body",
                        CubeListBuilder.create()
                                .texOffs(16, 16)
                                .addBox(
                                        -4.0F,
                                        0.0F,
                                        -2.0F,
                                        8.0F,
                                        12.0F,
                                        4.0F,
                                        new CubeDeformation(factor, factor, factor + 1.05F)),
                        PartPose.ZERO);
        return LayerDefinition.create(meshDefinition, 64, 32);
    }

    public void render(
            PoseStack pose,
            MultiBufferSource multiBufferSource,
            int mouseY,
            TownsfolkEntity resident,
            float factor,
            float factor2,
            float factor3,
            float factor4,
            float factor5,
            float factor6) {
        if (!disabled && !resident.isBathing()) {
            try {
                this.renderArmour(pose, multiBufferSource, mouseY, resident);
            } catch (Throwable throwable) {
                disabled = true;
                Townsfolk.LOGGER.error(
                        "Townsfolk: worn-armour rendering failed and has been switched off for this session. Guards will keep their armour's protection but will not be seen wearing it. Please report this with the stack trace below.",
                        throwable);
            }
        }
    }

    private void renderArmour(
            PoseStack pose,
            MultiBufferSource multiBufferSource,
            int count,
            TownsfolkEntity resident) {
        for (EquipmentSlot slot : WORN) {
            ItemStack itemBySlot = resident.getItemBySlot(slot);
            if (itemBySlot.getItem() instanceof ArmorItem armorItem
                    && armorItem.getEquipmentSlot() == slot) {
                List<Layer> layers;
                try {
                    ArmorMaterial value = armorItem.getMaterial().value();
                    layers = value.layers();
                } catch (RuntimeException runtimeException) {
                    continue;
                }

                if (layers != null && !layers.isEmpty()) {
                    HumanoidModel<TownsfolkEntity> humanoidModel =
                            slot == EquipmentSlot.LEGS ? this.inner : this.outer;
                    this.poseFromTownsfolk(humanoidModel, resident);
                    showOnly(humanoidModel, slot);
                    boolean enabled = false;

                    for (Layer layer : layers) {
                        ResourceLocation key;
                        try {
                            key = layer.texture(slot == EquipmentSlot.LEGS);
                        } catch (RuntimeException runtimeException2) {
                            continue;
                        }

                        if (key != null) {
                            int quantity =
                                    layer.dyeable()
                                            ? DyedItemColor.getOrDefault(itemBySlot, -6265536)
                                            : -1;
                            VertexConsumer buffer =
                                    multiBufferSource.getBuffer(RenderType.armorCutoutNoCull(key));
                            humanoidModel.renderToBuffer(
                                    pose, buffer, count, OverlayTexture.NO_OVERLAY, quantity);
                            enabled = true;
                        }
                    }

                    if (enabled && itemBySlot.hasFoil()) {
                        humanoidModel.renderToBuffer(
                                pose,
                                ItemRenderer.getArmorFoilBuffer(
                                        multiBufferSource, RenderType.armorEntityGlint(), false),
                                count,
                                OverlayTexture.NO_OVERLAY,
                                -1);
                    }
                }
            }
        }
    }

    private void poseFromTownsfolk(
            HumanoidModel<TownsfolkEntity> humanoidModel, TownsfolkEntity resident) {
        TownsfolkModel parentModel = this.getParentModel();
        humanoidModel.young = parentModel.young;
        humanoidModel.riding = parentModel.riding;
        humanoidModel.attackTime = parentModel.attackTime;
        humanoidModel.crouching = false;
        copy(parentModel.armourHead(), humanoidModel.head);
        copy(parentModel.armourHead(), humanoidModel.hat);
        copy(parentModel.armourBody(), humanoidModel.body);
        copy(parentModel.armourRightArm(), humanoidModel.rightArm);
        copy(parentModel.armourLeftArm(), humanoidModel.leftArm);
        copy(parentModel.armourRightLeg(), humanoidModel.rightLeg);
        copy(parentModel.armourLeftLeg(), humanoidModel.leftLeg);
    }

    private static void copy(ModelPart modelPart, ModelPart modelPart2) {
        modelPart2.copyFrom(modelPart);
    }

    private static void showOnly(HumanoidModel<TownsfolkEntity> humanoidModel, EquipmentSlot slot) {
        humanoidModel.setAllVisible(false);
        switch (slot) {
            case HEAD:
                humanoidModel.head.visible = true;
                humanoidModel.hat.visible = true;
                break;
            case CHEST:
                humanoidModel.body.visible = true;
                humanoidModel.rightArm.visible = true;
                humanoidModel.leftArm.visible = true;
                break;
            case LEGS:
                humanoidModel.body.visible = true;
                humanoidModel.rightLeg.visible = true;
                humanoidModel.leftLeg.visible = true;
                break;
            case FEET:
                humanoidModel.rightLeg.visible = true;
                humanoidModel.leftLeg.visible = true;
        }
    }
}
