package com.eli.townsfolk.text;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.item.ContractItem;
import com.eli.townsfolk.item.EmblemItem;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.MinecraftServer;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
class ServerLocalizationTest {
    @Test
    void serverLoadsModResourcesAndAllRegisteredItemTooltipsHaveTranslations(
            MinecraftServer server) {
        // The ephemeral server loads registries/datapacks without creating a world.
        assertNotNull(ModEntities.TOWNSFOLK.get());
        assertFalse(server.getRecipeManager().getRecipes().isEmpty());
        var translations =
                JsonParser.parseReader(
                                new InputStreamReader(
                                        getClass()
                                                .getResourceAsStream(
                                                        "/assets/townsfolk/lang/ru_ru.json"),
                                        StandardCharsets.UTF_8))
                        .getAsJsonObject();
        int checked = 0;
        for (var item : BuiltInRegistries.ITEM) {
            if (!BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("townsfolk")) continue;
            assertTrue(translations.has(item.getDescriptionId()), item.getDescriptionId());
            if (item instanceof ContractItem contract)
                assertTrue(
                        translations.has(
                                "tooltip.townsfolk.profession." + contract.profession.key()));
            if (item instanceof EmblemItem emblem) {
                assertTrue(translations.has("tooltip.townsfolk.building." + emblem.type.key()));
                if (BuildingScanner.needsWorkstations(emblem.type))
                    assertTrue(
                            translations.has("tooltip.townsfolk.workstation." + emblem.type.key()));
            }
            checked++;
        }
        assertTrue(checked > 40);
        var buffer =
                new RegistryFriendlyByteBuf(
                        Unpooled.buffer(),
                        server.registryAccess(),
                        net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
        try {
            var status = Text.t("text.townsfolk.status.caravan_guard");
            ComponentSerialization.STREAM_CODEC.encode(buffer, status);
            assertEquals(
                    Text.encode(status),
                    Text.encode(ComponentSerialization.STREAM_CODEC.decode(buffer)));
        } finally {
            buffer.release();
        }
    }
}
