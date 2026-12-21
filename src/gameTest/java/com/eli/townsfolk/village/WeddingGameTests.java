package com.eli.townsfolk.village;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.social.GatherForEventGoal;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.community.VillageMeetingPlace;
import com.eli.townsfolk.village.family.FamilyHousingGameTests;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class WeddingGameTests {
    private static void book(
            FamilyHousingGameTests.Scene scene, TownsfolkEntity groom, TownsfolkEntity bride) {
        var village = scene.v;
        scene.bed(3);
        scene.bed(5);
        scene.bed(7);
        village.families.engage(groom.getUUID(), bride.getUUID());
        scene.h.assertTrue(scene.review() != null, "Could not reserve the family home");
        village.weddingDay = Calendar.day(scene.h.getLevel());
        village.weddingGroom = groom.getUUID();
        village.weddingBride = bride.getUUID();
        village.weddingGroomName = "Adam";
        village.weddingBrideName = "Sofia";
    }

    @GameTest(template = "service_test", batch = "wedding_clock")
    public static void missingRegistrationReleasesTheDateAndReservedBeds(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_MEDIUM);
        var groom = scene.person(Profession.UNEMPLOYED, false);
        var bride = scene.person(Profession.UNEMPLOYED, true);
        book(scene, groom, bride);
        var village = scene.v;
        var unloaded = Village.load(village.save());
        h.assertTrue(
                unloaded.residents().isEmpty()
                        && unloaded.weddingDay == village.weddingDay
                        && unloaded.families.weddingBooked(groom.getUUID())
                        && unloaded.freeHouseBeds() == 0,
                "Unloaded residents lost their engagement");
        village.roster.remove(bride.getUUID());
        var orphaned = Village.load(village.save());
        h.assertTrue(
                orphaned.weddingDay < 0
                        && !orphaned.families.engaged(groom.getUUID())
                        && orphaned.freeHouseBeds() == 3,
                "A missing registry record left an orphaned engagement in the save");
        scene.manager.keepWedding(village, Calendar.day(h.getLevel()));
        h.assertTrue(
                village.weddingDay < 0
                        && !village.families.engaged(groom.getUUID())
                        && village.freeHouseBeds() == 3,
                "The pending wedding still held the calendar after a resident disappeared");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "wedding_clock")
    public static void aStolenBedAndBlockedRoutesCannotRenewAStaleBooking(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_MEDIUM);
        var groom = scene.person(Profession.UNEMPLOYED, false);
        var bride = scene.person(Profession.UNEMPLOYED, true);
        book(scene, groom, bride);
        var village = scene.v;
        var other = scene.person(Profession.UNEMPLOYED, false);
        var bed = scene.home.beds.getLast();
        village.assignHome(other.getUUID(), scene.home, bed);
        other.setHomeBed(bed);
        village.families.review(h.getLevel(), scene.manager, 1, false);
        h.assertTrue(
                village.weddingDay < 0
                        && !village.families.weddingBooked(groom.getUUID())
                        && village.families.engaged(groom.getUUID())
                        && bed.equals(village.bedOf(other.getUUID())),
                "Stale wedding reservations displaced another owner or kept the calendar");
        village.releaseBed(other.getUUID());
        other.setHomeBed(null);
        village.families.review(h.getLevel(), scene.manager, 2, false);
        h.assertTrue(
                village.families.weddingBooked(groom.getUUID()), "The recovered bed was ignored");
        for (int x = 2; x <= 8; x++)
            for (int y = 2; y <= 5; y++)
                for (int z = 6; z <= 9; z++) {
                    if (y != 2 || x % 2 == 0 || z != 7 && z != 8)
                        h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
        h.assertTrue(
                village.families.review(h.getLevel(), scene.manager, 3, true) == null
                        && !village.families.weddingBooked(groom.getUUID())
                        && village.families.engaged(bride.getUUID()),
                "An unreachable reservation was granted another date");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "wedding_clock")
    public static void housingContinuesAndTheSecondMissYieldsTheDate(GameTestHelper h) {
        var level = h.getLevel();
        var clock = VillageClock.get(level);
        long original = clock.day(), daylight = level.getDayTime();
        int progress = clock.progress();
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_LARGE);
        var village = scene.v;
        try {
            clock.setDay(2);
            var first = scene.person(Profession.UNEMPLOYED, false);
            var bride = scene.person(Profession.UNEMPLOYED, true);
            book(scene, first, bride);
            for (int x : List.of(4, 6, 8)) scene.bed(x);
            var second = scene.person(Profession.UNEMPLOYED, false);
            var nextBride = scene.person(Profession.UNEMPLOYED, true);
            village.families.engage(second.getUUID(), nextBride.getUUID());
            village.families.engage(
                    scene.person(Profession.UNEMPLOYED, false).getUUID(),
                    scene.person(Profession.UNEMPLOYED, true).getUUID());
            h.assertTrue(
                    village.families.review(level, scene.manager, 2, false) == null
                            && village.families.weddingBooked(second.getUUID())
                            && village.families.requests().size() == 1
                            && village.freeHouseBeds() == 0,
                    "An active wedding blocked another booking or hid the third housing request");
            for (int day = 2; day <= 3; day++) {
                clock.setDay(day);
                int end = Events.weddingWindow(village, day)[1];
                level.setDayTime(end);
                clock.advance(end);
                scene.manager.keepWedding(village, day);
                if (day == 2) {
                    h.assertTrue(village.weddingDay == 3, "The first miss lost its retry");
                    var copy = Village.load(village.save());
                    h.assertTrue(
                            copy.families.yieldWedding(first.getUUID(), 3),
                            "The first missed ceremony did not survive reloading");
                }
            }
            var next = village.families.review(level, scene.manager, 3, true);
            h.assertTrue(
                    village.weddingDay == -1
                            && next != null
                            && next.father() == second
                            && village.families.weddingBooked(first.getUUID())
                            && !first.isMarried(),
                    "Two misses blocked the next ready couple or released the original home");
        } finally {
            level.setDayTime(daylight);
            clock.setDay(original);
            clock.advance(progress);
        }
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "family_birth_day")
    public static void firstBirthNeedsAnotherDayAndBothParentsAtHome(GameTestHelper h) {
        var level = h.getLevel();
        var clock = VillageClock.get(level);
        long day = clock.day();
        int progress = clock.progress();
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_MEDIUM);
        var village = scene.v;
        var events = new VillageFamilyEvents(scene.manager, level, VillageSavedData.get(level));
        try {
            clock.setDay(10);
            var father = scene.person(Profession.MINER, false);
            var mother = scene.person(Profession.BAKER, true);
            book(scene, father, mother);
            h.assertTrue(
                    village.families.moveForWedding(level, scene.manager, 10, father, mother),
                    "Could not settle test spouses");
            father.marry(mother);
            events.tryBirth(village, 12000L);
            h.assertTrue(father.getChildren().isEmpty(), "A birth occurred during the wedding");
            clock.setDay(11);
            var atHome = father.position();
            var outside = h.absolutePos(new BlockPos(1, 2, 1));
            father.setPos(outside.getX() + .5, outside.getY(), outside.getZ() + .5);
            events.tryBirth(village, 12600L);
            h.assertTrue(father.getChildren().isEmpty(), "A parent was still away from home");
            father.setPos(atHome.x, atHome.y, atHome.z);
            events.tryBirth(village, 13200L);
            h.assertTrue(
                    father.getChildren().size() == 1
                            && mother.getChildren().equals(father.getChildren()),
                    "The first real birth did not link both parents");
            var child = (TownsfolkEntity) level.getEntity(father.getChildren().getFirst());
            h.assertTrue(
                    child != null
                            && child.isChild()
                            && scene.home.ownsPointsAt(child.blockPosition())
                            && village.homeOf(child.getUUID()) == scene.home,
                    "Child did not spawn at the reserved home");
            scene.people.add(child);
            scene.bed(9);
            var home = mother.position();
            mother.setPos(outside.getX() + .5, outside.getY(), outside.getZ() + .5);
            mother.setOnGround(false);
            village.families.review(level, scene.manager, 11, false);
            h.assertTrue(
                    village.families.cradle(level, father, mother) != null,
                    "The availability of a bed at home depended on the mother's current route");
            mother.setPos(home.x, home.y, home.z);
            mother.setOnGround(true);
            var copy = Village.load(village.save());
            long nextDay =
                    copy.save()
                            .getCompound("Families")
                            .getList("Households", 10)
                            .getCompound(0)
                            .getLong("NextBirthDay");
            h.assertTrue(nextDay >= 14 && nextDay <= 16, "The calendar cooldown was lost");
            clock.setDay(nextDay - 1);
            events.tryBirth(village, 60000L);
            h.assertTrue(
                    father.getChildren().size() == 1,
                    "The real-time timer bypassed the village calendar");
            clock.setDay(nextDay);
            h.assertTrue(
                    village.families.birthCandidates(level, 60000L).size() == 1,
                    "The family was not eligible after its rest");
        } finally {
            clock.setDay(day);
            clock.advance(progress);
        }
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "family_birth_choice")
    public static void blockedFirstChoiceDoesNotCancelAnotherBirth(GameTestHelper h) {
        var level = h.getLevel();
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_LARGE);
        var village = scene.v;
        var first = scene.person(Profession.MINER, false);
        var spouse = scene.person(Profession.BAKER, true);
        var other = scene.person(Profession.MINER, false);
        var partner = scene.person(Profession.BAKER, true);
        for (int x : List.of(3, 4, 5, 6, 7, 8)) scene.bed(x);
        village.families.engage(first.getUUID(), spouse.getUUID());
        village.families.engage(other.getUUID(), partner.getUUID());
        scene.review();
        var previousDay = Calendar.day(level) - 1;
        h.assertTrue(
                village.families.moveForWedding(level, scene.manager, previousDay, first, spouse)
                        && village.families.moveForWedding(
                                level, scene.manager, previousDay, other, partner),
                "Both homes must be reserved");
        first.marry(spouse);
        other.marry(partner);
        UUID olderChild = UUID.randomUUID();
        other.addChild(olderChild);
        partner.addChild(olderChild);
        h.assertTrue(
                village.families.birthCandidates(level, 12000).getFirst().father() == first,
                "The childless couple did not get priority");
        var cradle = village.families.cradle(level, first, spouse);
        h.assertTrue(cradle != null, "Missing first cradle");
        var bed = cradle.bed();
        level.setBlockAndUpdate(bed, level.getBlockState(bed).setValue(BedBlock.OCCUPIED, true));
        new VillageFamilyEvents(scene.manager, level, VillageSavedData.get(level))
                .tryBirth(village, 12000);
        h.assertTrue(
                first.getChildren().isEmpty() && other.getChildren().size() == 2,
                "A blocked bed stopped evaluation of the next family");
        scene.people.add((TownsfolkEntity) level.getEntity(other.getChildren().getLast()));
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "wedding_clock")
    public static void sleepAfterAnOffsetRolloverKeepsTheBooking(GameTestHelper h) {
        var level = h.getLevel();
        var clock = VillageClock.get(level);
        long day = clock.day(), daylight = level.getDayTime();
        int progress = clock.progress();
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_MEDIUM);
        var village = scene.v;
        try {
            clock.setDay(2);
            level.setDayTime(17075);
            var groom = scene.person(Profession.MINER, false);
            var bride = scene.person(Profession.BAKER, true);
            book(scene, groom, bride);
            scene.manager.keepWedding(village, clock.day());
            h.assertTrue(village.weddingDay == 2, "Nighttime was mistaken for a missed ceremony");
            clock.sleep();
            level.setDayTime(0);
            scene.manager.keepWedding(village, clock.day());
            h.assertTrue(
                    village.weddingDay == 3
                            && groom.getUUID().equals(village.weddingGroom)
                            && bride.getUUID().equals(village.weddingBride)
                            && village.families.weddingBooked(groom.getUUID())
                            && !groom.isMarried(),
                    "Sleep lost the reservation or bypassed attendance");
        } finally {
            level.setDayTime(daylight);
            clock.setDay(day);
            clock.advance(progress);
        }
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "wedding_retry", timeoutTicks = 350)
    public static void coupleWalksToRescheduledWeddingDuringFestival(GameTestHelper h) {
        var level = h.getLevel();
        var clock = VillageClock.get(level);
        long day = clock.day(), daylight = level.getDayTime();
        int progress = clock.progress();
        clock.setDay(79);
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_MEDIUM);
        var village = scene.v;
        scene.home.mark(
                List.of(
                        BoundingBox.fromCorners(
                                h.absolutePos(new BlockPos(2, 1, 7)),
                                h.absolutePos(new BlockPos(11, 5, 11)))),
                scene.home.entrances());
        // The altar is close to the outside of a solid wall. The opening is further south.
        for (int z = 0; z < 5; z++)
            for (int y = 2; y <= 4; y++) h.setBlock(new BlockPos(5, y, z), Blocks.STONE);
        var door = h.absolutePos(new BlockPos(5, 2, 5));
        var church =
                new Building(
                        BuildingType.CHURCH,
                        door,
                        door,
                        Direction.WEST,
                        BoundingBox.fromCorners(
                                h.absolutePos(new BlockPos(5, 1, 1)),
                                h.absolutePos(new BlockPos(11, 16, 6))),
                        true);
        church.mark(List.of(church.bounds), church.entrances());
        h.setBlock(new BlockPos(7, 2, 3), Blocks.LECTERN);
        church.workstations.add(h.absolutePos(new BlockPos(7, 2, 3)));
        village.buildings.put(door.asLong(), church);
        var groom = scene.person(Profession.JUDGE, false);
        var bride = scene.person(Profession.NURSE, true);
        var guest = scene.person(Profession.PRIEST, false);
        var parish = h.absolutePos(new BlockPos(10, 2, 4));
        guest.moveTo(parish.getX() + .5, parish.getY(), parish.getZ() + .5, 0, 0);
        var outside = h.absolutePos(new BlockPos(4, 2, 3));
        bride.moveTo(outside.getX() + .5, outside.getY(), outside.getZ() + .5, 0, 0);
        book(scene, groom, bride);
        level.setDayTime(Events.weddingWindow(village, 79)[1]);
        clock.advance(level.getDayTime());
        scene.manager.keepWedding(village, 79);
        h.assertTrue(
                !groom.isMarried()
                        && village.weddingDay == 80
                        && village.families.engaged(bride.getUUID())
                        && village.freeHouseBeds() == 0,
                "A missed ceremony lost the reservation or married an absent couple");

        clock.setDay(80);
        // The village calendar rolls over during the night after a daylight command.
        // Tick 17075 looks late, but the couple has not had a morning yet.
        level.setDayTime(17075);
        scene.manager.keepWedding(village, 80);
        h.assertTrue(
                village.weddingDay == 80, "Calendar rollover marked the couple late before dawn");
        int[] window = Events.weddingWindow(village, 80);
        level.setDayTime(window[0] - 1900);
        clock.advance(24000 - 17075 + level.getDayTime());
        var invitation = Events.current(guest);
        h.assertTrue(
                invitation != null && invitation.kind == Events.Kind.FESTIVAL,
                "A wedding guest also skipped the festival");
        for (var person : List.of(groom, bride)) {
            person.setNoAi(false);
            var event = Events.current(person);
            h.assertTrue(
                    Events.excusedFromWork(person)
                            && event != null
                            && event.kind == Events.Kind.WEDDING
                            && !event.isOn((int) level.getDayTime()),
                    "Work or a festival prevented the early walk");
        }
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        groom.activeGoal(GatherForEventGoal.class)
                                                && bride.activeGoal(GatherForEventGoal.class)
                                                && VillageMeetingPlace.atWedding(
                                                        level, village, groom, bride),
                                        "Couple failed to enter the church: "
                                                + groom.position()
                                                + ", "
                                                + bride.position()))
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    !groom.isMarried() && !bride.isMarried(),
                                    "Early arrival started the ceremony early");
                            level.setDayTime(window[1] - 120);
                            // A route to the booked beds can be deferred while a partner is
                            // mid-step.
                            double floor = groom.getY();
                            groom.setPos(groom.getX(), floor + .4, groom.getZ());
                            groom.setOnGround(false);
                            h.assertTrue(
                                    VillageMeetingPlace.atWedding(level, village, groom, bride),
                                    "Mid-step couple left the altar");
                            scene.manager.keepWedding(village, 80);
                            h.assertTrue(
                                    village.weddingDay == 80
                                            && !village.weddingHeld
                                            && village.families.weddingBooked(groom.getUUID()),
                                    "A temporary routing delay cancelled the wedding or skipped the housing check");
                            groom.setPos(groom.getX(), floor, groom.getZ());
                            groom.setOnGround(true);
                        })
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        village.weddingHeld
                                                && bride.getUUID().equals(groom.getSpouse())
                                                && groom.getUUID().equals(bride.getSpouse()),
                                        "A present couple missed the closing minutes"))
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    village.homeOf(groom.getUUID()) == scene.home
                                            && village.homeOf(bride.getUUID()) == scene.home
                                            && village.history.stream()
                                                            .filter(
                                                                    e ->
                                                                            e.kind
                                                                                    == VillageEvent
                                                                                            .Kind
                                                                                            .WEDDING)
                                                            .count()
                                                    == 1,
                                    "The ceremony did not settle the couple exactly once");
                            level.setDayTime(daylight);
                            clock.setDay(day);
                            clock.advance(progress);
                            scene.people.forEach(person -> person.discard());
                            VillageSavedData.get(level).villages.remove(village.id);
                        })
                .thenSucceed();
    }
}
