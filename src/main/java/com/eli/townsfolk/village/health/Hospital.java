package com.eli.townsfolk.village.health;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.family.BedUse;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Coordinates medical care, hospital staffing and treatment costs. */
public final class Hospital {
    private static final long CARE_TIMEOUT = 2400;

    private Hospital() {}

    public static Diagnosis condition(TownsfolkEntity patient) {
        if (patient.level().isClientSide) return Diagnosis.fromNetwork(patient.healthSigns() & 255);
        if (!needsCare(patient)) return Diagnosis.NONE;
        if (patient.patientRecord.diagnosis != Diagnosis.NONE)
            return patient.patientRecord.diagnosis;
        return patient.isIll() ? Diagnosis.COLD : Diagnosis.WOUND;
    }

    public static int stage(TownsfolkEntity patient) {
        if (patient.level().isClientSide) return (patient.healthSigns() >> 8) & 3;
        return !needsCare(patient) ? 0 : urgent(patient) ? 3 : severity(patient) >= 55 ? 2 : 1;
    }

    public static boolean bandaged(TownsfolkEntity patient) {
        return patient.level().isClientSide
                ? (patient.healthSigns() & 1024) != 0
                : patient.patientRecord.dressingUntil > patient.level().getGameTime();
    }

    public static boolean onLeave(TownsfolkEntity patient) {
        return patient.level().isClientSide
                ? (patient.healthSigns() & 2048) != 0
                : needsCare(patient)
                        || patient.patientRecord.recuperatingUntil > patient.level().getGameTime()
                        || underObservation(patient);
    }

    public static boolean underObservation(TownsfolkEntity patient) {
        return patient.services.hospitalBed != null
                && patient.patientRecord.observedUntil > patient.level().getGameTime();
    }

    public static @org.jspecify.annotations.Nullable BlockPos ward(TownsfolkEntity patient) {
        return patient.services.hospitalBed;
    }

    public static int medicalCost(TownsfolkEntity patient) {
        return urgent(patient)
                        || !needsCare(patient)
                        || !patient.patientRecord.waitingForFunds(patient.level().getGameTime())
                ? 0
                : patient.patientRecord.quote;
    }

    public static boolean attached(Village town, Building clinic, TownsfolkEntity worker) {
        var job = town.farms.get(worker.getUUID());
        return job == null
                ? closest(town, worker) == clinic
                : job.building() == clinic.framePos.asLong();
    }

    public static Building closest(Village town, TownsfolkEntity patient) {
        return town.buildingsOf(BuildingType.HOSPITAL).stream()
                .min(
                        Comparator.comparingDouble(
                                        (Building b) -> b.center().distSqr(patient.blockPosition()))
                                .thenComparingLong(b -> b.framePos.asLong()))
                .orElse(null);
    }

    public static boolean clinician(Profession role) {
        return role == Profession.NURSE || role == Profession.PHYSICIAN;
    }

    public static boolean needsCare(TownsfolkEntity patient) {
        return patient.isIll() || patient.healthForTriage() < patient.getMaxHealth() * .65F;
    }

    public static boolean urgent(TownsfolkEntity patient) {
        return patient.isGravelyIll() || patient.healthForTriage() <= patient.getMaxHealth() * .30F;
    }

    /** Hungry residents finish finding food before claiming a bed. */
    public static boolean needsAdmission(TownsfolkEntity patient) {
        return (urgent(patient) || underObservation(patient))
                && (!patient.isHungry() || hasBedsideMeal(patient));
    }

    public static boolean hasBedsideMeal(TownsfolkEntity patient) {
        BlockPos bed = patient.services.hospitalBed;
        if (bed == null || !patient.getSleepingPos().filter(bed::equals).isPresent()) return false;
        Village village = patient.getVillage();
        if (village == null || !patient.getUUID().equals(village.medicalBeds.get(bed)))
            return false;
        if (patient.inventoryHas(VillageEconomy::meal)) return true;
        if (patient.patientRecord.requesting(patient.level().getGameTime())
                && patient.level() instanceof ServerLevel server
                && server.getEntity(patient.patientRecord.attendant)
                        instanceof TownsfolkEntity attending
                && WorkSupplies.count(attending.services.supplies, VillageEconomy::meal) > 0)
            return true;
        Building room = buildingFor(village, bed);
        ServerLevel level = (ServerLevel) patient.level();
        return room != null
                && room.containers.stream()
                        .anyMatch(
                                pos -> {
                                    var chest = StorageAccess.container(level, pos);
                                    return chest != null
                                            && NavigationTargets.atInteraction(
                                                    patient, pos, room, EatGoal.REACH)
                                            && WorkSupplies.count(chest, VillageEconomy::meal) > 0;
                                });
    }

    public static boolean availableNurse(TownsfolkEntity nurse) {
        return clinician(nurse.getProfession())
                && nurse.isAlive()
                && !onLeave(nurse)
                && !nurse.isHungry()
                && !nurse.isJailed()
                && !nurse.isUnderArrest()
                && !ResidentRoutine.coveredLeave(nurse);
    }

    public static int severity(TownsfolkEntity patient) {
        return Math.max(
                patient.getSickness(),
                Math.round(100 * (1 - patient.healthForTriage() / patient.getMaxHealth())));
    }

    public static Building buildingFor(Village village, BlockPos bed) {
        if (village == null || bed == null) return null;
        Building indexed = village.pointBuilding(bed);
        if (indexed != null
                && indexed.type == BuildingType.HOSPITAL
                && indexed.beds.contains(bed)
                && BedUse.owns(village, indexed, bed)) return indexed;
        return village.buildingsOf(BuildingType.HOSPITAL).stream()
                .filter(b -> b.beds.contains(bed) && BedUse.owns(village, b, bed))
                .findFirst()
                .orElse(null);
    }

    public static boolean validBed(ServerLevel level, Village village, BlockPos bed) {
        if (village == null
                || bed == null
                || village.bedOwners.containsKey(bed.asLong())
                || village.cellOwners.containsKey(bed)
                || village.guestBeds.containsKey(bed)
                || !HomeBeds.isPresent(level, bed)) return false;
        Building building = buildingFor(village, bed);
        return building != null && ProfessionBuildings.equipped(level, building);
    }

    public static BlockPos claim(TownsfolkEntity patient) {
        return claim(patient, Set.of());
    }

    public static BlockPos claim(TownsfolkEntity patient, Set<BlockPos> excluded) {
        Village village = patient.getVillage();
        if (village == null) return null;
        if (!needsAdmission(patient) || patient.isJailed() || patient.isUnderArrest()) {
            release(patient);
            return null;
        }
        ServerLevel level = (ServerLevel) patient.level();
        prune(level, village);
        if (patient.services.nextClinicAttempt > level.getGameTime()) return null;
        BlockPos currentBed = patient.services.hospitalBed;
        Map<Building, Integer> stockByClinic = new HashMap<>();
        Map<Building, Integer> carriedByNurses = new HashMap<>();
        boolean nurseOnSite = false;
        for (TownsfolkEntity nurse : village.residents()) {
            if (nurse != patient && availableNurse(nurse)) {
                var location = village.farms.get(nurse.getUUID());
                Building assigned =
                        location != null ? village.buildings.get(location.building()) : null;
                if (assigned == null)
                    assigned = village.farms.resolve(village, nurse, null).building();
                if (assigned != null
                        && assigned.type == BuildingType.HOSPITAL
                        && BuildingScanner.contentsLoaded(level, assigned)) {
                    nurseOnSite = true;
                    if (ProfessionBuildings.equipped(level, assigned)) {
                        stockByClinic.computeIfAbsent(
                                assigned,
                                clinic ->
                                        Shops.chests(level, clinic).stream()
                                                .mapToInt(
                                                        chest ->
                                                                WorkSupplies.count(
                                                                        chest,
                                                                        stack ->
                                                                                Pharmacy.suitable(
                                                                                        patient,
                                                                                        stack)))
                                                .sum());
                        carriedByNurses.merge(
                                assigned,
                                WorkSupplies.count(
                                                nurse.inventory,
                                                stack -> Pharmacy.suitable(patient, stack))
                                        + WorkSupplies.count(
                                                nurse.services.supplies,
                                                stack -> Pharmacy.suitable(patient, stack)),
                                Integer::sum);
                    }
                }
            }
        }
        if (currentBed != null && underObservation(patient) && !urgent(patient)) {
            if (!excluded.contains(currentBed)
                    && patient.getUUID().equals(village.medicalBeds.get(currentBed))
                    && stockByClinic.containsKey(buildingFor(village, currentBed)))
                return currentBed;
            release(patient);
            return null;
        }
        var staffed =
                stockByClinic.keySet().stream()
                        .filter(
                                clinic -> {
                                    long booked =
                                            village.medicalBeds.entrySet().stream()
                                                    .filter(
                                                            e ->
                                                                    !e.getValue()
                                                                                    .equals(
                                                                                            patient
                                                                                                    .getUUID())
                                                                            && clinic.beds.contains(
                                                                                    e.getKey()))
                                                    .filter(
                                                            e ->
                                                                    !(level.getEntity(e.getValue())
                                                                                    instanceof
                                                                                    TownsfolkEntity
                                                                                            existing)
                                                                            || !underObservation(
                                                                                    existing)
                                                                            || urgent(existing))
                                                    .count();
                                    return stockByClinic.get(clinic)
                                                    + carriedByNurses.getOrDefault(clinic, 0)
                                            > booked;
                                })
                        .toList();
        if (currentBed != null
                && !excluded.contains(currentBed)
                && patient.getUUID().equals(village.medicalBeds.get(currentBed))
                && staffed.contains(buildingFor(village, currentBed))) return currentBed;
        release(patient);
        if (staffed.isEmpty()) {
            patient.setWorkStatus(
                    Text.t(nurseOnSite ? "village.clinic.no_supplies" : "village.clinic.no_nurse"));
            return null;
        }
        boolean availableBed = false;
        for (Building hospital :
                staffed.stream()
                        .sorted(
                                Comparator.comparingDouble(
                                                (Building b) ->
                                                        b.center().distSqr(patient.blockPosition()))
                                        .thenComparingLong(b -> b.framePos.asLong()))
                        .toList()) {
            for (BlockPos bed : hospital.beds) {
                if (excluded.contains(bed)
                        || village.medicalBeds.containsKey(bed)
                        || !HomeBeds.isPresent(level, bed)
                        || village.bedOwners.containsKey(bed.asLong())
                        || village.cellOwners.containsKey(bed)
                        || village.guestBeds.containsKey(bed)
                        || !Objects.equals(hospital, buildingFor(village, bed))) continue;
                availableBed = true;
                if (!HomeBeds.canAssign(patient, hospital, bed)) continue;
                village.medicalBeds.put(bed, patient.getUUID());
                patient.services.hospitalBed = bed;
                village.medicalTravelUntil.put(bed, level.getGameTime() + CARE_TIMEOUT);
                VillageSavedData.get(level).setDirty();
                return bed;
            }
        }
        patient.setWorkStatus(
                Text.t(availableBed ? "village.clinic.blocked" : "village.clinic.full"));
        return null;
    }

    public static boolean mushroom(ItemStack stack) {
        return stack.is(Items.RED_MUSHROOM) || stack.is(Items.BROWN_MUSHROOM);
    }

    public static boolean apothecaryIngredient(ItemStack stack) {
        return stack.is(ItemTags.FLOWERS)
                || mushroom(stack)
                || stack.is(Items.GLASS_BOTTLE)
                || stack.is(ItemTags.WOOL)
                || stack.is(Items.SUGAR)
                || stack.is(Items.STICK)
                || stack.is(Items.STRING)
                || stack.is(Items.WHEAT_SEEDS)
                || stack.is(Items.CARROT)
                || stack.is(Items.BOWL)
                || stack.is(Items.GLOWSTONE_DUST);
    }

    public static boolean medicine(ItemStack stack) {
        return TownsfolkEntity.remedyValue(stack) >= 18;
    }

    public static void prune(ServerLevel level, Village village) {
        boolean changed =
                village.medicalBeds
                        .entrySet()
                        .removeIf(
                                entry -> {
                                    BlockPos bed = entry.getKey();
                                    TownsfolkEntity patient =
                                            level.getEntity(entry.getValue())
                                                            instanceof TownsfolkEntity folk
                                                    ? folk
                                                    : null;
                                    boolean usable =
                                            buildingFor(village, bed) != null
                                                    && (!LoadedChunks.contains(level, bed)
                                                            || validBed(level, village, bed));
                                    boolean current =
                                            patient != null
                                                    && bed.equals(patient.services.hospitalBed);
                                    boolean eligible =
                                            patient == null
                                                    || current
                                                            && patient.isAlive()
                                                            && needsAdmission(patient)
                                                            && !patient.isJailed()
                                                            && !patient.isUnderArrest();
                                    long now = level.getGameTime();
                                    long deadline =
                                            village.medicalTravelUntil.computeIfAbsent(
                                                    bed, key -> now + CARE_TIMEOUT);
                                    if (usable && eligible && now < deadline) return false;
                                    if (current) {
                                        patient.services.hospitalBed = null;
                                        if (usable && eligible && now >= deadline)
                                            patient.services.nextClinicAttempt = now + CARE_TIMEOUT;
                                    }
                                    return true;
                                });
        if (changed) {
            village.medicalTravelUntil.keySet().retainAll(village.medicalBeds.keySet());
            VillageSavedData.get(level).setDirty();
        }
    }

    /** A successful dose renews the bed for a patient still in critical condition. */
    public static void afterTreatment(TownsfolkEntity patient) {
        if (!needsAdmission(patient)) {
            release(patient);
        } else if (patient.services.hospitalBed != null && patient.getVillage() != null) {
            patient.getVillage()
                    .medicalTravelUntil
                    .put(
                            patient.services.hospitalBed,
                            patient.level().getGameTime() + CARE_TIMEOUT);
        }
    }

    public static void release(TownsfolkEntity patient) {
        Village village = patient.getVillage();
        if (village != null
                && village.medicalBeds
                        .entrySet()
                        .removeIf(e -> e.getValue().equals(patient.getUUID()))) {
            village.medicalTravelUntil.keySet().retainAll(village.medicalBeds.keySet());
            VillageSavedData.get((ServerLevel) patient.level()).setDirty();
        }
        patient.services.hospitalBed = null;
        patient.patientRecord.observedUntil = 0;
        patient.patientRecord.awaitingRound = false;
    }
}
