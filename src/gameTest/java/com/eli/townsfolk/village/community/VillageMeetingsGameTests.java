package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.social.MeetUpGoal;
import com.eli.townsfolk.entity.ai.social.NeighbourGoal;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.family.FamilyHousingGameTests;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageMeetingsGameTests {
    private static void stand(TownsfolkEntity person, BlockPos at) {
        person.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
    }

    @GameTest(template = "service_test", batch = "mutual_help")
    public static void noGiftsThroughWallsOrFullBags(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_MEDIUM);
        var a = scene.person(Profession.UNEMPLOYED, false);
        var b = scene.person(Profession.UNEMPLOYED, true);
        scene.bed(4);
        scene.bed(7);
        scene.v.assignHome(a.getUUID(), scene.home, scene.home.beds.get(0));
        scene.v.assignHome(b.getUUID(), scene.home, scene.home.beds.get(1));
        h.assertTrue(
                !Events.close(scene.v, a, b), "Sharing an address should not confer friendship");
        a.addToInventory(new ItemStack(Items.BREAD, 3));
        for (int i = 0; i < b.inventory.getContainerSize(); i++)
            b.inventory.setItem(i, new ItemStack(Items.DIRT, 64));
        h.assertTrue(
                !NeighbourGoal.shareFood(a, b, 2) && a.inventory.countItem(Items.BREAD) == 3,
                "Full recipient produced a food transfer");
        b.inventory.clearContent();
        var wall = new BlockPos(4, 2, 5);
        stand(b, h.absolutePos(wall.east()));
        h.setBlock(wall, Blocks.STONE);
        h.setBlock(wall.above(), Blocks.STONE);
        h.assertTrue(!NeighbourGoal.shareFood(a, b, 2), "Food passed through the wall");
        h.setBlock(wall, Blocks.AIR);
        h.setBlock(wall.above(), Blocks.AIR);
        h.assertTrue(
                NeighbourGoal.shareFood(a, b, 2)
                        && a.inventory.countItem(Items.BREAD) == 1
                        && b.inventory.countItem(Items.BREAD) == 2,
                "Visible recipient could not receive two portions");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "courtship")
    public static void dateRequiresConsentAndAttendance(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.PARK);
        var level = h.getLevel();
        var clock = VillageClock.get(level);
        long day = clock.day(), daylight = level.getDayTime();
        int progress = clock.progress();
        try {
            level.setDayTime(6000);
            var a = scene.person(Profession.UNEMPLOYED, false);
            var b = scene.person(Profession.UNEMPLOYED, true);
            var c = scene.person(Profession.UNEMPLOYED, true);
            a.addFriendship(b.getUUID(), 36);
            b.addFriendship(a.getUUID(), 36);
            b.addHappiness(50);
            c.addFriendship(a.getUUID(), 90);
            var diary = scene.v.meetings;
            h.assertTrue(
                    !diary.invite(level, c, a) && diary.planned(a.getUUID()) == null,
                    "One-sided date accepted");
            h.assertTrue(diary.invite(level, a, b), "Mutual interest did not create an invitation");
            diary.load(diary.save());
            var plan = diary.planned(a.getUUID());
            h.assertTrue(
                    plan != null
                            && plan == diary.planned(b.getUUID())
                            && plan.kind() == VillageMeetings.Kind.DATE,
                    "Separated plans after reload");
            level.setDayTime(plan.start());
            stand(a, plan.place());
            stand(b, plan.place().above(3));
            h.assertTrue(!diary.complete(level, plan, a, b), "Date on separate floors");
            stand(b, plan.place().east());
            h.assertTrue(
                    diary.complete(level, plan, a, b) && !diary.complete(level, plan, a, b),
                    "Date completed twice or not at all");
            h.assertTrue(diary.morning(level, day) == null, "A single date caused engagement");
            clock.setDay(day + 1);
            diary.load(diary.save());
            var second = diary.planned(b.getUUID());
            h.assertTrue(second != null && second.day() == day + 1, "Follow-up date lost");
            level.setDayTime(second.start());
            h.assertTrue(diary.complete(level, second, b, a), "Follow-up date did not complete");
            h.assertTrue(
                    !diary.invite(level, a, b),
                    "A follow-up date allowed a second outing on the same day");
            var couple = diary.morning(level, day + 2);
            h.assertTrue(
                    couple != null && couple.father() == a && couple.mother() == b,
                    "Mutual dates did not create a couple");
            scene.v.families.engage(a.getUUID(), b.getUUID());
            diary.morning(level, day + 25);
            h.assertTrue(
                    scene.v.families.engaged(a.getUUID()), "Long housing wait broke engagement");
            a.addGrudge(b.getUUID(), 30);
            for (int i = 0; i < 3; i++) diary.morning(level, day + 26 + i);
            h.assertTrue(
                    !scene.v.families.engaged(a.getUUID()),
                    "Sustained conflict left an active engagement");
        } finally {
            level.setDayTime(daylight);
            clock.setDay(day);
            clock.advance(progress);
        }
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "introductions")
    public static void meetingNeighboursCanDateAndRebookAMissedSecondDate(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.PARK);
        var level = h.getLevel();
        var clock = VillageClock.get(level);
        long day = clock.day(), daylight = level.getDayTime();
        int progress = clock.progress();
        try {
            level.setDayTime(6200);
            var a = scene.person(Profession.UNEMPLOYED, false);
            var b = scene.person(Profession.UNEMPLOYED, true);
            var diary = scene.v.meetings;
            var here = b.blockPosition();
            stand(b, here.above(3));
            h.assertTrue(
                    !diary.introduce(level, a) && a.friendship(b.getUUID()) == 0,
                    "An unseen neighbour upstairs gained friendship");
            stand(b, here);
            a.addFriendship(b.getUUID(), 9);
            b.addFriendship(a.getUUID(), 9);
            h.assertTrue(
                    diary.introduce(level, a) && !diary.introduce(level, b),
                    "Introduction failed or ran twice");
            var first = diary.planned(a.getUUID());
            h.assertTrue(
                    first != null && first.kind() == VillageMeetings.Kind.DATE,
                    "No invitation after a mutual greeting");
            level.setDayTime(first.start());
            stand(a, first.place());
            stand(b, first.place().east());
            // Stopping one traveller for an urgent task must not cancel the invitation.
            var interrupted = new MeetUpGoal(a);
            h.assertTrue(interrupted.canUse(), "The invitation could not begin in leisure time");
            interrupted.start();
            interrupted.stop();
            h.assertTrue(
                    diary.planned(a.getUUID()) == first,
                    "A temporary interruption cancelled both invitations");
            // Exercise the real priority list, with both guests already at the park.
            for (int tick = 0; tick < 140 && diary.planned(a.getUUID()) == first; tick++) {
                a.goalSelector.tick();
                b.goalSelector.tick();
                if (tick < 119)
                    h.assertTrue(
                            diary.planned(a.getUUID()) == first, "Premature attendance credit");
            }
            h.assertTrue(
                    diary.planned(a.getUUID()) != null
                            && diary.planned(a.getUUID()).day() == day + 1,
                    "The registered AI goals did not complete the first date together");
            // Both guests miss the second evening while the park is unloaded.
            clock.setDay(day + 2);
            level.setDayTime(100);
            diary.load(diary.save());
            h.assertTrue(diary.morning(level, day + 2) == null, "Missed meeting granted credit");
            var retry = diary.planned(a.getUUID());
            h.assertTrue(
                    retry != null && retry.day() == day + 2, "A missed date stranded the couple");
            level.setDayTime(retry.start());
            stand(a, retry.place());
            stand(b, retry.place().east());
            h.assertTrue(
                    diary.complete(level, retry, b, a) && diary.morning(level, day + 3) != null,
                    "The rescheduled second meeting did not qualify the couple");
        } finally {
            level.setDayTime(daylight);
            clock.setDay(day);
            clock.advance(progress);
        }
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "wedding_location")
    public static void weddingRequiresBothAtCeremony(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.CHURCH);
        var a = scene.person(Profession.UNEMPLOYED, false);
        var b = scene.person(Profession.UNEMPLOYED, true);
        var front = scene.home.frontPos(h.getLevel());
        stand(a, front);
        stand(b, front.above(3));
        h.assertTrue(
                !VillageMeetingPlace.atWedding(h.getLevel(), scene.v, a, b),
                "Absent spouse counted at ceremony");
        stand(
                b,
                front.relative(
                        front.getX() < scene.home.center().getX()
                                ? net.minecraft.core.Direction.EAST
                                : net.minecraft.core.Direction.WEST));
        h.assertTrue(
                VillageMeetingPlace.atWedding(h.getLevel(), scene.v, a, b),
                "Couple at the altar not recognized");
        scene.v.families.engage(a.getUUID(), b.getUUID());
        scene.v.weddingGroom = a.getUUID();
        scene.v.weddingBride = b.getUUID();
        scene.v.weddingDay = Calendar.day(h.getLevel()) + 1;
        scene.v.removeResident(b.getUUID());
        scene.review();
        h.assertTrue(
                scene.v.weddingDay < 0 && !scene.v.families.engaged(a.getUUID()),
                "Departed partner resurrected in wedding queue");
        scene.finish();
    }
}
