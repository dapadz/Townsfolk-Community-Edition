package com.eli.townsfolk.village.health;

import com.eli.townsfolk.entity.Hobby;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.health.CareVisitGoal;
import com.eli.townsfolk.entity.ai.social.LeisureVisitGoal;
import com.eli.townsfolk.entity.ai.social.StudyGoal;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.family.FamilyHousingGameTests;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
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
public final class CityLifeGameTests {
    @GameTest(template = "service_test", batch = "city_read")
    public static void readingAtTheCapNeedsBooksButNoStaffOrChair(GameTestHelper h) {
        var s = new FamilyHousingGameTests.Scene(h, BuildingType.LIBRARY);
        var level = h.getLevel();
        long old = level.getDayTime();
        try {
            level.setDayTime(24000L * 3 + 11600);
            var f = s.person(Profession.PENSIONER, true);
            f.setHobby(Hobby.READING);
            f.setStat(Stat.INTELLIGENCE, 20);
            var p = new BlockPos(4, 2, 5);
            s.home.workstations.add(h.absolutePos(p));
            h.setBlock(p, Blocks.CHISELED_BOOKSHELF);
            h.assertTrue(!new StudyGoal(f).canUse(), "An empty chiseled shelf supplied books");
            h.setBlock(p, Blocks.BOOKSHELF);
            f.getRandom().setSeed(1234);
            var goal = new StudyGoal(f);
            h.assertTrue(goal.canUse(), "A retiree stopped reading at maximum intelligence");
            int mood = f.getHappiness();
            goal.start();
            for (int i = 0; i < 20; i++) goal.tick();
            h.assertTrue(f.getAction() != TownsfolkEntity.Action.STUDY, "No time to choose a book");
            for (int i = 0; i < 300; i++) goal.tick();
            h.assertTrue(
                    f.getAction() == TownsfolkEntity.Action.STUDY
                            && f.getBaseStat(Stat.INTELLIGENCE) == 20
                            && f.getHappiness() > mood
                            && level.getBlockState(h.absolutePos(p)).is(Blocks.BOOKSHELF),
                    "Reading failed, consumed shelves or exceeded the stat cap");
            s.home.library.configure("library_end", 17);
            h.assertTrue(!goal.canContinueToUse(), "Library ignored closing time");
            goal.stop();
            h.assertTrue(
                    f.getAction() != TownsfolkEntity.Action.STUDY && f.getClaimedSeat() == null,
                    "Reader did not leave");
            var child = s.person(Profession.CHILD, false);
            child.setStat(Stat.INTELLIGENCE, 20);
            child.setHobby(Hobby.READING);
            child.getRandom().setSeed(1234);
            s.home.library.configure("library_end", 20);
            s.home.library.configure("library_children", 0);
            h.assertTrue(!new StudyGoal(child).canUse(), "Disabled child access");
            s.home.library.configure("library_children", 1);
            h.assertTrue(new StudyGoal(child).canUse(), "Child blocked after class");
            level.setDayTime(24000L * 3 + 3000);
            h.assertTrue(!new StudyGoal(child).canUse(), "Library replaced school");
        } finally {
            level.setDayTime(old);
        }
        s.finish();
    }

    @GameTest(template = "service_test", batch = "city_bath")
    public static void bathClothesAreOnlyWornDuringAnActualVisit(GameTestHelper h) {
        var s = new FamilyHousingGameTests.Scene(h, BuildingType.BATHHOUSE);
        var level = h.getLevel();
        long old = level.getDayTime();
        try {
            level.setDayTime(24000L * 3 + 11600);
            var water = new BlockPos(6, 2, 5);
            s.home.workstations.add(h.absolutePos(water));
            var visitor = s.person(Profession.FARMER, false);
            h.assertTrue(!new LeisureVisitGoal(visitor).canUse(), "Dry bathhouse accepted guests");
            h.setBlock(water, Blocks.WATER_CAULDRON);
            var visit = new LeisureVisitGoal(visitor);
            h.assertTrue(visit.canUse(), "Bathhouse with water was ignored");
            visit.start();
            h.assertTrue(!visitor.isBathing(), "Visitor changed before arrival");
            var path = visitor.getNavigation().getPath();
            if (path != null) {
                var place = path.getTarget();
                visitor.moveTo(place.getX() + .5, place.getY(), place.getZ() + .5, 0, 0);
            }
            visit.tick();
            h.assertTrue(
                    visitor.isBathing() && visitor.getProfession() == Profession.FARMER,
                    "Guest did not change");
            var other = s.person(Profession.BATH_ATTENDANT, true);
            h.assertTrue(!other.isBathing(), "Attendant changed at work");
            visit.stop();
            h.assertTrue(
                    !visitor.isBathing() && visitor.getProfession() == Profession.FARMER,
                    "Outfit not restored");
        } finally {
            level.setDayTime(old);
        }
        s.finish();
    }

    @GameTest(template = "service_test", batch = "city_leave")
    public static void substituteKeepsPossessionsAndTheOriginalPostIsPreserved(GameTestHelper h) {
        var s = new FamilyHousingGameTests.Scene(h, BuildingType.FARM);
        var level = h.getLevel();
        long old = level.getDayTime();
        try {
            level.setDayTime(24000L * 3 + 3000);
            var worker = s.person(Profession.FARMER, true);
            var other = s.person(Profession.UNEMPLOYED, false);
            worker.setNoAi(false);
            other.setNoAi(false);
            other.addToInventory(new ItemStack(Items.DIAMOND, 2));
            s.v.farms.assign(worker.getUUID(), s.home.framePos.asLong());
            worker.fallIll(92, Calendar.day(level));
            s.v.coffers = 1000;
            s.v.sickLeave.review(level);
            s.v.sickLeave.review(level);
            h.assertTrue(
                    s.v.sickLeave.isCover(other.getUUID())
                            && other.getProfession() == Profession.FARMER
                            && s.v.farms.pinned(worker.getUUID()),
                    "Temporary shift lost the original post");
            var save = Village.load(s.v.save());
            h.assertTrue(save.sickLeave.isCover(other.getUUID()), "Temporary shift not persisted");
            h.assertTrue(
                    ResidentRoutine.phase(worker) != Schedule.Activity.WORK,
                    "Sick employee is still working");
            int cash = worker.getPurse();
            int treasury = s.v.coffers;
            for (int i = 0; i < 8; i++) {
                // Step the saved sample timestamp, leaving the server clock and other tests alone.
                worker.getPersistentData().getCompound("townsfolk:sick_pay").remove("Last");
                s.v.sickLeave.pay(worker);
                int after = worker.getPurse();
                s.v.sickLeave.pay(worker);
                h.assertTrue(worker.getPurse() == after, "Duplicate sick pay in one tick");
            }
            h.assertTrue(
                    worker.getPurse() > cash && worker.getPurse() - cash == treasury - s.v.coffers,
                    "Unfunded sick pay");
            worker.recover();
            worker.patientRecord.recuperatingUntil = 0;
            s.v.sickLeave.review(level);
            h.assertTrue(
                    other.getProfession() == Profession.UNEMPLOYED
                            && other.inventory.countItem(Items.DIAMOND) == 2
                            && s.v.farms.get(other.getUUID()) == null
                            && s.v.farms.pinned(worker.getUUID()),
                    "Return lost possessions or assignment");
        } finally {
            level.setDayTime(old);
        }
        s.finish();
    }

    @GameTest(template = "service_test", batch = "city_family")
    public static void careVisitTransfersOnlyOneRealGift(GameTestHelper h) {
        var s = new FamilyHousingGameTests.Scene(h, BuildingType.HOSPITAL);
        var level = h.getLevel();
        long old = level.getDayTime();
        try {
            level.setDayTime(24000L * 3 + 11600);
            var person = s.person(Profession.PENSIONER, false);
            var patient = s.person(Profession.FARMER, true);
            person.marry(patient);
            person.addToInventory(new ItemStack(Items.POPPY, 2));
            patient.fallIll(70, Calendar.day(level));
            patient.services.hospitalBed = patient.blockPosition();
            var visit = new CareVisitGoal(person);
            h.assertTrue(visit.canUse(), "Missing hospital visit");
            visit.start();
            for (int i = 0; i < 90; i++) visit.tick();
            visit.stop();
            h.assertTrue(
                    person.inventory.countItem(Items.POPPY) == 1
                            && patient.inventory.countItem(Items.POPPY) == 1
                            && !new CareVisitGoal(person).canUse(),
                    "Gift or daily limit broken");
        } finally {
            level.setDayTime(old);
        }
        s.finish();
    }
}
