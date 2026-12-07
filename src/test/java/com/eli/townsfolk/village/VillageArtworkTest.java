package com.eli.townsfolk.village;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.building.BuildingType;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** Validate the decoded assets that the item models and outfit renderer actually reference. */
class VillageArtworkTest {
    private static final Path ASSETS =
            Path.of(
                    System.getProperty("townsfolk.projectDir"),
                    "src/main/resources/assets/townsfolk");

    private static JsonObject json(String path) throws IOException {
        return JsonParser.parseString(Files.readString(ASSETS.resolve(path + ".json")))
                .getAsJsonObject();
    }

    private static BufferedImage sprite(String id, int size, Map<IntBuffer, String> seen)
            throws IOException {
        var image = ImageIO.read(ASSETS.resolve("textures/" + id + ".png").toFile());
        assertNotNull(image, id);
        assertEquals(size, image.getWidth(), id);
        assertEquals(size, image.getHeight(), id);
        int[] pixels = image.getRGB(0, 0, size, size, null, 0, size);
        boolean hasInk = false;
        for (int pixel : pixels) {
            int alpha = pixel >>> 24;
            if (alpha != 0 && alpha != 255) fail(id + " has translucent edge pixels");
            if (alpha == 255) hasInk = true;
        }
        assertTrue(hasInk, id);
        // Pixel comparison avoids treating a different PNG compression level as different art.
        assertNull(seen.put(IntBuffer.wrap(pixels), id), "Duplicate of " + id);
        return image;
    }

    private static BufferedImage item(String name, int size, Map<IntBuffer, String> seen)
            throws IOException {
        var layers = json("models/item/" + name).getAsJsonObject("textures");
        assertEquals("townsfolk:item/" + name, layers.get("layer0").getAsString(), name);
        return sprite("item/" + name, size, seen);
    }

    @Test
    void everyEmblemAndContractHasItsOwnSymbolAndSharedFrame() throws IOException {
        var seen = new HashMap<IntBuffer, String>();
        for (var type : BuildingType.values()) {
            var image = item("emblem_" + type.key(), 64, seen);
            for (int x : new int[] {6, 53})
                for (int y : new int[] {6, 53}) {
                    assertEquals(0xffffea99, image.getRGB(x, y), type.key());
                }
            assertEquals(0, image.getRGB(0, 0), type.key());
        }
        for (var role : Profession.values())
            if (role.assignable) {
                var image = item("contract_" + role.key(), 64, seen);
                assertEquals(0xffedd5a1, image.getRGB(13, 14), role.key());
                assertEquals(0xffff8a66, image.getRGB(41, 45), role.key());
                assertEquals(0, image.getRGB(0, 0), role.key());
            }
    }

    @Test
    void everyResidentHasClothesIncludingRetireesAndBathers() throws IOException {
        var seen = new HashMap<IntBuffer, String>();
        String base = "entity/townsfolk/outfit/";
        for (var role : Profession.values())
            assertTrue(
                    Files.isRegularFile(ASSETS.resolve("textures/" + base + role.key() + ".png")),
                    role.key());
        for (String name : List.of("bath", "bath_female", "pensioner", "pensioner_female")) {
            for (int i = 0; i < (name.startsWith("bath") ? 1 : 4); i++) {
                var image = sprite(base + name + (i == 0 ? "" : "_" + i), 256, seen);
                bare(image, name, 0, 80, 32, 24);
                for (int x = 64; x < 176; x++)
                    for (int y = 104; y < 152; y++)
                        assertEquals(255, image.getRGB(x, y) >>> 24, name);
            }
        }
        sprite(base + "dressing", 256, seen);
        for (String name :
                List.of(
                        "herbal_tea",
                        "bandage",
                        "healing_salve",
                        "fever_tonic",
                        "splint",
                        "recovery_broth",
                        "potent_remedy")) item(name, 16, seen);
    }

    @Test
    void uniformsAreDistinctAndLeaveHeadsAndHandsBare() throws IOException {
        var seen = new HashMap<IntBuffer, String>();
        for (var role : Profession.values())
            if (role.assignable) {
                for (String suffix : List.of("", "_1", "_2")) {
                    String name = role.key() + suffix;
                    var image = sprite("entity/townsfolk/outfit/" + name, 256, seen);
                    bare(image, name, 0, 0, 128, 72);
                    bare(image, name, 160, 52, 64, 12);
                    bare(image, name, 0, 180, 64, 12);
                    assertEquals(255, image.getRGB(104, 120) >>> 24, name + " front");
                    assertEquals(255, image.getRGB(160, 120) >>> 24, name + " back");
                }
            }
    }

    private static void bare(
            BufferedImage image, String name, int x, int y, int width, int height) {
        for (int i = x; i < x + width; i++)
            for (int j = y; j < y + height; j++) {
                if ((image.getRGB(i, j) >>> 24) != 0)
                    fail(name + " overlaps bare skin at " + i + ", " + j);
            }
    }

    @Test
    void cropStagesStayRootedAndOnlyShowRipeFruitAtFullAge() throws IOException {
        var seen = new HashMap<IntBuffer, String>();
        for (String crop : List.of("grape", "hop", "flower")) {
            item(crop + "_seeds", 16, seen);
            var variants = json("blockstates/" + crop + "_crop").getAsJsonObject("variants");
            int top = 16;
            for (int stage = 0; stage <= 3; stage++) {
                String key = "block/" + crop + "_crop_" + stage;
                var image = sprite(key, 16, seen);
                assertEquals(
                        "townsfolk:" + key,
                        json("models/" + key)
                                .getAsJsonObject("textures")
                                .get("cross")
                                .getAsString());
                assertTrue(((image.getRGB(7, 15) | image.getRGB(8, 15)) >>> 24) != 0, key);
                int y = 0;
                while (y < 16 && !occupied(image, y)) y++;
                assertTrue(y < top, key + " should grow taller");
                top = y;
            }
            for (int age = 0; age <= 7; age++) {
                int stage = age == 7 ? 3 : Math.min(age / 2, 2);
                assertEquals(
                        "townsfolk:block/" + crop + "_crop_" + stage,
                        variants.getAsJsonObject("age=" + age).get("model").getAsString());
            }
        }
    }

    private static boolean occupied(BufferedImage image, int y) {
        for (int x = 0; x < image.getWidth(); x++)
            if ((image.getRGB(x, y) >>> 24) != 0) return true;
        return false;
    }
}
