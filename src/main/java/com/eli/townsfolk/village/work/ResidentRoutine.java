package com.eli.townsfolk.village.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.ResidentHabits;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.hospitality.InnBookings;
import com.google.gson.JsonArray;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/** Provides one clock and policy for work, rest, meals, and venue hours. */
public final class ResidentRoutine {
    public enum GuardShift {
        DAY,
        NIGHT,
        RELIEF
    }

    public static final int NIGHT_LUNCH_START = 18000, NIGHT_LUNCH_END = 20000;

    private ResidentRoutine() {}

    public static boolean criticalHunger(TownsfolkEntity folk) {
        return folk.getHunger() < 12;
    }

    public static boolean dayOff(TownsfolkEntity folk) {
        Village village = folk.getVillage();
        if (village == null || folk.level().isClientSide) return false;
        long day = Calendar.day(folk.level());
        village.week.refresh(day, folk.level().getGameTime());
        return village.week.off(folk.getUUID(), day);
    }

    /**
     * Emergency goals may still call in a sole staff member, but leave a covered coworker alone.
     */
    public static boolean coveredLeave(TownsfolkEntity folk) {
        return dayOff(folk) && folk.getVillage().week.coveredLeave(folk.getUUID());
    }

    public static GuardShift guardShift(TownsfolkEntity folk) {
        Village village = folk.getVillage();
        if (village == null || folk.getProfession() != Profession.GUARD) return GuardShift.DAY;
        long day = Calendar.day(folk.level());
        village.week.refresh(day, folk.level().getGameTime());
        return village.week.watch(folk.getUUID(), day);
    }

    private static int mealStart(TownsfolkEntity folk, GuardShift shift) {
        Village town = folk.getVillage();
        return (shift == GuardShift.DAY ? 6000 : NIGHT_LUNCH_START)
                + (town == null ? 0 : town.mealOffset(folk.getUUID()));
    }

    public static boolean essentialDuty(TownsfolkEntity folk) {
        if (dayOff(folk)) return false;
        return switch (folk.getProfession()) {
            case GUARD -> guardOnDuty(folk);
            case JUDGE, JAILER, NURSE, PHYSICIAN, FIREFIGHTER ->
                    phase(folk) == Schedule.Activity.WORK;
            case TAVERN_KEEPER, BARD, DANCER, BOUNCER ->
                    folk.getVillage() != null
                            && tavernOpen(folk.level().getDayTime(), folk.getVillage());
            default -> false;
        };
    }

    public static int bedtime(TownsfolkEntity folk, Village town) {
        if (tavernStaff(folk) && !dayOff(folk)) return tavernBedtime(town);
        // A late outing is stable for the whole evening and needs a keeper.
        if (folk.isChild()
                || town == null
                || folk.getProfession() == Profession.GUARD
                || !folk.getProfession().isResidentRole()
                || !town.hasVenue()
                || !town.hasKeeper()) return Schedule.SLEEP_START;
        return ResidentHabits.evening(
                folk, VillageAgenda.hours(town, VillageAgenda.Slot.TAVERN).end());
    }

    public static Schedule.Activity phase(TownsfolkEntity folk) {
        var shift = scheduled(folk);
        return shift == Schedule.Activity.WORK
                        && !folk.level().isClientSide
                        && Hospital.onLeave(folk)
                ? Schedule.Activity.LEISURE
                : shift;
    }

    public static Schedule.Activity scheduled(TownsfolkEntity folk) {
        long time = folk.level().getDayTime();
        int tick = timeOfDay(folk);
        Village village = folk.getVillage();
        if (folk.getProfession() == Profession.PENSIONER || dayOff(folk)) {
            if (folk.getProfession() == Profession.GUARD
                    && guardShift(folk) == GuardShift.RELIEF
                    && tick < 8500) return Schedule.Activity.SLEEP;
            return tick < bedtime(folk, village)
                    ? Schedule.Activity.LEISURE
                    : Schedule.Activity.SLEEP;
        }
        if (folk.getProfession() == Profession.GUARD && village != null) {
            var shift = guardShift(folk);
            if (shift == GuardShift.RELIEF) {
                if (tick < 8500 || tick >= 16000) return Schedule.Activity.SLEEP;
                return tick < 11000 ? Schedule.Activity.MORNING : Schedule.Activity.WORK;
            }
            if (shift == GuardShift.NIGHT && tick < 12000)
                return tick < 1000
                        ? Schedule.Activity.LEISURE
                        : tick < 8500 ? Schedule.Activity.SLEEP : Schedule.Activity.MORNING;
            if (shift == GuardShift.DAY && tick >= 12000)
                return tick < Schedule.SLEEP_START
                        ? Schedule.Activity.LEISURE
                        : Schedule.Activity.SLEEP;
            int meal = mealStart(folk, shift);
            if (tick >= meal && tick < meal + 2000) return Schedule.Activity.BREAK;
            return Schedule.Activity.WORK;
        }
        if (tick >= Schedule.SLEEP_START && tick < bedtime(folk, village))
            return Schedule.Activity.LEISURE;
        return village == null
                ? Schedule.at(time)
                : Schedule.at(time, village.workStart, village.workEnd);
    }

    public static boolean guardOnDuty(TownsfolkEntity folk) {
        return folk.getProfession() == Profession.GUARD && phase(folk) == Schedule.Activity.WORK;
    }

    public static boolean goHome(TownsfolkEntity folk) {
        Schedule.Activity phase = phase(folk);
        if (phase == Schedule.Activity.SLEEP
                || phase == Schedule.Activity.LEISURE
                        && com.eli.townsfolk.entity.ai.venue.VenueBehavior.needsRest(folk))
            return true;
        if (phase != Schedule.Activity.LEISURE) return false;
        BlockPos bed = folk.getHomeBed();
        if (bed == null && folk.getVillage() != null)
            bed = folk.getVillage().rentals.bed(folk.getUUID());
        if (bed == null) return false;
        int tick = timeOfDay(folk);
        int bedtime =
                folk.getProfession() == Profession.GUARD
                                && !dayOff(folk)
                                && guardShift(folk) == GuardShift.NIGHT
                        ? 25000
                        : bedtime(folk, folk.getVillage());
        if (bedtime == 25000 && tick < 1000) tick += 24000;
        if (bedtime - tick > 1800 || tick >= bedtime) return false;
        int travel =
                Math.clamp((int) Math.ceil(homeDistance(folk, bed) * 8), 100, 1760)
                        + Math.floorMod(folk.getId(), 40);
        return tick < bedtime && bedtime - tick <= travel;
    }

    private static double homeDistance(TownsfolkEntity folk, BlockPos bed) {
        BlockPos here = folk.blockPosition();
        double direct = Math.sqrt(here.distSqr(bed));
        if (folk.getVillage() == null) return direct;
        var room = folk.getVillage().homeOf(folk.getUUID());
        if (room == null && folk.getVillage().rentals.rents(folk.getUUID()))
            room = InnBookings.innOf(folk.getVillage(), bed);
        if (room == null || room.contains(here)) return direct;
        var site = room.structure();
        double shortest = Double.POSITIVE_INFINITY;
        for (var entry : site.entrances()) {
            double length = site.contains(here) ? 0 : Math.sqrt(here.distSqr(entry.outside())) + 2;
            BlockPos p = site.contains(here) ? here : entry.inside();
            if (!site.contains(here))
                for (var via : site.waypoints) {
                    length += Math.sqrt(p.distSqr(via));
                    p = via;
                }
            length +=
                    Math.sqrt(p.distSqr(room.insidePos()))
                            + Math.sqrt(room.insidePos().distSqr(bed));
            length += Math.abs(p.getY() - room.insidePos().getY()) * 1.5;
            shortest = Math.min(shortest, length);
        }
        return Double.isFinite(shortest) ? Math.max(direct, shortest) : direct;
    }

    public static int paidShiftTicks(TownsfolkEntity folk, Village village) {
        if (folk.getProfession() == Profession.GUARD) return 10000;
        return Math.max(
                20,
                village.workEnd
                        - village.workStart
                        - Schedule.breakEnd(village.workStart, village.workEnd)
                        + Schedule.breakStart(village.workStart, village.workEnd));
    }

    public static boolean tavernOpen(long dayTime, Village village) {
        return VillageAgenda.hours(village, VillageAgenda.Slot.TAVERN).contains(dayTime);
    }

    public static boolean venueOpen(long time, Village village, BuildingType type) {
        if (village == null || !type.isVenue()) return false;
        int tick = (int) Math.floorMod(time, 24000L);
        if (type == BuildingType.INN && tick >= 1000 && tick < 4000) return true;
        if ((type == BuildingType.INN || type == BuildingType.FAMILY_INN)
                && tick >= 6000
                && tick < 8000) return true;
        return tavernOpen(time, village);
    }

    public static java.util.List<BuildingType> leisureOrder(TownsfolkEntity folk, Village village) {
        var choices = new java.util.ArrayList<BuildingType>();
        for (BuildingType type :
                java.util.List.of(
                        BuildingType.TAVERN,
                        BuildingType.INN,
                        BuildingType.FAMILY_INN,
                        BuildingType.WINE_HOUSE,
                        BuildingType.PUB,
                        BuildingType.BATHHOUSE,
                        BuildingType.PARK)) {
            if (village.has(type)
                    && (!type.isVenue() || type == BuildingType.FAMILY_INN || !folk.isChild()))
                choices.add(type);
        }
        java.util.Collections.shuffle(
                choices,
                new java.util.Random(
                        folk.getUUID().getLeastSignificantBits()
                                ^ folk.getUUID().getMostSignificantBits()
                                ^ Calendar.day(folk.level()) * 0x9E3779B97F4A7C15L));
        return choices;
    }

    public static Component lodging(TownsfolkEntity folk) {
        if (!(folk.level() instanceof ServerLevel level)) return Component.empty();
        if (folk.getProfession().isResidentRole()
                && folk.getVillage() != null
                && folk.getVillage().rentals.rents(folk.getUUID()))
            return folk.getVillage().rentals.status(folk.getUUID());
        if (InnBookings.holds(level, folk)) return Text.t("village.profile.guest_booked");
        if (!folk.getProfession().isResidentRole()) return Text.t("village.profile.guest_unbooked");
        Village village = folk.getVillage();
        if (village == null) return Text.t("village.profile.no_home");
        BlockPos bed = village.bedOf(folk.getUUID());
        Building home = bed == null ? null : village.homeForBed(folk.getUUID(), bed);
        if (home == null) return village.rentals.status(folk.getUUID());
        if (!HomeBeds.loaded(level, bed)) return Text.t("village.upgrade.unloaded_home");
        if (HomeBeds.removed(level, bed)) return Text.t("village.sleep.bed_missing");
        return Text.t("village.profile.lodging", home.type.displayName, bed.toShortString());
    }

    public static JsonArray personalPlan(TownsfolkEntity folk) {
        Village village = folk.getVillage();
        var plan = new java.util.TreeMap<Integer, Component>();
        if (!folk.getProfession().isResidentRole()) {
            plan.put(0, Text.t("village.agenda.guest_morning"));
            plan.put(11000, Text.t("village.agenda.check_in"));
            plan.put(Schedule.SLEEP_START, Text.t("village.agenda.guest_sleep"));
        } else if (Hospital.onLeave(folk)) {
            plan.put(
                    0,
                    Text.t(
                            Hospital.needsCare(folk)
                                    ? "village.leave.absent"
                                    : "village.health.recovery"));
            plan.put(bedtime(folk, village), Text.t("village.agenda.homeward"));
        } else if (folk.getProfession() == Profession.PENSIONER || dayOff(folk)) {
            boolean recovery =
                    folk.getProfession() == Profession.GUARD
                            && guardShift(folk) == GuardShift.RELIEF;
            plan.put(0, Text.t(recovery ? "village.agenda.homeward" : "village.agenda.breakfast"));
            plan.put(
                    recovery ? 8500 : 1000,
                    Text.t(
                            folk.getProfession() == Profession.PENSIONER
                                    ? "village.agenda.leisure"
                                    : "village.life.rest"));
            plan.put(bedtime(folk, village), Text.t("village.agenda.homeward"));
            if (village != null)
                for (var event : Events.today(folk.level(), village)) {
                    if (event.invites(folk))
                        plan.merge(
                                event.start,
                                event.title,
                                (previous, occasion) -> Text.join(occasion, " · ", previous));
                }
        } else if (folk.getProfession() == Profession.GUARD) {
            var shift = guardShift(folk);
            int meal = mealStart(folk, shift);
            if (shift == GuardShift.NIGHT) {
                plan.put(0, Text.t("village.agenda.guard_off"));
                plan.put(1000, Text.t("village.agenda.homeward"));
                plan.put(8500, Text.t("village.agenda.leisure"));
                plan.put(12000, Text.t("village.agenda.guard_watch"));
            } else if (shift == GuardShift.RELIEF) {
                plan.put(0, Text.t("village.agenda.homeward"));
                plan.put(8500, Text.t("village.agenda.leisure"));
                plan.put(11000, Text.t("village.agenda.guard_watch"));
                plan.put(16000, Text.t("village.agenda.homeward"));
            } else {
                plan.put(0, Text.t("village.agenda.guard_watch"));
                plan.put(12000, Text.t("village.agenda.guard_off"));
                plan.put(13000, Text.t("village.agenda.homeward"));
            }
            if (shift != GuardShift.RELIEF) {
                plan.put(
                        meal,
                        Text.t(
                                village != null && village.has(BuildingType.GUARD_KITCHEN)
                                        ? "village.agenda.guard_lunch"
                                        : "village.agenda.lunch"));
                plan.put(meal + 2000, Text.t("village.agenda.guard_watch"));
            }
        } else {
            int start = village == null ? Schedule.WORK_START : village.workStart;
            int end = village == null ? Schedule.LEISURE_START : village.workEnd;
            plan.put(0, Text.t("village.agenda.breakfast"));
            if (village != null && !folk.isChild() && folk.getProfession().isWorker()) {
                var job = village.farms.get(folk.getUUID());
                var site = job == null ? null : village.buildings.get(job.building());
                if (site != null
                        && !site.type.isVenue()
                        && start > 100
                        && village.homeOf(folk.getUUID()) != site)
                    plan.put(
                            Math.max(1, start - ResidentHabits.lead(folk, site)),
                            Text.t("village.lodging.commute"));
            }
            plan.put(start, Text.t("village.agenda.work"));
            plan.put(Schedule.breakStart(start, end), Text.t("village.agenda.lunch"));
            plan.put(Schedule.breakEnd(start, end), Text.t("village.agenda.work"));
            plan.put(end, Text.t("village.agenda.leisure"));
            if (village != null) {
                var opening = VillageAgenda.hours(village, VillageAgenda.Slot.TAVERN);
                var booking = village.celebrations.on(Calendar.day(folk.level()));
                if (tavernStaff(folk)) {
                    var job = village.farms.get(folk.getUUID());
                    var site = job == null ? null : village.buildings.get(job.building());
                    if (site != null && site.type.isVenue()) {
                        if (site.type == BuildingType.INN
                                && folk.getProfession() == Profession.TAVERN_KEEPER)
                            plan.put(1000, Text.t("village.evening.breakfast"));
                        if (folk.getProfession() == Profession.TAVERN_KEEPER
                                && (site.type == BuildingType.INN
                                        || site.type == BuildingType.FAMILY_INN))
                            plan.put(6000, Text.t("village.evening.lunch"));
                        if (opening.start() < end && end < opening.end()) plan.remove(end);
                        plan.put(opening.start(), Text.t("village.agenda.tavern"));
                    }
                } else if (booking != null && booking.invited(folk.getUUID())) {
                    plan.put(opening.start(), booking.title());
                }
            }
            plan.put(bedtime(folk, village), Text.t("village.agenda.homeward"));
            if (village != null)
                for (var event : Events.today(folk.level(), village)) {
                    if (event.invites(folk))
                        plan.merge(
                                event.start,
                                event.title,
                                (previous, occasion) -> Text.join(occasion, " · ", previous));
                }
        }
        if (village != null) {
            if (village.rentals.rents(folk.getUUID()))
                plan.merge(
                        Math.max(11000, village.workEnd),
                        Text.t("village.lodging.renew"),
                        (previous, rent) -> Text.join(rent, " · ", previous));
            var meeting = village.meetings.planned(folk.getUUID());
            if (meeting != null && meeting.day() == Calendar.day(folk.level())) {
                var guest = village.roster.get(meeting.other(folk.getUUID()));
                if (guest != null) plan.putIfAbsent(meeting.start(), meeting.title(guest.name));
            }
        }
        JsonArray rows = new JsonArray();
        plan.forEach((time, activity) -> rows.add(Text.row(time, activity)));
        return rows;
    }

    private static int tavernBedtime(Village village) {
        return village == null
                ? 15800
                : Math.clamp(
                        VillageAgenda.hours(village, VillageAgenda.Slot.TAVERN).end() + 800,
                        Schedule.SLEEP_START,
                        22800);
    }

    private static int timeOfDay(TownsfolkEntity folk) {
        return (int) Math.floorMod(folk.level().getDayTime(), 24000L);
    }

    private static boolean tavernStaff(TownsfolkEntity folk) {
        return switch (folk.getProfession()) {
            case TAVERN_KEEPER, BARD, DANCER, BOUNCER -> true;
            default -> false;
        };
    }
}
