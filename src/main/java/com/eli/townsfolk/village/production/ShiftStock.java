package com.eli.townsfolk.village.production;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * Plan changes against real slots. No input, cost or return vessel is committed on a failed order.
 */
public final class ShiftStock {
    private static final class Slot {
        final Container store;
        final int index;
        final ItemStack original;
        ItemStack planned;

        Slot(Container store, int index) {
            this.store = store;
            this.index = index;
            original = store.getItem(index).copy();
            planned = original;
        }
    }

    private final List<Slot> inputs = new ArrayList<>(), outputs = new ArrayList<>();
    private final boolean publicStock;
    private final int privateSlots;

    public ShiftStock(List<Container> supplies, List<Container> stores, boolean publicStock) {
        this.publicStock = publicStock;
        var seen =
                java.util.Collections.newSetFromMap(
                        new java.util.IdentityHashMap<Container, Boolean>());
        for (var c : supplies)
            if (seen.add(c))
                for (int i = 0; i < c.getContainerSize(); i++) inputs.add(new Slot(c, i));
        privateSlots = inputs.size();
        for (var c : stores)
            if (seen.add(c))
                for (int i = 0; i < c.getContainerSize(); i++) {
                    var slot = new Slot(c, i);
                    outputs.add(slot);
                    inputs.add(slot);
                }
    }

    private boolean eligible(int i, ItemStack stack) {
        return !stack.isEmpty()
                && (i < privateSlots || publicStock || !ModComponents.isMarked(stack));
    }

    public boolean has(Predicate<ItemStack> matches) {
        return has(matches, 1);
    }

    public boolean has(Predicate<ItemStack> matches, int count) {
        for (int i = 0; i < inputs.size(); i++) {
            var stack = inputs.get(i).original;
            if (eligible(i, stack) && matches.test(stack)) {
                count -= stack.getCount();
                if (count <= 0) return true;
            }
        }
        return false;
    }

    public boolean tryMake(ShiftRecipes.Batch order) {
        if (order.inputs().isEmpty() || order.product().isEmpty() || outputs.isEmpty())
            return false;
        for (var slot : inputs) slot.planned = slot.original;
        long cost = 0;
        for (var input : order.inputs()) {
            int need = input.count();
            if (need <= 0) return false;
            for (int i = 0; i < inputs.size() && need > 0; i++) {
                Slot slot = inputs.get(i);
                if (!eligible(i, slot.planned) || !input.matches().test(slot.planned)) continue;
                if (slot.planned == slot.original) slot.planned = slot.original.copy();
                ItemStack used = slot.planned.split(need);
                need -= used.getCount();
                cost += WorkSupplies.cost(used);
            }
            if (need > 0) return false;
        }
        if (!place(WorkSupplies.withCost(order.product().copy(), cost))
                || !place(order.empties().copy())) return false;
        return commit(() -> true);
    }

    /**
     * A harvest has a physical input instead of a recipe. Change the crop or animal only after all
     * its drops were accepted, and restore the slots if the target has changed.
     */
    public boolean collect(List<ItemStack> drops, BooleanSupplier harvest) {
        if (outputs.isEmpty() || drops.stream().allMatch(ItemStack::isEmpty)) return false;
        for (var slot : inputs) slot.planned = slot.original;
        for (var drop : drops) if (!place(drop.copy())) return false;
        return commit(harvest);
    }

    private boolean commit(BooleanSupplier action) {
        // Some modded stores silently refuse or clamp a stack despite canPlaceItem.
        // Verify the actual slots before accepting the batch, including returned vessels.
        var changes = inputs.stream().filter(s -> s.original != s.planned).toList();
        for (var slot : changes)
            if (!ItemStack.matches(slot.store.getItem(slot.index), slot.original)) return false;
        int written = 0;
        boolean accepted = false;
        try {
            for (var slot : changes) {
                written++;
                slot.store.setItem(slot.index, slot.planned.copy());
                slot.store.setChanged();
            }
            for (var slot : changes)
                if (!ItemStack.matches(slot.store.getItem(slot.index), slot.planned)) return false;
            accepted = action.getAsBoolean();
            return accepted;
        } finally {
            if (!accepted)
                for (int i = written - 1; i >= 0; i--) {
                    var slot = changes.get(i);
                    slot.store.setItem(slot.index, slot.original.copy());
                    slot.store.setChanged();
                }
        }
    }

    private boolean place(ItemStack result) {
        if (result.isEmpty()) return true;
        ModComponents.mark(result);
        for (int pass = 0; pass < 2; pass++)
            for (var slot : outputs) {
                var stack = slot.planned;
                if (stack.isEmpty() != (pass == 1) || !slot.store.canPlaceItem(slot.index, result))
                    continue;
                if (!stack.isEmpty() && !ItemStack.isSameItemSameComponents(stack, result))
                    continue;
                int space =
                        Math.min(slot.store.getMaxStackSize(result), result.getMaxStackSize())
                                - stack.getCount();
                if (space <= 0) continue;
                int add = Math.min(space, result.getCount());
                slot.planned = result.copyWithCount(stack.getCount() + add);
                result.shrink(add);
                if (result.isEmpty()) return true;
            }
        return false;
    }
}
