package com.eli.townsfolk.village.book;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.culture.Funeral;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * Only send the actual gatherings and exceptions. Recurrences use the same calendar on both sides.
 */
public final class BookDates {
    private BookDates() {}

    public static void describe(ServerLevel level, Village village, JsonObject out) {
        long today = Calendar.day(level);
        out.addProperty("dateTick", Math.floorMod(level.getDayTime(), 24000L));
        var entries = new ArrayList<JsonObject>();
        for (Events.Event event : Events.today(level, village)) {
            if (event.kind == Events.Kind.MARKET
                    && (level.isRaining()
                            || village.marketDay == today && village.stalls.isEmpty())) continue;
            Component where =
                    switch (event.kind) {
                        case JUDGEMENT -> Text.t("village.justice.square");
                        case FUNERAL -> Funeral.place(village, today);
                        case MARKET -> Text.t("village.agenda.square");
                        case BIRTHDAY ->
                                event.at == null
                                        ? place(Calendar.Gathering.BELL)
                                        : Text.t("village.agenda.home");
                        default -> place(event.where);
                    };
            var row = entry(today, event.kind.name(), event.start, event.end, event.title, where);
            if (event.host != null) row.addProperty("resident", event.host.toString());
            entries.add(row);
        }
        if (Market.isMarketDay(today)
                && entries.stream()
                        .noneMatch(row -> row.get("kind").getAsString().equals("MARKET"))) {
            var window = VillageAgenda.hours(village, VillageAgenda.Slot.MARKET);
            Component reason =
                    level.isRaining()
                            ? Text.t("village.agenda.market_rain")
                            : village.stalls.isEmpty()
                                    ? Text.t("village.agenda.market_no_stalls")
                                    : Text.t("village.book.dates.market_closed");
            entries.add(
                    entry(
                            today,
                            "CLOSED",
                            window.start(),
                            window.end(),
                            reason,
                            Text.t("village.agenda.square")));
        }
        if (village.hasVenue()) {
            var window = VillageAgenda.hours(village, VillageAgenda.Slot.TAVERN);
            entries.add(
                    entry(
                            today,
                            "TAVERN",
                            window.start(),
                            window.end(),
                            Text.t("village.agenda.tavern"),
                            VillageAgenda.eveningPlaces(village)));
        }
        var banquet = village.celebrations.on(today);
        if (banquet != null) entries.add(banquet(village, banquet));
        entries.sort(Comparator.comparingInt(row -> row.get("start").getAsInt()));
        JsonArray events = new JsonArray();
        entries.forEach(events::add);
        out.add("todayEvents", events);

        var plans = new JsonArray();
        var tomorrow = village.celebrations.on(today + 1);
        if (tomorrow != null) plans.add(banquet(village, tomorrow));
        for (var event : village.justice.gatherings(today + 1)) {
            var row =
                    entry(
                            today + 1,
                            event.kind.name(),
                            event.start,
                            event.end,
                            event.title,
                            Text.t("village.justice.square"));
            if (event.host != null) row.addProperty("resident", event.host.toString());
            plans.add(row);
        }
        if (village.weddingDay > today
                && village.weddingGroom != null
                && village.weddingBride != null
                && !village.weddingGroomName.isEmpty()) {
            int[] time = Events.weddingWindow(village, village.weddingDay);
            plans.add(
                    entry(
                            village.weddingDay,
                            "WEDDING",
                            time[0],
                            time[1],
                            Text.t(
                                    "text.townsfolk.events.the_wedding_of_s_and_s.2dc366",
                                    village.weddingGroomName,
                                    village.weddingBrideName),
                            place(Calendar.Gathering.CHURCH)));
        }
        var farewell = Funeral.names(village, today + 1);
        if (!Text.isEmpty(farewell)) {
            int[] time = Events.funeralWindow(village);
            plans.add(
                    entry(
                            today + 1,
                            "FUNERAL",
                            time[0],
                            time[1],
                            Text.t("text.townsfolk.events.the_burial_of_s.e8aa73", farewell),
                            Funeral.place(village, today + 1)));
        }
        out.add("datePlans", plans);
        int[] ordinary = Events.birthdayWindow(village, 1);
        int[] festive = Events.birthdayWindow(village, Calendar.Festival.NEW_YEAR.dayOfYear);
        out.add("birthdayHours", Text.row(ordinary[0], ordinary[1], festive[0], festive[1]));
        out.add(
                "nightLunch",
                Text.row(ResidentRoutine.NIGHT_LUNCH_START, ResidentRoutine.NIGHT_LUNCH_END));
    }

    private static JsonObject banquet(Village village, Celebrations.Booking booking) {
        var venue = village.buildings.get(booking.site);
        var name =
                venue == null
                        ? BuildingType.TAVERN.displayName
                        : venue.customName().isBlank()
                                ? venue.type.displayName
                                : Component.literal(venue.customName());
        var hours = VillageAgenda.hours(village, VillageAgenda.Slot.TAVERN);
        var row = entry(booking.day, "BANQUET", hours.start(), hours.end(), booking.title(), name);
        row.addProperty("site", booking.site);
        return row;
    }

    private static Component place(Calendar.Gathering where) {
        return Text.t("village.agenda.place." + where.name().toLowerCase(Locale.ROOT));
    }

    private static JsonObject entry(
            long day, String kind, int start, int end, Component title, Component place) {
        var row = new JsonObject();
        row.addProperty("day", day);
        row.addProperty("kind", kind);
        row.addProperty("start", start);
        row.addProperty("end", end);
        row.addProperty("time", VillageAgenda.time(start));
        row.addProperty("until", VillageAgenda.time(end));
        row.add("title", Text.json(title));
        row.add("place", Text.json(place));
        return row;
    }
}
