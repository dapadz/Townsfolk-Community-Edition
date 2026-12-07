package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookBuildings.*;
import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.hospitality.InnRooms;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.UUID;

/** Guest services shown on the building page, including room prices and library access. */
final class BookAmenities {
    private BookAmenities() {}

    static void reading(Column c, JsonObject b) {
        var u = c.u;
        c.heading(tr("village.library." + (yes(b, "libraryOpen") ? "open" : "closed")));
        if (b.has("freeSeats")) {
            c.line(
                    tr(
                            "village.library.seats",
                            n(b, "readers"),
                            n(b, "freeSeats"),
                            n(b, "readingSeats")),
                    INK);
            if (!yes(b, "books")) c.line(tr("village.library.need_books"), GOLD);
        }
        for (String key : List.of("library_start", "library_end")) {
            int hour = n(b, key);
            String label =
                    tr(
                            "village.library." + key,
                            com.eli.townsfolk.village.work.VillageAgenda.time((hour - 6) * 1000));
            c.step(
                    label,
                    hour,
                    0,
                    23,
                    next -> u.send(key, new UUID(BuildingType.LIBRARY.ordinal(), next), id(b)));
        }
        if (n(b, "library_start") == n(b, "library_end"))
            c.line(tr("village.library.always"), MUTED);
        boolean children = yes(b, "library_children");
        c.add(
                21,
                r ->
                        u.button(
                                new Box(r.x(), r.y(), r.w(), 18),
                                tr("village.library.children")
                                        + " · "
                                        + tr(children ? "options.on" : "options.off"),
                                children,
                                u.governs
                                        ? () ->
                                                u.send(
                                                        "library_children",
                                                        new UUID(
                                                                BuildingType.LIBRARY.ordinal(),
                                                                children ? 0 : 1),
                                                        id(b))
                                        : null));
    }

    static void venue(Column c, JsonObject b, BuildingType type) {
        BookUi u = c.u;
        var policy = b.getAsJsonObject("venuePolicy");
        if (policy == null) return;
        var a = b.getAsJsonObject("tavern");
        if (a != null) {
            c.line(
                    evening(
                            yes(b, "open") ? "open" : "closed",
                            n(b, "occupied"),
                            n(b, "places"),
                            n(a, "reputation")),
                    yes(b, "open") ? GREEN : MUTED);
            c.line(
                    evening(
                            "visits",
                            n(a, "visits"),
                            n(a, "orders"),
                            n(a, "refusals"),
                            n(a, "conflicts")),
                    INK);
            c.line(
                    tr("village.till.guests", n(a, "wanted"), n(a, "unserved"), n(a, "noMoney")),
                    INK);
            c.line(evening("stock", n(a, "meals"), n(a, "soft"), n(a, "beer"), n(a, "wine")), CYAN);
            c.line(tr("village.till.forecast", n(a, "forecast"), n(a, "mealsComing")), CYAN);
            if (n(a, "offMenu") > 0) c.line(tr("village.till.excluded", n(a, "offMenu")), GOLD);
            if (type.hasLodging() && yes(policy, "lodging"))
                c.line(tr("village.lodging.sold", n(a, "nights")), INK);
            if (n(a, "banquetGuests") > 0)
                c.line(
                        evening(
                                yes(a, "banquetTomorrow") ? "bookedNext" : "bookedNow",
                                n(a, "banquetGuests")),
                        GOLD);
            c.heading(evening("cash", coins(a, "balance")));
            c.line(
                    evening("money", coins(a, "income"), coins(a, "purchases"), coins(a, "wages")),
                    INK);
            int net = n(a, "income") - n(a, "purchases") - n(a, "wages");
            c.line(
                    evening(
                            "net",
                            com.eli.townsfolk.village.economy.Economy.format(net),
                            coins(a, "tips")),
                    net < 0 ? GOLD : GREEN);
            if (n(a, "arrears") > 0) c.line(evening("arrears", coins(a, "arrears")), RED);
        }
        c.heading(evening("settings"));
        for (String key : List.of("markup", "capacity")) {
            int value = n(policy, key);
            String label =
                    evening(
                            key,
                            key.equals("capacity") && value == 0
                                    ? evening("auto")
                                    : Integer.toString(value));
            c.step(
                    label,
                    value,
                    0,
                    key.equals("markup") ? 100 : 128,
                    next -> u.send("venue_" + key, new UUID(type.ordinal(), next), id(b)));
        }
        for (String key : List.of("autoHire", "events", "alcohol", "lodging")) {
            if (!policy.has(key)) continue;
            boolean enabled = yes(policy, key);
            c.add(
                    21,
                    r ->
                            u.button(
                                    new Box(r.x(), r.y(), r.w(), 18),
                                    evening(key)
                                            + " · "
                                            + tr(enabled ? "options.on" : "options.off"),
                                    enabled,
                                    u.governs
                                            ? () ->
                                                    u.send(
                                                            "venue_" + key,
                                                            new UUID(
                                                                    type.ordinal(),
                                                                    enabled ? 0 : 1),
                                                            id(b))
                                            : null));
        }
        if (type.hasLodging() && b.has("roomList")) rooms(c, b, type);
    }

    private static void rooms(Column c, JsonObject b, BuildingType type) {
        var u = c.u;
        var grades = InnRooms.Grade.values();
        c.heading(tr("village.lodging.rates"));
        c.line(tr("village.lodging.step"), MUTED);
        for (var grade : grades) {
            String key = "room_" + grade.key();
            int amount = n(b, key);
            String gradeName = tr("village.lodging." + grade.key());
            c.step(
                    gradeName + " · " + coins(b, key),
                    amount / 50,
                    grade == InnRooms.Grade.FAMILY ? 4 : 1,
                    grade == InnRooms.Grade.FAMILY ? 8 : 40,
                    next -> u.send("venue_" + key, new UUID(type.ordinal(), next * 50L), id(b)));
        }
        c.heading(tr("village.lodging.rooms"));
        c.line(tr("village.lodging.hint"), MUTED);
        if (u.governs && n(b, "beds") > 0)
            c.add(
                    21,
                    r ->
                            u.button(
                                    new Box(r.x(), r.y(), r.w(), 18),
                                    tr("village.lodging.preset"),
                                    false,
                                    () ->
                                            u.send(
                                                    "room_preset",
                                                    new UUID(type.ordinal(), 1),
                                                    id(b))));
        int storey = -1;
        for (var raw : array(b, "roomList")) {
            var bed = raw.getAsJsonObject();
            int grade = n(bed, "grade");
            if (grade < 0 || grade >= grades.length) continue;
            if (storey != n(bed, "floor")) {
                storey = n(bed, "floor");
                c.heading(tr("village.lodging.floor", storey));
            }
            boolean reserved = yes(bed, "visitors");
            long head = bed.get("head").getAsLong();
            String number = "#" + n(bed, "number");
            String name =
                    bed.has("tenant")
                            ? str(bed, "tenant")
                            : bed.has("visitor")
                                    ? component(bed.get("visitor"))
                                    : tr("village.lodging.vacant");
            c.line(
                    number
                            + " · "
                            + name
                            + " · "
                            + net.minecraft.core.BlockPos.of(head).toShortString(),
                    bed.has("tenant") ? GREEN : MUTED);
            c.add(
                    20,
                    r -> {
                        int left = r.w() * 3 / 5;
                        u.button(
                                new Box(r.x(), r.y(), left - 2, 18),
                                tr("village.lodging." + grades[grade].key()),
                                false,
                                u.governs
                                        ? () ->
                                                u.send(
                                                        "room_grade",
                                                        new UUID(head, (grade + 1) % grades.length),
                                                        id(b))
                                        : null);
                        u.button(
                                new Box(r.x() + left, r.y(), r.w() - left, 18),
                                tr(reserved ? "village.lodging.visitors" : "village.lodging.all"),
                                reserved,
                                u.governs
                                        ? () ->
                                                u.send(
                                                        "room_guests",
                                                        new UUID(head, reserved ? 0 : 1),
                                                        id(b))
                                        : null);
                    });
            boolean municipal = yes(bed, "municipal");
            c.add(
                    20,
                    r ->
                            u.button(
                                    new Box(r.x(), r.y(), r.w(), 18),
                                    tr(
                                            municipal
                                                    ? "village.lodging.municipal"
                                                    : "village.lodging.private"),
                                    municipal,
                                    u.governs
                                            ? () ->
                                                    u.send(
                                                            "room_municipal",
                                                            new UUID(head, municipal ? 0 : 1),
                                                            id(b))
                                            : null));
        }
    }
}
