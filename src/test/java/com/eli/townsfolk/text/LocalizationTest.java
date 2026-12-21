package com.eli.townsfolk.text;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LocalizationTest {
    private static Map<String, String> catalog(String locale) {
        var stream =
                LocalizationTest.class.getResourceAsStream(
                        "/assets/townsfolk/lang/" + locale + ".json");
        assertNotNull(stream);
        JsonObject json =
                JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                        .getAsJsonObject();
        Map<String, String> result = new HashMap<>();
        json.entrySet()
                .forEach(entry -> result.put(entry.getKey(), entry.getValue().getAsString()));
        return result;
    }

    private static void language(String locale) {
        Map<String, String> translations = catalog(locale);
        translations.put("item.minecraft.bread", locale.equals("ru_ru") ? "Хлеб" : "Bread");
        Language.inject(
                new Language() {
                    public String getOrDefault(String key, String fallback) {
                        return translations.getOrDefault(key, fallback);
                    }

                    public boolean has(String key) {
                        return translations.containsKey(key);
                    }

                    public boolean isDefaultRightToLeft() {
                        return false;
                    }

                    public FormattedCharSequence getVisualOrder(FormattedText text) {
                        return FormattedCharSequence.forward(text.getString(), Style.EMPTY);
                    }
                });
    }

    @BeforeEach
    void russian() {
        language("ru_ru");
    }

    @Test
    void packetsPreserveKeysUntilTheReceivingClientSelectsItsLanguage() {
        Component original =
                Text.t(
                        "text.townsfolk.gift.thanks",
                        "Иван; \"Пекарь\"|\nAlex",
                        21,
                        Component.translatable("item.minecraft.bread"));
        language("en_us");
        String packet = Text.encode(original);
        assertTrue(packet.contains("item.minecraft.bread"));
        assertFalse(packet.contains("thanks" + " you"));
        Component received = Text.decode(packet);
        assertTrue(received.getString().endsWith("21 × Bread."));
        language("ru_ru");
        assertEquals(
                "Иван; \"Пекарь\"|\nAlex благодарит вас за подарок: 21 × Хлеб.",
                received.getString());
        assertEquals(packet, Text.encode(received));
    }

    @Test
    void structuredRowsDoNotSplitNamesOrNestedTextOnPunctuation() {
        String name = "Село; \"Ёлки\"|\nДвор";
        JsonArray row =
                Text.row(
                        name,
                        Text.t(
                                "text.townsfolk.items.count",
                                5,
                                Component.translatable("item.minecraft.bread")),
                        17,
                        true);
        JsonArray decoded = JsonParser.parseString(row.toString()).getAsJsonArray();
        assertEquals(name, decoded.get(0).getAsString());
        assertEquals("5 × Хлеб", Text.fromJson(decoded.get(1)).getString());
        assertEquals(17, decoded.get(2).getAsInt());
        assertTrue(decoded.get(3).getAsBoolean());
    }

    @Test
    void savedNarrativeSurvivesRestartAndLanguageChanges() {
        CompoundTag tag = new CompoundTag();
        Component title =
                Text.t(
                        "text.townsfolk.report.professions",
                        Text.list(
                                List.of(
                                        Text.t(
                                                "text.townsfolk.items.count",
                                                2,
                                                Component.translatable("item.minecraft.bread")),
                                        Text.literal("Алекс"))));
        Text.save(tag, "Text", title);
        language("en_us");
        Component loaded = Text.load(tag, "Text");
        assertEquals("Professions: 2 × Bread and Алекс", loaded.getString());
        language("ru_ru");
        assertEquals("Профессии: 2 × Хлеб и Алекс", loaded.getString());
    }

    @Test
    void legacyHistoryAndNestedMissionTitlesAreMigratedWithoutChangingNames() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Text", "Gossip completed: Feed the parish: 24 bread for the storehouse");
        assertEquals(
                "Gossip выполняет задание: Накормить деревню: хлеб для хранилища — 24",
                Text.load(tag, "Text").getString());
        assertEquals(
                "Alex дарит мне предмет «Хлеб».", Text.legacy("Alex gave me a bread.").getString());
        assertEquals(
                "Мой собственный текст; | and Alice",
                Text.legacy("Мой собственный текст; | and Alice").getString());
        tag.putString("funeralFor", "Gossip");
        assertEquals("Gossip", Text.load(tag, "funeralFor").getString());
    }

    @Test
    void everyTranslationAcceptsItsParametersAndRendersWithoutFallback() {
        Map<String, String> en = catalog("en_us"), ru = catalog("ru_ru");
        assertEquals(en.keySet(), ru.keySet());
        for (String locale : List.of("en_us", "ru_ru")) {
            language(locale);
            for (var entry : en.entrySet()) {
                int count =
                        (int)
                                java.util.regex.Pattern.compile("%(?:\\d+\\$)?[sd]")
                                        .matcher(entry.getValue())
                                        .results()
                                        .count();
                Object[] args = new Object[count];
                for (int i = 0; i < count; i++) args[i] = Component.literal("[" + i + "]");
                String rendered = Text.t(entry.getKey(), args).getString();
                assertFalse(rendered.contains("%s"), entry.getKey());
                assertNotEquals(entry.getKey(), rendered);
                for (int i = 0; i < count; i++)
                    assertTrue(rendered.contains("[" + i + "]"), entry.getKey() + " dropped " + i);
            }
        }
    }

    @Test
    void nativeNetworkCodecsRoundTripNestedComponents() {
        var buffer =
                new net.minecraft.network.RegistryFriendlyByteBuf(
                        io.netty.buffer.Unpooled.buffer(),
                        net.minecraft.core.RegistryAccess.EMPTY,
                        net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
        try {
            var original =
                    new com.eli.townsfolk.network.resident.TalkReplyPayload(
                            42,
                            75,
                            103,
                            List.of(
                                    Text.t(
                                            "text.townsfolk.gift.thanks",
                                            "Ёлка;|",
                                            3,
                                            Component.translatable("item.minecraft.bread"))));
            com.eli.townsfolk.network.resident.TalkReplyPayload.STREAM_CODEC.encode(
                    buffer, original);
            language("en_us");
            var received =
                    com.eli.townsfolk.network.resident.TalkReplyPayload.STREAM_CODEC.decode(buffer);
            assertEquals(42, received.entityId());
            assertEquals(75, received.regard());
            assertEquals(103, received.request());
            buffer.clear();
            var ask = new com.eli.townsfolk.network.resident.TalkPayload(42, 5, 103);
            com.eli.townsfolk.network.resident.TalkPayload.STREAM_CODEC.encode(buffer, ask);
            assertEquals(
                    ask,
                    com.eli.townsfolk.network.resident.TalkPayload.STREAM_CODEC.decode(buffer));
            buffer.clear();
            var line =
                    new com.eli.townsfolk.network.resident.StreetTalkPayload(
                            42, 24, 60, Text.t("village.street.neighbour", "Аня"));
            com.eli.townsfolk.network.resident.StreetTalkPayload.STREAM_CODEC.encode(buffer, line);
            var subtitle =
                    com.eli.townsfolk.network.resident.StreetTalkPayload.STREAM_CODEC.decode(
                            buffer);
            assertEquals(42, subtitle.speaker());
            assertEquals(24, subtitle.listener());
            assertEquals(60, subtitle.duration());
            assertEquals("Hi, Аня! How’s your street?", subtitle.line().getString());
            assertEquals(
                    "Ёлка;| thanks you for 3 × Bread.", received.said().getFirst().getString());
            language("ru_ru");
            assertEquals("Привет, Аня! Как у вас на улице?", subtitle.line().getString());
            assertEquals(
                    "Ёлка;| благодарит вас за подарок: 3 × Хлеб.",
                    received.said().getFirst().getString());
            buffer.clear();
            String json = Text.row("Имя;|\n\"", received.said().getFirst()).toString();
            com.eli.townsfolk.network.book.LedgerDataPayload.STREAM_CODEC.encode(
                    buffer, new com.eli.townsfolk.network.book.LedgerDataPayload(json));
            assertEquals(
                    json,
                    com.eli.townsfolk.network.book.LedgerDataPayload.STREAM_CODEC
                            .decode(buffer)
                            .report());
        } finally {
            buffer.release();
        }
    }

    @Test
    void mayorPacketSeparatesManagementFromCharterOwnership() {
        var buffer =
                new net.minecraft.network.RegistryFriendlyByteBuf(
                        io.netty.buffer.Unpooled.buffer(),
                        net.minecraft.core.RegistryAccess.EMPTY,
                        net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
        try {
            var guest =
                    new com.eli.townsfolk.network.MayorDataPayload(
                            42, "Озёрки", 2, 1000, 11000, 50, 5, 1, 2, -10, 35, 1, 4, "Глава", true,
                            false);
            var codec = com.eli.townsfolk.network.MayorDataPayload.STREAM_CODEC;
            codec.encode(buffer, guest);
            assertEquals(guest, codec.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void missionAndHistoryUseNativeTextInNbtAndPreserveGameplayFields() {
        var mission = new com.eli.townsfolk.village.mission.Mission();
        mission.kind = com.eli.townsfolk.village.mission.Mission.Kind.DEFEND;
        mission.title = Text.t("text.townsfolk.report.professions", Text.literal("Ёлка"));
        mission.detail = Text.t("text.townsfolk.ledger.days_left", 11);
        mission.count = 7;
        mission.killed = 3;
        mission.reward = 16;
        mission.takenBy = java.util.UUID.randomUUID();
        mission.takenByName = "Имя;|";
        var loaded = com.eli.townsfolk.village.mission.Mission.load(mission.save());
        assertEquals(mission.kind, loaded.kind);
        assertEquals(mission.takenBy, loaded.takenBy);
        assertEquals(mission.takenByName, loaded.takenByName);
        assertEquals(7, loaded.count);
        assertEquals(3, loaded.killed);
        assertEquals(16, loaded.reward);
        assertEquals("Дней осталось: 11", loaded.detail.getString());
        var history =
                new com.eli.townsfolk.village.community.VillageEvent(
                        123,
                        com.eli.townsfolk.village.community.VillageEvent.Kind.NOTE,
                        loaded.title);
        var event = com.eli.townsfolk.village.community.VillageEvent.load(history.save());
        assertEquals(123, event.day);
        assertEquals(history.kind, event.kind);
        assertEquals("Профессии: Ёлка", event.text.getString());
        language("en_us");
        assertEquals("Professions: Ёлка", event.text.getString());
    }

    @Test
    void allSourceTranslationKeysAndLegacyRulesExist() throws Exception {
        Map<String, String> translations = catalog("ru_ru");
        var root =
                java.nio.file.Path.of(System.getProperty("townsfolk.projectDir"), "src/main/java");
        var pattern =
                java.util.regex.Pattern.compile(
                        "\"((?:text|message|lore|tooltip)\\.townsfolk\\.[a-z0-9_.]+)\"");
        try (var files = java.nio.file.Files.walk(root)) {
            for (var file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                var matcher = pattern.matcher(java.nio.file.Files.readString(file));
                while (matcher.find()) {
                    String key = matcher.group(1);
                    if (!key.endsWith("."))
                        assertTrue(translations.containsKey(key), file + ": " + key);
                }
            }
        }
        var data =
                JsonParser.parseReader(
                                new InputStreamReader(
                                        getClass()
                                                .getResourceAsStream(
                                                        "/assets/townsfolk/localization/legacy.json"),
                                        StandardCharsets.UTF_8))
                        .getAsJsonObject();
        for (var element : data.getAsJsonArray("rules")) {
            var rule = element.getAsJsonObject();
            String key = rule.get("key").getAsString();
            assertTrue(translations.containsKey(key), key);
            String old =
                    rule.get("template").getAsString().replace("%s", "Alex").replace("%%", "%");
            assertNotEquals(old, Text.legacy(old).getString(), key);
        }
        assertEquals("Поженились: Alice и Bob", Text.legacy("Alice married Bob").getString());
        assertEquals("День рождения: Alice. Возраст: 3", Text.legacy("Alice turns 3").getString());
        assertEquals("Отпраздновали: Рождество", Text.legacy("Christmas kept").getString());
    }
}
