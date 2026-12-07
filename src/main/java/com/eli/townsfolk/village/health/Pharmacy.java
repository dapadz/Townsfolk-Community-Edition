package com.eli.townsfolk.village.health;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.logistics.WorkSupplies.Input;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The apothecary and background shifts use the same formulas and actual ingredient costs. */
public final class Pharmacy {
    public record Formula(Item result, List<Input> inputs) {
        private Formula(Item output, Input... inputs) {
            this(output, List.of(inputs));
        }
    }

    private Pharmacy() {}

    private static class Recipes {
        static final Input FLOWER = new Input(s -> s.is(ItemTags.FLOWERS), 1);
        static final Input MUSHROOM = new Input(Hospital::mushroom, 1);
        static final Input BOTTLE = Input.of(Items.GLASS_BOTTLE, 1);
        static final Input STRING = Input.of(Items.STRING, 1);
        static final List<Formula> ALL =
                List.of(
                        new Formula(ModItems.HERBAL_REMEDY.get(), FLOWER, MUSHROOM, BOTTLE),
                        new Formula(ModItems.HERBAL_TEA.get(), FLOWER, BOTTLE),
                        new Formula(
                                ModItems.BANDAGE.get(),
                                new Input(s -> s.is(ItemTags.WOOL), 1),
                                STRING),
                        new Formula(
                                ModItems.FEVER_TONIC.get(),
                                FLOWER,
                                Input.of(Items.SUGAR, 1),
                                BOTTLE),
                        new Formula(
                                ModItems.HEALING_SALVE.get(),
                                FLOWER,
                                MUSHROOM,
                                Input.of(Items.WHEAT_SEEDS, 1)),
                        new Formula(ModItems.SPLINT.get(), Input.of(Items.STICK, 2), STRING),
                        new Formula(
                                ModItems.RECOVERY_BROTH.get(),
                                MUSHROOM,
                                Input.of(Items.CARROT, 1),
                                Input.of(Items.BOWL, 1)),
                        new Formula(
                                ModItems.POTENT_REMEDY.get(),
                                FLOWER,
                                MUSHROOM,
                                Input.of(Items.GLOWSTONE_DUST, 1),
                                BOTTLE));
    }

    public static List<Formula> recipes() {
        return Recipes.ALL;
    }

    /** Prefer the least stocked medicine within a bounded reserve. */
    public static List<Formula> orders(ServerLevel level, Building site) {
        int limit = Math.max(4, site.beds.size() * 2);
        if (Shops.chests(level, site).stream()
                        .mapToInt(c -> WorkSupplies.count(c, Hospital::medicine))
                        .sum()
                >= limit) return List.of();
        var orders = new ArrayList<>(recipes());
        var counts = new java.util.HashMap<Formula, Integer>();
        for (var order : orders)
            counts.put(
                    order,
                    Shops.chests(level, site).stream()
                            .mapToInt(c -> WorkSupplies.count(c, s -> s.is(order.result())))
                            .sum());
        orders.sort(Comparator.comparingInt(counts::get));
        return orders;
    }

    public static Predicate<ItemStack> ingredientGroup(ItemStack sample) {
        if (sample.is(ItemTags.FLOWERS)) return s -> s.is(ItemTags.FLOWERS);
        if (sample.is(ItemTags.WOOL)) return s -> s.is(ItemTags.WOOL);
        if (Hospital.mushroom(sample)) return Hospital::mushroom;
        return s -> s.is(sample.getItem());
    }

    public static Item indicated(Diagnosis diagnosis, int severity) {
        return switch (diagnosis) {
            case BRUISE -> ModItems.HEALING_SALVE.get();
            case FRACTURE -> ModItems.SPLINT.get();
            case WOUND -> ModItems.BANDAGE.get();
            case INFLAMMATION -> ModItems.POTENT_REMEDY.get();
            case FATIGUE, EXHAUSTION, FRAILTY -> ModItems.RECOVERY_BROTH.get();
            case FLU, HEATSTROKE ->
                    severity == 3 ? ModItems.POTENT_REMEDY.get() : ModItems.FEVER_TONIC.get();
            case COLD -> severity == 1 ? ModItems.HERBAL_TEA.get() : ModItems.HERBAL_REMEDY.get();
            default -> ModItems.HERBAL_REMEDY.get();
        };
    }

    public static boolean suitable(TownsfolkEntity patient, ItemStack stack) {
        if (!Hospital.medicine(stack)) return false;
        if (stack.is(ModItems.BANDAGE.get())
                || stack.is(ModItems.HEALING_SALVE.get())
                || stack.is(ModItems.SPLINT.get())) return Hospital.condition(patient).injury();
        return true;
    }

    public static int effect(TownsfolkEntity patient, ItemStack dose) {
        int base = TownsfolkEntity.remedyValue(dose);
        return dose.is(indicated(Hospital.condition(patient), Hospital.stage(patient)))
                        && !dose.is(ModItems.HERBAL_REMEDY.get())
                ? base + 10
                : base;
    }

    /**
     * A mild case can use personal medicine at home. Reserved shop and service goods remain
     * untouched.
     */
    public static void selfCare(TownsfolkEntity patient) {
        long now = patient.level().getGameTime();
        if (Hospital.stage(patient) != 1
                || Hospital.ward(patient) != null
                || !patient.isSleeping()
                || patient.patientRecord.requesting(now)
                || patient.isHungry()
                || patient.services.lastTreatment != Long.MIN_VALUE
                        && now - patient.services.lastTreatment < 1200) return;
        var ideal = indicated(Hospital.condition(patient), 1);
        ItemStack dose =
                patient.takeFromInventory(
                        s ->
                                !com.eli.townsfolk.component.ModComponents.isMarked(s)
                                        && (s.is(ideal) || s.is(ModItems.HERBAL_REMEDY.get())),
                        1);
        if (dose.isEmpty()) return;
        if (patient.patientRecord.diagnosis == Diagnosis.NONE) patient.patientRecord.sync(patient);
        patient.patientRecord.received(patient, dose);
        administer(patient, dose);
        ItemStack empties = empty(dose);
        if (!empties.isEmpty()) {
            var rest = patient.addToInventory(empties);
            if (!rest.isEmpty()) patient.spawnAtLocation(rest);
        }
    }

    /**
     * Existing food donations still use the daily visitor limit. Dressings can also treat pure
     * damage.
     */
    public static boolean aid(TownsfolkEntity patient, ItemStack item, java.util.UUID donor) {
        if (!Hospital.medicine(item))
            return patient.tend(
                    TownsfolkEntity.remedyValue(item), Calendar.day(patient.level()), donor);
        if (!suitable(patient, item)) return false;
        long now = patient.level().getGameTime();
        if (patient.patientRecord.diagnosis == Diagnosis.NONE) patient.patientRecord.sync(patient);
        boolean wound = Hospital.condition(patient).injury();
        if (patient.isIll()) {
            if (!patient.tend(effect(patient, item), Calendar.day(patient.level()), donor))
                return false;
        } else if (!wound
                || patient.services.lastTreatment != Long.MIN_VALUE
                        && now - patient.services.lastTreatment < 1200) return false;
        patient.patientRecord.received(patient, item);
        patient.services.lastTreatment = now;
        patient.services.treatedUntil = patient.level().getDayTime() + 24000;
        if (wound) patient.heal(6);
        Hospital.afterTreatment(patient);
        patient.patientRecord.sync(patient);
        return true;
    }

    public static void administer(TownsfolkEntity patient, ItemStack dose) {
        patient.services.lastTreatment = patient.level().getGameTime();
        patient.services.treatedUntil = patient.level().getDayTime() + 24000;
        patient.mend(effect(patient, dose));
        patient.heal(6);
        patient.patientRecord.reviewAfter(patient);
        Hospital.afterTreatment(patient);
        patient.patientRecord.sync(patient);
    }

    public static ItemStack empty(ItemStack dose) {
        if (dose.is(Items.MILK_BUCKET)) return new ItemStack(Items.BUCKET);
        if (dose.is(ModItems.RECOVERY_BROTH.get())) return new ItemStack(Items.BOWL);
        if (dose.is(Items.HONEY_BOTTLE)
                || dose.is(Items.POTION)
                || dose.is(ModItems.HERBAL_REMEDY.get())
                || dose.is(ModItems.HERBAL_TEA.get())
                || dose.is(ModItems.FEVER_TONIC.get())
                || dose.is(ModItems.POTENT_REMEDY.get())) return new ItemStack(Items.GLASS_BOTTLE);
        return ItemStack.EMPTY;
    }
}
