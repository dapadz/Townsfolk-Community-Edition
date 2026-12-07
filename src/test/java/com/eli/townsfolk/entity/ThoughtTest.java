package com.eli.townsfolk.entity;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ThoughtTest {
    @Test
    void newSupplyRequestsKeepTheToolPriorityAndOldWireIds() {
        assertEquals(Thought.NEEDS_TOOL, Thought.byOrdinal(6));
        assertEquals(Thought.BLESSED, Thought.byOrdinal(16));
        for (var need :
                List.of(Thought.NEEDS_SADDLE, Thought.NEEDS_TORCHES, Thought.NEEDS_RATIONS)) {
            assertEquals(Thought.NEEDS_TOOL.priority(), need.priority());
            assertTrue(need.priority() < Thought.NO_WORK.priority());
            assertTrue(need.priority() > Thought.HUNGRY.priority());
            assertEquals(need, Thought.byOrdinal(need.ordinal()));
        }
        assertEquals(Thought.NONE, Thought.byOrdinal(1000));
    }

    @Test
    void allNeedsAndToolsHaveDistinctPicturesAndTranslatedCaptions() throws Exception {
        var assets =
                Path.of(
                        System.getProperty("townsfolk.projectDir"),
                        "src/main/resources/assets/townsfolk");
        var keys = new ArrayList<String>();
        for (var thought : Thought.values()) if (thought != Thought.NONE) keys.add(thought.key);
        for (var tool : ToolKind.values())
            if (tool != ToolKind.NONE) keys.add("tool_" + tool.name().toLowerCase(Locale.ROOT));
        var pictures = new HashSet<Integer>();
        for (String key : keys) {
            var image =
                    ImageIO.read(
                            assets.resolve("textures/entity/thought/" + key + ".png").toFile());
            assertEquals(24, image.getWidth(), key);
            assertEquals(24, image.getHeight(), key);
            assertTrue(
                    pictures.add(
                            java.util.Arrays.hashCode(image.getRGB(4, 2, 16, 16, null, 0, 16))),
                    key);
        }
        keys.add("workplace");
        for (String locale : List.of("ru_ru", "en_us")) {
            var lang =
                    JsonParser.parseString(
                                    Files.readString(assets.resolve("lang/" + locale + ".json")))
                            .getAsJsonObject();
            for (String key : keys)
                assertFalse(lang.get("village.thought." + key).getAsString().isBlank(), key);
        }
    }
}
