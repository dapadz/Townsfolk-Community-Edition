package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.block.SchoolDeskBlock;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.guard.GuardKit;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.health.Pharmacy;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.production.IndustryRecipes;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Translates staffing and equipment shortages into requests for municipal stores. Guard loadouts
 * depend on the assigned specialization.
 */
public final class MunicipalSupply {
    public static final List<EquipmentSlot> ARMOR_SLOTS =
            List.of(
                    EquipmentSlot.HEAD,
                    EquipmentSlot.CHEST,
                    EquipmentSlot.LEGS,
                    EquipmentSlot.FEET);
    public static final Predicate<ItemStack> AMMO =
            stack -> stack.is(Items.ARROW) || stack.is(Items.SPECTRAL_ARROW);

    private MunicipalSupply() {}

    public static boolean serviceBuilding(BuildingType type) {
        return switch (type) {
            case GUARD_KITCHEN,
                    TOWN_HALL,
                    BARRACKS,
                    ARMOURY,
                    SCHOOL,
                    HOSPITAL,
                    JAIL,
                    FIRE_STATION ->
                    true;
            default -> false;
        };
    }

    private static List<TownsfolkEntity> guards(Village village, Building armory) {
        return village.residents().stream()
                .filter(
                        folk ->
                                (folk.getProfession() == Profession.GUARD
                                                || folk.getProfession() == Profession.JAILER)
                                        && village.nearest(
                                                        BuildingType.ARMOURY, folk.blockPosition())
                                                == armory)
                .toList();
    }

    public static boolean weapon(ItemStack stack) {
        return GuardKit.isWeapon(stack) && !IndustryRecipes.worn(stack);
    }

    public static boolean wantedByGuard(Village village, ItemStack sample) {
        return village.buildingsOf(BuildingType.ARMOURY).stream()
                .anyMatch(
                        armory -> {
                            List<TownsfolkEntity> personnel = guards(village, armory);
                            return requestedGear(personnel, sample) > 0;
                        });
    }

    private static int requestedGear(List<TownsfolkEntity> personnel, ItemStack sample) {
        if (personnel.isEmpty()) return 0;
        if (AMMO.test(sample)) {
            return personnel.stream()
                    .filter(GuardKit::archer)
                    .mapToInt(
                            f ->
                                    Math.max(
                                            0,
                                            GuardKit.quiver(f)
                                                    - WorkSupplies.count(f.inventory, AMMO)))
                    .sum();
        }
        if (weapon(sample) || sample.is(Items.SHIELD) && !IndustryRecipes.worn(sample)) {
            return (int)
                    personnel.stream().filter(folk -> GuardKit.needsDelivery(folk, sample)).count();
        }
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            if (GuardKit.isArmourFor(sample, slot) && !IndustryRecipes.worn(sample)) {
                return (int)
                        personnel.stream()
                                .filter(
                                        folk ->
                                                folk.getItemBySlot(slot).isEmpty()
                                                        || IndustryRecipes.worn(
                                                                folk.getItemBySlot(slot)))
                                .count();
            }
        }
        return 0;
    }

    private static Predicate<ItemStack> gearGroup(ItemStack sample) {
        if (AMMO.test(sample)) return AMMO;
        if (sample.is(Items.SHIELD) || sample.is(ModItems.SPEAR.get()))
            return stack -> stack.is(sample.getItem()) && !IndustryRecipes.worn(stack);
        if (GuardKit.bow(sample))
            return stack -> GuardKit.bow(stack) && !IndustryRecipes.worn(stack);
        if (GuardKit.sword(sample))
            return stack -> GuardKit.sword(stack) && !IndustryRecipes.worn(stack);
        if (weapon(sample)) return stack -> stack.is(sample.getItem()) && weapon(stack);
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            if (GuardKit.isArmourFor(sample, slot))
                return stack -> GuardKit.isArmourFor(stack, slot) && !IndustryRecipes.worn(stack);
        }
        return stack -> false;
    }

    public static List<Building> destinations(Village village) {
        List<Building> buildings = new ArrayList<>();
        village.buildings.values().stream()
                .filter(b -> serviceBuilding(b.type) && !b.containers.isEmpty())
                .forEach(buildings::add);
        return buildings;
    }

    public static int missing(
            ServerLevel level, Village village, Building destination, ItemStack sample) {
        if (village.buildings.get(destination.framePos.asLong()) != destination) return 0;
        int target;
        Predicate<ItemStack> group;
        int staff = staff(village, destination);
        if (destination.type == BuildingType.ARMOURY) {
            target = requestedGear(guards(village, destination), sample);
            group = gearGroup(sample);
        } else if (destination.type == BuildingType.GUARD_KITCHEN) {
            int diners =
                    (int)
                            village.residents().stream()
                                    .filter(
                                            folk ->
                                                    folk.getProfession() == Profession.GUARD
                                                            && village.nearest(
                                                                            BuildingType
                                                                                    .GUARD_KITCHEN,
                                                                            folk.blockPosition())
                                                                    == destination)
                                    .count();
            if (diners == 0) return 0;
            if (staff > 0 && kitchenIngredient(sample)) {
                target = Math.clamp(diners * 4, 8, 48);
                group = stack -> stack.is(sample.getItem());
            } else if (VillageEconomy.meal(sample)) {
                target = diners * 2;
                group = VillageEconomy::meal;
            } else return 0;
        } else if (destination.type == BuildingType.HOSPITAL
                && Hospital.apothecaryIngredient(sample)) {
            boolean staffed =
                    village.residents().stream()
                            .anyMatch(
                                    folk ->
                                            folk.getProfession() == Profession.APOTHECARY
                                                    && assignedTo(village, destination, folk));
            if (!staffed) return 0;
            target = Math.max(4, destination.beds.size() * 2);
            group = Pharmacy.ingredientGroup(sample);
        } else if (VillageEconomy.meal(sample)) {
            int patients =
                    destination.type == BuildingType.HOSPITAL
                            ? (int)
                                    destination.beds.stream()
                                            .filter(village.medicalBeds::containsKey)
                                            .count()
                            : 0;
            int prisoners =
                    destination.type == BuildingType.JAIL
                            ? (int)
                                    destination.beds.stream()
                                            .filter(village.cellOwners::containsKey)
                                            .count()
                            : 0;
            target = 4 * (staff + patients + prisoners);
            group = VillageEconomy::meal;
        } else if (destination.type == BuildingType.HOSPITAL
                && TownsfolkEntity.remedyValue(sample) >= 18) {
            target = staff > 0 ? Math.max(2, staff * 3) : 0;
            group = stack -> TownsfolkEntity.remedyValue(stack) >= 18;
        } else if (destination.type == BuildingType.SCHOOL
                && (sample.is(Items.BOOK) || sample.is(Items.PAPER) || schoolDesk(sample))) {
            target = staff * (sample.is(Items.PAPER) ? 4 : 1);
            group =
                    schoolDesk(sample)
                            ? MunicipalSupply::schoolDesk
                            : stack -> stack.is(sample.getItem());
        } else if (destination.type == BuildingType.FIRE_STATION && sample.is(Items.BUCKET)) {
            target = staff;
            group = stack -> stack.is(Items.BUCKET) || stack.is(Items.WATER_BUCKET);
        } else return 0;
        if (target <= 0) return 0;
        int stocked =
                Shops.chests(level, destination).stream()
                        .mapToInt(container -> WorkSupplies.count(container, group))
                        .sum();
        return Math.max(0, target - stocked);
    }

    private static boolean schoolDesk(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item
                && item.getBlock() instanceof SchoolDeskBlock;
    }

    private static boolean kitchenIngredient(ItemStack sample) {
        return com.eli.townsfolk.entity.TradeTables.isRawCookable(sample)
                || sample.is(Items.WHEAT)
                || sample.is(ModItems.FLOUR.get())
                || sample.is(Items.EGG);
    }

    private static int staff(Village village, Building destination) {
        return (int)
                village.residents().stream()
                        .filter(
                                folk ->
                                        VillagePayroll.service(folk.getProfession())
                                                && folk.getProfession().worksAt(destination.type)
                                                && assignedTo(village, destination, folk))
                        .count();
    }

    private static boolean assignedTo(Village village, Building building, TownsfolkEntity folk) {
        var assignment = village.farms.get(folk.getUUID());
        return assignment != null
                ? assignment.building() == building.framePos.asLong()
                : village.nearest(building.type, folk.blockPosition()) == building;
    }
}
