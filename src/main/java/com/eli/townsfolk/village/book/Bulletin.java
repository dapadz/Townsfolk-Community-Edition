package com.eli.townsfolk.village.book;

import com.eli.townsfolk.block.MissionBoardBlock;
import com.eli.townsfolk.block.PosterBlock;
import com.eli.townsfolk.block.TradeSignBlock;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.Decorations;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.mission.Mission;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/** A public snapshot. The ledger, private inventories and court files never go to readers. */
public final class Bulletin {
    private Bulletin() {}

    /** Retain the poster rotation sequence in existing worlds, including 32-bit X overflow. */
    private static long posterOffset(BlockPos pos) {
        long column = (long) (pos.getX() * 3129871) ^ pos.getZ() * 116129781L ^ pos.getY();
        return (column * column * 42317861L + column * 11L) >> 16;
    }

    public static String posterTab(int art) {
        return switch (art) {
            case PosterBlock.HIRING -> "jobs";
            case PosterBlock.WANTED -> "wanted";
            case PosterBlock.MARKET, PosterBlock.FESTIVAL -> "events";
            default -> "gazette";
        };
    }

    public static JsonObject read(
            ServerLevel level, @Nullable Village village, Player reader, BlockPos pos, String tab) {
        var out = new JsonObject();
        long day = Calendar.day(level);
        var issue = Gazette.issue(level, village);
        out.add("gazette", issue);
        if (village == null || tab.equals("gazette")) {
            issue.addProperty("selected", Math.floorMod(posterOffset(pos) + day, 6));
            out.addProperty("tab", "gazette");
            return out;
        }
        out.addProperty("tab", tab);
        out.addProperty("day", day);
        out.addProperty(
                "clock", VillageAgenda.time((int) Math.floorMod(level.getDayTime(), 24000L)));
        out.add("week", VillageAgenda.week(level, village));
        out.add("events", events(level, village, day));
        out.add("jobs", village.hiring.notices(level));
        out.add("wanted", village.justice.notices(level));
        var news = new JsonArray();
        for (var event : village.recentHistory(30))
            news.add(
                    Text.row(
                            "minecraft:paper",
                            event.kind.displayName,
                            Calendar.describe(event.day),
                            event.text));
        out.add("news", news);
        if (level.getBlockState(pos).getBlock() instanceof MissionBoardBlock) {
            var quests = new JsonArray();
            for (Mission m : village.missions)
                if (!m.paid && !m.expired(day)) quests.add(MissionBoardBlock.pack(m, reader, day));
            out.add("quests", quests);
        }
        if (tab.equals("sign")) out.add("sign", sign(level, village, pos));
        return out;
    }

    private static JsonArray events(ServerLevel level, Village village, long day) {
        var list = new JsonArray();
        var dates = new JsonObject();
        BookDates.describe(level, village, dates);
        for (int i = 0; i < 7; i++) {
            long date = day + i;
            var festival = Calendar.festivalOn(date);
            if (i > 0) {
                if (festival != null)
                    event(
                            list,
                            date,
                            village,
                            VillageAgenda.Slot.FESTIVAL,
                            festival.displayName,
                            festival.where);
                else if (Market.isMarketDay(date))
                    event(
                            list,
                            date,
                            village,
                            VillageAgenda.Slot.MARKET,
                            Text.t("village.agenda.market"),
                            Calendar.Gathering.BELL);
                else if (Calendar.isSunday(date) && village.has(BuildingType.CHURCH))
                    event(
                            list,
                            date,
                            village,
                            VillageAgenda.Slot.SERVICE,
                            Text.t("village.agenda.service"),
                            Calendar.Gathering.CHURCH);
            }
            for (var value : dates.getAsJsonArray(i == 0 ? "todayEvents" : "datePlans")) {
                var e = value.getAsJsonObject();
                if (e.get("day").getAsLong() != date
                        || e.get("kind").getAsString().equals("TAVERN")) continue;
                list.add(
                        Text.row(
                                "minecraft:clock",
                                Text.fromJson(e.get("title")),
                                Text.join(
                                        Calendar.describe(date),
                                        " · ",
                                        e.get("time").getAsString(),
                                        "–",
                                        e.get("until").getAsString()),
                                Text.fromJson(e.get("place"))));
            }
        }
        return list;
    }

    private static void event(
            JsonArray list,
            long day,
            Village village,
            VillageAgenda.Slot slot,
            Component name,
            Calendar.Gathering site) {
        var hours = VillageAgenda.hours(village, slot);
        list.add(
                Text.row(
                        "minecraft:bell",
                        name,
                        Text.join(
                                Calendar.describe(day),
                                " · ",
                                VillageAgenda.time(hours.start()),
                                "–",
                                VillageAgenda.time(hours.end())),
                        Text.t(
                                site == Calendar.Gathering.BELL
                                        ? "village.agenda.square"
                                        : "village.agenda.place."
                                                + site.name().toLowerCase(Locale.ROOT))));
    }

    private static JsonArray sign(ServerLevel level, Village village, BlockPos pos) {
        var rows = new JsonArray();
        int trade = level.getBlockState(pos).getValue(TradeSignBlock.TRADE);
        var site = Decorations.signSite(village, pos, trade);
        if (site == null) {
            rows.add(
                    Text.row(
                            "townsfolk:trade_sign",
                            Text.t("village.bulletin.unbound"),
                            "",
                            Text.t("village.bulletin.sign_hint")));
            return rows;
        }
        var name =
                site.customName().isBlank()
                        ? site.type.displayName
                        : Text.literal(site.customName());
        var hours =
                site.type.isVenue()
                        ? VillageAgenda.hours(village, VillageAgenda.Slot.TAVERN)
                        : site.type == BuildingType.CHURCH
                                ? VillageAgenda.hours(village, VillageAgenda.Slot.SERVICE)
                                : new VillageAgenda.Window(village.workStart, village.workEnd);
        var schedule =
                Text.t(
                        site.type.isVenue()
                                ? "village.agenda.tavern"
                                : site.type == BuildingType.CHURCH
                                        ? "village.agenda.service"
                                        : "village.agenda.work");
        rows.add(
                Text.row(
                        "townsfolk:trade_sign",
                        name,
                        Text.join(site.type.displayName, " · ", site.doorPos.toShortString()),
                        Text.join(
                                schedule,
                                " · ",
                                VillageAgenda.time(hours.start()),
                                "–",
                                VillageAgenda.time(hours.end()))));
        for (var keeper : Shops.keepers(village, site))
            rows.add(
                    Text.row(
                            "minecraft:emerald",
                            keeper.getFullName(),
                            keeper.getProfession().displayName,
                            keeper.getWorkStatus()));
        return rows;
    }
}
