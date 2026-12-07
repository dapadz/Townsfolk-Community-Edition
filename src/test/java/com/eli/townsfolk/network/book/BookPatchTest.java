package com.eli.townsfolk.network.book;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

class BookPatchTest {
    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }

    @Test
    void onlyChangedRowsAreSentAndRemovedFieldsDisappear() {
        var before =
                json(
                        """
            {"header":["Greymoor"],"overview":{"captain":"anna","mayDebug":true,"dateTick":11,
            "residents":[{"id":"anna","inventory":[1],"path":[5]},{"id":"tom","age":15}],
            "buildings":[{"id":-111,"beds":2}]}}
            """);
        var expected =
                json(
                        """
            {"header":["Greymoor"],"overview":{"mayDebug":false,"dateTick":13,
            "residents":[{"id":"anna"},{"id":"tom","age":15}],
            "buildings":[{"id":-111,"beds":2}]}}
            """);
        var original = before.deepCopy();
        var diff = BookPatch.changes(before, expected);
        assertFalse(diff.has("header"));
        assertFalse(diff.getAsJsonObject("overview").has("buildings"));
        var rows = diff.getAsJsonObject("overview").getAsJsonObject("residents");
        assertEquals(1, rows.size());
        assertTrue(rows.has("0"));
        assertFalse(rows.getAsJsonObject("0").has("id"));
        assertTrue(rows.getAsJsonObject("0").get("inventory").isJsonNull());
        assertEquals(expected, BookPatch.apply(before, json(diff.toString())));
        assertEquals(original, before);
        assertEquals(0, BookPatch.changes(before, before.deepCopy()).size());
    }

    @Test
    void reorderAdditionAndDeletionSendTheTableInFull() {
        var before = json("{\"overview\":{\"buildings\":[{\"id\":1},{\"id\":2}]}}");
        for (String after :
                new String[] {
                    "[]",
                    "[{\"id\":1}]",
                    "[{\"id\":2},{\"id\":1}]",
                    "[{\"id\":1},{\"id\":2},{\"id\":3}]"
                }) {
            var next = json("{\"overview\":{\"buildings\":" + after + "}}");
            var diff = BookPatch.changes(before, next);
            assertTrue(diff.getAsJsonObject("overview").get("buildings").isJsonArray());
            assertEquals(next, BookPatch.apply(before, diff));
        }
    }

    @Test
    void otherSectionsSurviveFirstResponseForANewTab() {
        var before = json("{\"overview\":{\"stores\":[{\"id\":4}]},\"history\":[1]}");
        var next = json("{\"overview\":{\"mayDebug\":true,\"residents\":[{\"id\":5}]}}");
        var complete = BookPatch.apply(before, BookPatch.changes(null, next));
        assertEquals(before.get("history"), complete.get("history"));
        assertEquals(
                before.getAsJsonObject("overview").get("stores"),
                complete.getAsJsonObject("overview").get("stores"));
        assertTrue(complete.getAsJsonObject("overview").get("mayDebug").getAsBoolean());
    }

    @Test
    void transportNeverEmitsMorePartsThanTheClientAccepts() {
        int size = VillageViewPayload.PART_SIZE, limit = VillageViewPayload.MAX_PARTS;
        String report = "я".repeat(size - 1) + "🌳" + "Иван";
        var parts = VillageViewPayload.split(report);
        assertEquals(size - 1, parts.getFirst().length());
        assertEquals(report, String.join("", parts));
        assertTrue(VillageViewPayload.validCount(limit));
        assertFalse(VillageViewPayload.validCount(limit + 1));
        assertFalse(VillageViewPayload.validCount(0));
        assertEquals(limit, VillageViewPayload.split("a".repeat(size * limit)).size());
        assertTrue(VillageViewPayload.split("a".repeat(size * limit + 1)).isEmpty());
    }

    @Test
    void wireRequestsRemainScopedToOneTabAndOneSelection() {
        UUID id = UUID.randomUUID();
        assertFalse(BookPage.ALL.valid());
        var safety = new BookPage(10, id, 7, true);
        assertTrue(safety.valid() && safety.map() && safety.people() && safety.buildings());
        assertTrue(safety.cases() && safety.policies() && safety.stocks());
        assertFalse(new BookPage(11, id, 7, true).valid());
        assertEquals(BookPage.OVERVIEW, new BookPage(0, id, 7, true));
        assertFalse(new BookPage(1, id, 0, false).route(id));
        assertTrue(new BookPage(1, id, 0, true).route(id));
        assertTrue(new BookPage(2, id, 0, true).profile(id));
        assertFalse(new BookPage(2, id, 0, true).profile(UUID.randomUUID()));
        assertFalse(new BookPage(7, id, 0, true).stocks());
        var buffer =
                new RegistryFriendlyByteBuf(
                        Unpooled.buffer(),
                        RegistryAccess.EMPTY,
                        net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
        try {
            for (int tab = 0; tab <= 10; tab++) {
                var request =
                        new BookRefresh(
                                UUID.randomUUID(),
                                new BookPage(tab, id, -74381139890L, true),
                                91,
                                73);
                BookRefresh.STREAM_CODEC.encode(buffer, request);
                assertEquals(request, BookRefresh.STREAM_CODEC.decode(buffer));
            }
        } finally {
            buffer.release();
        }
    }
}
