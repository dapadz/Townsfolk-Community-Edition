package com.eli.townsfolk.gametest.village;

import static com.eli.townsfolk.gametest.village.VillageTestScene.ROOM;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.guard.GuardPatrolGoal;
import com.eli.townsfolk.entity.ai.work.ApplyForWorkGoal;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.book.LedgerReport;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Verifies charter permissions, town hall hiring and the cancellation of job applications. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageGovernanceGameTests {
    @GameTest(template = ROOM, batch = "book_zone_access")
    public static void bookAllowsOwnersAndOperatorsToRemoveZones(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        Building manuallyMarked = s.register(BuildingType.PARK, List.of(s.box(2, 1, 2, 5, 4, 5)));
        BlockPos frame = s.at(8, 3, 5);
        Building armory =
                new Building(
                        BuildingType.ARMOURY,
                        frame,
                        frame.below(),
                        Direction.WEST,
                        s.box(8, 1, 4, 12, 4, 8),
                        true);
        s.village.buildings.put(frame.asLong(), armory);
        s.village.invalidateCaches();
        h.setBlock(new BlockPos(10, 2, 6), Blocks.ANVIL);
        var player = s.surveyPlayer(false);
        BlockPos nearHall = s.at(2, 2, 2);
        player.moveTo(nearHall.getX() + .5, nearHall.getY(), nearHall.getZ() + .5, 0, 0);
        var players = s.level.getServer().getPlayerList();
        var profile = player.getGameProfile();
        try {
            s.village.claim(UUID.randomUUID(), "Other charter holder");
            var report =
                    JsonParser.parseString(LedgerReport.build(s.level, s.village, player))
                            .getAsJsonObject()
                            .getAsJsonObject("overview");
            h.assertTrue(
                    !report.get("canEditZones").getAsBoolean()
                            && !report.get("mayDebug").getAsBoolean()
                            && report.has("zoneRestriction")
                            && !BuildingZones.removeByPlayer(player, s.village, frame.asLong()),
                    "A regular visitor could remove the armory");

            s.village.claim(player.getUUID(), player.getName().getString());
            h.assertTrue(
                    s.village.mayGovern(player) && s.village.mayDebug(player),
                    "Owner cannot manage or debug the village");
            h.assertTrue(
                    BuildingZones.removeByPlayer(
                            player, s.village, manuallyMarked.framePos.asLong()),
                    "The owner could not remove a marked zone");

            s.village.claim(UUID.randomUUID(), "Other charter holder");
            // GameTestServer grants level zero through PlayerList.op, unlike a dedicated server.
            players.getOps().add(new ServerOpListEntry(profile, 1, false));
            h.assertTrue(
                    s.village.mayDebug(player)
                            && !s.village.mayGovern(player)
                            && BuildingZones.editRestriction(s.village, player, nearHall) != null,
                    "A level one operator must have read-only debug without gaining zone edits");
            players.getOps().add(new ServerOpListEntry(profile, 2, false));
            var operatorReport =
                    JsonParser.parseString(LedgerReport.build(s.level, s.village, player))
                            .getAsJsonObject();
            h.assertTrue(
                    !operatorReport.getAsJsonArray("header").get(12).getAsBoolean()
                            && operatorReport
                                    .getAsJsonObject("overview")
                                    .get("mayDebug")
                                    .getAsBoolean()
                            && operatorReport
                                    .getAsJsonObject("overview")
                                    .get("canEditZones")
                                    .getAsBoolean(),
                    "The book hid zone permissions from the operator");
            h.assertTrue(
                    BuildingZones.removeByPlayer(player, s.village, frame.asLong())
                            && s.village.removedZones.contains(frame.asLong()),
                    "The operator could not remove and suppress the emblem-based armory");
            h.assertTrue(
                    !BuildingZones.removeByPlayer(
                            player, s.village, s.village.townHallFrame.asLong()),
                    "The founding hall was removed");
            h.assertBlockPresent(Blocks.ANVIL, new BlockPos(10, 2, 6));
        } finally {
            players.getOps().remove(profile);
            s.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "book_creative_access")
    public static void creativeGrantsManagementWithoutTakingAnotherCharter(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        try {
            var guest = s.surveyPlayer();
            var visitor = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            var village = s.village;
            guest.moveTo(village.townHallFrame.getCenter());
            h.assertTrue(
                    guest.isCreative() && !guest.hasPermissions(2),
                    "Test requires a non-operator Creative player");
            h.assertTrue(
                    village.canClaim(guest, -10)
                            && !village.canClaim(visitor, 34)
                            && village.canClaim(visitor, 35),
                    "The charter trust requirement must only be waived in Creative");
            h.assertTrue(
                    !village.isOwned() && village.mayGovern(guest) && village.mayDebug(guest),
                    "Creative access required claiming the village");
            village.claim(visitor.getUUID(), visitor.getName().getString());
            var report =
                    JsonParser.parseString(LedgerReport.build(s.level, village, guest))
                            .getAsJsonObject();
            var summary = report.getAsJsonObject("overview");
            h.assertTrue(
                    report.getAsJsonArray("header").get(12).getAsBoolean()
                            && summary.get("mayDebug").getAsBoolean()
                            && summary.get("canEditZones").getAsBoolean(),
                    "Creative manager lost controls when someone else took the charter");
            h.assertTrue(
                    !village.canClaim(guest, 99)
                            && village.isOwner(visitor.getUUID())
                            && !village.isOwner(guest.getUUID()),
                    "A Creative guest could take the owner's charter");
            village.unclaim();
            h.assertTrue(
                    village.canClaim(guest, 0), "A released village cannot be claimed in Creative");
            village.claim(guest.getUUID(), guest.getName().getString());
            h.assertTrue(
                    village.isOwner(guest.getUUID())
                            && !village.mayGovern(visitor)
                            && !village.mayDebug(visitor),
                    "Charter transfer did not revoke the previous holder's permissions");
        } finally {
            s.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, skyAccess = true, batch = "town_hall_hiring", timeoutTicks = 1900)
    public static void townHallHiresTeacherAndThreeGuards(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.markHall();
        for (int x = -4; x <= 15; x++)
            for (int z = -4; z <= 15; z++)
                s.level.setBlock(s.at(x, 1, z), Blocks.STONE.defaultBlockState(), 3);
        h.setBlock(new BlockPos(10, 2, 4), Blocks.LECTERN);
        Building school =
                s.register(
                        BuildingType.SCHOOL, List.of(s.box(8, 1, 2, 12, 4, 5)), s.entrance(8, 4));
        for (int x = 8; x <= 11; x++) s.bed(x, 8);
        Building barracks =
                s.register(
                        BuildingType.BARRACKS,
                        List.of(s.box(7, 1, 7, 12, 4, 11)),
                        s.entrance(7, 10));
        TownsfolkEntity incumbent = s.folk(Profession.GUARD, 8, 10);
        incumbent.setHomeBed(s.village.claimBed(incumbent));
        h.assertTrue(
                incumbent.getHomeBed() != null, "The existing guard did not occupy a barracks bed");
        TownsfolkEntity pupil = s.folk(Profession.CHILD, 11, 4);
        TownsfolkEntity teacher = s.folk(Profession.UNEMPLOYED, 6, 4);
        teacher.setStat(Stat.INTELLIGENCE, 20);
        teacher.setStat(Stat.CHARISMA, 20);
        var recruits =
                List.of(
                        s.folk(Profession.UNEMPLOYED, 5, 6),
                        s.folk(Profession.UNEMPLOYED, 6, 6),
                        s.folk(Profession.UNEMPLOYED, 6, 8));
        for (var recruit : recruits) {
            recruit.setStat(Stat.STRENGTH, 20);
            recruit.setStat(Stat.VITALITY, 20);
            recruit.applyStatsToAttributes();
            recruit.setHealth(recruit.getMaxHealth());
        }
        var extra = s.folk(Profession.UNEMPLOYED, 5, 9);
        var applicants = new ArrayList<>(recruits);
        applicants.add(teacher);
        applicants.add(extra);
        applicants.forEach(resident -> resident.setNoAi(false));
        h.assertTrue(
                s.village.hiring.report(s.level).get("open").getAsInt() == 4,
                "The town hall did not post one teacher and three guard vacancies");
        s.level.setDayTime(3100);
        var visited = new HashSet<UUID>();
        var patrolled = new HashSet<UUID>();
        var positions = new HashMap<UUID, Vec3>();
        h.onEachTick(
                () -> {
                    for (var resident : applicants) {
                        Vec3 previous = positions.put(resident.getUUID(), resident.position());
                        if ((resident.activeGoal(ApplyForWorkGoal.class)
                                        || resident.getProfession().assignable)
                                && s.village.townHall().contains(resident.blockPosition()))
                            visited.add(resident.getUUID());
                        if (resident.activeGoal(GuardPatrolGoal.class)
                                && !barracks.contains(resident.blockPosition())
                                && previous != null
                                && previous.distanceToSqr(resident.position()) > .0025)
                            patrolled.add(resident.getUUID());
                    }
                });
        int study = pupil.getStudyProgress();
        long startDay = Calendar.day(s.level);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        teacher.getProfession() == Profession.TEACHER
                                                && recruits.stream()
                                                        .allMatch(
                                                                resident ->
                                                                        resident.getProfession()
                                                                                == Profession
                                                                                        .GUARD),
                                        "Expected new teacher and three guards. Current roles: "
                                                + applicants.stream()
                                                        .map(TownsfolkEntity::getProfession)
                                                        .toList()
                                                + ", hiring: "
                                                + s.village.hiring.report(s.level)))
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    s.village.farms.get(teacher.getUUID()).building()
                                            == school.framePos.asLong(),
                                    "Teacher was not assigned to the school");
                            h.assertTrue(
                                    extra.getProfession() == Profession.UNEMPLOYED
                                            && s.village
                                                            .hiring
                                                            .report(s.level)
                                                            .get("open")
                                                            .getAsInt()
                                                    == 0,
                                    "A fifth candidate took a filled position");
                            h.assertTrue(
                                    recruits.stream()
                                                            .map(TownsfolkEntity::getHomeBed)
                                                            .distinct()
                                                            .count()
                                                    == 3
                                            && recruits.stream()
                                                    .allMatch(
                                                            guard ->
                                                                    guard.getHomeBed() != null
                                                                            && barracks.contains(
                                                                                    guard
                                                                                            .getHomeBed())
                                                                            && s.village.homeOf(
                                                                                            guard
                                                                                                    .getUUID())
                                                                                    == barracks
                                                                            && !guard.getHomeBed()
                                                                                    .equals(
                                                                                            incumbent
                                                                                                    .getHomeBed())),
                                    "The three guards did not get separate barracks beds");
                        })
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        pupil.getStudyProgress() > study,
                                        "The newly hired teacher did not give a lesson: "
                                                + teacher.getWorkStatus().getString()
                                                + ", "
                                                + teacher.position()))
                .thenExecute(() -> s.level.setDayTime(14000))
                .thenExecuteAfter(
                        450,
                        () -> {
                            VillageClock.get(s.level).setDay(startDay + 1);
                            s.level.setDayTime(4000);
                        })
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        recruits.stream()
                                                .allMatch(
                                                        guard ->
                                                                patrolled.contains(
                                                                        guard.getUUID())),
                                        "A newly hired guard did not patrol on either shift: "
                                                + recruits.stream()
                                                        .map(
                                                                guard ->
                                                                        guard.getUUID()
                                                                                + " "
                                                                                + guard.position()
                                                                                + " "
                                                                                + guard.getWorkStatus()
                                                                                        .getString()
                                                                                + " "
                                                                                + guard.activeGoal(
                                                                                        GuardPatrolGoal
                                                                                                .class)
                                                                                + " "
                                                                                + ResidentRoutine
                                                                                        .guardShift(
                                                                                                guard))
                                                        .toList()
                                                + ", observed: "
                                                + patrolled))
                .thenExecute(
                        () ->
                                h.assertTrue(
                                        visited.contains(teacher.getUUID())
                                                && recruits.stream()
                                                        .allMatch(
                                                                guard ->
                                                                        visited.contains(
                                                                                guard.getUUID())),
                                        "Someone got a contract without arriving in town hall"))
                .thenExecute(
                        () -> {
                            VillageClock.get(s.level).setDay(startDay);
                            s.cleanUp();
                        })
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "hiring_destroyed_bed", timeoutTicks = 650)
    public static void removingTheLastBarracksBedCancelsApplication(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.markHall();
        BlockPos privateBed = s.bed(4, 9), barracksBed = s.bed(9, 8);
        Building home =
                s.register(
                        BuildingType.HOUSE_SMALL,
                        List.of(s.box(2, 1, 7, 5, 4, 11)),
                        s.entrance(2, 8));
        Building barracks =
                s.register(
                        BuildingType.BARRACKS,
                        List.of(s.box(7, 1, 7, 12, 4, 11)),
                        s.entrance(7, 9));
        var applicant = s.folk(Profession.UNEMPLOYED, 6, 8);
        applicant.setHomeBed(s.village.claimBed(applicant));
        h.assertTrue(
                privateBed.equals(applicant.getHomeBed()), "Failed to reserve the original home");
        applicant.setNoAi(false);
        s.level.setDayTime(3050);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        applicant.activeGoal(ApplyForWorkGoal.class),
                                        "The resident did not start walking to town hall"))
                .thenExecute(() -> s.level.removeBlock(barracksBed, false))
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        !s.village.hiring.goingToHall(applicant.getUUID()),
                                        "Broken bed did not clear the application"))
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    applicant.getProfession() == Profession.UNEMPLOYED
                                            && s.village.homeOf(applicant.getUUID()) == home
                                            && privateBed.equals(applicant.getHomeBed()),
                                    "Rejected applicant lost their profession or home");
                            var row =
                                    s.village
                                            .hiring
                                            .report(s.level)
                                            .getAsJsonArray("rows")
                                            .get(0)
                                            .getAsJsonObject();
                            h.assertTrue(
                                    row.get("building").getAsLong() == barracks.framePos.asLong()
                                            && row.get("open").getAsInt() == 0,
                                    "The town hall kept advertising the broken bed");
                            s.level.setDayTime(14000);
                        })
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        applicant
                                                .getSleepingPos()
                                                .filter(privateBed::equals)
                                                .isPresent(),
                                        "Resident did not go home after rejection"))
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }
}
