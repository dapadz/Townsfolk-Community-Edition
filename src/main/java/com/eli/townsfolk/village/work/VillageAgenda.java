package com.eli.townsfolk.village.work;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.culture.Funeral;
import com.google.gson.JsonArray;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/** Combines building hours, work schedules and event windows for the village calendar. */
public final class VillageAgenda {
    public static Component eveningPlaces(Village village) {
        Building venue = null;
        for (Building site : village.buildings.values()) {
            if (!site.type.isVenue()) continue;
            if (venue != null) return Text.t("village.evening.venues");
            venue = site;
        }
        if (venue == null) return Text.t("village.evening.venues");
        return venue.customName().isBlank()
                ? venue.type.displayName
                : Component.literal(venue.customName());
    }

    public enum Slot {
        MARKET(3000, 8000),
        SERVICE(2000, 5000),
        FESTIVAL(4000, 10000),
        TAVERN(11000, 17000);

        public final Window defaults;

        Slot(int start, int end) {
            this.defaults = new Window(start, end);
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record Window(int start, int end) {
        public boolean contains(long time) {
            long tick = Math.floorMod(time, 24000L);
            return tick >= start && tick < end;
        }

        public boolean valid() {
            return start >= 0 && end <= 24000 && start + 500 <= end;
        }

        public int[] bounds() {
            return new int[] {start, end};
        }
    }

    private VillageAgenda() {}

    public static Window hours(Village village, Slot slot) {
        return village.agendaHours.getOrDefault(slot, slot.defaults);
    }

    public static String time(int tick) {
        int minutes = Math.floorMod(360 + tick * 60 / 1000, 1440);
        return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }

    private static void row(JsonArray rows, Window hours, Component label, Component place) {
        if (hours.start == hours.end) return;
        rows.add(Text.row(time(hours.start) + "–" + time(hours.end), label, place));
    }

    public static JsonArray week(ServerLevel level, Village village) {
        JsonArray days = new JsonArray();
        long today = Calendar.day(level);
        for (int offset = 0; offset < 7; offset++) {
            long day = today + offset;
            JsonArray rows = new JsonArray();
            row(
                    rows,
                    new Window(0, village.workStart),
                    Text.t("village.agenda.breakfast"),
                    Text.t("village.agenda.home"));
            int breakStart = Schedule.breakStart(village.workStart, village.workEnd);
            int breakEnd = Schedule.breakEnd(village.workStart, village.workEnd);
            row(
                    rows,
                    new Window(village.workStart, breakStart),
                    Text.t("village.agenda.work"),
                    Text.t("village.agenda.workplace"));
            row(
                    rows,
                    new Window(breakStart, breakEnd),
                    Text.t("village.agenda.lunch"),
                    Text.t(
                            village.has(BuildingType.PARK)
                                    ? "village.agenda.parks"
                                    : "village.agenda.square"));
            row(
                    rows,
                    new Window(breakEnd, village.workEnd),
                    Text.t("village.agenda.work"),
                    Text.t("village.agenda.workplace"));
            row(
                    rows,
                    new Window(village.workEnd, Schedule.SLEEP_START),
                    Text.t("village.agenda.leisure"),
                    Text.t("village.agenda.leisure_places"));
            row(
                    rows,
                    new Window(Schedule.SLEEP_START, 24000),
                    Text.t("village.agenda.homeward"),
                    Text.t("village.agenda.home"));
            if (village.has(BuildingType.GUARD_KITCHEN)) {
                row(
                        rows,
                        new Window(breakStart, breakEnd),
                        Text.t("village.agenda.guard_lunch"),
                        BuildingType.GUARD_KITCHEN.displayName);
                row(
                        rows,
                        new Window(
                                ResidentRoutine.NIGHT_LUNCH_START, ResidentRoutine.NIGHT_LUNCH_END),
                        Text.t("village.agenda.guard_lunch"),
                        BuildingType.GUARD_KITCHEN.displayName);
            }
            if (village.hasVenue())
                row(
                        rows,
                        hours(village, Slot.TAVERN),
                        Text.t("village.agenda.tavern"),
                        eveningPlaces(village));
            Calendar.Festival festival = Calendar.festivalOn(day);
            if (festival != null) {
                row(
                        rows,
                        hours(village, Slot.FESTIVAL),
                        festival.displayName,
                        Text.t(
                                "village.agenda.place."
                                        + festival.where.name().toLowerCase(Locale.ROOT)));
            } else if (Calendar.isMarketDay(day)) {
                String label =
                        offset == 0 && level.isRaining()
                                ? "village.agenda.market_rain"
                                : village.marketDay == day && village.stalls.isEmpty()
                                        ? "village.agenda.market_no_stalls"
                                        : "village.agenda.market";
                row(
                        rows,
                        hours(village, Slot.MARKET),
                        Text.t(label),
                        Text.t("village.agenda.square"));
            } else if (Calendar.isSunday(day) && village.has(BuildingType.CHURCH)) {
                row(
                        rows,
                        hours(village, Slot.SERVICE),
                        Text.t("village.agenda.service"),
                        BuildingType.CHURCH.displayName);
            }
            if (offset == 0)
                for (Events.Event event : Events.today(level, village)) {
                    if (event.kind == Events.Kind.WEDDING
                            || event.kind == Events.Kind.FUNERAL
                            || event.kind == Events.Kind.BIRTHDAY) {
                        row(
                                rows,
                                new Window(event.start, event.end),
                                event.title,
                                event.kind == Events.Kind.FUNERAL
                                        ? Funeral.place(village, day)
                                        : event.where == null
                                                ? Text.t("village.agenda.home")
                                                : Text.t(
                                                        "village.agenda.place."
                                                                + event.where
                                                                        .name()
                                                                        .toLowerCase(Locale.ROOT)));
                    }
                }
            if (offset == 1) {
                var farewell = Funeral.names(village, day);
                var hours = Events.funeralWindow(village);
                if (!Text.isEmpty(farewell))
                    row(
                            rows,
                            new Window(hours[0], hours[1]),
                            Text.t("text.townsfolk.events.the_burial_of_s.e8aa73", farewell),
                            Funeral.place(village, day));
            }
            var ordered = new java.util.ArrayList<com.google.gson.JsonElement>();
            rows.forEach(ordered::add);
            ordered.sort(
                    java.util.Comparator.comparing(
                            entry -> entry.getAsJsonArray().get(0).getAsString()));
            JsonArray sorted = new JsonArray();
            ordered.forEach(sorted::add);
            JsonArray entry = new JsonArray();
            entry.add(Text.json(Calendar.describe(day)));
            entry.add(sorted);
            days.add(entry);
        }
        return days;
    }
}
