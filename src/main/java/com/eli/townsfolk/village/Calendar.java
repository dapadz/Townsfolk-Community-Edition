package com.eli.townsfolk.village;

import com.eli.townsfolk.text.Text;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/**
 * Converts world time into village days, weeks and years. Calendar dates follow day time, including
 * skipped nights.
 */
public final class Calendar {
    public static final int YEAR = 96;
    public static final int WEEK = 7;
    public static final int MARKET_DAY = 4;

    private Calendar() {}

    public static long day(Level level) {
        return level instanceof net.minecraft.server.level.ServerLevel server
                ? VillageClock.get(server).day()
                : level.getDayTime() / 24000L;
    }

    public static int dayOfYear(long time) {
        return (int) Math.floorMod(time, 96L);
    }

    public static int year(long time) {
        return (int) Math.floorDiv(time, 96L) + 1;
    }

    public static int dayOfWeek(long time) {
        return (int) Math.floorMod(time, 7L);
    }

    public static boolean isSunday(long time) {
        return dayOfWeek(time) == 0;
    }

    public static boolean isMarketDay(long time) {
        return dayOfWeek(time) == 4;
    }

    public static int daysUntilMarket(long time) {
        return Math.floorMod(4 - dayOfWeek(time), 7);
    }

    public static Component weekdayName(long time) {
        return switch (dayOfWeek(time)) {
            case 0 -> Text.t("text.townsfolk.calendar.sunday.bc5dd0");
            case 1 -> Text.t("text.townsfolk.calendar.monday.932eeb");
            case 2 -> Text.t("text.townsfolk.calendar.tuesday.42e43b");
            case 3 -> Text.t("text.townsfolk.calendar.wednesday.5656b9");
            case 4 -> Text.t("text.townsfolk.calendar.thursday.76031d");
            case 5 -> Text.t("text.townsfolk.calendar.friday.d166e8");
            default -> Text.t("text.townsfolk.calendar.saturday.17063c");
        };
    }

    public static Calendar.Festival festivalOn(long time) {
        int count = dayOfYear(time);

        for (Calendar.Festival festival : Calendar.Festival.values()) {
            if (festival.dayOfYear == count) {
                return festival;
            }
        }

        return null;
    }

    public static Calendar.Festival nextFestival(long time) {
        int count = dayOfYear(time);
        Calendar.Festival festival = Calendar.Festival.values()[0];
        int quantity = Integer.MAX_VALUE;

        for (Calendar.Festival festival2 : Calendar.Festival.values()) {
            int count2 = Math.floorMod(festival2.dayOfYear - count, 96);
            if (count2 == 0) {
                count2 = 96;
            }

            if (count2 < quantity) {
                quantity = count2;
                festival = festival2;
            }
        }

        return festival;
    }

    public static int daysUntil(long time, Calendar.Festival festival) {
        return Math.floorMod(festival.dayOfYear - dayOfYear(time), 96);
    }

    public static Component describe(long time) {
        return Text.t(
                "text.townsfolk.calendar.s_day_s_of_year_s.ef0a02",
                weekdayName(time),
                (dayOfYear(time) + 1),
                year(time));
    }

    public enum Festival {
        NEW_YEAR(
                Text.t("text.townsfolk.calendar.new_year.702707"),
                0,
                Calendar.Gathering.BELL,
                Text.t(
                        "text.townsfolk.calendar.the_year_turns_the_whole_village_gathers_a.e45f99")),
        EASTER(
                Text.t("text.townsfolk.calendar.easter.260628"),
                22,
                Calendar.Gathering.CHURCH,
                Text.t(
                        "text.townsfolk.calendar.a_service_and_eggs_hidden_for_the_children.2cf715")),
        SPRING_FAIR(
                Text.t("text.townsfolk.calendar.spring_fair.d93370"),
                38,
                Calendar.Gathering.BELL,
                Text.t(
                        "text.townsfolk.calendar.stalls_round_the_bell_and_the_bard_plays_a.1232aa")),
        MIDSUMMER(
                Text.t("text.townsfolk.calendar.midsummer.25c8e2"),
                52,
                Calendar.Gathering.BELL,
                Text.t(
                        "text.townsfolk.calendar.the_longest_day_kept_with_a_bonfire_and_da.c14475")),
        HARVEST(
                Text.t("text.townsfolk.calendar.harvest_festival.825bc3"),
                68,
                Calendar.Gathering.BELL,
                Text.t(
                        "text.townsfolk.calendar.the_barns_are_full_and_the_village_says_so.cd7fbc")),
        ALL_SOULS(
                Text.t("text.townsfolk.calendar.all_souls.fa858e"),
                80,
                Calendar.Gathering.GRAVEYARD,
                Text.t(
                        "text.townsfolk.calendar.the_village_walks_out_to_the_graves_and_re.077fdb")),
        CHRISTMAS(
                Text.t("text.townsfolk.calendar.christmas.051e56"),
                90,
                Calendar.Gathering.CHURCH,
                Text.t("text.townsfolk.calendar.a_midnight_service_and_a_feast_that_lasts.b6b5cf"));

        public final Component displayName;
        public final int dayOfYear;
        public final Calendar.Gathering where;
        public final Component blurb;

        Festival(Component displayName, int dayOfYear, Calendar.Gathering where, Component blurb) {
            this.displayName = displayName;
            this.dayOfYear = dayOfYear;
            this.where = where;
            this.blurb = blurb;
        }
    }

    public enum Gathering {
        BELL,
        CHURCH,
        GRAVEYARD,
        TOWN_HALL;
    }
}
