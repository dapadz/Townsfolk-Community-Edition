package com.eli.townsfolk.client;

import com.eli.townsfolk.client.model.TownsfolkModel;
import com.eli.townsfolk.client.render.ArmourLayer;
import com.eli.townsfolk.client.render.TownsfolkRenderer;
import com.eli.townsfolk.entity.ModEntities;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterLayerDefinitions;
import net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers;

/** Registers client-only rendering and presentation resources on the mod event bus. */
@EventBusSubscriber(modid = "townsfolk", value = Dist.CLIENT)
public class ClientSetup {
    @SubscribeEvent
    public static void onRegisterLayers(RegisterLayerDefinitions registerLayers) {
        registerLayers.registerLayerDefinition(
                ModModelLayers.TOWNSFOLK,
                () -> TownsfolkModel.createBodyLayer(CubeDeformation.NONE));
        registerLayers.registerLayerDefinition(
                ModModelLayers.TOWNSFOLK_OUTFIT,
                () -> TownsfolkModel.createBodyLayer(new CubeDeformation(0.28F)));
        registerLayers.registerLayerDefinition(
                ModModelLayers.TOWNSFOLK_ARMOUR_INNER, () -> ArmourLayer.createArmourLayer(0.5F));
        registerLayers.registerLayerDefinition(
                ModModelLayers.TOWNSFOLK_ARMOUR_OUTER, () -> ArmourLayer.createArmourLayer(1.0F));
    }

    @SubscribeEvent
    public static void onRegisterRenderers(RegisterRenderers registerRenderers) {
        registerRenderers.registerEntityRenderer(
                ModEntities.TOWNSFOLK.get(), TownsfolkRenderer::new);
        registerRenderers.registerEntityRenderer(ModEntities.SEAT.get(), NoopRenderer::new);
        registerRenderers.registerBlockEntityRenderer(
                com.eli.townsfolk.block.ModBlockEntities.GRAVESTONE.get(),
                com.eli.townsfolk.client.render.GraveInscription::new);
    }
}
