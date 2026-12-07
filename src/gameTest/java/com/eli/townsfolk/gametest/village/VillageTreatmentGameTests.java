package com.eli.townsfolk.gametest.village;

import static com.eli.townsfolk.gametest.village.VillageTestScene.ROOM;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.health.NurseWorkGoal;
import com.eli.townsfolk.entity.ai.health.SickInBedGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.health.Hospital;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Tests triage, patient transport, recovery and the end of a treatment task. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageTreatmentGameTests {
    @GameTest(template = ROOM, batch = "admission_threshold")
    public static void hospitalOnlyAdmitsSeriousInjuries(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.clinic();
        var doctor = s.folk(Profession.NURSE, 9, 5);
        doctor.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get(), 2));
        var patient = s.folk(Profession.UNEMPLOYED, 3, 4);
        patient.setHealth(patient.getMaxHealth() * .31F);
        h.assertTrue(
                Hospital.claim(patient) == null && s.village.medicalBeds.isEmpty(),
                "31 percent was needlessly admitted");
        patient.setHealth(patient.getMaxHealth() * .30F);
        h.assertTrue(
                Hospital.claim(patient) != null && s.village.medicalBeds.size() == 1,
                "The 30 percent threshold did not admit the patient");
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "hospital_triage", timeoutTicks = 900)
    public static void WoundedResidentWalksToTheirHospitalBedAndGetsTreated(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        Building hospital = s.clinic();
        TownsfolkEntity doctor = s.folk(Profession.NURSE, 9, 5);
        TownsfolkEntity patient = s.folk(Profession.GUARD, 2, 4);
        patient.setHealth(3);
        doctor.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get(), 3));
        BlockPos bed = Hospital.claim(patient);
        h.assertTrue(
                !patient.isIll() && hospital.beds.contains(bed),
                "An injury alone did not get a reachable admission");
        patient.setNoAi(false);
        doctor.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        patient.getSleepingPos().filter(bed::equals).isPresent()
                                                && patient.activeGoal(SickInBedGoal.class),
                                        "The patient did not walk to the assigned hospital bed"))
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        patient.getHealth() > 3
                                                && patient.services.lastTreatment != Long.MIN_VALUE,
                                        "The doctor did not treat the injured resident"))
                .thenExecute(
                        () ->
                                h.assertTrue(
                                        doctor.services.supplies.countItem(
                                                        ModItems.HERBAL_REMEDY.get())
                                                == 2,
                                        "Treatment spent an incorrect number of doses"))
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "wound_recovery", timeoutTicks = 950)
    public static void ResidentRecoversInTheirOwnBedWithoutAHospital(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        BlockPos bed = s.bed(10, 6);
        s.register(BuildingType.HOUSE_SMALL, List.of(s.box(6, 1, 2, 12, 5, 10)), s.entrance(6, 4));
        TownsfolkEntity resident = s.folk(Profession.UNEMPLOYED, 8, 6);
        h.assertTrue(bed.equals(s.village.claimBed(resident)), "Could not assign the recovery bed");
        resident.setHomeBed(bed);
        resident.setHealth(resident.getMaxHealth() * .55F);
        resident.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        resident.getSleepingPos().filter(bed::equals).isPresent(),
                                        "The injured resident did not reach their own bed"))
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        !resident.isSleeping() && !Hospital.needsCare(resident),
                                        "The resident did not recover and get up"))
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "hospital_lifecycle")
    public static void completedDoctorGoalCanReceiveAnExtraSelectorTick(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.clinic();
        TownsfolkEntity doctor = s.folk(Profession.NURSE, 9, 6);
        TownsfolkEntity patient = s.folk(Profession.UNEMPLOYED, 10, 6);
        patient.fallIll(90, 0);
        doctor.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get()));
        h.assertTrue(Hospital.claim(patient) != null, "Did not find a staffed clinic");
        var selector = new GoalSelector(() -> s.level.getProfiler());
        selector.addGoal(0, new NurseWorkGoal(doctor));
        selector.tick();
        for (int tick = 0; tick < 63; tick++) selector.tickRunningGoals(false);
        h.assertTrue(
                patient.services.lastTreatment != Long.MIN_VALUE,
                "Doctor did not complete the first treatment");
        h.assertTrue(
                doctor.services.supplies.countItem(ModItems.HERBAL_REMEDY.get()) == 0,
                "A dose was not consumed");
        selector.tick();
        s.cleanUp();
        h.succeed();
    }
}
