package com.eli.townsfolk.village.production;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.VillagePayroll;
import com.eli.townsfolk.village.family.BedUse;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.hospitality.InnBookings;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.VillageHiring;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;

/** Registry-only decisions are immediate. Block changes wait for a complete site and its worker. */
public final class BackgroundWork {
    private BackgroundWork() {}

    public static void tick(ServerLevel level, Village town, long localTick) {
        if (town.roster.isEmpty()) return;
        InnBookings.prune(level, town);
        town.deliveries.background(level);
        long day = Calendar.day(level);
        int time = Math.floorMod(level.getDayTime(), 24000);
        boolean advancing = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        boolean review = Math.floorMod(localTick, 600) < 100;
        // Spread the more expensive equipment inspections across five passes, including vacant
        // sites.
        for (Building site : town.buildings.values()) {
            if (Math.floorMod(localTick / 100 + site.framePos.hashCode(), 5) == 0
                    && BuildingScanner.contentsLoaded(level, site))
                VillageHiring.equipped(level, site);
        }
        town.week.refresh(day, level.getGameTime());
        var homes = town.homes();
        var loaded = new HashMap<Building, Boolean>();
        for (var person : town.roster.values()) {
            if (town.onExpedition(person.id)) {
                town.shifts.remove(person.id);
                continue;
            }
            var worker = level.getEntity(person.id) instanceof TownsfolkEntity f ? f : null;
            if (worker != null && !worker.isAlive()) continue;
            if (worker != null && !level.isPositionEntityTicking(worker.blockPosition()))
                worker = null;
            if (worker != null && town.hiring.awaitingJoin(person.id)) {
                town.hiring.joined(level, worker);
                continue;
            }
            var role = Profession.byKey(person.profession);
            if (worker == null && town.sickLeave.isCover(person.id)) continue;
            Building site = town.hiring.workplace(person, homes.get(person.id));
            if (review && worker == null && !person.unavailable && !homes.containsKey(person.id))
                house(level, town, person, site);
            if (site == null || site.animalTypePending) {
                town.shifts.remove(person.id);
                continue;
            }
            boolean visible =
                    loaded.computeIfAbsent(site, b -> BuildingScanner.contentsLoaded(level, b));
            town.shifts.monitor(level, town, person, role, site, worker, visible);
            if (worker != null
                    && visible
                    && (Hospital.clinician(role) || role == Profession.FIREFIGHTER))
                person.lacksServiceKit = !VillagePayroll.equipped(worker, site);
            if (worker != null
                    || !advancing
                    || !VillagePayroll.service(role)
                    || person.unavailable
                    || person.lacksServiceKit
                    || town.week.off(person.id, day)
                    || site.type.enclosed && !site.enclosed
                    || !VillageHiring.equipped(level, site)) continue;
            if (role == Profession.GUARD) {
                if (homes.get(person.id) == null || !guardDuty(town, person.id, day, time))
                    continue;
                town.payroll.absentDuty(level, person.id, role, day, 10000);
            } else if (Schedule.at(time, town.workStart, town.workEnd) == Schedule.Activity.WORK) {
                int shift =
                        town.workEnd
                                - town.workStart
                                - Schedule.breakEnd(town.workStart, town.workEnd)
                                + Schedule.breakStart(town.workStart, town.workEnd);
                town.payroll.absentDuty(level, person.id, role, day, Math.max(20, shift));
            }
        }
        if (review && town.payroll.totalDebt() > 0) town.payroll.settle(level);
    }

    private static boolean guardDuty(Village town, UUID id, long day, int time) {
        var shift = town.week.watch(id, day);
        if (shift == ResidentRoutine.GuardShift.RELIEF) return time >= 11000 && time < 16000;
        boolean night = shift == ResidentRoutine.GuardShift.NIGHT;
        int lunch = (night ? 18000 : 6000) + town.mealOffset(id);
        return (time >= 12000) == night && (time < lunch || time >= lunch + 2000);
    }

    // Leave families, manual pins and existing claims to the regular housing review.
    public static void house(
            ServerLevel level, Village town, ResidentRecord person, Building site) {
        UUID id = person.id;
        Profession role = Profession.byKey(person.profession);
        if (person.spouse != null
                || town.families.engaged(id)
                || town.fixedHomes.contains(id)
                || role == Profession.CHILD
                || town.bedOf(id) != null
                || !role.isResidentRole()) return;
        if (site != null
                && (BedUse.of(site.type) == BedUse.WORKER || BedUse.of(site.type) == BedUse.GUARD)
                && BedUse.of(site.type).permitsHome(role)
                && claim(level, town, site, id)) return;
        if (role == Profession.GUARD || town.families.boundToWorkshop(id)) return;
        for (var type :
                List.of(
                        BuildingType.HOUSE_SMALL,
                        BuildingType.HOUSE_MEDIUM,
                        BuildingType.HOUSE_LARGE,
                        BuildingType.TOWN_HALL)) {
            for (var home : town.buildingsOf(type)) if (claim(level, town, home, id)) return;
        }
    }

    private static boolean claim(ServerLevel level, Village town, Building home, UUID id) {
        if (home.type.enclosed && !home.enclosed
                || !town.canOccupyUnit(home, List.of(id))
                || town.families.waitingForReview(home, id)) return false;
        for (BlockPos bed : home.beds) {
            if (!town.hiring.usableBed(level, home, bed)) continue;
            town.assignHome(id, home, bed);
            VillageSavedData.get(level).setDirty();
            return true;
        }
        return false;
    }
}
