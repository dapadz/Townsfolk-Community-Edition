package com.eli.townsfolk.village.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.family.FamilyHousingGameTests;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class ResidentLifeGameTests {
    @GameTest(template = "service_test", batch = "resident_life")
    public static void essentialServicesCoverOnlyTheirOwnWorkplace(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.HOSPITAL);
        var town = scene.v;
        long start = Calendar.day(h.getLevel()) + 1;
        long tick = h.getLevel().getGameTime();
        int siteIndex = 0;
        for (var role :
                java.util.List.of(Profession.NURSE, Profession.FIREFIGHTER, Profession.JAILER)) {
            long firstSite = 0;
            for (int site = 0; site < 2; site++) {
                var door = scene.home.framePos.offset(++siteIndex, 0, 0);
                var unit =
                        new Building(
                                role.workplace,
                                door,
                                door,
                                net.minecraft.core.Direction.WEST,
                                scene.home.bounds,
                                true);
                town.buildings.put(door.asLong(), unit);
                if (site == 0) firstSite = door.asLong();
                for (int i = 0; i < (site == 0 ? 2 : 1); i++) {
                    var worker = scene.person(role, false);
                    worker.setNoAi(false);
                    town.farms.assignHire(worker.getUUID(), door.asLong());
                }
            }
            var a = scene.people.get(scene.people.size() - 3);
            var b = scene.people.get(scene.people.size() - 2);
            var remote = scene.people.getLast();
            long day = start;
            town.week.refresh(day, tick);
            while (day < start + Calendar.WEEK && !town.week.off(a.getUUID(), day)) day++;
            town.week.refresh(day, tick += 20);
            h.assertTrue(
                    day < start + Calendar.WEEK
                            && town.week.coveredLeave(a.getUUID())
                            && !town.week.off(b.getUUID(), day),
                    "Healthy colleagues did not alternate at " + role);
            if (role == Profession.FIREFIGHTER)
                town.residentsCache = scene.people.stream().filter(f -> f != b).toList();
            else b.fallIll(70, day);
            h.assertTrue(town.week.postponeRest(day, tick += 20), "No substitute at " + role);
            h.assertTrue(
                    !town.week.off(a.getUUID(), day)
                            && !town.week.coveredLeave(a.getUUID())
                            && town.week.preview(a.getUUID(), day).startsWith("s")
                            && town.farms.get(a.getUUID()).building() == firstSite
                            && town.roster.get(remote.getUUID()).reliefRestDay == -1,
                    "Wrong site provided cover for " + role);
            long makeup = town.roster.get(a.getUUID()).reliefRestDay;
            h.assertTrue(
                    makeup > day
                            && town.week.off(a.getUUID(), makeup)
                            && !town.week.off(b.getUUID(), makeup),
                    "Make-up leave would empty " + role);
            town.residentsCache = java.util.List.copyOf(scene.people);
        }
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "resident_life")
    public static void retiringGuardKeepsBedAndReceivesExactlyOnePension(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.BARRACKS);
        var guard = scene.person(Profession.GUARD, false);
        var level = h.getLevel();
        var town = scene.v;
        scene.bed(4);
        var bed = scene.home.beds.getFirst();
        town.assignHome(guard.getUUID(), scene.home, bed);
        guard.setHomeBed(bed);
        town.farms.assignHire(guard.getUUID(), scene.home.framePos.asLong());
        guard.setBirthDay(Calendar.day(level) - 240);
        town.coffers = 0;
        int original = guard.getPurse();
        town.pensions.tick(level, town);
        h.assertTrue(guard.getProfession() == Profession.PENSIONER, "Guard did not retire");
        h.assertTrue(town.farms.get(guard.getUUID()) == null, "Retiree kept a vacancy");
        h.assertTrue(
                bed.equals(town.claimBed(guard)) && town.homeOf(guard.getUUID()) == scene.home,
                "Retirement revoked lodging");
        h.assertTrue(
                town.pensions.debt() == 100 && guard.getPurse() == original,
                "Pension created money");
        town.coffers = 40;
        town.pensions.tick(level, town);
        h.assertTrue(
                town.pensions.debt() == 60 && guard.getPurse() == original + 40,
                "Partial payment failed");
        town.coffers = 100;
        town.pensions.tick(level, town);
        town.pensions.tick(level, town);
        h.assertTrue(
                guard.getPurse() == original + 100 && town.coffers == 40,
                "Pension was paid more than once");
        var loaded = Village.load(town.save());
        h.assertTrue(
                loaded.pensions.debt() == 0
                        && loaded.pensions.formerTrade(guard.getUUID()) == Profession.GUARD,
                "Lost pension or profession on reload");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "resident_life")
    public static void reserveCoversAbsenceAndGetsAnotherDayOff(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.BARRACKS);
        var town = scene.v;
        for (int i = 0; i < 3; i++) scene.person(Profession.GUARD, false).setNoAi(false);
        long day = (Calendar.day(h.getLevel()) / 7 + 1) * 7;
        long tick = h.getLevel().getGameTime();
        town.week.refresh(day, tick);
        var relief =
                scene.people.stream()
                        .filter(f -> town.week.off(f.getUUID(), day))
                        .findFirst()
                        .orElseThrow();
        var absent =
                scene.people.stream()
                        .filter(
                                f ->
                                        town.guardShift(f.getUUID(), day)
                                                == ResidentRoutine.GuardShift.DAY)
                        .findFirst()
                        .orElseThrow();
        absent.setNoAi(true);
        h.assertTrue(
                town.week.postponeRest(day, tick + 20), "Unavailable guard left watch uncovered");
        var watches = java.util.EnumSet.noneOf(ResidentRoutine.GuardShift.class);
        for (var f : scene.people)
            if (f != absent && !town.week.off(f.getUUID(), day))
                watches.add(town.week.watch(f.getUUID(), day));
        h.assertTrue(
                watches.contains(ResidentRoutine.GuardShift.DAY)
                        && watches.contains(ResidentRoutine.GuardShift.NIGHT),
                "An essential watch has no substitute");
        var loaded = Village.load(town.save());
        var id = relief.getUUID();
        long next = loaded.roster.get(id).reliefRestDay;
        loaded.week.refresh(next, tick + 40);
        h.assertTrue(
                next > day
                        && loaded.week.off(id, next)
                        && loaded.guardShift(id, next) == ResidentRoutine.GuardShift.RELIEF,
                "Replacement lost the postponed rest or displaced a primary watch");
        scene.finish();
    }
}
