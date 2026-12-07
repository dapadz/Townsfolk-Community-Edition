package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.culture.Funeral;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.VillageAgenda;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/** Defines attendance windows for services, festivals, weddings and other scheduled gatherings. */
public final class Events {
    public static final int CLOSE = 30;
    private static final int WEDDING_TRAVEL = 2500;

    private Events() {}

    private static int breakStart(Village village) {
        return Schedule.breakStart(village.workStart, village.workEnd);
    }

    public static int[] serviceWindow(Village village) {
        return VillageAgenda.hours(village, VillageAgenda.Slot.SERVICE).bounds();
    }

    public static int[] festivalWindow(Village village) {
        return VillageAgenda.hours(village, VillageAgenda.Slot.FESTIVAL).bounds();
    }

    public static int[] weddingWindow(Village village, long time) {
        int amount = village.workStart + 1500;
        if (Calendar.festivalOn(time) != null) {
            amount = festivalWindow(village)[1];
        } else if (Calendar.isSunday(time)) {
            amount = serviceWindow(village)[1];
        }

        // Custom service/festival hours can run past bedtime. Always leave a real ceremony window.
        amount = Math.min(10000, amount);
        int count = Math.min(12600, amount + 3500);
        return new int[] {amount, count};
    }

    public static boolean ownWedding(Village village, UUID id, long day) {
        return village.weddingDay == day
                && village.weddingGroom != null
                && village.weddingBride != null
                && (id.equals(village.weddingGroom) || id.equals(village.weddingBride));
    }

    public static int[] marketWindow(Village village) {
        return VillageAgenda.hours(village, VillageAgenda.Slot.MARKET).bounds();
    }

    public static int[] funeralWindow(Village village) {
        int amount = breakStart(village) + 1500;
        return new int[] {amount, Math.min(12600, amount + 2000)};
    }

    public static int[] birthdayWindow(Village village, long time) {
        int count = Math.max(village.workStart, breakStart(village) - 500);
        if (Calendar.festivalOn(time) != null) {
            count = festivalWindow(village)[1];
        }

        return new int[] {count, Math.min(12600, count + 2500)};
    }

    public static List<Events.Event> today(Level level, Village village) {
        long day = Calendar.day(level);
        long gameTime = level.getGameTime();
        if (village.eventsToday != null
                && village.eventsDay == day
                && gameTime - village.eventsBuiltAt < 600L) {
            return village.eventsToday;
        }

        var events = build(village, day);
        if (village.eventsToday != null && village.eventsDay == day) {
            for (Events.Event event : events) {
                if (event.guests != null) {
                    for (Events.Event event2 : village.eventsToday) {
                        if (event2.kind == event.kind
                                && event2.title.equals(event.title)
                                && event2.guests != null) {
                            event.guests.addAll(event2.guests);
                        }
                    }
                }
            }
        }

        village.eventsToday = events;
        village.eventsDay = day;
        village.eventsBuiltAt = gameTime;
        return village.eventsToday;
    }

    public static void invalidate(Village village) {
        village.eventsBuiltAt = -4611686018427387904L;
    }

    private static List<Events.Event> build(Village village, long time) {
        ArrayList<Events.Event> list = new ArrayList<>();
        list.addAll(village.justice.gatherings(time));
        var residents = village.residents();
        if (village.funeralDay == time && !Text.isEmpty(village.funeralFor)) {
            int[] counts = funeralWindow(village);
            HashSet<UUID> set = new HashSet<>(village.funeralMourners);

            for (TownsfolkEntity resident : residents) {
                if (village.parish.bereaved(resident.getUUID(), time)) {
                    village.funeralMourners.add(resident.getUUID());
                    set.add(resident.getUUID());
                }
                if (resident.getProfession() == Profession.PRIEST
                        || resident.getProfession() == Profession.CHURCH_ATTENDANT
                        || resident.getProfession() == Profession.GROUNDSKEEPER) {
                    set.add(resident.getUUID());
                }
            }

            list.add(
                    new Events.Event(
                            Events.Kind.FUNERAL,
                            Calendar.Gathering.GRAVEYARD,
                            null,
                            counts[0],
                            counts[1],
                            Text.t(
                                    "text.townsfolk.events.the_burial_of_s.e8aa73",
                                    village.funeralFor),
                            set));
        }

        if (village.weddingDay == time
                && !village.weddingGroomName.isEmpty()
                && village.weddingGroom != null
                && village.weddingBride != null) {
            int[] counts2 = weddingWindow(village, time);
            TownsfolkEntity currentResident = find(residents, village.weddingGroom);
            TownsfolkEntity resident2 = find(residents, village.weddingBride);
            HashSet<UUID> set2 = new HashSet<>();
            set2.add(village.weddingGroom);
            set2.add(village.weddingBride);

            for (TownsfolkEntity resident3 : residents) {
                if (resident3.getProfession() == Profession.PRIEST
                        || currentResident != null && close(village, resident3, currentResident)
                        || resident2 != null && close(village, resident3, resident2)) {
                    set2.add(resident3.getUUID());
                }
            }

            list.add(
                    new Events.Event(
                            Events.Kind.WEDDING,
                            Calendar.Gathering.CHURCH,
                            null,
                            counts2[0],
                            counts2[1],
                            Text.t(
                                    "text.townsfolk.events.the_wedding_of_s_and_s.2dc366",
                                    village.weddingGroomName,
                                    village.weddingBrideName),
                            set2));
        }

        Calendar.Festival festival = Calendar.festivalOn(time);
        if (festival != null) {
            int[] counts3 = festivalWindow(village);
            list.add(
                    new Events.Event(
                            Events.Kind.FESTIVAL,
                            festival.where,
                            null,
                            counts3[0],
                            counts3[1],
                            festival.displayName,
                            null));
        } else if (Calendar.isSunday(time) && village.has(BuildingType.CHURCH)) {
            int[] counts4 = serviceWindow(village);
            list.add(
                    new Events.Event(
                            Events.Kind.SERVICE,
                            Calendar.Gathering.CHURCH,
                            null,
                            counts4[0],
                            counts4[1],
                            Text.t("text.townsfolk.events.the_sunday_service.8a8fdd"),
                            null));
        }

        if (Market.isMarketDay(time)
                && !village.raining
                && (village.marketDay != time || !village.stalls.isEmpty())) {
            int[] counts5 = marketWindow(village);
            HashSet<UUID> set3 = new HashSet<>();

            for (UUID id : village.marketKeepers.values()) {
                set3.add(id);
            }

            ArrayList<TownsfolkEntity> residents2 = new ArrayList<>();

            for (TownsfolkEntity resident4 : residents) {
                if (!set3.contains(resident4.getUUID())
                        && !resident4.isJailed()
                        && resident4.getProfession() != Profession.GUARD) {
                    residents2.add(resident4);
                }
            }

            residents2.sort(
                    Comparator.comparingInt(
                            resident5 ->
                                    Math.floorMod(
                                            resident5.getUUID().hashCode() + (int) time * 31,
                                            1000)));
            int count = Math.min(residents2.size(), Math.max(2, village.marketKeepers.size() * 3));

            for (int index = 0; index < count; index++) {
                set3.add((residents2.get(index)).getUUID());
            }

            list.add(
                    new Events.Event(
                            Events.Kind.MARKET,
                            Calendar.Gathering.BELL,
                            null,
                            counts5[0],
                            counts5[1],
                            Text.t("text.townsfolk.events.market_day.408a80"),
                            set3));
        }

        int[] counts6 = birthdayWindow(village, time);

        for (TownsfolkEntity resident6 : residents) {
            long birthDay = resident6.getBirthDay();
            if (birthDay != TownsfolkEntity.UNKNOWN_BIRTH
                    && birthDay < time
                    && (time - birthDay) % 96L == 0L) {
                Building building = village.homeOf(resident6.getUUID());
                BlockPos pos = null;
                if (building != null) {
                    pos =
                            building.enclosed && building.floorTiles >= 16
                                    ? building.insidePos()
                                    : building.outsidePos();
                }

                HashSet<UUID> set4 = new HashSet<>();
                set4.add(resident6.getUUID());

                for (TownsfolkEntity resident7 : residents) {
                    if (resident7 != resident6 && close(village, resident7, resident6)) {
                        set4.add(resident7.getUUID());
                    }
                }

                if (set4.size() >= 2) {
                    list.add(
                            new Events.Event(
                                    Events.Kind.BIRTHDAY,
                                    Calendar.Gathering.BELL,
                                    pos,
                                    counts6[0],
                                    counts6[1],
                                    Text.t(
                                            "text.townsfolk.events.s_s_birthday.f50d3d",
                                            resident6.getFullName()),
                                    set4,
                                    resident6.getUUID()));
                }
            }
        }

        return list;
    }

    public static boolean close(Village village, TownsfolkEntity a, TownsfolkEntity b) {
        UUID first = a.getUUID(), second = b.getUUID();
        return a == b
                || second.equals(a.getSpouse())
                || first.equals(b.getSpouse())
                || second.equals(village.families.partner(first))
                || a.isRelatedTo(b)
                || village.historyFamily.sameHousehold(first, second)
                || a.friendship(second) >= CLOSE && b.friendship(first) >= CLOSE;
    }

    private static @Nullable TownsfolkEntity find(List<TownsfolkEntity> residents, UUID id) {
        for (TownsfolkEntity resident : residents) {
            if (resident.getUUID().equals(id)) {
                return resident;
            }
        }

        return null;
    }

    public static Events.@Nullable Event current(TownsfolkEntity resident) {
        Village village = resident.getVillage();
        if (village != null && resident.isResident()) {
            if (resident.isIll()
                    || resident.isJailed()
                    || resident.isUnderArrest()
                    || ResidentRoutine.essentialDuty(resident)) {
                return null;
            }

            int count = (int) Math.floorMod(resident.level().getDayTime(), 24000L);

            var events = today(resident.level(), village);
            if (ownWedding(village, resident.getUUID(), village.eventsDay)) {
                // Only the couple leaves early, even if a service or another invitation overlaps.
                for (Event event : events) {
                    if (event.kind == Kind.WEDDING
                            && count >= event.start - WEDDING_TRAVEL
                            && count < event.end) return event;
                }
            }
            for (Events.Event event2 : events) {
                if (event2.kind == Kind.MARKET
                        && (village.marketKeepers.isEmpty() || village.raining)) continue;
                if (event2.kind == Kind.SERVICE
                        && resident.getProfession() != Profession.PRIEST
                        && resident.getProfession() != Profession.CHURCH_ATTENDANT
                        && Math.floorMod(
                                        resident.getUUID().hashCode() + village.eventsDay * 37L,
                                        100)
                                >= 10 + ResidentHabits.devotion(resident) * 9 / 10) continue;
                if (event2.isOn(count) && event2.invites(resident)) {
                    return event2;
                }
            }

            return null;
        } else {
            return null;
        }
    }

    public static boolean excusedFromWork(TownsfolkEntity resident) {
        if (resident.isIll() || ResidentRoutine.dayOff(resident)) {
            return true;
        }
        if (ResidentRoutine.essentialDuty(resident)) return false;

        return current(resident) != null;
    }

    public static String clock(int ticks) {
        int time = Math.floorMod(ticks + 6000, 24000);
        return String.format(
                java.util.Locale.ROOT, "%02d:%02d", time / 1000, time % 1000 * 60 / 1000);
    }

    public static List<Component> agenda(Level level, Village village) {
        ArrayList<Component> list = new ArrayList<>();

        for (Events.Event event : today(level, village)) {
            var message =
                    switch (event.kind) {
                        case JUDGEMENT -> Text.t("village.justice.adults");
                        case FUNERAL ->
                                Text.t(
                                        "text.townsfolk.events.family_and_friends_will_attend.2cd64d");
                        case WEDDING ->
                                Text.t(
                                        "text.townsfolk.events.family_and_friends_are_invited_and_the_cou.ae113e");
                        case FESTIVAL, SERVICE ->
                                Text.t("text.townsfolk.events.everyone_is_expected.1b6348");
                        case MARKET ->
                                Text.t(
                                        "text.townsfolk.events.the_stalls_will_be_up_and_the_traders_behi.8b213f");
                        case BIRTHDAY ->
                                Text.t(
                                        "text.townsfolk.events.family_and_friends_are_invited.4acbbc");
                    };

            var message2 =
                    switch (event.kind) {
                        case JUDGEMENT -> Text.t("village.justice.square");
                        case FUNERAL -> Funeral.place(village, Calendar.day(level));
                        case WEDDING, SERVICE ->
                                Text.t("text.townsfolk.events.at_the_church.fc5efc");
                        case FESTIVAL -> {
                            switch (event.where) {
                                case CHURCH:
                                    yield Text.t("text.townsfolk.events.at_the_church.fc5efc");
                                case GRAVEYARD:
                                    yield Text.t("text.townsfolk.events.at_the_graveyard.fba968");
                                case TOWN_HALL:
                                    yield Text.t("text.townsfolk.events.at_the_town_hall.6f73d9");
                                default:
                                    yield Text.t(
                                            village.has(BuildingType.TOWN_SQUARE)
                                                    ? "text.townsfolk.events.in_the_square.89c330"
                                                    : "text.townsfolk.events.round_the_bell.ee29ae");
                            }
                        }
                        case MARKET -> Text.t("text.townsfolk.events.in_the_square.89c330");
                        case BIRTHDAY ->
                                event.at != null
                                        ? Text.t("text.townsfolk.events.at_their_home.c488f4")
                                        : Text.t("text.townsfolk.events.at_the_bell.0f479a");
                    };
            var title = event.title;
            list.add(
                    Text.t(
                            "text.townsfolk.events.s_s_s_to_s_s.1e73e2",
                            title,
                            message2,
                            clock(event.start),
                            clock(event.end),
                            message));
        }

        return list;
    }

    public static final class Event {
        public final Events.Kind kind;
        public final Calendar.Gathering where;
        public final @Nullable BlockPos at;
        public final int start;
        public final int end;
        public final Component title;
        public final @Nullable Set<UUID> guests;
        public final @Nullable UUID host;

        Event(
                Events.Kind kind,
                Calendar.Gathering gathering,
                @Nullable BlockPos pos,
                int count,
                int quantity,
                Component message,
                @Nullable Set<UUID> ids) {
            this(kind, gathering, pos, count, quantity, message, ids, null);
        }

        public Event(
                Events.Kind kind,
                Calendar.Gathering where,
                @Nullable BlockPos at,
                int start,
                int end,
                Component title,
                @Nullable Set<UUID> guests,
                @Nullable UUID host) {
            this.kind = kind;
            this.where = where;
            this.at = at;
            this.start = start;
            this.end = end;
            this.title = title;
            this.guests = guests;
            this.host = host;
        }

        public boolean isHost(TownsfolkEntity resident) {
            return this.host != null && this.host.equals(resident.getUUID());
        }

        public boolean invites(TownsfolkEntity resident) {
            return this.guests == null || this.guests.contains(resident.getUUID());
        }

        public boolean isOn(int count) {
            return count >= this.start && count < this.end;
        }
    }

    public enum Kind {
        FUNERAL,
        WEDDING,
        FESTIVAL,
        SERVICE,
        MARKET,
        BIRTHDAY,
        JUDGEMENT;
    }
}
