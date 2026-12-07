package com.eli.townsfolk.gametest.profession;

import static com.eli.townsfolk.gametest.profession.Fixture.TEMPLATE;
import static com.eli.townsfolk.gametest.profession.Fixture.fixture;
import static com.eli.townsfolk.gametest.profession.Fixture.run;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.entity.ai.health.NurseWorkGoal;
import com.eli.townsfolk.entity.ai.health.OutpatientGoal;
import com.eli.townsfolk.entity.ai.health.SickInBedGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.MunicipalSupply;
import com.eli.townsfolk.village.health.Clinic;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.health.PatientRecord;
import com.eli.townsfolk.village.health.Pharmacy;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks medical visits, bed allocation, nutrition, medicine stocks and patient recovery. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class ClinicGameTests {
    @GameTest(template = TEMPLATE, batch = "clinic")
    public static void clinicDoctorAndNurseShareOneVisit(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.HOSPITAL);
        f.bed(5, 2, 6);
        f.block(7, 2, 4, Blocks.BREWING_STAND.defaultBlockState());
        f.scan();
        var physician = f.folk(Profession.PHYSICIAN, 4, 2, 5);
        var nurse = f.folk(Profession.NURSE, 4, 2, 4);
        var patient = f.folk(Profession.FARMER, 5, 2, 5);
        patient.fallIll(95, 0);
        nurse.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get()));
        h.assertTrue(
                Hospital.claim(patient) != null, "Staffed clinic failed to admit a critical case");
        int beforeCare = f.village.wealth(f.level);
        var first = new NurseWorkGoal(physician);
        h.assertTrue(first.canUse(), "Physician would not examine a critical patient");
        first.start();
        h.assertTrue(!new NurseWorkGoal(nurse).canUse(), "Two responders took the same call");
        for (int tick = 0; tick < 65 && first.canContinueToUse(); tick++) first.tick();
        first.stop();
        h.assertTrue(
                patient.patientRecord.examined() && patient.getSickness() == 95,
                "Examination consumed the dose");
        int purse = patient.getPurse();
        run(h, new NurseWorkGoal(nurse), 80);
        h.assertTrue(
                patient.getSickness() == 50 && patient.getPurse() == purse,
                "Emergency exemption or handoff failed");
        h.assertTrue(
                f.village.wealth(f.level) == beforeCare,
                "Emergency exemption moved cash inside the public clinic");
        h.assertTrue(
                nurse.services.supplies.countItem(Items.GLASS_BOTTLE) == 1,
                "Nurse did not return the bottle");
        var report = new com.google.gson.JsonObject();
        f.building.clinic.describe(f.level, f.village, f.building, report);
        var data = report.getAsJsonObject("clinic").getAsJsonArray("week");
        h.assertTrue(
                data.get(0).getAsInt() == 1 && data.get(2).getAsInt() == 1,
                "Examination or dose posted twice");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "clinic")
    public static void clinicPaidOutpatientDoesNotReserveABed(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.HOSPITAL);
        f.bed(8, 2, 7);
        f.block(7, 2, 4, Blocks.BREWING_STAND.defaultBlockState());
        f.block(5, 2, 4, Blocks.LECTERN.defaultBlockState());
        f.scan();
        var doctor = f.folk(Profession.PHYSICIAN, 4, 2, 5);
        var patient = f.folk(Profession.FARMER, 5, 2, 5);
        patient.fallIll(70, 0);
        int purse = patient.getPurse();
        doctor.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get()));
        f.building.clinic.configure(Clinic.MODE, Clinic.PAID);
        int cityCash = f.village.wealth(f.level), doctorCash = doctor.getPurse();
        var visit = new OutpatientGoal(patient);
        h.assertTrue(visit.canUse(), "Unable to request a consultation");
        visit.start();
        visit.tick();
        h.assertTrue(
                patient.patientRecord.queue != null && f.village.medicalBeds.isEmpty(),
                "Clinic queue occupied a bed");
        run(h, new NurseWorkGoal(doctor), 80);
        visit.stop();
        patient.patientRecord.sync(patient);
        int price = 25 + 50 + Economy.base(new ItemStack(ModItems.HERBAL_REMEDY.get()));
        h.assertTrue(
                !patient.isIll() && patient.getPurse() == purse - price,
                "Incorrect payment for examination and dose");
        h.assertTrue(
                f.village.wealth(f.level) == cityCash + price - 7
                        && doctor.getPurse() == doctorCash + 7,
                "Clinic did not retain the medicine price or paid the full service on top of salary");
        h.assertTrue(
                patient.patientRecord.queue == null && Hospital.onLeave(patient),
                "Recovery did not clear the queue");
        var copy = Building.load(f.building.save());
        h.assertTrue(
                copy.clinic.get(Clinic.MODE) == Clinic.PAID, "Hospital policy was not restored");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "clinic")
    public static void clinicWardRoundsUseNoSecondDose(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.HOSPITAL);
        f.bed(5, 2, 6);
        f.block(7, 2, 4, Blocks.BREWING_STAND.defaultBlockState());
        f.scan();
        var nurse = f.folk(Profession.NURSE, 4, 2, 5);
        var patient = f.folk(Profession.FARMER, 5, 2, 5);
        nurse.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get()));
        patient.fallIll(95, 0);
        var bed = Hospital.claim(patient);
        h.assertTrue(bed != null, "No bed for a critical patient");
        patient.startSleeping(bed);
        run(h, new NurseWorkGoal(nurse), 80);
        h.assertTrue(
                Hospital.underObservation(patient) && bed.equals(Hospital.claim(patient)),
                "The last dose prematurely ended the observation period");
        var record = patient.patientRecord.save();
        record.putLong("ObservedUntil", f.level.getGameTime() + 500);
        patient.patientRecord.load(record);
        int funds = patient.getPurse();
        run(h, new NurseWorkGoal(nurse), 80);
        h.assertTrue(
                !patient.patientRecord.awaitingRound
                        && patient.getSickness() == 50
                        && patient.getPurse() == funds,
                "Follow-up rounds charged for duplicate treatment");
        Hospital.release(patient);
        patient.stopSleeping();
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "clinic")
    public static void clinicTeaAtHomePreservesHistory(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.HOUSE_SMALL);
        f.bed(5, 2, 6);
        f.scan();
        var patient = f.folk(Profession.FARMER, 5, 2, 5);
        patient.fallIll(40, 0);
        patient.addToInventory(new ItemStack(ModItems.HERBAL_TEA.get()));
        patient.startSleeping(f.at(5, 2, 5));
        Pharmacy.selfCare(patient);
        h.assertTrue(
                !patient.isIll() && patient.inventory.countItem(Items.GLASS_BOTTLE) == 1,
                "A resting resident failed to use a personal remedy");
        var chart = new PatientRecord();
        chart.load(patient.patientRecord.save());
        h.assertTrue(
                chart.save().getList("History", net.minecraft.nbt.Tag.TAG_COMPOUND).size() == 1,
                "Reload discarded the completed case");
        patient.stopSleeping();
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void treatmentAndBedOwnership(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.HOSPITAL);
        f.bed(5, 2, 6);
        f.block(7, 2, 4, Blocks.BREWING_STAND.defaultBlockState());
        f.scan();
        TownsfolkEntity doctor = f.folk(Profession.NURSE, 4, 2, 5),
                patient = f.folk(Profession.FARMER, 5, 2, 5),
                second = f.folk(Profession.MINER, 7, 2, 5);
        patient.fallIll(95, 0);
        second.fallIll(70, 0);
        doctor.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get(), 2));
        BlockPos assignedBed = Hospital.claim(patient);
        h.assertTrue(assignedBed != null, "Patient not admitted");
        h.assertTrue(Hospital.claim(second) == null, "Stable illness consumed a hospital bed");
        run(h, new NurseWorkGoal(doctor), 80);
        h.assertTrue(
                patient.services.protectedFromFever(f.level.getDayTime()),
                "Treatment did not protect from fever");
        h.assertTrue(patient.getSickness() == 50, "Medicine did not reduce illness");
        h.assertTrue(
                doctor.services.supplies.countItem(ModItems.HERBAL_REMEDY.get()) == 1,
                "Wrong medicine cost");
        h.assertTrue(
                doctor.services.supplies.countItem(Items.GLASS_BOTTLE) == 1, "Bottle was lost");
        CompoundTag tag = new CompoundTag();
        patient.addAdditionalSaveData(tag);
        TownsfolkEntity restored = ModEntities.TOWNSFOLK.get().create(f.level);
        restored.readAdditionalSaveData(tag);
        h.assertTrue(
                restored.services.protectedFromFever(f.level.getDayTime()),
                "Treatment lost on reload");
        h.assertTrue(
                patient.services.hospitalBed == null && f.village.medicalBeds.isEmpty(),
                "Stable patient was not discharged");
        f.level.removeBlock(assignedBed, false);
        h.assertTrue(!Hospital.validBed(f.level, f.village, assignedBed), "Broken bed accepted");
        Hospital.release(patient);
        h.assertTrue(f.village.medicalBeds.isEmpty(), "Bed reservation leaked");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void hungerDamageRecoversWithFoodWithoutAdmission(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.HOSPITAL);
        f.bed(5, 2, 6);
        f.block(5, 2, 4, Blocks.BREWING_STAND.defaultBlockState());
        f.scan();
        var nurse = f.folk(Profession.NURSE, 4, 2, 4);
        nurse.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get()));
        var patient = f.folk(Profession.FARMER, 5, 2, 5);
        var save = new CompoundTag();
        patient.addAdditionalSaveData(save);
        save.putInt("Hunger", 0);
        patient.readAdditionalSaveData(save);
        patient.setHealth(patient.getMaxHealth());
        patient.hurt(patient.damageSources().starve(), patient.getMaxHealth() * .8F);
        h.assertTrue(
                patient.getHealth() <= patient.getMaxHealth() * .3F,
                "Expected serious starvation damage");
        h.assertTrue(
                Hospital.claim(patient) == null && !new SickInBedGoal(patient).canUse(),
                "Starvation sent a hungry resident to bed");
        patient.addToInventory(new ItemStack(Items.BREAD, 2));
        run(h, new EatGoal(patient, true), 80);
        run(h, new EatGoal(patient), 80);
        h.assertTrue(
                !patient.isHungry()
                        && !Hospital.needsCare(patient)
                        && Hospital.claim(patient) == null,
                "Eating caused the resident to be admitted for starvation damage");
        var restored = ModEntities.TOWNSFOLK.get().create(f.level);
        var savedPatient = new CompoundTag();
        patient.addAdditionalSaveData(savedPatient);
        restored.readAdditionalSaveData(savedPatient);
        h.assertTrue(!Hospital.needsCare(restored), "Reload lost the cause of the injury");
        patient.heal(patient.getMaxHealth());
        patient.invulnerableTime = 0;
        patient.hurt(patient.damageSources().generic(), patient.getMaxHealth() * .8F);
        h.assertTrue(
                Hospital.claim(patient) != null,
                "An unrelated serious wound was mistaken for hunger");
        nurse.fallIll(85, 0);
        h.assertTrue(
                Hospital.claim(patient) == null
                        && patient.services.hospitalBed == null
                        && f.village.medicalBeds.isEmpty(),
                "Patient stayed in a ward with no available nurse");
        h.assertTrue(Hospital.claim(nurse) == null, "A sick nurse attempted to admit themselves");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void stalledCareReleasesBedToAnotherPatient(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.HOSPITAL);
        f.bed(5, 2, 6);
        f.block(5, 2, 4, Blocks.BREWING_STAND.defaultBlockState());
        f.scan();
        var nurse = f.folk(Profession.NURSE, 4, 2, 4);
        nurse.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get()));
        var first = f.folk(Profession.FARMER, 5, 2, 5);
        var second = f.folk(Profession.MINER, 7, 2, 5);
        first.fallIll(95, 0);
        second.fallIll(95, 0);
        var bed = Hospital.claim(first);
        h.assertTrue(bed != null, "Could not reserve the treatment bed");
        first.startSleeping(bed);
        f.village.medicalTravelUntil.put(bed, f.level.getGameTime());
        Hospital.prune(f.level, f.village);
        h.assertTrue(
                first.services.hospitalBed == null && Hospital.claim(first) == null,
                "Unattended patient rebooked the bed immediately");
        first.stopSleeping();
        h.assertTrue(
                bed.equals(Hospital.claim(second)),
                "Another patient could not use the released bed");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "legacy_nutrition", timeoutTicks = 500)
    public static void starvingResidentFromOldWorldEatsAndRecovers(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.HOSPITAL);
        f.bed(5, 2, 6);
        f.block(5, 2, 4, Blocks.BREWING_STAND.defaultBlockState());
        f.scan();
        var nurse = f.folk(Profession.NURSE, 4, 2, 4);
        nurse.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get()));
        var patient = f.folk(Profession.FARMER, 5, 2, 5);
        var legacy = new CompoundTag();
        patient.addAdditionalSaveData(legacy);
        legacy.remove("StarvationDamage");
        legacy.putInt("Hunger", 0);
        legacy.putFloat("Health", 4);
        patient.readAdditionalSaveData(legacy);
        patient.addToInventory(new ItemStack(Items.BREAD, 2));
        h.assertTrue(Hospital.claim(patient) == null, "Legacy starvation was immediately admitted");
        patient.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        !patient.isHungry() && patient.getHealth() > 4,
                                        "The resident did not eat enough and recover away from the hospital"))
                .thenExecute(
                        () ->
                                h.assertTrue(
                                        patient.services.hospitalBed == null
                                                && patient.services.lastTreatment == Long.MIN_VALUE
                                                && nurse.services.supplies.countItem(
                                                                ModItems.HERBAL_REMEDY.get())
                                                        == 1,
                                        "Legacy starvation used a bed or medicine"))
                .thenExecute(f::cleanup)
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE)
    public static void apothecaryStocksMedicineForNursingStaff(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.HOSPITAL);
        f.bed(5, 2, 6);
        f.block(5, 2, 4, Blocks.BREWING_STAND.defaultBlockState());
        f.scan();
        var apothecary = f.folk(Profession.APOTHECARY, 4, 2, 4);
        var patient = f.folk(Profession.FARMER, 5, 2, 5);
        patient.fallIll(95, 0);
        h.assertTrue(
                MunicipalSupply.missing(
                                        f.level,
                                        f.village,
                                        f.building,
                                        new ItemStack(Items.DANDELION))
                                > 0
                        && MunicipalSupply.missing(
                                        f.level,
                                        f.village,
                                        f.building,
                                        new ItemStack(Items.BROWN_MUSHROOM))
                                > 0
                        && MunicipalSupply.missing(
                                        f.level,
                                        f.village,
                                        f.building,
                                        new ItemStack(Items.GLASS_BOTTLE))
                                > 0,
                "The hospital did not order the apothecary's ingredients");
        f.chest.setItem(0, new ItemStack(Items.DANDELION));
        f.chest.setItem(1, new ItemStack(Items.BROWN_MUSHROOM));
        f.chest.setItem(2, new ItemStack(Items.GLASS_BOTTLE));
        run(h, WorkGoals.create(apothecary, Profession.APOTHECARY), 100);
        h.assertTrue(
                WorkSupplies.count(f.chest, s -> s.is(ModItems.HERBAL_REMEDY.get())) == 1
                        && WorkSupplies.count(f.chest, Hospital::apothecaryIngredient) == 0,
                "Apothecary failed to consume the ingredients and stock a dose in the hospital");
        h.assertTrue(
                Hospital.claim(patient) == null && patient.getSickness() == 95,
                "Apothecary admitted a patient alone");
        var nurse = f.folk(Profession.NURSE, 4, 2, 4);
        h.assertTrue(
                Hospital.claim(patient) != null,
                "Nurse could not admit the patient using pharmacy stock");
        run(h, WorkGoals.create(nurse, Profession.NURSE), 80);
        h.assertTrue(
                patient.getSickness() == 50 && WorkSupplies.count(f.chest, Hospital::medicine) == 0,
                "Nurse failed to treat the patient with the prepared medicine");
        var legacy = new CompoundTag();
        nurse.addAdditionalSaveData(legacy);
        legacy.putString("Profession", "doctor");
        nurse.readAdditionalSaveData(legacy);
        h.assertTrue(
                nurse.getProfession() == Profession.NURSE
                        && nurse.getProfession().key().equals("nurse")
                        && net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                                        com.eli.townsfolk.Townsfolk.id("contract_doctor"))
                                == ModItems.CONTRACTS.get(Profession.NURSE).get(),
                "Legacy doctor or contract failed to migrate");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void doctorsPrioritizeCriticalPatientsWithoutDoubleDosing(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.HOSPITAL);
        f.bed(5, 2, 6);
        f.bed(7, 2, 6);
        f.block(8, 2, 4, Blocks.BREWING_STAND.defaultBlockState());
        f.scan();
        TownsfolkEntity a = f.folk(Profession.NURSE, 4, 2, 5),
                b = f.folk(Profession.NURSE, 4, 2, 4),
                critical = f.folk(Profession.FARMER, 5, 2, 5),
                mild = f.folk(Profession.MINER, 7, 2, 5);
        critical.fallIll(95, 0);
        mild.fallIll(70, 0);
        h.assertTrue(Hospital.claim(critical) == null, "Hospital took a booking without medicine");
        h.assertTrue(!new NurseWorkGoal(a).canUse(), "Doctor treated without medicine");
        a.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get()));
        b.services.supplies.addItem(new ItemStack(ModItems.HERBAL_REMEDY.get()));
        h.assertTrue(
                Hospital.claim(critical) != null && Hospital.claim(mild) == null,
                "Wrong triage after replenishing medicine");
        NurseWorkGoal first = new NurseWorkGoal(a), second = new NurseWorkGoal(b);
        h.assertTrue(first.canUse() && second.canUse(), "Doctors could not approach patient");
        first.start();
        second.start();
        for (int tick = 0; tick < 80; tick++) {
            if (first.canContinueToUse()) first.tick();
            if (second.canContinueToUse()) second.tick();
        }
        h.assertTrue(
                critical.getSickness() == 50 && mild.getSickness() == 70,
                "Critical patient not prioritized or double dosed");
        h.assertTrue(
                a.services.supplies.countItem(ModItems.HERBAL_REMEDY.get())
                                + b.services.supplies.countItem(ModItems.HERBAL_REMEDY.get())
                        == 1,
                "Medicine charged twice");
        h.assertTrue(
                critical.services.protectedFromFever(f.level.getDayTime() + 23999)
                        && !critical.services.protectedFromFever(f.level.getDayTime() + 24000),
                "Protection duration differs from one game day");
        first.stop();
        second.stop();
        f.cleanup();
        h.succeed();
    }
}
