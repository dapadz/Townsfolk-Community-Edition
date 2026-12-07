package com.eli.townsfolk;

import com.eli.townsfolk.block.ModBlockEntities;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.item.ModItems;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig.Type;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

/**
 * Registers the mod's common components, configuration and lifecycle listeners on both logical
 * sides.
 */
@Mod("townsfolk")
public class Townsfolk {
    public static final String MODID = "townsfolk";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Townsfolk(IEventBus bus, ModContainer modContainer) {
        ModEntities.ENTITIES.register(bus);
        ModBlocks.BLOCKS.register(bus);
        ModBlockEntities.TYPES.register(bus);
        ModItems.ITEMS.register(bus);
        ModComponents.COMPONENTS.register(bus);
        ModItems.TABS.register(bus);
        modContainer.registerConfig(Type.COMMON, TownsfolkConfig.SPEC);
        bus.addListener(Townsfolk::commonSetup);
        LOGGER.info("Townsfolk loaded - your villages are about to get a lot busier.");
    }

    private static void commonSetup(FMLCommonSetupEvent event) {}

    public static ResourceLocation id(String text) {
        return ResourceLocation.fromNamespaceAndPath("townsfolk", text);
    }
}
