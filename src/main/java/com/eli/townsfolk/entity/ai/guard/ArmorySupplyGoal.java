package com.eli.townsfolk.entity.ai.guard;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.work.RepairEquipmentGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.MunicipalSupply;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.production.IndustryRecipes;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** Collects guard equipment from the armory and returns replaced equipment to storage. */
public final class ArmorySupplyGoal extends TownsfolkGoal {
    private static final double REACH = 2.8;
    private Building armory;
    private BlockPos chest;
    private long retryAt;
    private int ticks;

    public ArmorySupplyGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (village() == null
                || phase() != Schedule.Activity.WORK
                || folk.isIll()
                || folk.isSleeping()
                || folk.isJailed()
                || folk.getTarget() != null
                || level().getGameTime() < retryAt) return false;
        retryAt = level().getGameTime() + 200;
        GuardKit.prepareForSupply(folk);
        armory = village().nearest(BuildingType.ARMOURY, folk.blockPosition());
        if (armory == null) return false;
        for (BlockPos candidate : StorageAccess.positions(level(), armory.containers)) {
            var container = StorageAccess.container(level(), candidate);
            if (container != null
                    && useful(container)
                    && NavigationTargets.reachable(folk, candidate, null)) {
                chest = candidate;
                return true;
            }
        }
        return false;
    }

    private boolean needs(EquipmentSlot slot) {
        ItemStack equipment = folk.getItemBySlot(slot);
        return equipment.isEmpty()
                || IndustryRecipes.worn(equipment)
                        && !RepairEquipmentGoal.canFindService(folk, equipment, true);
    }

    private boolean useful(Container container) {
        if (GuardKit.archer(folk)
                && WorkSupplies.count(folk.inventory, MunicipalSupply.AMMO) < 8
                && WorkSupplies.count(container, MunicipalSupply.AMMO) > 0
                && !folk.inventoryFull()) return true;
        if (best(container, EquipmentSlot.MAINHAND) >= 0
                || best(container, EquipmentSlot.OFFHAND) >= 0) return true;
        for (EquipmentSlot slot : MunicipalSupply.ARMOR_SLOTS)
            if (best(container, slot) >= 0) return true;
        return false;
    }

    private double score(ItemStack stack, EquipmentSlot slot) {
        if (stack.isEmpty() || IndustryRecipes.worn(stack)) return -1;
        if (slot == EquipmentSlot.MAINHAND) {
            if (!GuardKit.primary(GuardKit.role(folk), stack)) return -1;
            return GuardKit.weaponScore(stack);
        }
        if (slot == EquipmentSlot.OFFHAND)
            return GuardKit.secondary(folk, stack)
                    ? GuardKit.sword(stack) ? GuardKit.weaponScore(stack) : 1
                    : -1;
        return GuardKit.isArmourFor(stack, slot) ? GuardKit.armourScore(stack, slot) : -1;
    }

    /**
     * Prefer a repair over buying another copy. Compare like-for-like upgrades before issuing any
     * item.
     */
    private int best(Container container, EquipmentSlot slot) {
        ItemStack old = folk.getItemBySlot(slot);
        if (IndustryRecipes.worn(old) && !needs(slot)) return -1;
        double current = score(old, slot);
        int best = -1;
        double highest = current;
        for (int i = 0; i < container.getContainerSize(); i++) {
            var candidate = container.getItem(i);
            double next = score(candidate, slot);
            if (next > highest && (current < 0 || GuardKit.isUpgrade(current, next))) {
                best = i;
                highest = next;
            }
        }
        if (best >= 0
                && !old.isEmpty()
                && container.getItem(best).getCount() > 1
                && !WorkSupplies.room(container, old)) return -1;
        return best;
    }

    @Override
    public boolean canContinueToUse() {
        return chest != null
                && village() != null
                && folk.getTarget() == null
                && !folk.isSleeping()
                && !folk.isIll()
                && ticks < 900;
    }

    @Override
    public void start() {
        ticks = 0;
        resetStuck();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (chest == null || village() == null) return;
        ticks++;
        if (NavigationTargets.atInteraction(folk, chest, null, REACH)) {
            Container container = StorageAccess.container(level(), chest);
            if (container != null && village().buildings.get(armory.framePos.asLong()) == armory) {
                issue(container, EquipmentSlot.MAINHAND);
                issue(container, EquipmentSlot.OFFHAND);
                for (EquipmentSlot slot : MunicipalSupply.ARMOR_SLOTS) issue(container, slot);
                if (GuardKit.archer(folk)) {
                    int wanted =
                            GuardKit.quiver(folk)
                                    - WorkSupplies.count(folk.inventory, MunicipalSupply.AMMO);
                    if (wanted > 0) {
                        ItemStack arrows =
                                StorageAccess.take(
                                        level(), List.of(chest), MunicipalSupply.AMMO, wanted);
                        ItemStack rest = folk.addToInventory(arrows);
                        if (!rest.isEmpty()) Village.insert(container, rest);
                    }
                }
                village().contentsChanged();
            }
            chest = null;
        } else if (ticks % 20 == 1
                && (roadNavigation().isDone() || checkStuck(100))
                && !walkToInteraction(chest, null, REACH, .65)
                && !NavigationTargets.deferred(folk)) {
            chest = null;
        }
    }

    private void issue(Container container, EquipmentSlot slot) {
        int source = best(container, slot);
        if (source < 0) return;
        ItemStack old = folk.getItemBySlot(slot);
        ItemStack item = container.removeItem(source, 1);
        if (item.isEmpty()) return;
        if (!old.isEmpty()) {
            if (container.getItem(source).isEmpty()) container.setItem(source, old);
            else Village.insert(container, old);
        }
        container.setChanged();
        folk.setItemSlot(slot, item);
        folk.setDropChance(slot, 0);
    }

    @Override
    public void stop() {
        folk.getNavigation().stop();
        chest = null;
        armory = null;
    }
}
