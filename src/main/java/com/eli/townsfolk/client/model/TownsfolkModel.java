package com.eli.townsfolk.client.model;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.health.Diagnosis;
import com.eli.townsfolk.village.health.Hospital;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.ArmedModel;
import net.minecraft.client.model.HeadedModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.animal.horse.AbstractHorse;

/** Defines resident geometry and the poses used for movement and activity. */
public class TownsfolkModel extends HierarchicalModel<TownsfolkEntity>
        implements ArmedModel, HeadedModel {
    private final ModelPart root;
    private ModelPart[] allParts;
    private final ModelPart head;
    private final ModelPart nose;

    public void hideOutfitNose() {
        this.nose.visible = false;
    }

    public static boolean usesCane(TownsfolkEntity f) {
        return f.getProfession() == com.eli.townsfolk.entity.Profession.PENSIONER
                && Math.floorMod(f.getUUID().hashCode(), 4) == 0
                && !f.isPassenger()
                && !f.isSleeping()
                && !f.isBathing()
                && !f.inWeddingDress()
                && f.getCostume() == 0
                && f.getMainHandItem().isEmpty()
                && f.getAction() == TownsfolkEntity.Action.IDLE
                && !f.isInWater()
                && !f.isWorking();
    }

    private final ModelPart body;
    private final ModelPart rightArm;
    private final ModelPart leftArm;
    private final ModelPart rightLeg;
    private final ModelPart leftLeg;
    private float workSwing;
    private TownsfolkEntity.Action action = TownsfolkEntity.Action.IDLE;

    public TownsfolkModel(ModelPart root) {
        this.root = root;
        this.head = root.getChild("head");
        this.nose = this.head.getChild("nose");
        this.body = root.getChild("body");
        this.rightArm = root.getChild("right_arm");
        this.leftArm = root.getChild("left_arm");
        this.rightLeg = root.getChild("right_leg");
        this.leftLeg = root.getChild("left_leg");
    }

    public static LayerDefinition createBodyLayer(CubeDeformation cubeDeformation) {
        MeshDefinition meshDefinition = new MeshDefinition();
        PartDefinition root = meshDefinition.getRoot();
        PartDefinition partDefinition =
                root.addOrReplaceChild(
                        "head",
                        CubeListBuilder.create()
                                .texOffs(0, 0)
                                .addBox(-4.0F, -10.0F, -4.0F, 8.0F, 10.0F, 8.0F, cubeDeformation),
                        PartPose.offset(0.0F, 0.0F, 0.0F));
        partDefinition.addOrReplaceChild(
                "nose",
                CubeListBuilder.create()
                        .texOffs(0, 20)
                        .addBox(-1.0F, -1.0F, -6.0F, 2.0F, 4.0F, 2.0F, cubeDeformation),
                PartPose.offset(0.0F, -2.0F, 0.0F));
        root.addOrReplaceChild(
                "body",
                CubeListBuilder.create()
                        .texOffs(16, 20)
                        .addBox(-4.0F, 0.0F, -3.0F, 8.0F, 12.0F, 6.0F, cubeDeformation),
                PartPose.offset(0.0F, 0.0F, 0.0F));
        root.addOrReplaceChild(
                "right_arm",
                CubeListBuilder.create()
                        .texOffs(40, 0)
                        .addBox(-3.0F, -2.0F, -2.0F, 4.0F, 12.0F, 4.0F, cubeDeformation),
                PartPose.offset(-5.0F, 2.0F, 0.0F));
        root.addOrReplaceChild(
                "left_arm",
                CubeListBuilder.create()
                        .mirror()
                        .texOffs(0, 32)
                        .addBox(-1.0F, -2.0F, -2.0F, 4.0F, 12.0F, 4.0F, cubeDeformation),
                PartPose.offset(5.0F, 2.0F, 0.0F));
        root.addOrReplaceChild(
                "right_leg",
                CubeListBuilder.create()
                        .texOffs(16, 38)
                        .addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F, cubeDeformation),
                PartPose.offset(-2.0F, 12.0F, 0.0F));
        root.addOrReplaceChild(
                "left_leg",
                CubeListBuilder.create()
                        .mirror()
                        .texOffs(32, 38)
                        .addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F, cubeDeformation),
                PartPose.offset(2.0F, 12.0F, 0.0F));
        return LayerDefinition.create(meshDefinition, 64, 64);
    }

    @Override
    public ModelPart root() {
        return this.root;
    }

    @Override
    public ModelPart getHead() {
        return this.head;
    }

    public ModelPart armourHead() {
        return this.head;
    }

    public ModelPart armourBody() {
        return this.body;
    }

    public ModelPart armourRightArm() {
        return this.rightArm;
    }

    public ModelPart armourLeftArm() {
        return this.leftArm;
    }

    public ModelPart armourRightLeg() {
        return this.rightLeg;
    }

    public ModelPart armourLeftLeg() {
        return this.leftLeg;
    }

    public void prepareMobModel(
            TownsfolkEntity resident, float factor, float factor2, float factor3) {
        this.workSwing = resident.isWorking() ? 1.0F : 0.0F;
        this.action = resident.getAction();
    }

    public void setupAnim(
            TownsfolkEntity resident,
            float factor,
            float factor2,
            float factor3,
            float factor4,
            float factor5) {
        if (this.allParts == null) {
            this.allParts = this.root.getAllParts().toArray(ModelPart[]::new);
        }

        for (ModelPart modelPart : this.allParts) {
            modelPart.resetPose();
        }

        this.head.yRot = factor4 * (float) (Math.PI / 180.0);
        this.head.xRot = factor5 * (float) (Math.PI / 180.0);
        this.nose.visible = true;
        float factor6 = factor * 0.58F;
        float factor7 = Math.min(factor2, 1.0F);
        float stride = Mth.cos(factor6) * 1.15F * factor7;
        float factor8 = Math.max(0.0F, Mth.sin(factor6)) * 0.25F * factor7;
        this.rightLeg.xRot = stride;
        this.leftLeg.xRot = -stride;
        this.rightLeg.yRot = 0.0F;
        this.leftLeg.yRot = 0.0F;
        this.rightLeg.y = 12.0F - Math.max(0.0F, -stride) * 0.6F;
        this.leftLeg.y = 12.0F - Math.max(0.0F, stride) * 0.6F;
        this.rightArm.xRot = -stride * 0.85F;
        this.leftArm.xRot = stride * 0.85F;
        this.rightArm.zRot = 0.06F + Mth.abs(stride) * 0.05F;
        this.leftArm.zRot = -0.06F - Mth.abs(stride) * 0.05F;
        this.rightArm.yRot = 0.0F;
        this.leftArm.yRot = 0.0F;
        this.body.yRot = -stride * 0.09F;
        this.body.xRot = factor7 * 0.06F;
        this.head.yRot = this.head.yRot - this.body.yRot;
        this.root.y = Mth.abs(Mth.cos(factor6)) * -0.9F * factor7 + factor8;
        if (!resident.isSleeping() && !resident.isPassenger()) {
            Diagnosis condition = Hospital.condition(resident);
            if (condition == Diagnosis.BRUISE || condition == Diagnosis.FRACTURE) {
                this.leftLeg.xRot *= .36F;
                this.root.y += Math.max(stride, 0) * .75F;
                this.body.zRot = .12F * factor7;
            }
            if (resident.getProfession() == com.eli.townsfolk.entity.Profession.PENSIONER) {
                this.body.xRot += .08F;
                this.leftLeg.xRot *= .83F;
                this.rightLeg.xRot *= .83F;
            }
            if ((condition == Diagnosis.COLD || condition == Diagnosis.FLU)
                    && action == TownsfolkEntity.Action.IDLE) {
                float t = (factor3 + Math.floorMod(resident.getId(), 120)) % 120;
                if (t < 18) {
                    float cough = Mth.sin(t * (float) Math.PI / 18);
                    this.head.xRot += cough * .36F;
                    this.body.xRot += cough * .22F;
                    this.rightArm.xRot -= cough * 1.97F;
                    this.rightArm.yRot -= cough * .56F;
                }
            }
        }
        if (resident.isSleeping()) {
            this.rightArm.xRot = -0.3F;
            this.leftArm.xRot = -0.3F;
            this.rightLeg.xRot = 0.0F;
            this.leftLeg.xRot = 0.0F;
            this.head.xRot = 0.0F;
            this.head.yRot = 0.0F;
        } else if (resident.isPassenger() && resident.getVehicle() instanceof AbstractHorse horse) {
            this.rightLeg.xRot = -1.4137167F;
            this.leftLeg.xRot = -1.4137167F;
            this.rightLeg.yRot = (float) (Math.PI / 10);
            this.leftLeg.yRot = (float) (-Math.PI / 10);
            this.rightLeg.zRot = 0.07853982F;
            this.leftLeg.zRot = -0.07853982F;
            this.rightLeg.y = 12.0F;
            this.leftLeg.y = 12.0F;
            float factor9 =
                    Mth.sin(horse.walkAnimation.position() * 0.6F)
                            * Math.min(horse.walkAnimation.speed(), 1.0F)
                            * 0.12F;
            this.rightArm.xRot = -0.72F + factor9;
            this.leftArm.xRot = -0.72F - factor9;
            this.rightArm.yRot = -0.14F;
            this.leftArm.yRot = 0.14F;
            this.rightArm.zRot = 0.1F;
            this.leftArm.zRot = -0.1F;
            this.body.xRot = 0.06F + factor9 * 0.4F;
            this.body.yRot = 0.0F;
            this.root.y = 0.0F;
        } else {
            float factor10 = Mth.sin(factor3 * 0.06F) * 0.02F;
            this.body.xRot += factor10 * 0.5F;
            this.rightArm.xRot += factor10;
            this.leftArm.xRot += factor10;
            this.head.zRot = Mth.sin(factor3 * 0.045F) * 0.02F;
            switch (this.action) {
                case EAT:
                    float factor11 = Mth.sin(factor3 * 0.7F);
                    this.rightArm.xRot = -2.0F + factor11 * 0.12F;
                    this.rightArm.yRot = -0.35F;
                    this.rightArm.zRot = 0.25F;
                    this.leftArm.xRot = -0.15F;
                    this.head.xRot += 0.18F + factor11 * 0.05F;
                    return;
                case CHAT:
                    float factor12 = factor3 * 0.22F;
                    this.rightArm.xRot = -0.55F + Mth.sin(factor12) * 0.35F;
                    this.rightArm.zRot = -0.25F - Mth.cos(factor12 * 0.7F) * 0.1F;
                    this.leftArm.xRot = -0.25F + Mth.sin(factor12 + 2.1F) * 0.2F;
                    this.leftArm.zRot = 0.18F;
                    this.head.yRot = this.head.yRot + Mth.sin(factor3 * 0.09F) * 0.22F;
                    this.head.xRot = this.head.xRot + Mth.sin(factor3 * 0.17F) * 0.08F;
                    this.body.yRot = Mth.sin(factor3 * 0.06F) * 0.05F;
                    return;
                case CRAFT:
                    float factor13 = factor3 * 0.55F;
                    this.rightArm.xRot = -1.15F + Mth.sin(factor13) * 0.3F;
                    this.leftArm.xRot = -1.15F - Mth.sin(factor13) * 0.3F;
                    this.rightArm.zRot = 0.3F;
                    this.leftArm.zRot = -0.3F;
                    this.head.xRot += 0.35F;
                    this.body.xRot = 0.18F;
                    return;
                case DANCE:
                    this.body.yRot = Mth.sin(factor3 * 0.18F) * 0.35F;
                    this.rightArm.zRot = 0.9F + Mth.sin(factor3 * 0.22F) * 0.45F;
                    this.leftArm.zRot = -0.9F - Mth.sin(factor3 * 0.22F) * 0.45F;
                    this.rightLeg.xRot = Mth.sin(factor3 * 0.22F) * 0.55F;
                    this.leftLeg.xRot = -this.rightLeg.xRot;
                    this.head.zRot = Mth.sin(factor3 * 0.18F) * 0.15F;
                    return;
                case FLUTE:
                    float factor14 = factor3 * 0.25F;
                    this.rightArm.xRot = -1.985F;
                    this.rightArm.yRot = 0.858F;
                    this.rightArm.zRot = 0.0F;
                    this.leftArm.xRot = -1.984F;
                    this.leftArm.yRot = 1.077F;
                    this.leftArm.zRot = 0.0F;
                    this.head.xRot = this.head.xRot + (0.08F + Mth.sin(factor14 * 2.0F) * 0.03F);
                    this.head.yRot += -0.12F;
                    this.head.zRot = this.head.zRot + (0.05F + Mth.sin(factor14) * 0.06F);
                    float factor15 = Mth.sin(factor14);
                    this.body.zRot = factor15 * 0.11F;
                    this.body.yRot = Mth.sin(factor14 * 0.5F) * 0.16F;
                    this.root.y = Mth.abs(Mth.cos(factor14)) * -1.3F;
                    this.rightLeg.xRot = Mth.sin(factor14) * 0.22F;
                    this.leftLeg.xRot = -Mth.sin(factor14) * 0.22F;
                    return;
                case BLESS:
                    float factor16 = factor3 * 0.07F;
                    float factor17 = Mth.sin(factor16) * 0.09F;
                    this.rightArm.xRot = -2.25F + factor17;
                    this.leftArm.xRot = -2.25F + factor17;
                    this.rightArm.yRot = 0.22F;
                    this.leftArm.yRot = -0.22F;
                    this.rightArm.zRot = -0.38F - factor17 * 0.4F;
                    this.leftArm.zRot = 0.38F + factor17 * 0.4F;
                    this.head.xRot = -0.34F + Mth.sin(factor16 * 1.3F) * 0.04F;
                    this.head.yRot = 0.0F;
                    this.head.zRot = 0.0F;
                    this.body.xRot = -0.07F;
                    this.rightLeg.xRot = 0.0F;
                    this.leftLeg.xRot = 0.0F;
                    this.root.y = Mth.sin(factor16 * 0.8F) * -0.5F;
                    return;
                case SIT:
                    this.rightLeg.xRot = -1.35F;
                    this.leftLeg.xRot = -1.35F;
                    this.rightLeg.zRot = 0.08F;
                    this.leftLeg.zRot = -0.08F;
                    this.rightArm.xRot = -0.45F + factor10;
                    this.leftArm.xRot = -0.45F + factor10;
                    this.rightArm.zRot = 0.18F;
                    this.leftArm.zRot = -0.18F;
                    this.body.xRot = 0.05F;
                    return;
                case DRINK:
                    float factor18 = factor3 * 0.12F;
                    float factor19 = (Mth.sin(factor18) + 1.0F) * 0.5F;
                    this.rightLeg.xRot = -1.35F;
                    this.leftLeg.xRot = -1.35F;
                    this.rightArm.xRot = -0.5F - factor19 * 1.45F;
                    this.rightArm.yRot = -0.25F * factor19;
                    this.rightArm.zRot = 0.22F - factor19 * 0.1F;
                    this.leftArm.xRot = -0.45F;
                    this.leftArm.zRot = -0.18F;
                    this.head.xRot += factor19 * 0.22F;
                    this.body.xRot = 0.05F;
                    return;
                case STUDY:
                    if (this.riding) this.leftLeg.xRot = this.rightLeg.xRot = -1.35F;
                    float turn =
                            Mth.sin(Mth.clamp((factor3 % 120 - 100) / 18, 0, 1) * (float) Math.PI);
                    this.rightArm.xRot = -1.17F - turn * .28F;
                    this.rightArm.yRot = -.27F - turn * .32F;
                    this.leftArm.xRot = -1.17F;
                    this.leftArm.yRot = .27F;
                    this.head.xRot = .38F + factor10;
                    this.head.yRot *= .32F;
                    this.body.xRot = .1F;
                    return;
                case FISH:
                    this.rightArm.xRot = -1.45F;
                    this.rightArm.zRot = 0.1F;
                    this.leftArm.xRot = -1.25F;
                    this.leftArm.zRot = -0.1F;
                    this.head.xRot += 0.12F;
                    return;
                default:
                    if (this.workSwing > 0.0F) {
                        float factor20 = factor3 * 0.45F;
                        this.rightArm.xRot = -1.2F + Mth.sin(factor20) * 0.9F;
                        this.rightArm.zRot = 0.15F;
                        this.leftArm.xRot = -0.35F + Mth.sin(factor20) * 0.25F;
                        this.leftArm.zRot = -0.1F;
                        this.body.xRot = 0.12F;
                    }

                    if (this.attackTime > 0.0F) {
                        float attackTime = this.attackTime;
                        float factor21 = Mth.sin(Mth.sqrt(attackTime) * (float) (Math.PI * 2));
                        this.rightArm.xRot = -1.8F + factor21 * 0.6F;
                        this.rightArm.zRot = 0.0F;
                    }

                    if (!resident.getMainHandItem().isEmpty()
                            && this.workSwing == 0.0F
                            && this.attackTime <= 0.0F) {
                        this.rightArm.xRot = this.rightArm.xRot * 0.5F - 0.5F;
                    }
                    if (usesCane(resident)) {
                        this.rightArm.xRot = -.56F - stride * .24F;
                        this.rightArm.zRot = this.rightArm.yRot = 0;
                    }
            }
        }
    }

    @Override
    public void translateToHand(HumanoidArm humanoidArm, PoseStack pose) {
        ModelPart modelPart = humanoidArm == HumanoidArm.RIGHT ? this.rightArm : this.leftArm;
        modelPart.translateAndRotate(pose);
        if (this.action == TownsfolkEntity.Action.FLUTE && humanoidArm == HumanoidArm.RIGHT) {
            this.placeFlute(modelPart, pose);
        }
    }

    private void placeFlute(ModelPart modelPart, PoseStack pose) {
        pose.mulPose(Axis.XP.rotation(-modelPart.xRot));
        pose.mulPose(Axis.YP.rotation(-modelPart.yRot));
        pose.mulPose(Axis.ZP.rotation(-modelPart.zRot));
        pose.translate(-0.1731F, -0.375F, -0.95F);
        pose.mulPose(Axis.XP.rotationDegrees(90.0F));
    }
}
