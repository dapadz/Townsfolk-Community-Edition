package com.eli.townsfolk.village.book;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.VillageEvent;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

class GazetteTest {
    private static Village town() {
        return new Village(new UUID(0, 0), "Дубки", BlockPos.ZERO);
    }

    private static int pin(JsonObject issue, int n) {
        return issue.getAsJsonArray("pins").get(n).getAsInt();
    }

    @Test
    void chronicleUsesOnlyRecentPublicEvents() {
        var v = town();
        v.record(
                0,
                VillageEvent.Kind.FESTIVAL,
                net.minecraft.network.chat.Component.literal("Expired"));
        v.record(
                10,
                VillageEvent.Kind.WEDDING,
                net.minecraft.network.chat.Component.literal("Wedding"));
        v.record(
                10,
                VillageEvent.Kind.NOTE,
                net.minecraft.network.chat.Component.literal("Private"));
        v.record(
                11,
                VillageEvent.Kind.BIRTH,
                net.minecraft.network.chat.Component.literal("Future"));
        var issue = Gazette.issue(10, v);
        var news = issue.getAsJsonArray("chronicle");
        assertEquals(1, news.size());
        assertTrue(news.toString().contains("Wedding"));
        assertEquals(6, issue.getAsJsonArray("pins").size());
    }

    @Test
    void eachDeckIsExhaustedAndEveryStoryRunsThreeConsecutiveDays() {
        var v = town();
        var regular = new HashSet<Integer>();
        var serials = new HashSet<Integer>();
        var rumours = new HashSet<Integer>();
        int first = -1;
        for (int day = 0; day < 40; day++) {
            var issue = Gazette.issue(day, v);
            assertEquals(issue, Gazette.issue(day, v));
            assertEquals(6, issue.getAsJsonArray("pins").size());
            for (int i = 0; i < 3; i++) {
                int id = pin(issue, i);
                assertTrue(id >= 0 && id < Gazette.SERIAL && regular.add(id));
            }
            int serial = pin(issue, 3);
            if (day % 3 == 0) first = serial;
            assertEquals(first + day % 3, serial);
            assertEquals(day % 3, serial % 3);
            if (day < 36)
                assertTrue(
                        serial >= Gazette.SERIAL && serial < Gazette.RUMOUR && serials.add(serial));
            int rumour = pin(issue, 4);
            if (day < 24)
                assertTrue(
                        rumour >= Gazette.RUMOUR && rumour < Gazette.LETTER && rumours.add(rumour));
            assertTrue(pin(issue, 5) >= Gazette.LETTER && pin(issue, 5) < Gazette.COUNT);
        }
        assertEquals(120, regular.size());
        assertEquals(36, serials.size());
        assertEquals(24, rumours.size());
        var outside = Gazette.issue(31, null);
        assertTrue(outside.has("alias") && outside.has("place"));
        assertTrue(pin(outside, 5) >= 200);
        assertEquals(outside, Gazette.issue(31, null));
    }

    @Test
    void gossipSurvivesReloadWithoutWritingToTheVillageOrPublishingPrivateData() {
        var v = town();
        var person = new ResidentRecord();
        person.id = new UUID(0, 1);
        person.name = "Лена | # @ %s";
        person.female = true;
        person.profession = Profession.GARDENER.key();
        person.status = "\"private\"";
        person.position = BlockPos.ZERO;
        v.roster.put(person.id, person);
        var dock =
                new Building(
                        BuildingType.DOCK,
                        BlockPos.ZERO,
                        BlockPos.ZERO,
                        Direction.NORTH,
                        new BoundingBox(0, 0, 0, 5, 5, 5),
                        false);
        dock.rename("Плесо | @");
        v.buildings.put(0L, dock);
        var before = v.save();
        var loaded = Village.load(before.copy());
        for (int day = 0; day < 24; day++) {
            var issue = Gazette.issue(day, v);
            assertEquals(issue, Gazette.issue(day, loaded));
            assertEquals(person.name, issue.get("name").getAsString());
            assertEquals(person.profession, issue.get("role").getAsString());
            assertTrue(issue.get("female").getAsBoolean());
            assertFalse(issue.toString().contains("private"));
            if (pin(issue, 4) == Gazette.RUMOUR)
                assertEquals(dock.customName(), issue.get("sign").getAsString());
        }
        assertEquals(before, v.save());
    }

    @Test
    void satireFollowsPolicyAndLettersAddressTheCharterHolder() {
        var v = town();
        v.taxRate = 5;
        v.exportLevel = 0;
        v.workStart = 0;
        v.ownerName = "Mayor100";
        var taxes = Gazette.issue(0, v);
        assertEquals(185, pin(taxes, 5));
        assertEquals("30%", taxes.get("value").getAsString());
        assertEquals("Mayor100", Gazette.issue(1, v).get("value").getAsString());
        assertEquals(186, pin(Gazette.issue(2, v), 5));
        assertEquals("06:00", Gazette.issue(4, v).get("value").getAsString());
        v.taxRate = 0;
        assertEquals(180, pin(Gazette.issue(0, v), 5));
        assertEquals(pin(taxes, 3), pin(Gazette.issue(0, v), 3));
    }

    @Test
    void threeDistinctReadersSignTheMarginsWithoutPublishingTheRoster() {
        var v = town();
        for (int i = 0; i < 10; i++) {
            var r = new ResidentRecord();
            r.id = new UUID(0, i);
            r.name = "Resident " + i;
            r.profession = i < 4 ? Profession.MILLER.key() : Profession.CHILD.key();
            v.roster.put(r.id, r);
        }
        var paper = Gazette.issue(14, v);
        var names = new HashSet<String>();
        names.add(paper.get("name").getAsString());
        var readers = paper.getAsJsonArray("readers");
        assertEquals(3, readers.size());
        for (var reader : readers) {
            var row = reader.getAsJsonArray();
            assertEquals(Profession.MILLER.key(), row.get(1).getAsString());
            assertTrue(names.add(row.get(0).getAsString()));
        }
        assertTrue(paper.toString().length() < 500);
        assertEquals(paper, Gazette.issue(14, v));
    }

    @Test
    void allIllustratedArticlesAndAlternativeEndingsAreLocalised() throws Exception {
        var root =
                Path.of(
                        System.getProperty("townsfolk.projectDir"),
                        "src/main/resources/assets/townsfolk");
        var art = ImageIO.read(root.resolve("textures/gui/gazette.png").toFile());
        assertEquals(512, art.getWidth());
        assertEquals(364, art.getHeight());
        for (int id = 0; id < Gazette.COUNT + 3; id++) {
            int[] cell = art.getRGB(id % 16 * 32, id / 16 * 26, 32, 26, null, 0, 32);
            assertTrue(
                    java.util.Arrays.stream(cell).anyMatch(p -> (p >>> 24) == 255),
                    "Empty drawing " + id);
        }
        for (String locale : List.of("ru_ru", "en_us")) {
            var text =
                    JsonParser.parseString(
                                    Files.readString(root.resolve("lang/" + locale + ".json")))
                            .getAsJsonObject();
            for (int id = 0; id < Gazette.COUNT; id++) {
                String prefix = "village.gazette." + id + ".";
                for (String key : List.of("title", "body", "by"))
                    assertFalse(text.get(prefix + key).getAsString().isBlank(), prefix + key);
                if (id < Gazette.SERIAL)
                    assertFalse(text.get(prefix + "reply").getAsString().isBlank());
                if (id >= Gazette.RUMOUR && id < Gazette.LETTER) {
                    for (String variant : List.of("", "_f")) {
                        String body = text.get(prefix + "body" + variant).getAsString();
                        assertTrue(body.contains("%1$s") && body.contains("%2$s"));
                        assertNotEquals(
                                text.get(prefix + "end0" + variant),
                                text.get(prefix + "end1" + variant));
                    }
                }
            }
        }
    }
}
