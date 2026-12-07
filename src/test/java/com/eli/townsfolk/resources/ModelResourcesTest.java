package com.eli.townsfolk.resources;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Trace registered content to local files without loading any client classes on the test server.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class ModelResourcesTest {
    private static final String NAMESPACE = "townsfolk";
    private static final String PREFIX = NAMESPACE + ":";
    private static final Path ASSETS =
            Path.of(
                    System.getProperty("townsfolk.projectDir"),
                    "src/main/resources/assets",
                    NAMESPACE);

    private final Set<Path> reached = new HashSet<>();
    private final Set<String> resolving = new LinkedHashSet<>();
    private final Map<String, Map<String, String>> loaded = new HashMap<>();

    @Test
    void registeredBlocksAndItemsReachEveryLocalModelAndSprite(MinecraftServer server)
            throws IOException {
        assertNotNull(server);
        // Iterate values so a migration alias does not require the old item model.
        for (var block : BuiltInRegistries.BLOCK) {
            var id = BuiltInRegistries.BLOCK.getKey(block);
            if (!id.getNamespace().equals(NAMESPACE)) continue;
            var state = read("blockstates/" + id.getPath() + ".json", id.toString());
            assertTrue(state.has("variants") || state.has("multipart"), id.toString());
            references(state, id.toString());
        }
        for (var item : BuiltInRegistries.ITEM) {
            var id = BuiltInRegistries.ITEM.getKey(item);
            if (id.getNamespace().equals(NAMESPACE)) {
                model(PREFIX + "item/" + id.getPath(), id.toString());
            }
        }

        checkCoverage("blockstates", ".json");
        checkCoverage("models", ".json");
        // Entity layers, HUD icons and screens load separate textures dynamically.
        checkCoverage("textures/block", ".png");
        checkCoverage("textures/item", ".png");
    }

    @Test
    void baseSkinsAndSpecialOutfitsAreReadable() throws IOException {
        String base = PREFIX + "entity/townsfolk/";
        for (int i = 0; i < 4; i++) {
            texture(base + "base_female_" + i, "TownsfolkRenderer");
            texture(base + "base_male_" + i, "TownsfolkRenderer");
            texture(base + "outfit/visitor_" + i, "OutfitLayer");
            texture(base + "outfit/festive_" + i, "OutfitLayer");
        }
        texture(base + "outfit/wedding_groom", "OutfitLayer");
        texture(base + "outfit/wedding_bride", "OutfitLayer");
    }

    private JsonObject read(String name, String owner) throws IOException {
        var path = ASSETS.resolve(name);
        assertTrue(Files.isRegularFile(path), () -> owner + " references missing " + name);
        reached.add(path);
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }

    /** Variants, multipart apply lists and item overrides may all contain weighted model arrays. */
    private void references(JsonElement node, String owner) throws IOException {
        if (node.isJsonArray()) {
            for (var choice : node.getAsJsonArray()) references(choice, owner);
        } else if (node.isJsonObject()) {
            for (var entry : node.getAsJsonObject().entrySet()) {
                if (entry.getKey().equals("model")) model(entry.getValue().getAsString(), owner);
                else references(entry.getValue(), owner);
            }
        }
    }

    /** Inherit the parent's texture slots, then apply replacements from this model. */
    private Map<String, String> model(String id, String owner) throws IOException {
        if (!id.startsWith(PREFIX)) return Map.of();
        if (loaded.containsKey(id)) return loaded.get(id);
        assertTrue(resolving.add(id), () -> "Model cycle " + resolving + " -> " + id);
        var model = read("models/" + id.substring(PREFIX.length()) + ".json", owner);
        var slots = new HashMap<String, String>();
        if (model.has("parent")) slots.putAll(model(model.get("parent").getAsString(), id));
        if (model.has("textures")) {
            model.getAsJsonObject("textures")
                    .entrySet()
                    .forEach(entry -> slots.put(entry.getKey(), entry.getValue().getAsString()));
        }
        for (String value : slots.values()) resolveTexture(value, slots, id);
        if (model.has("elements")) {
            for (var element : model.getAsJsonArray("elements")) {
                var faces = element.getAsJsonObject().getAsJsonObject("faces");
                for (var face : faces.entrySet()) {
                    var value = face.getValue().getAsJsonObject().get("texture");
                    assertNotNull(value, id);
                    resolveTexture(value.getAsString(), slots, id);
                }
            }
        }
        if (model.has("overrides")) references(model.get("overrides"), id);
        loaded.put(id, slots);
        resolving.remove(id);
        return slots;
    }

    private void resolveTexture(String value, Map<String, String> slots, String owner)
            throws IOException {
        int remaining = slots.size();
        while (value.startsWith("#")) {
            assertTrue(remaining-- > 0, owner + " has a texture cycle at " + value);
            String next = slots.get(value.substring(1));
            assertNotNull(next, owner + " lacks texture slot " + value);
            value = next;
        }
        texture(value, owner);
    }

    private void texture(String id, String owner) throws IOException {
        if (!id.startsWith(PREFIX)) return;
        var path = ASSETS.resolve("textures/" + id.substring(PREFIX.length()) + ".png");
        if (!reached.add(path)) return;
        assertTrue(Files.isRegularFile(path), () -> owner + " references missing " + id);
        assertNotNull(ImageIO.read(path.toFile()), () -> "Unreadable texture " + path);
    }

    private void checkCoverage(String directory, String suffix) throws IOException {
        try (var files = Files.walk(ASSETS.resolve(directory))) {
            var unused =
                    files.filter(path -> path.toString().endsWith(suffix))
                            .filter(path -> !reached.contains(path))
                            .map(ASSETS::relativize)
                            .sorted()
                            .toList();
            assertTrue(unused.isEmpty(), () -> "Unreachable resources " + unused);
        }
    }
}
