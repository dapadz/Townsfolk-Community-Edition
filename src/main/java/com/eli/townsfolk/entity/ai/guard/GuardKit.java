package com.eli.townsfolk.entity.ai.guard;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.economy.MunicipalSupply;
import com.eli.townsfolk.village.production.IndustryRecipes;
import com.eli.townsfolk.village.security.WatchOrders.Role;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/** Shared equipment, resupply and hand selection rules for guards and jailers. */
public final class GuardKit {
    private GuardKit() {}

    public static Role role(TownsfolkEntity guard) {
        return guard.getVillage() == null
                ? Role.GENERAL
                : guard.getVillage().watch.orders(guard.getUUID()).role();
    }

    public static boolean bow(ItemStack stack) {
        return stack.is(Items.BOW) || stack.is(Items.CROSSBOW);
    }

    public static boolean sword(ItemStack stack) {
        return !stack.is(ModItems.SPEAR.get())
                && (stack.is(ItemTags.SWORDS) || stack.getItem() instanceof SwordItem);
    }

    public static boolean primary(Role role, ItemStack stack) {
        return switch (role) {
            case ARCHER -> bow(stack);
            case SPEAR, RIDER -> stack.is(ModItems.SPEAR.get());
            case SWORD, HANDLER -> sword(stack);
            case GENERAL -> isWeapon(stack) && (!isRanged(stack) || bow(stack));
        };
    }

    private static boolean rangedKit(Role role, ItemStack main) {
        return role == Role.ARCHER || role == Role.GENERAL && bow(main);
    }

    /** Supply checks and actual equipment changes must agree while the two hands are reversed. */
    private static boolean preferSpare(Role role, ItemStack main, ItemStack spare) {
        if (main.isEmpty()) return sword(spare) || bow(spare);
        if (role == Role.ARCHER || role == Role.GENERAL) return bow(spare) && sword(main);
        return sword(spare) && bow(main);
    }

    public static void prepareForSupply(TownsfolkEntity guard) {
        ItemStack spare = guard.getOffhandItem();
        if (preferSpare(role(guard), guard.getMainHandItem(), spare)) ready(guard, bow(spare));
    }

    public static boolean secondary(TownsfolkEntity guard, ItemStack stack) {
        if (guard.getProfession() != Profession.GUARD) return false;
        ItemStack main = guard.getMainHandItem();
        return rangedKit(role(guard), main) ? !sword(main) && sword(stack) : stack.is(Items.SHIELD);
    }

    /**
     * Generalists can use any weapon on hand. Only the missing class is ordered for a specialist.
     */
    public static boolean needsDelivery(TownsfolkEntity guard, ItemStack sample) {
        ItemStack main = guard.getMainHandItem(), spare = guard.getOffhandItem();
        Role role = role(guard);
        if (preferSpare(role, main, spare)) {
            ItemStack temp = main;
            main = spare;
            spare = temp;
        }
        if (primary(role, sample) && (!primary(role, main) || IndustryRecipes.worn(main))) {
            // Generalists may take any stocked weapon, but should not order a whole set of
            // alternatives.
            return role != Role.GENERAL || sword(sample);
        }
        if (guard.getProfession() != Profession.GUARD) return false;
        if (rangedKit(role, main))
            return sword(sample) && (!sword(spare) || IndustryRecipes.worn(spare)) && !sword(main);
        return sample.is(Items.SHIELD) && (!spare.is(Items.SHIELD) || IndustryRecipes.worn(spare));
    }

    public static boolean archer(TownsfolkEntity guard) {
        Role role = role(guard);
        return role == Role.ARCHER
                || role == Role.GENERAL
                        && (bow(guard.getMainHandItem()) || bow(guard.getOffhandItem()));
    }

    public static int quiver(TownsfolkEntity guard) {
        return role(guard) == Role.ARCHER ? 48 : 32;
    }

    public static boolean canShoot(TownsfolkEntity guard) {
        return (bow(guard.getMainHandItem()) || bow(guard.getOffhandItem()))
                && guard.inventoryHas(MunicipalSupply.AMMO);
    }

    public static boolean useBow(TownsfolkEntity guard, LivingEntity target) {
        if (!canShoot(guard)) return false;
        if (target instanceof Creeper) return true;
        if (!sword(guard.getOffhandItem()) && !sword(guard.getMainHandItem())) return true;
        if (!archer(guard)) return false;
        // Hysteresis prevents hand switching every tick when an enemy hovers at the threshold.
        return guard.distanceToSqr(target) > (bow(guard.getMainHandItem()) ? 9 : 25);
    }

    /** Swap the real items. No cached copy can duplicate or restore a broken weapon. */
    public static void ready(TownsfolkEntity guard, boolean ranged) {
        ItemStack hand = guard.getMainHandItem(), spare = guard.getOffhandItem();
        if (ranged) {
            if (!bow(spare) || bow(hand)) return;
        } else if (!sword(spare) || !bow(hand) && !hand.isEmpty()) return;
        guard.stopUsingItem();
        guard.setItemSlot(EquipmentSlot.OFFHAND, hand);
        guard.setItemSlot(EquipmentSlot.MAINHAND, spare);
        guard.setDropChance(EquipmentSlot.OFFHAND, 0);
        guard.setDropChance(EquipmentSlot.MAINHAND, 0);
    }

    public static void wear(TownsfolkEntity guard, EquipmentSlot slot, int damage) {
        ItemStack item = guard.getItemBySlot(slot);
        if (item.isDamageableItem()) item.hurtAndBreak(damage, guard, slot);
    }

    public static boolean isWeapon(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        } else if (stack.is(ModItems.SPEAR.get())) {
            return true;
        } else if (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES)) {
            return true;
        } else {
            return !(stack.getItem() instanceof SwordItem)
                            && !(stack.getItem() instanceof AxeItem)
                            && !(stack.getItem() instanceof TridentItem)
                            && !(stack.getItem() instanceof ProjectileWeaponItem)
                    ? attackDamage(stack) > 0.5
                    : true;
        }
    }

    public static boolean isRanged(ItemStack stack) {
        return !stack.isEmpty()
                && (stack.getItem() instanceof ProjectileWeaponItem
                        || stack.is(Items.BOW)
                        || stack.is(Items.CROSSBOW));
    }

    public static double weaponScore(ItemStack stack) {
        if (stack.isEmpty()) {
            return -1.0;
        }

        double score = attackDamage(stack);
        if (isRanged(stack)) {
            score = Math.max(score, 6.0);
        }

        if (stack.is(ModItems.SPEAR.get())) {
            score += 1.5;
        }

        score += enchantWeight(stack);
        if (!(stack.getItem() instanceof SwordItem)
                && !isRanged(stack)
                && !stack.is(ItemTags.SWORDS)
                && !stack.is(ModItems.SPEAR.get())) {
            score--;
        }

        return score;
    }

    private static double attackDamage(ItemStack stack) {
        double[] score = {0.0};
        stack.forEachModifier(
                EquipmentSlot.MAINHAND,
                (holder, attributeModifier) -> {
                    if (holder == Attributes.ATTACK_DAMAGE) {
                        score[0] += additiveAmount(attributeModifier);
                    }
                });
        return score[0];
    }

    public static boolean isArmourFor(ItemStack stack, EquipmentSlot slot) {
        if (!stack.isEmpty() && slot.isArmor()) {
            if (stack.getItem() instanceof ArmorItem armorItem) {
                return armorItem.getEquipmentSlot() == slot;
            } else {
                return stack.is(
                        switch (slot) {
                            case HEAD -> ItemTags.HEAD_ARMOR;
                            case CHEST -> ItemTags.CHEST_ARMOR;
                            case LEGS -> ItemTags.LEG_ARMOR;
                            case FEET -> ItemTags.FOOT_ARMOR;
                            default -> ItemTags.HEAD_ARMOR;
                        });
            }
        } else {
            return false;
        }
    }

    public static double armourScore(ItemStack stack, EquipmentSlot slot) {
        if (stack.isEmpty()) {
            return -1.0;
        }

        double[] score = {0.0};
        stack.forEachModifier(
                slot,
                (holder, attributeModifier) -> {
                    if (holder == Attributes.ARMOR) {
                        score[0] += additiveAmount(attributeModifier);
                    } else if (holder == Attributes.ARMOR_TOUGHNESS) {
                        score[0] += additiveAmount(attributeModifier) * 0.6;
                    } else if (holder == Attributes.KNOCKBACK_RESISTANCE) {
                        score[0] += additiveAmount(attributeModifier) * 4.0;
                    }
                });
        if (score[0] <= 0.0 && stack.getItem() instanceof ArmorItem armorItem) {
            score[0] = armorItem.getDefense() + armorItem.getToughness() * 0.6;
        }

        return score[0] + enchantWeight(stack);
    }

    private static double additiveAmount(AttributeModifier attributeModifier) {
        return attributeModifier.operation() == Operation.ADD_VALUE
                ? attributeModifier.amount()
                : 0.0;
    }

    private static double enchantWeight(ItemStack stack) {
        ItemEnchantments enchantments = stack.getTagEnchantments();
        if (enchantments.isEmpty()) {
            return 0.0;
        }

        double score = 0.0;

        for (var holder : enchantments.keySet()) {
            int level = enchantments.getLevel(holder);
            if (holder.is(Enchantments.PROTECTION) || holder.is(Enchantments.SHARPNESS)) {
                score += level * 1.2;
            } else if (!holder.is(Enchantments.UNBREAKING) && !holder.is(Enchantments.MENDING)) {
                score += level * 0.6;
            } else {
                score += level * 0.2;
            }
        }

        return score;
    }

    public static boolean isUpgrade(double equipped, double candidate) {
        return candidate > equipped + 1.0;
    }

    public static Component describe(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> Text.t("text.townsfolk.guardkit.helmet.749440");
            case CHEST -> Text.t("text.townsfolk.guardkit.breastplate.7e7250");
            case LEGS -> Text.t("text.townsfolk.guardkit.leg_armour.3117d1");
            case FEET -> Text.t("text.townsfolk.guardkit.boots.bb6edd");
            default -> Text.t("text.townsfolk.guardkit.kit.b17eb1");
        };
    }
}
