package com.eli.townsfolk.village;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.building.BuildingType;
import com.google.gson.JsonParser;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ProfessionAssetsTest {
    private static final Path RES =
            Path.of(System.getProperty("townsfolk.projectDir"), "src/main/resources");

    @Test
    void newContractsBuildingsAndOutfitsHaveUsableAssets() throws Exception {
        Path assets = RES.resolve("assets/townsfolk");
        for (Profession profession : Profession.values())
            if (profession.hasServiceSupplies()) {
                String key = profession.key();
                assertTrue(
                        Files.exists(assets.resolve("models/item/contract_" + key + ".json")), key);
                assertTrue(
                        Files.exists(
                                RES.resolve("data/townsfolk/recipe/contract_" + key + ".json")),
                        key);
                byte[] png =
                        Files.readAllBytes(
                                assets.resolve("textures/entity/townsfolk/outfit/" + key + ".png"));
                assertTrue(
                        java.util.Set.of(64, 256).contains(ByteBuffer.wrap(png, 16, 4).getInt()),
                        key);
                assertEquals(
                        ByteBuffer.wrap(png, 16, 4).getInt(),
                        ByteBuffer.wrap(png, 20, 4).getInt(),
                        key);
            }
        for (BuildingType type : BuildingType.values())
            if (type == BuildingType.COWSHED || type.ordinal() >= BuildingType.HOSPITAL.ordinal()) {
                assertTrue(
                        Files.exists(assets.resolve("models/item/emblem_" + type.key() + ".json")));
                assertTrue(
                        Files.exists(
                                RES.resolve(
                                        "data/townsfolk/recipe/emblem_" + type.key() + ".json")));
            }
    }

    @Test
    void wikiCoversEveryBuildingAndTopicInBothLanguages() throws Exception {
        assertTrue(Files.exists(RES.resolve("data/townsfolk/recipe/wiki_book.json")));
        for (String locale : java.util.List.of("ru_ru", "en_us")) {
            var lang =
                    JsonParser.parseString(
                                    Files.readString(
                                            RES.resolve(
                                                    "assets/townsfolk/lang/" + locale + ".json")))
                            .getAsJsonObject();
            java.util.List<String> keys =
                    new java.util.ArrayList<>(
                            java.util.List.of(
                                    "item.townsfolk.wiki_book",
                                    "village.pen.no_sale",
                                    "village.wiki.recipes"));
            for (BuildingType type : BuildingType.values())
                keys.add("village.wiki.building." + type.key());
            for (String topic :
                    "found zones staff clock family roads health market stock budget food credit crops pens care butcher dairy pets"
                            .split(" ")) {
                keys.add("village.wiki." + topic);
                keys.add("village.wiki." + topic + "_body");
            }
            for (String key : keys)
                assertTrue(
                        lang.has(key) && !lang.get(key).getAsString().isBlank(),
                        locale + " " + key);
        }
    }

    @Test
    void everyReferencedNewItemTextureExists() throws Exception {
        Path assets = RES.resolve("assets/townsfolk");
        try (var paths = Files.list(assets.resolve("models/item"))) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".json")).toList()) {
                var json = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                if (!json.has("textures")) continue;
                for (var entry : json.getAsJsonObject("textures").entrySet()) {
                    String id = entry.getValue().getAsString();
                    if (id.startsWith("townsfolk:"))
                        assertTrue(
                                Files.exists(
                                        assets.resolve("textures/" + id.substring(10) + ".png")),
                                path + ": " + id);
                }
            }
        }
    }

    @Test
    void allProfessionVariantsLeaveNoseTransparent() throws Exception {
        for (Profession profession : Profession.values())
            if (profession.assignable)
                for (int variant = 0; variant < 3; variant++) {
                    String suffix = variant == 0 ? "" : "_" + variant;
                    var image =
                            javax.imageio.ImageIO.read(
                                    RES.resolve(
                                                    "assets/townsfolk/textures/entity/townsfolk/outfit/"
                                                            + profession.key()
                                                            + suffix
                                                            + ".png")
                                            .toFile());
                    int scale = image.getWidth() / 64;
                    for (int y = 20 * scale; y < 26 * scale; y++)
                        for (int x = 0; x < 8 * scale; x++)
                            assertEquals(
                                    0,
                                    image.getRGB(x, y) >>> 24,
                                    profession.key() + suffix + " nose UV");
                }
    }
}
