package com.eli.townsfolk.village.book;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.network.book.BookPage;
import com.eli.townsfolk.network.book.BookPatch;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/**
 * Constructs the data requested by the village ledger and shares common calculations across pages.
 */
public final class LedgerReport {
    public static final String SEP = "\n---\n";

    // One common projection per village, for readers viewing the same page in the same tick.
    // Never cache the player header, permissions, or zone restrictions here.
    private record Shared(long tick, BookPage page, JsonObject data) {}

    private static final Map<Village, Shared> LAST_PAGE = new java.util.WeakHashMap<>();

    private static JsonObject overview(
            ServerLevel level, Village village, boolean legacy, BookPage page) {
        if (legacy || !page.valid()) {
            LAST_PAGE.remove(village);
            return VillageOverview.build(level, village, legacy, page);
        }
        var last = LAST_PAGE.get(village);
        if (last == null || last.tick() != level.getGameTime() || !last.page().equals(page)) {
            last =
                    new Shared(
                            level.getGameTime(),
                            page,
                            VillageOverview.build(level, village, false, page));
            LAST_PAGE.put(village, last);
        }
        return BookPatch.copy(last.data());
    }

    private LedgerReport() {}

    public static String build(ServerLevel level, Village village) {
        return build(level, village, null);
    }

    public static String build(ServerLevel level, Village village, @Nullable Player player) {
        return build(level, village, player, true, BookPage.ALL).toString();
    }

    /** The interactive book builds the calendar and profiles from the live roster. */
    public static String forBook(ServerLevel level, Village village, Player player) {
        return snapshot(level, village, player, BookPage.ALL).toString();
    }

    /** Build on the server thread. The result is a detached JSON tree, never live world state. */
    public static JsonObject snapshot(
            ServerLevel level, Village village, Player player, BookPage page) {
        return build(level, village, player, false, page);
    }

    private static JsonObject build(
            ServerLevel level,
            Village village,
            @Nullable Player player,
            boolean legacy,
            BookPage page) {
        long day = Calendar.day(level);
        List<TownsfolkEntity> people = village.residents();
        JsonObject report = new JsonObject();
        report.add(
                "header",
                Text.row(
                        village.name,
                        day,
                        Calendar.dayOfYear(day) + 1,
                        Calendar.year(day),
                        Calendar.weekdayName(day),
                        people.size(),
                        village.taxRate,
                        village.workStart,
                        village.workEnd,
                        village.exportLevel,
                        village.wealth(level),
                        village.id.toString(),
                        player != null && village.mayGovern(player)));
        JsonObject overview = overview(level, village, legacy, page);
        if (player != null) {
            if (!village.mayGovern(player)) {
                // The common projection is shared for the tick. Copy changed rows before removing
                // private accounts.
                for (String table : List.of("buildings", "residents")) {
                    if (!overview.has(table)) continue;
                    JsonArray publicRows = new JsonArray();
                    for (var raw : overview.getAsJsonArray(table)) {
                        var row = raw.getAsJsonObject();
                        if (row.has("bankSavers") || row.has("savings")) {
                            row = BookPatch.copy(row);
                            for (String key :
                                    List.of(
                                            "bankSavers",
                                            "bankTransfers",
                                            "bankDebts",
                                            "savings",
                                            "totalSavings",
                                            "loan")) row.remove(key);
                        }
                        publicRows.add(row);
                    }
                    overview.add(table, publicRows);
                }
            }
            Component restriction =
                    BuildingZones.editRestriction(village, player, player.blockPosition());
            overview.addProperty("canEditZones", restriction == null);
            overview.addProperty("mayDebug", village.mayDebug(player));
            if (restriction != null) overview.add("zoneRestriction", Text.json(restriction));
        }
        report.add("overview", overview);
        if (legacy) {
            report.add("calendar", calendar(village, day));
            report.add("people", residents(village, people));
        }
        if (page.accounts()) report.add("books", economy(level, village, people));
        if (page.dates()) {
            JsonArray history = new JsonArray();
            for (VillageEvent event : village.recentHistory(60))
                history.add(Text.row(event.day, event.kind.name(), event.text));
            report.add("history", history);
        }
        if (page.policies()) {
            report.add("justice", justice(village, day));
            report.add("laws", village.justice.laws().report());
        }
        if (page.cases()) report.add("cases", village.justice.report(level));
        return report;
    }

    private static JsonArray calendar(Village village, long time) {
        record Entry(int away, Component title, Component detail) {}

        ArrayList<Entry> entries = new ArrayList<>();
        long timestamp = time + Math.floorMod(-Calendar.dayOfWeek(time), 7);

        for (int index = 0; index < 4; index++) {
            long time2 = timestamp + index * 7L;
            if (time2 >= time) {
                entries.add(
                        new Entry(
                                (int) (time2 - time),
                                Text.t("text.townsfolk.ledgerreport.sunday_service.79c2ad"),
                                Text.t(
                                        "text.townsfolk.ledgerreport.the_village_gathers_at_the_church.3d2c8e")));
            }
        }

        long time3 = time + Math.floorMod(4 - Calendar.dayOfWeek(time), 7);

        for (int index2 = 0; index2 < 4; index2++) {
            long time4 = time3 + index2 * 7L;
            if (!Market.isMarketDay(time4)) continue;
            entries.add(
                    new Entry(
                            (int) (time4 - time),
                            Text.t("text.townsfolk.ledgerreport.market_day.c8e7ac"),
                            village.marketDay != time4 || village.stalls.isEmpty()
                                    ? Text.t("village.market.planned")
                                    : Text.t(
                                            "text.townsfolk.ledgerreport.s_stalls_in_the_square_manned_through_the.49f4fa",
                                            village.stalls.size())));
        }

        for (Calendar.Festival festival : Calendar.Festival.values()) {
            int count = Calendar.daysUntil(time, festival);
            entries.add(new Entry(count, festival.displayName, festival.blurb));
        }

        if (village.weddingDay >= time && !village.weddingGroomName.isEmpty()) {
            entries.add(
                    new Entry(
                            (int) (village.weddingDay - time),
                            Text.t("text.townsfolk.ledgerreport.wedding.ee2bf9"),
                            Text.t(
                                    "text.townsfolk.ledgerreport.s_and_s_are_to_be_married.e96d66",
                                    village.weddingGroomName,
                                    village.weddingBrideName)));
        }

        for (TownsfolkEntity resident : village.residents()) {
            long birthDay = resident.getBirthDay();
            if (birthDay != TownsfolkEntity.UNKNOWN_BIRTH) {
                int quantity = (int) Math.floorMod(time - birthDay, 96L);
                int count2 = quantity == 0 ? 0 : 96 - quantity;
                if (count2 <= 30) {
                    int amount = (int) ((time - birthDay) / 96L) + (count2 == 0 ? 0 : 1);
                    entries.add(
                            new Entry(
                                    count2,
                                    Text.t(
                                            "text.townsfolk.ledgerreport.s_s_birthday.f50d3d",
                                            resident.getFullName()),
                                    Text.t("text.townsfolk.ledgerreport.turns_s.71c88d", amount)));
                }
            }
        }

        entries.sort((entry2, entry3) -> Integer.compare(entry2.away(), entry3.away()));
        JsonArray rows = new JsonArray();
        int shown = 0;
        for (Entry entry : entries) {
            if (shown++ >= 24) break;
            rows.add(Text.row(entry.away(), entry.title(), entry.detail()));
        }
        return rows;
    }

    private static JsonArray residents(Village village, List<TownsfolkEntity> residents) {
        List<TownsfolkEntity> people = new ArrayList<>(residents);
        people.sort(
                (a, b) -> {
                    int surname = a.getSurname().compareToIgnoreCase(b.getSurname());
                    return surname != 0 ? surname : Integer.compare(b.getAgeDays(), a.getAgeDays());
                });
        Map<java.util.UUID, Building> homes = village.homes();
        JsonArray rows = new JsonArray();
        for (TownsfolkEntity folk : people) {
            if (rows.size() >= 400) break;
            Building home = homes.get(folk.getUUID());
            rows.add(
                    Text.row(
                            folk.getFullName(),
                            folk.getProfession().displayName(folk.isFemale()),
                            folk.getAgeDays(),
                            folk.isMarried() ? folk.getSpouseName() : "",
                            folk.getChildren().size(),
                            Economy.format(folk.getPurse()),
                            home == null
                                    ? Text.t("text.townsfolk.ledger.no_home")
                                    : home.type.displayName,
                            folk.getPersonality().displayName,
                            folk.getHobby().displayName));
        }
        return rows;
    }

    private static JsonArray economy(
            ServerLevel level, Village village, List<TownsfolkEntity> residents) {
        int total = 0;
        int total2 = 0;
        int total3 = 0;
        int total4 = 0;
        int count = Integer.MIN_VALUE;
        var text = "-";
        int total5 = 0;
        int total6 = 0;

        for (TownsfolkEntity resident : residents) {
            int purse = resident.getPurse();
            total += purse;
            if (purse < 0) {
                total2 += -purse;
                total3++;
            }

            total4 += resident.getEarnedToday();
            if (purse > count) {
                count = purse;
                text = resident.getFullName();
            }

            if (!resident.isChild()) {
                if (resident.getProfession() == Profession.UNEMPLOYED) {
                    total6++;
                } else {
                    total5++;
                }
            }
        }

        int quantity = Math.max(1, residents.size());
        JsonArray rows = new JsonArray();
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.village_purse.ed7f21"),
                Text.t(
                        "text.townsfolk.ledgerreport.s_emeralds.2ce692",
                        Economy.format(village.wealth(level))));
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.held_by_townspeople.55122a"),
                Text.t("text.townsfolk.ledgerreport.s_emeralds.2ce692", Economy.format(total)));
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.average_purse.d78461"),
                Text.t(
                        "text.townsfolk.ledgerreport.s_emeralds.2ce692",
                        Economy.format(total / quantity)));
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.richest.22bdce"),
                text + " (" + Economy.format(Math.max(0, count)) + ")");
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.earned_today.c9dfa3"),
                Text.t("text.townsfolk.ledgerreport.s_emeralds.2ce692", Economy.format(total4)));
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.average_earnings.aedfa5"),
                Text.t(
                        "text.townsfolk.ledgerreport.s_emeralds.2ce692",
                        Economy.format(total4 / quantity)));
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.total_debt.6090f0"),
                Text.t("text.townsfolk.ledgerreport.s_emeralds.2ce692", Economy.format(total2)));
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.in_debt.cebab8"),
                Text.t("text.townsfolk.ledgerreport.s_of_s.3fd293", total3, residents.size()));
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.in_work.1e0c78"),
                Text.t("text.townsfolk.ledgerreport.s_s_idle.f88bc7", total5, total6));
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.tax_rate.e7692e"),
                VillageEconomy.taxPercent(village.taxRate) + "%");
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.surplus_sold.601bcc"),
                village.exportLevelName());
        line(
                rows,
                Text.t("text.townsfolk.services.patients"),
                String.valueOf(village.medicalBeds.size()));
        line(
                rows,
                Text.t("text.townsfolk.services.loans"),
                Economy.format(
                        village.resourceLoans.values().stream().mapToInt(l -> l.balance).sum()));
        for (TownsfolkEntity borrower : residents) {
            ResourceLoan loan = village.resourceLoans.get(borrower.getUUID());
            if (loan != null && loan.balance > 0)
                line(
                        rows,
                        borrower.getDisplayName(),
                        Text.t(
                                "text.townsfolk.services.debt",
                                Economy.format(loan.balance),
                                loan.dueDay + 1));
        }
        for (net.minecraft.nbt.CompoundTag expedition : village.expeditions) {
            line(
                    rows,
                    Text.t("text.townsfolk.services.journeys"),
                    Text.t(
                            "text.townsfolk.services.journey",
                            expedition.getString("name"),
                            expedition.getLong("due")));
        }
        int count2 = village.houseBeds();
        int count3 = village.barrackBeds();
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.house_beds.65b8b4"),
                Text.t(
                        "text.townsfolk.ledgerreport.s_taken_of_s.24d527",
                        count2 - village.freeHouseBeds(),
                        count2));
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.barracks_bunks.2a3743"),
                Text.t(
                        "text.townsfolk.ledgerreport.s_taken_of_s.24d527",
                        count3 - village.freeBarrackBeds(),
                        count3));
        int count4 = village.tavernRooms();
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.tavern_rooms.6674d1"),
                count4 == 0
                        ? Text.t(
                                "text.townsfolk.ledgerreport.none_put_beds_in_the_tavern_to_let_rooms.866566")
                        : Text.t(
                                "text.townsfolk.ledgerreport.s_taken_of_s.24d527",
                                count4 - village.freeTavernRooms(),
                                count4));
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.average_happiness.aab6f7"),
                village.averageHappiness() + "%");
        line(
                rows,
                Text.t("text.townsfolk.ledgerreport.village_standing.72f154"),
                Text.t(
                        "text.townsfolk.ledgerreport.s_s_of_the_usual_visitors.8c8ecf",
                        village.standingName(),
                        Math.round(village.welcomeFactor() * 100.0)));
        if (village.notoriety > 0) {
            line(
                    rows,
                    Text.t("text.townsfolk.ledgerreport.ill_repute.ce9aab"),
                    Text.t(
                            "text.townsfolk.ledgerreport.s_of_100_falling_1_a_day.b77204",
                            village.notoriety));
        }

        return rows;
    }

    private static JsonArray justice(Village village, long day) {
        JsonArray rows = new JsonArray();
        for (TownsfolkEntity folk : village.residents()) {
            String state;
            Component detail;
            if (village.justice.lifeSentence(folk.getUUID())) {
                state = "jailed";
                detail = Text.t("village.justice.state.life");
            } else if (folk.isAwaitingJudgement()) {
                state = "held";
                detail = Text.t("text.townsfolk.ledger.awaiting_judgement");
            } else if (folk.isJailed()) {
                state = "jailed";
                long left = Math.max(0L, folk.getJailUntil() - day);
                detail =
                        left == 0
                                ? Text.t("text.townsfolk.ledger.release_due")
                                : Text.t("text.townsfolk.ledger.days_left", left);
            } else if (folk.isWanted()) {
                state = "wanted";
                detail =
                        Text.t("text.townsfolk.ledger.wanted_for", folk.getWantedFor().displayName);
            } else if (folk.getConvictions() > 0) {
                state = "record";
                detail = Text.t("text.townsfolk.ledger.convictions", folk.getConvictions());
            } else continue;
            rows.add(
                    Text.row(
                            folk.getUUID().toString(),
                            folk.getFullName(),
                            state,
                            detail,
                            folk.isAwaitingJudgement()));
        }
        return rows;
    }

    private static void line(JsonArray rows, Component label, Object value) {
        rows.add(Text.row(label, Text.literal(value)));
    }
}
