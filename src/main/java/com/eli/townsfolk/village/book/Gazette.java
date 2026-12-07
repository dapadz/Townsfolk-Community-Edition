package com.eli.townsfolk.village.book;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/**
 * A read-only daily paper. Article numbers address both the language keys and the illustration
 * sheet.
 */
public final class Gazette {
    public static final int SERIAL = 120, RUMOUR = 156, LETTER = 180, COUNT = 216;
    private static final List<String> PLACES =
            List.of(
                    "town_hall",
                    "town_square",
                    "tavern",
                    "bakery",
                    "dock",
                    "bathhouse",
                    "apartment_block",
                    "farm",
                    "mill",
                    "school",
                    "kitchen",
                    "cowshed",
                    "winery",
                    "orchard",
                    "church",
                    "general_store",
                    "brewery",
                    "pub",
                    "flower_garden",
                    "chicken_coop",
                    "park",
                    "court",
                    "storage",
                    "inn",
                    "bank",
                    "forge",
                    "library",
                    "barracks");
    private static final List<String> WATER = List.of("dock", "river", "bridge", "boat", "reeds");
    private static final List<String> HOMES = List.of("apartment_block", "porch");
    private static final List<String> GARDENS =
            List.of("orchard", "farm", "flower_garden", "park", "well");
    private static final List<String> SHOPS =
            List.of("general_store", "town_square", "bakery", "market");

    private Gazette() {}

    public static JsonObject issue(ServerLevel level, @Nullable Village village) {
        return issue(Calendar.day(level), village);
    }

    /** All readers share the same six pins. The paper never advances the world's random source. */
    static JsonObject issue(long day, @Nullable Village village) {
        long seed =
                village == null
                        ? 0x5EED
                        : village.id.getMostSignificantBits()
                                ^ village.id.getLeastSignificantBits();
        Random random = new Random(seed + day * 0x9E3779B97F4A7C15L);
        JsonObject out = new JsonObject();
        out.addProperty("village", village == null ? "" : village.name);
        out.addProperty("day", day);

        // Three different columns daily, with all 120 one-shots used once in forty days.
        JsonArray pins = new JsonArray();
        for (int i = 0; i < 3; i++) {
            long slot = day * 3 + i;
            int column = Math.floorMod(slot + Math.floorMod(seed, 5), 5);
            pins.add(column * 24 + draw(seed + column, slot / 5, 24));
        }
        // A serial stays on the board through its third day. Never send a future instalment.
        int story = draw(seed + SERIAL, day / 3, 12);
        pins.add(SERIAL + 3 * story + (int) (day % 3));
        int rumour = draw(seed + RUMOUR, day, 24);
        pins.add(RUMOUR + rumour);
        pins.add(letter(out, village, seed, day));
        out.add("pins", pins);
        out.addProperty("ending", random.nextInt(2));
        cast(out, village, random);
        location(out, village, random, rumour);
        if (village != null) {
            var news = new JsonArray();
            int exports = 0, deliveries = 0;
            for (var sale : village.economy.recentSales()) {
                if (sale.day() < day - 1 || sale.day() > day) continue;
                if (sale.purpose() == VillageEconomy.Purpose.EXPORT) exports += sale.count();
                if (sale.purpose() == VillageEconomy.Purpose.DELIVERY) deliveries += sale.count();
            }
            if (exports + deliveries > 0)
                news.add(Text.json(Text.t("village.gazette.trade", exports, deliveries)));
            village.defense.news(news, day);
            // Keep private notes and accusations out of the public issue.
            for (var event : village.recentHistory(40)) {
                if (event.day > day
                        || event.day < day - 6
                        || event.kind == VillageEvent.Kind.NOTE
                        || event.kind == VillageEvent.Kind.CRIME) continue;
                news.add(
                        Text.json(
                                Text.t(
                                        "village.gazette.notice",
                                        event.day + 1,
                                        event.kind.displayName,
                                        event.text)));
                if (news.size() >= 10) break;
            }
            if (!news.isEmpty()) out.add("chronicle", news);
        }
        return out;
    }

    /**
     * Shuffle each deck independently of the current roster, settings and number of interactions.
     */
    private static int draw(long seed, long turn, int size) {
        List<Integer> deck = new ArrayList<>(size);
        for (int i = 0; i < size; i++) deck.add(i);
        Collections.shuffle(deck, new Random(seed ^ ((turn / size + 1) * 0xD1342543DE82EF95L)));
        return deck.get((int) (turn % size));
    }

    private static int letter(JsonObject out, @Nullable Village village, long seed, long day) {
        // Alternate topical cartoons with letters addressed to the player by charter name.
        long turn = day + Math.floorMod(seed, 8);
        if (village == null || turn % 2 == 1) {
            out.addProperty("value", village == null ? "" : village.ownerName);
            return 200 + draw(seed + LETTER, village == null ? day : turn / 2, 16);
        }
        return switch ((int) (turn % 8)) {
            case 0 -> {
                out.addProperty("value", VillageEconomy.taxPercent(village.taxRate) + "%");
                yield LETTER + Math.clamp(village.taxRate, 0, 5);
            }
            case 2 -> 186 + Math.clamp(village.exportLevel, 0, 4);
            case 4 -> {
                boolean start = (turn / 8) % 2 == 0;
                out.addProperty(
                        "value", VillageAgenda.time(start ? village.workStart : village.workEnd));
                if (start)
                    yield village.workStart < 1000 ? 191 : village.workStart == 1000 ? 192 : 193;
                yield village.workEnd < 11000 ? 194 : 195;
            }
            default ->
                    (turn / 8) % 2 == 0
                            ? (village.fixedHomes.isEmpty() ? 197 : 196)
                            : (village.discoverByEmblems ? 198 : 199);
        };
    }

    private static void cast(JsonObject out, @Nullable Village village, Random random) {
        if (village != null) {
            var adults =
                    new ArrayList<>(
                            village.roster.values().stream()
                                    .filter(
                                            r ->
                                                    r.name != null
                                                            && !r.name.isBlank()
                                                            && !Profession.CHILD
                                                                    .key()
                                                                    .equals(r.profession))
                                    .sorted(Comparator.comparing(r -> r.id))
                                    .toList());
            if (!adults.isEmpty()) {
                Collections.shuffle(adults, random);
                ResidentRecord person = adults.getFirst();
                out.addProperty("name", person.name);
                out.addProperty("role", person.profession);
                out.addProperty("female", person.female);
                // Three other hands have scribbled in the margins, where the population allows it.
                var readers = new JsonArray();
                for (int i = 1; i < Math.min(adults.size(), 4); i++) {
                    var author = adults.get(i);
                    readers.add(Text.row(author.name, author.profession, author.female));
                }
                if (!readers.isEmpty()) out.add("readers", readers);
                return;
            }
        }
        out.addProperty("alias", random.nextInt(16));
    }

    private static void location(
            JsonObject out, @Nullable Village village, Random random, int rumour) {
        // A carp needs water, even when the village has no surveyed dock.
        var spots =
                switch (rumour) {
                    case 0, 22 -> WATER;
                    case 1 -> HOMES;
                    case 5, 12 -> SHOPS;
                    case 13, 15 -> GARDENS;
                    default -> PLACES;
                };
        if (village != null) {
            var sites =
                    village.buildings.values().stream()
                            .filter(
                                    b ->
                                            spots.contains(b.type.key())
                                                    || !b.customName().isBlank()
                                                            && (spots == PLACES
                                                                    || spots == HOMES
                                                                            && Village.isFamilyHome(
                                                                                    b.type)))
                            .sorted(Comparator.comparingLong(b -> b.framePos.asLong()))
                            .toList();
            if (!sites.isEmpty()) {
                Building site = sites.get(random.nextInt(sites.size()));
                if (site.customName().isBlank()) out.addProperty("place", site.type.key());
                else out.addProperty("sign", site.customName());
                return;
            }
        }
        out.addProperty("place", spots.get(random.nextInt(spots.size())));
    }
}
