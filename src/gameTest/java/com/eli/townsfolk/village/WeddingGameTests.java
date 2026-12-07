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
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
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
