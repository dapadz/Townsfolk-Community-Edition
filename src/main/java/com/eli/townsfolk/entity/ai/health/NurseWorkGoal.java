package com.eli.townsfolk.entity.ai.health;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.health.Pharmacy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.pathfinder.Path;

/**
 * One dispatch per patient. A physician can prescribe first and hand off to a nurse on the same
 * shift.
 */
public final class NurseWorkGoal extends TownsfolkGoal {
    private TownsfolkEntity patient;
    private Building clinic;
    private BlockPos medicineChest, mealChest;
    private Path initialRoute;
    private Predicate<ItemStack> wanted;
    private int retry, ticks, tending;
    private boolean examOnly, prevention, rounds;

    public NurseWorkGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean onCall() {
        return village() != null && Hospital.availableNurse(folk);
    }

    private boolean ready(TownsfolkEntity candidate) {
        long now = level().getGameTime();
        var record = candidate.patientRecord;
        if (candidate == folk
                || !candidate.isAlive()
                || candidate.isJailed()
                || candidate.isUnderArrest()
                || candidate.isHungry()
                        && !Hospital.hasBedsideMeal(candidate)
                        && !Hospital.urgent(candidate)
                || record.requesting(now) && !folk.getUUID().equals(record.attendant)) return false;
        if (Hospital.underObservation(candidate) && record.roundDue(now)) return true;
        if (!Hospital.needsCare(candidate))
            return record.queue != null
                    && folk.getProfession() == Profession.PHYSICIAN
                    && (record.postReview(now)
                            || record.checkup != Calendar.day(level())
                                    && candidate.getProfession() == Profession.PENSIONER);
        long last = candidate.services.lastTreatment;
        return (last == Long.MIN_VALUE || now - last >= 1200)
                && (isDaytime() || Hospital.urgent(candidate))
                && (!record.waitingForFunds(now)
                        || candidate.canAfford(Hospital.medicalCost(candidate)));
    }

    private boolean colleague(Profession profession) {
        return village().residents().stream()
                .anyMatch(
                        other ->
                                other != folk
                                        && other.getProfession() == profession
                                        && Hospital.availableNurse(other)
                                        && Hospital.attached(village(), clinic, other));
    }

    private Building room(TownsfolkEntity target) {
        return target.patientRecord.queue != null
                ? clinic
                : Hospital.buildingFor(village(), target.services.hospitalBed);
    }

    private boolean carried(Predicate<ItemStack> matches) {
        return WorkSupplies.count(folk.services.supplies, matches) > 0
                || folk.inventoryHas(matches);
    }

    @Override
    public boolean canUse() {
        if (--retry > 0) return false;
        retry = 40;
        if (!onCall()) return false;
        clinic = ProfessionBuildings.workplace(folk);
        if (clinic == null) return false;
        boolean physician = folk.getProfession() == Profession.PHYSICIAN;
        boolean partner = colleague(physician ? Profession.NURSE : Profession.PHYSICIAN);
        long now = level().getGameTime();
        for (TownsfolkEntity candidate :
                village().residents().stream()
                        .filter(this::ready)
                        .sorted(
                                Comparator.comparingInt(Hospital::severity)
                                        .reversed()
                                        .thenComparingLong(f -> f.patientRecord.waitingSince)
                                        .thenComparingDouble(folk::distanceToSqr))
                        .toList()) {
            var record = candidate.patientRecord;
            BlockPos bed = candidate.services.hospitalBed;
            Building assigned = room(candidate);
            if (bed != null
                    && (assigned != clinic
                            || !Hospital.validBed(level(), village(), bed)
                            || !candidate.blockPosition().closerThan(bed, 3))) continue;
            if (record.queue != null
                    && (!record.queue.equals(clinic.framePos)
                            || !clinic.contains(candidate.blockPosition()))) continue;
            if (record.queue == null && candidate.activeGoal(OutpatientGoal.class)) continue;
            if (bed == null
                    && record.queue == null
                    && !Hospital.urgent(candidate)
                    && !candidate.isSleeping()
                    && (candidate.getHomeBed() != null
                            || village().rentals.rents(candidate.getUUID()))) continue;
            rounds = Hospital.underObservation(candidate) && record.roundDue(now);
            if (!rounds
                    && !physician
                    && partner
                    && Hospital.stage(candidate) >= 2
                    && record.doctorFirst(now)) continue;

            prevention = !rounds && !Hospital.needsCare(candidate);
            examOnly = rounds || prevention || physician && partner && record.needsExam(now);
            medicineChest = null;
            initialRoute = null;
            if (!examOnly) {
                var ideal =
                        Pharmacy.indicated(
                                Hospital.condition(candidate), Hospital.stage(candidate));
                Predicate<ItemStack> preferred = s -> s.is(ideal);
                Predicate<ItemStack> alternative = s -> Pharmacy.suitable(candidate, s);
                wanted = preferred;
                if (!carried(preferred) && !locateMedicine(preferred)) {
                    wanted = alternative;
                    if (!carried(alternative) && !locateMedicine(alternative)) {
                        if (!physician || !record.needsExam(now)) {
                            folk.setWorkStatus(Text.t("text.townsfolk.services.no_supplies"));
                            continue;
                        }
                        examOnly = true;
                    }
                }
            }
            if (medicineChest == null && !atPatient(candidate, assigned)) {
                initialRoute =
                        NavigationTargets.interactionPath(
                                folk, candidate.blockPosition(), assigned, 2.8);
                if (initialRoute == null) continue;
            }
            mealChest = null;
            if (candidate.getHunger() < 60
                    && !prevention
                    && WorkSupplies.count(folk.services.supplies, VillageEconomy::meal) == 0) {
                for (BlockPos pos : clinic.containers) {
                    var food = StorageAccess.container(level(), pos);
                    if (food != null && WorkSupplies.count(food, VillageEconomy::meal) > 0) {
                        mealChest = pos;
                        if (medicineChest == null) initialRoute = null;
                        break;
                    }
                }
            }
            patient = candidate;
            return true;
        }
        return false;
    }

    private boolean locateMedicine(Predicate<ItemStack> matches) {
        for (BlockPos chest : clinic.containers) {
            var container = StorageAccess.container(level(), chest);
            if (container == null || WorkSupplies.count(container, matches) == 0) continue;
            boolean near = NavigationTargets.atInteraction(folk, chest, clinic, EatGoal.REACH);
            Path path =
                    near
                            ? null
                            : NavigationTargets.interactionPath(folk, chest, clinic, EatGoal.REACH);
            if (path != null || near) {
                medicineChest = chest;
                initialRoute = path;
                return true;
            }
        }
        return false;
    }

    private boolean atPatient(TownsfolkEntity target, Building building) {
        return folk.distanceToSqr(target) <= 9
                && (building == null || building.contains(folk.blockPosition()))
                && NavigationTargets.canInteract(folk, target.blockPosition());
    }

    @Override
    public boolean canContinueToUse() {
        return patient != null
                && onCall()
                && ticks < 900
                && ready(patient)
                && patient.getVillage() == village()
                && village().buildings.get(clinic.framePos.asLong()) == clinic
                && folk.getUUID().equals(patient.patientRecord.attendant)
                && (rounds
                        ? Hospital.underObservation(patient)
                        : prevention == !Hospital.needsCare(patient));
    }

    @Override
    public void start() {
        ticks = 0;
        tending = 0;
        if (patient == null || !patient.patientRecord.reserve(folk)) {
            patient = null;
            return;
        }
        if (folk.isSleeping()) folk.stopSleeping();
        SitGoal.standUp(folk);
        folk.setWorking(true);
        var key =
                patient.services.hospitalBed != null
                        ? "rounds"
                        : patient.patientRecord.queue != null ? "examine" : "visit";
        folk.setWorkStatus(Text.t("village.health." + key, patient.getFullName()));
        if (initialRoute != null) navigation().followInteraction(initialRoute, .75);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (!canContinueToUse()) {
            release();
            return;
        }
        TownsfolkEntity target = patient;
        ticks++;
        if (medicineChest != null) {
            if (NavigationTargets.atInteraction(folk, medicineChest, clinic, EatGoal.REACH)) {
                ItemStack dose = StorageAccess.take(level(), List.of(medicineChest), wanted, 1);
                if (dose.isEmpty()) {
                    release();
                    return;
                }
                ItemStack empties =
                        WorkSupplies.take(
                                folk.services.supplies,
                                stack ->
                                        stack.is(Items.GLASS_BOTTLE)
                                                || stack.is(Items.BOWL)
                                                || stack.is(Items.BUCKET),
                                64);
                WorkSupplies.keep(
                        folk, StorageAccess.put(level(), List.of(medicineChest), empties));
                WorkSupplies.keep(folk, dose);
                village().contentsChanged();
                medicineChest = null;
                navigation().stop();
            } else {
                approach(medicineChest, clinic, EatGoal.REACH);
                return;
            }
        }
        if (mealChest != null && ticks < 300) {
            if (NavigationTargets.atInteraction(folk, mealChest, clinic, EatGoal.REACH)) {
                WorkSupplies.keep(
                        folk,
                        StorageAccess.take(level(), List.of(mealChest), VillageEconomy::meal, 1));
                village().contentsChanged();
                mealChest = null;
                navigation().stop();
            } else {
                approach(mealChest, clinic, EatGoal.REACH);
                return;
            }
        }
        Building room = room(target);
        if (!atPatient(target, room)) {
            tending = 0;
            approach(target.blockPosition(), room, 2.8);
            return;
        }

        folk.setWorkStatus(
                Text.t(
                        rounds
                                ? "village.health.rounds"
                                : examOnly
                                        ? "village.health.examine"
                                        : "text.townsfolk.services.treating",
                        target.getFullName()));
        navigation().stop();
        lookAt(target.blockPosition());
        if (++tending < 60) return;
        if (!prevention && target.getHunger() < 60) feed(target);
        if (rounds) {
            target.patientRecord.awaitingRound = false;
            target.addHappiness(2);
            folk.addXp(3);
            release();
            return;
        }
        if (examOnly) {
            if (clinic.clinic.visit(folk, target, ItemStack.EMPTY)) folk.addXp(6);
            release();
            return;
        }
        ItemStack dose = WorkSupplies.take(folk.services.supplies, wanted, 1);
        if (dose.isEmpty()) dose = folk.takeFromInventory(wanted, 1);
        if (!dose.isEmpty()) {
            if (!Pharmacy.suitable(target, dose) || !clinic.clinic.visit(folk, target, dose)) {
                WorkSupplies.keep(folk, dose);
                release();
                return;
            }
            Pharmacy.administer(target, dose);
            WorkSupplies.keep(folk, Pharmacy.empty(dose));
            level().sendParticles(
                            ParticleTypes.HAPPY_VILLAGER,
                            target.getX(),
                            target.getY() + 1,
                            target.getZ(),
                            8,
                            .3,
                            .2,
                            .3,
                            0);
            folk.addXp(12);
        }
        release();
    }

    private void feed(TownsfolkEntity target) {
        ItemStack food = WorkSupplies.take(folk.services.supplies, VillageEconomy::meal, 1);
        if (food.isEmpty()) return;
        var properties = food.get(DataComponents.FOOD);
        target.patientRecord.meal(target, food);
        target.feed(properties == null ? 3 : properties.nutrition());
        clinic.clinic.fed(level());
    }

    private void approach(BlockPos target, Building room, double reach) {
        if (navigation().finishInteractionApproach() || ticks % 20 != 0) return;
        Path route = NavigationTargets.interactionPath(folk, target, room, reach);
        if (route != null) navigation().followInteraction(route, .75);
    }

    private RoadPathNavigation navigation() {
        return (RoadPathNavigation) folk.getNavigation();
    }

    private void release() {
        if (patient != null) patient.patientRecord.release(folk);
        patient = null;
    }

    @Override
    public void stop() {
        release();
        medicineChest = null;
        initialRoute = null;
        folk.setWorking(false);
        navigation().stop();
        retry = 40;
    }
}
