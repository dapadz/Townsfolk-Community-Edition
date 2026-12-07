package com.eli.townsfolk.village.security;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A single server-thread transaction. Preserve item components and previous customer quotes. */
final class ForgeStock {
    static final int IRON = 36;

    private record Part(Container source, int slot, ItemStack stack) {}

    private final List<Part> parts = new ArrayList<>();
    private final Village town;
    private final ServerLevel level;
    private final TownsfolkEntity smith;
    private final Building forge;

    ForgeStock(ServerLevel level, Village town, Building forge, TownsfolkEntity smith) {
        this.level = level;
        this.town = town;
        this.forge = forge;
        this.smith = smith;
    }

    static int price(ServerLevel level, Building forge) {
        int stock = Shops.count(level, forge, s -> s.is(Items.IRON_INGOT));
        return 600
                + VillageEconomy.price(new ItemStack(Items.IRON_INGOT), IRON, stock)
                + VillageEconomy.price(new ItemStack(Items.PUMPKIN), 1, 1);
    }

    boolean plan(int iron, boolean pumpkin) {
        parts.clear();
        if (pumpkin
                && !plan(smith.services.supplies, CityDefense::pumpkin, 1)
                && !plan(smith.inventory, CityDefense::pumpkin, 1)) {
            for (var pos : StorageAccess.positions(level, forge.containers)) {
                var chest = StorageAccess.container(level, pos);
                if (chest != null
                        && plan(
                                chest,
                                stack ->
                                        CityDefense.pumpkin(stack)
                                                && town.economy.unreserved(level, pos, stack) > 0,
                                1)) break;
            }
            if (parts.isEmpty()) return false;
        }
        for (var pos : StorageAccess.positions(level, forge.containers)) {
            var source = StorageAccess.container(level, pos);
            if (source == null) continue;
            var counted = new ArrayList<ItemStack>();
            for (int slot = 0; slot < source.getContainerSize(); slot++) {
                var stack = source.getItem(slot);
                if (!stack.is(Items.IRON_INGOT)) continue;
                int taken =
                        counted.stream()
                                .filter(s -> ItemStack.isSameItemSameComponents(s, stack))
                                .mapToInt(ItemStack::getCount)
                                .sum();
                int free = town.economy.unreserved(level, pos, stack) - taken;
                int amount = Math.min(iron, Math.min(stack.getCount(), free));
                if (amount <= 0) continue;
                var part = stack.copyWithCount(amount);
                parts.add(new Part(source, slot, part));
                counted.add(part);
                iron -= amount;
                if (iron == 0) return true;
            }
        }
        return false;
    }

    private boolean plan(Container source, Predicate<ItemStack> matches, int count) {
        for (int slot = 0; slot < source.getContainerSize(); slot++) {
            var stack = source.getItem(slot);
            if (!matches.test(stack) || stack.getCount() < count) continue;
            parts.add(new Part(source, slot, stack.copyWithCount(count)));
            return true;
        }
        return false;
    }

    /** Consume the exact quoted stacks only after payment succeeds. */
    void consume() {
        for (Part part : parts) {
            var consumed = part.source.removeItem(part.slot, part.stack.getCount());
            town.economy.useForWork(smith, consumed);
            part.source.setChanged();
        }
        town.contentsChanged();
    }
}
