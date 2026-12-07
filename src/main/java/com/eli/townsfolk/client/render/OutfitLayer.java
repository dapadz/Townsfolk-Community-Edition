package com.eli.townsfolk.client.render;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.model.TownsfolkModel;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Renders the resident's current outfit over the base model. */
public class OutfitLayer extends RenderLayer<TownsfolkEntity, TownsfolkModel> {
    private static final Map<Profession, ResourceLocation> TEXTURES =
            new EnumMap<>(Profession.class);
    private static final ResourceLocation[] COSTUMES = new ResourceLocation[4];
    private static final ResourceLocation[] TRAVELLERS = new ResourceLocation[4];
    private static final ResourceLocation BRIDE;
    private static final ResourceLocation GROOM;
    private final TownsfolkModel outfitModel;
    private static boolean disabled;

    public OutfitLayer(
            RenderLayerParent<TownsfolkEntity, TownsfolkModel> renderLayerParent,
            TownsfolkModel outfitModel) {
        super(renderLayerParent);
        this.outfitModel = outfitModel;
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
        if (!disabled) {
            try {
                this.drawOutfit(
                        pose,
                        multiBufferSource,
                        mouseY,
                        resident,
                        factor,
                        factor2,
                        factor3,
                        factor4,
                        factor5,
                        factor6);
            } catch (Throwable throwable) {
                disabled = true;
                Townsfolk.LOGGER.error(
                        "Townsfolk: profession-outfit rendering failed and has been switched off for this session. Villagers will show their plain skins. Please report this with the stack trace below.",
                        throwable);
            }
        }
    }

    private static final ResourceLocation[] BATH = {outfit("bath"), outfit("bath_female")};
    private static final ResourceLocation DRESSING = outfit("dressing");
    private static final ResourceLocation[][] ELDERS = {
        variants("pensioner", 4), variants("pensioner_female", 4)
    };
    private static final Map<Profession, ResourceLocation[]> UNIFORMS =
            new EnumMap<>(Profession.class);

    private static ResourceLocation outfit(String key) {
        return Townsfolk.id("textures/entity/townsfolk/outfit/" + key + ".png");
    }

    private static ResourceLocation[] variants(String name, int count) {
        ResourceLocation[] options = new ResourceLocation[count];
        for (int i = 0; i < count; i++) options[i] = outfit(i == 0 ? name : name + "_" + i);
        return options;
    }

    private ResourceLocation clothing(TownsfolkEntity folk) {
        int sex = folk.isFemale() ? 1 : 0;
        if (folk.isBathing()) return BATH[sex];
        if (folk.inWeddingDress()) return folk.isFemale() ? BRIDE : GROOM;
        int costume = folk.getCostume();
        if (costume == 99) return TEXTURES.get(Profession.EXPLORER);
        if (costume == 98) return TEXTURES.get(Profession.GUARD);
        if (costume > 0) return COSTUMES[(costume - 1) % COSTUMES.length];
        Profession role = folk.getProfession();
        ResourceLocation[] options =
                switch (role) {
                    case VISITOR -> TRAVELLERS;
                    case PENSIONER -> ELDERS[sex];
                    default -> UNIFORMS.get(role);
                };
        if (options != null)
            return options[Math.floorMod(folk.getUUID().hashCode(), options.length)];
        return TEXTURES.get(role);
    }

    private void drawOutfit(
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            TownsfolkEntity folk,
            float swing,
            float speed,
            float partialTick,
            float age,
            float yaw,
            float pitch) {
        if (folk.isInvisible()) return;
        var texture = clothing(folk);
        if (texture == null) return;
        this.outfitModel.attackTime = this.getParentModel().attackTime;
        this.outfitModel.riding = this.getParentModel().riding;
        this.outfitModel.young = this.getParentModel().young;
        this.outfitModel.prepareMobModel(folk, swing, speed, partialTick);
        this.outfitModel.setupAnim(folk, swing, speed, age, yaw, pitch);
        this.outfitModel.hideOutfitNose();
        draw(pose, buffers, light, texture);
        if (com.eli.townsfolk.village.health.Hospital.bandaged(folk))
            draw(pose, buffers, light, DRESSING);
    }

    private void draw(
            PoseStack pose, MultiBufferSource buffers, int light, ResourceLocation texture) {
        VertexConsumer vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(texture));
        this.outfitModel.renderToBuffer(pose, vertices, light, OverlayTexture.NO_OVERLAY, -1);
    }

    static {
        for (Profession profession : Profession.values()) {
            TEXTURES.put(profession, outfit(profession.key()));
            if (profession.assignable) UNIFORMS.put(profession, variants(profession.key(), 3));
        }

        BRIDE = Townsfolk.id("textures/entity/townsfolk/outfit/wedding_bride.png");

        for (int index = 0; index < COSTUMES.length; index++) {
            COSTUMES[index] =
                    Townsfolk.id("textures/entity/townsfolk/outfit/festive_" + index + ".png");
        }

        for (int index2 = 0; index2 < TRAVELLERS.length; index2++) {
            TRAVELLERS[index2] =
                    Townsfolk.id("textures/entity/townsfolk/outfit/visitor_" + index2 + ".png");
        }

        GROOM = Townsfolk.id("textures/entity/townsfolk/outfit/wedding_groom.png");
    }
}
