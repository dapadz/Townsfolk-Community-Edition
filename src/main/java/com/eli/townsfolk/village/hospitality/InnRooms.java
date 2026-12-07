package com.eli.townsfolk.village.hospitality;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingLevels;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.family.BedUse;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;

/** A room follows its physical bed head, even when a new survey changes the order of the beds. */
public final class InnRooms {
    public enum Grade {
        DORM(50),
        SIMPLE(100),
        COMFORT(300),
        LUXURY(500),
        FAMILY(300);
        public final int base;

        Grade(int base) {
            this.base = base;
        }

        public String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private final Grade standard;
    private final Map<Grade, Integer> rates = new EnumMap<>(Grade.class);
    private final Map<Long, Grade> beds = new HashMap<>();
    private final Set<Long> travellers = new HashSet<>();
    private final Set<Long> publicRooms = new HashSet<>();

    InnRooms(BuildingType type) {
        standard = type == BuildingType.INN ? Grade.LUXURY : Grade.COMFORT;
    }

    public Grade grade(BlockPos bed) {
        return beds.getOrDefault(bed.asLong(), standard);
    }

    public int price(Grade grade) {
        return rates.getOrDefault(grade, grade.base);
    }

    public int price(BlockPos bed) {
        return price(grade(bed));
    }

    public int defaultPrice() {
        return price(standard);
    }

    public boolean visitorsOnly(BlockPos bed) {
        return travellers.contains(bed.asLong());
    }

    public boolean municipal(BlockPos bed) {
        return publicRooms.contains(bed.asLong());
    }

    boolean rate(String key, long pennies) {
        for (Grade grade : Grade.values()) {
            if (!key.equals("room_" + grade.key())) continue;
            if (pennies % 50 != 0
                    || pennies < (grade == Grade.FAMILY ? 200 : 50)
                    || pennies > (grade == Grade.FAMILY ? 400 : 2000)) return false;
            rates.put(grade, (int) pennies);
            return true;
        }
        return false;
    }

    public static int floor(Village village, Building inn, BlockPos bed) {
        int index = 0;
        for (int height : BuildingLevels.levels(village, inn))
            if (height <= bed.getY() + 1) index++;
        return Math.max(1, index);
    }

    static List<BlockPos> ordered(Village village, Building inn) {
        return inn.beds.stream()
                .filter(p -> BedUse.owns(village, inn, p))
                .distinct()
                .sorted()
                .toList();
    }

    /**
     * Beds marked as a family suite on one floor are grouped in ascending room order, at most four
     * per suite.
     */
    List<BlockPos> suite(Village village, Building inn, BlockPos bed) {
        if (grade(bed) != Grade.FAMILY) return List.of(bed);
        int storey = floor(village, inn, bed);
        var suite =
                ordered(village, inn).stream()
                        .filter(
                                p ->
                                        grade(p) == Grade.FAMILY
                                                && visitorsOnly(bed) == visitorsOnly(p)
                                                && floor(village, inn, p) == storey)
                        .toList();
        int at = suite.indexOf(bed);
        if (at < 0) return List.of(bed);
        int first = at / 4 * 4;
        return suite.subList(first, Math.min(first + 4, suite.size()));
    }

    /** Server side edit. Classification is independent of the current night's contract. */
    public static boolean edit(
            Village village, Building inn, String action, long head, long value) {
        if (inn == null || !inn.type.hasLodging()) return false;
        var rooms = inn.venuePolicy.rooms;
        List<BlockPos> allowed = ordered(village, inn);
        if (action.equals("room_preset")) {
            if (head != inn.type.ordinal() || value != 1 || allowed.isEmpty()) return false;
            rooms.beds.clear();
            int i = 0;
            // Allocate an inexpensive first third first, keeping suites on one storey.
            var floors = new java.util.LinkedHashMap<Integer, List<BlockPos>>();
            for (var bed : allowed)
                floors.computeIfAbsent(floor(village, inn, bed), k -> new ArrayList<>()).add(bed);
            for (var group : floors.values()) {
                for (int j = 0; j < group.size(); j++, i++) {
                    Grade grade =
                            i == 0
                                    ? Grade.DORM
                                    : i * 3 < allowed.size()
                                            ? Grade.SIMPLE
                                            : i * 5 < allowed.size() * 4
                                                    ? Grade.COMFORT
                                                    : Grade.LUXURY;
                    if (group.size() >= 4 && i >= allowed.size() / 3 && j < 3) grade = Grade.FAMILY;
                    rooms.beds.put(group.get(j).asLong(), grade);
                }
            }
            return true;
        }
        if (!allowed.contains(BlockPos.of(head))) return false;
        if (action.equals("room_grade") && value >= 0 && value < Grade.values().length) {
            rooms.beds.put(head, Grade.values()[(int) value]);
            return true;
        }
        if (action.equals("room_municipal") && (value == 0 || value == 1)) {
            // A family suite has one bill. Change all its beds together, preserving current leases.
            for (var bed : rooms.suite(village, inn, BlockPos.of(head))) {
                if (value == 1) rooms.publicRooms.add(bed.asLong());
                else rooms.publicRooms.remove(bed.asLong());
            }
            return true;
        }
        if (action.equals("room_guests") && (value == 0 || value == 1)) {
            if (value == 1) rooms.travellers.add(head);
            else rooms.travellers.remove(head);
            return true;
        }
        return false;
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        for (var grade : rates.keySet()) tag.putInt("room_" + grade.key(), price(grade));
        var entries = new ListTag();
        beds.forEach(
                (head, grade) -> {
                    var entry = new CompoundTag();
                    entry.putLong("head", head);
                    entry.putString("grade", grade.name());
                    entries.add(entry);
                });
        tag.put("beds", entries);
        tag.putLongArray("travellers", travellers.stream().mapToLong(Long::longValue).toArray());
        tag.putLongArray("municipal", publicRooms.stream().mapToLong(Long::longValue).toArray());
        return tag;
    }

    void load(CompoundTag tag) {
        rates.clear();
        beds.clear();
        travellers.clear();
        publicRooms.clear();
        for (long pos : tag.getLongArray("municipal")) publicRooms.add(pos);
        for (Grade grade : Grade.values()) {
            String key = "room_" + grade.key();
            if (tag.contains(key)) rate(key, tag.getInt(key));
        }
        for (Tag item : tag.getList("beds", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) item;
            try {
                beds.put(entry.getLong("head"), Grade.valueOf(entry.getString("grade")));
            } catch (IllegalArgumentException unknown) {
                /* Unrecognised rooms use the venue's standard rate. */
            }
        }
        for (long pos : tag.getLongArray("travellers")) travellers.add(pos);
    }

    public void describe(ServerLevel level, Village village, Building inn, JsonObject out) {
        var list = new JsonArray();
        int number = 0;
        for (var bed : ordered(village, inn)) {
            var entry = new JsonObject();
            entry.addProperty("head", bed.asLong());
            entry.addProperty("number", ++number);
            entry.addProperty("floor", floor(village, inn, bed));
            entry.addProperty("grade", grade(bed).ordinal());
            entry.addProperty("visitors", visitorsOnly(bed));
            entry.addProperty("municipal", municipal(bed));
            var id = village.guestBeds.get(bed);
            if (id == null) id = village.rentals.holder(bed);
            if (id != null) {
                var resident = village.roster.get(id);
                if (resident != null) entry.addProperty("tenant", resident.name);
                else if (level.getEntity(id)
                        instanceof com.eli.townsfolk.entity.TownsfolkEntity guest)
                    entry.addProperty("tenant", guest.getFullName());
                else entry.add("visitor", Text.json(Text.t("village.lodging.visitor")));
            } else if (village.rentals.reserved(inn, bed)) {
                entry.add("visitor", Text.json(Text.t("village.lodging.familyHeld")));
            }
            list.add(entry);
        }
        out.add("roomList", list);
        for (Grade grade : Grade.values()) out.addProperty("room_" + grade.key(), price(grade));
    }
}
