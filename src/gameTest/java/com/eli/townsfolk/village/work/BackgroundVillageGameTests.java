package com.eli.townsfolk.village.work;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.VillagePayroll;
import com.eli.townsfolk.village.production.BackgroundWork;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class BackgroundVillageGameTests {
    private static Building site(Village town, BuildingType type, BlockPos frame) {
        var site =
                new Building(
                        type,
                        frame,
                        frame,
                        Direction.NORTH,
                        BoundingBox.fromCorners(frame, frame.offset(5, 3, 5)),
                        true);
        town.buildings.put(frame.asLong(), site);
        return site;
    }

    private static Village town(GameTestHelper h) {
        var remote = h.absolutePos(new BlockPos(2, 2, 2)).offset(6400, 0, 6400);
        h.assertTrue(
                !LoadedChunks.contains(h.getLevel(), remote), "Fixture is inside a loaded chunk");
        var town = new Village(UUID.randomUUID(), "Remote", remote);
        site(town, BuildingType.TOWN_HALL, remote);
        return town;
    }

    private static TownsfolkEntity applicant(ServerLevel level, Village town) {
        var person = ModEntities.TOWNSFOLK.get().create(level);
        var p = town.townHallFrame;
        person.moveTo(p.getX() + .5, p.getY(), p.getZ() + .5);
        person.setProfession(Profession.UNEMPLOYED);
        person.setVillageId(town.id);
        town.noteResident(person);
        return person;
    }

    private static void finish(Village town, ServerLevel level, UUID id) {
        var application = town.hiring.save().getList("Journeys", 10).getCompound(0);
        long arrival = application.getLong("Arrives");
        if (arrival <= 0) throw new AssertionError("Missing virtual journey for " + id);
        town.hiring.tick(level, 5100, arrival);
    }

    @GameTest(template = "service_test", batch = "background_contract")
    public static void remoteJobSurvivesTwoRestartsAndJoinsExactlyOnce(GameTestHelper h) {
        var level = h.getLevel();
        var town = town(h);
        var vineyard = site(town, BuildingType.VINEYARD, town.townHallFrame.east(64));
        vineyard.containers.add(vineyard.framePos);
        vineyard.workstations.add(vineyard.framePos.east());
        var person = applicant(level, town);
        var id = person.getUUID();
        var report = town.hiring.report(level);
        h.assertTrue(
                report.get("open").getAsInt() == 1 && report.get("candidates").getAsInt() == 1,
                "The registry lost its applicant or opened the disabled winemaker vacancy: "
                        + report);
        town.hiring.tick(level, 2999, 100);
        h.assertTrue(!town.hiring.goingToHall(id), "Hired before office hours");
        town.hiring.tick(level, 3000, 101);
        h.assertTrue(
                town.hiring.goingToHall(id) && !town.hiring.walksToHall(id),
                "Absent worker ordered to walk");
        var restored = Village.load(town.save());
        restored.hiring.tick(level, 3001, 102);
        h.assertTrue(
                restored.farms.get(id) == null
                        && restored.hiring.report(level).get("reserved").getAsInt() == 1,
                "Reservation lost or journey skipped");
        finish(restored, level, id);
        var joined = Village.load(restored.save());
        h.assertTrue(
                joined.hiring.awaitingJoin(id)
                        && joined.farms.get(id).hired()
                        && joined.roster.get(id).profession.equals(Profession.VINE_GROWER.key())
                        && joined.shifts.save().size() == 1,
                "Missing contract or offline shift after reload");
        h.assertTrue(
                !LoadedChunks.contains(level, vineyard.framePos)
                        && !LoadedChunks.contains(level, town.townHallFrame),
                "Hiring forced chunk loads");
        var saved = VillageSavedData.get(level);
        saved.villages.put(joined.id, joined);
        var local = h.absolutePos(new BlockPos(2, 2, 2));
        person.moveTo(local.getX() + .5, local.getY(), local.getZ() + .5);
        level.addFreshEntity(person);
        h.runAfterDelay(
                3,
                () -> {
                    try {
                        joined.hiring.joined(level, person);
                        h.assertTrue(
                                person.getProfession() == Profession.VINE_GROWER
                                        && !joined.hiring.awaitingJoin(id)
                                        && joined.farms.get(id).building()
                                                == vineyard.framePos.asLong()
                                        && joined.hiring.report(level).get("open").getAsInt() == 0,
                                "Join overwrote the job");
                        h.assertTrue(
                                !LoadedChunks.contains(level, vineyard.framePos),
                                "Rejoining forced the worksite to load");
                    } finally {
                        saved.villages.remove(joined.id);
                        person.discard();
                    }
                    h.succeed();
                });
    }

    @GameTest(template = "service_test", batch = "background_local")
    public static void presentResidentCanJoinAnUnloadedFarmWithoutTeleporting(GameTestHelper h) {
        var level = h.getLevel();
        var town = town(h);
        var farm = site(town, BuildingType.FARM, town.townHallFrame.north(40));
        var saved = VillageSavedData.get(level);
        saved.villages.put(town.id, town);
        var person = applicant(level, town);
        var id = person.getUUID();
        var local = h.absolutePos(new BlockPos(2, 2, 2));
        try {
            person.moveTo(local.getX() + .5, local.getY(), local.getZ() + .5);
            level.addFreshEntity(person);
            town.noteResident(person);
            h.assertTrue(
                    level.isPositionEntityTicking(local) && level.getEntity(id) == person,
                    "Applicant is inactive");
            town.hiring.tick(level, 3000, 100);
            h.assertTrue(
                    town.hiring.goingToHall(id) && !town.hiring.walksToHall(id),
                    "Asked to walk to a missing hall");
            finish(town, level, id);
            h.assertTrue(
                    person.getProfession() == Profession.FARMER
                            && !town.hiring.awaitingJoin(id)
                            && town.farms.get(id).building() == farm.framePos.asLong(),
                    "Live resident didn't get the contract");
            h.assertTrue(
                    local.equals(person.blockPosition())
                            && !LoadedChunks.contains(level, town.townHallFrame)
                            && !LoadedChunks.contains(level, farm.framePos),
                    "Remote hiring moved the applicant or loaded chunks");
        } finally {
            saved.villages.remove(town.id);
            person.discard();
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "background_rules")
    public static void pauseEquipmentPriorityAndDemolition(GameTestHelper h) {
        var level = h.getLevel();
        var town = town(h);
        var farm = site(town, BuildingType.FARM, town.townHallFrame.north(40));
        var bakery = site(town, BuildingType.BAKERY, town.townHallFrame.east(40));
        var person = applicant(level, town);
        var id = person.getUUID();
        bakery.hiringEquipment = false;
        town.hiring.configure(bakery, Profession.BAKER, 1, 2);
        h.assertTrue(
                town.hiring.report(level).get("open").getAsInt() == 1,
                "Known broken bakery offered work");
        town.hiring.toggle();
        town.hiring.tick(level, 3100, 1);
        h.assertTrue(!town.hiring.goingToHall(id), "Paused village recruited remotely");
        town.hiring.toggle();
        bakery.hiringEquipment = true;
        town.hiring.tick(level, 3101, 2);
        town.hiring.configure(bakery, Profession.BAKER, 0, 2);
        town.hiring.tick(level, 3102, 3);
        h.assertTrue(!town.hiring.goingToHall(id), "Closing the vacancy retained an applicant");
        town.hiring.configure(bakery, Profession.BAKER, 1, 2);
        town.hiring.tick(level, 3500, 400);
        finish(town, level, id);
        h.assertTrue(
                town.farms.get(id).building() == bakery.framePos.asLong(),
                "High priority was ignored");
        town.hiring.removeBuilding(bakery.framePos.asLong());
        h.assertTrue(
                town.farms.get(id) == null
                        && !town.hiring.awaitingJoin(id)
                        && town.roster.get(id).profession.equals(Profession.UNEMPLOYED.key())
                        && town.shifts.save().isEmpty(),
                "A demolished site kept a signed contract");
        h.assertTrue(!LoadedChunks.contains(level, farm.framePos), "Job report forced chunk loads");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "background_beds")
    public static void absentGuardsReserveDistinctBedsAndKeepTheirBudget(GameTestHelper h) {
        var level = h.getLevel();
        var town = town(h);
        town.coffers = 100000;
        var barracks = site(town, BuildingType.BARRACKS, town.townHallFrame.east(40));
        barracks.beds.add(barracks.framePos.east());
        barracks.beds.add(barracks.framePos.east(2));
        for (int i = 0; i < 3; i++) applicant(level, town);
        town.hiring.tick(level, 3100, 1);
        town.hiring.tick(level, 3120, 21);
        town.hiring.tick(level, 3140, 41);
        h.assertTrue(
                town.hiring.report(level).get("reserved").getAsInt() == 2,
                "Barracks over/under-booked");
        town.hiring.tick(level, 4100, 1001);
        h.assertTrue(
                town.bedOwners.size() == 2
                        && town.bedOwners.values().stream().distinct().count() == 2
                        && town.hiring.report(level).get("open").getAsInt() == 0,
                "Duplicate offline guard bed");
        var id = town.bedOwners.values().iterator().next();
        var account = town.payroll.account(id);
        long day = Calendar.day(level);
        town.payroll.absentDuty(level, id, Profession.GUARD, day, 100);
        int amount = VillagePayroll.rate(Profession.GUARD);
        h.assertTrue(account.debt == amount && amount > 0, "Absent guard did not earn wages");
        town.payroll.absentDuty(level, id, Profession.GUARD, day, 100);
        town.payroll.settle(level);
        h.assertTrue(
                account.pending == amount && account.debt == 0 && town.coffers == 100000 - amount,
                "Duplicate or unfunded wage");
        h.assertTrue(!LoadedChunks.contains(level, barracks.framePos), "Barracks force-loaded");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "background_housing")
    public static void registryHousingAndWorksiteOnlyAbsence(GameTestHelper h) {
        var level = h.getLevel();
        var town = town(h);
        var site = site(town, BuildingType.BAKERY, town.townHallFrame.north(64));
        var house = site(town, BuildingType.HOUSE_SMALL, town.townHallFrame.east(32));
        var bed = house.framePos.east(2);
        house.beds.add(bed);
        var worker = applicant(level, town);
        worker.setProfession(Profession.BAKER);
        town.noteResident(worker);
        var id = worker.getUUID();
        town.farms.assignHire(id, site.framePos.asLong());
        var person = town.roster.get(id);
        BackgroundWork.house(level, town, person, site);
        h.assertTrue(bed.equals(town.bedOf(id)), "Offline home not assigned");
        var other = applicant(level, town);
        BackgroundWork.house(level, town, town.roster.get(other.getUUID()), site);
        h.assertTrue(town.bedOf(other.getUUID()) == null, "Home assigned twice");
        town.shifts.monitor(level, town, person, Profession.BAKER, site, worker, false);
        town.shifts.monitor(level, town, person, Profession.BAKER, site, worker, false);
        town.shifts.joined(level, town, worker);
        h.assertTrue(
                town.shifts.save().size() == 1
                        && town.shifts.save().getCompound(0).getLong("left") >= 0
                        && !LoadedChunks.contains(level, house.framePos)
                        && !LoadedChunks.contains(level, site.framePos),
                "Loaded resident prematurely consumed time for an unloaded bakery");
        h.succeed();
    }
}
