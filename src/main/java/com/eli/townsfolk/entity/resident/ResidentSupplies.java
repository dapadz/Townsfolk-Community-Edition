package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Handles carried items, food purchases and transfers between the resident and workplace. */
public final class ResidentSupplies {
    private ResidentSupplies() {}

    public static ItemStack addToInventory(TownsfolkEntity folk, ItemStack stack) {
        return folk.inventory.addItem(stack);
    }

    public static boolean inventoryFull(TownsfolkEntity folk) {
        for (int index = 0; index < folk.inventory.getContainerSize(); index++) {
            if (folk.inventory.getItem(index).isEmpty()) {
                return false;
            }
        }

        return true;
    }

    public static int inventoryCount(TownsfolkEntity folk) {
        int total = 0;

        for (int index = 0; index < folk.inventory.getContainerSize(); index++) {
            total += folk.inventory.getItem(index).getCount();
        }

        return total;
    }

    public static boolean inventoryEmpty(TownsfolkEntity folk) {
        return folk.inventoryCount() == 0;
    }

    /** Extract matching items without merging stacks with different components. */
    public static ItemStack takeFromInventory(
            TownsfolkEntity folk, Predicate<ItemStack> matches, int count) {
        ItemStack stack = ItemStack.EMPTY;

        for (int index = 0;
                index < folk.inventory.getContainerSize()
                        && (stack.isEmpty() || stack.getCount() < count);
                index++) {
            ItemStack item = folk.inventory.getItem(index);
            if (!item.isEmpty() && matches.test(item)) {
                if (stack.isEmpty()) {
                    stack = item.split(Math.min(count, item.getCount()));
                } else if (ItemStack.isSameItemSameComponents(stack, item)) {
                    stack.grow(
                            item.split(Math.min(count - stack.getCount(), item.getCount()))
                                    .getCount());
                }

                if (item.isEmpty()) {
                    folk.inventory.setItem(index, ItemStack.EMPTY);
                }
            }
        }

        return stack;
    }

    public static boolean inventoryHas(TownsfolkEntity folk, Predicate<ItemStack> matches) {
        for (int index = 0; index < folk.inventory.getContainerSize(); index++) {
            ItemStack item = folk.inventory.getItem(index);
            if (!item.isEmpty() && matches.test(item)) {
                return true;
            }
        }

        return false;
    }

    public static int rationCount(TownsfolkEntity folk) {
        int total = 0;

        for (int index = 0; index < folk.inventory.getContainerSize(); index++) {
            ItemStack item = folk.inventory.getItem(index);
            if (!item.isEmpty() && TradeTables.isEdible(item)) {
                total += item.getCount();
            }
        }

        return total;
    }

    public static ItemStack buyMealAt(
            TownsfolkEntity folk, Village village, BlockPos chest, @Nullable Building shop) {
        if (!(folk.level() instanceof ServerLevel level) || folk.getVillage() != village)
            return ItemStack.EMPTY;
        if (shop != null) {
            return village.economy.buy(
                    folk,
                    chest,
                    shop,
                    VillageEconomy::meal,
                    1,
                    VillageEconomy.Purpose.MEAL,
                    EatGoal.REACH,
                    null);
        }
        if (!StorageAccess.publicFoodSource(village, folk, chest))
            return village.economy.importedMeal(level, folk, chest, EatGoal.REACH);
        if (!NavigationTargets.atInteraction(folk, chest, null, EatGoal.REACH))
            return ItemStack.EMPTY;
        ItemStack ration = StorageAccess.take(level, List.of(chest), VillageEconomy::meal, 1);
        if (!ration.isEmpty()) village.contentsChanged();
        return ration;
    }

    public static ItemStack buyAt(
            TownsfolkEntity folk,
            Village village,
            BlockPos chest,
            @Nullable Building shop,
            Predicate<ItemStack> item,
            int quantity,
            boolean personal,
            double reach) {
        if (shop == null || folk.getVillage() != village) return ItemStack.EMPTY;
        return village.economy.buy(
                folk,
                chest,
                shop,
                item,
                quantity,
                personal ? VillageEconomy.Purpose.PERSONAL : VillageEconomy.Purpose.WORK,
                reach,
                folk.inventory);
    }

    public static ItemStack buyFromStorage(
            TownsfolkEntity folk,
            Village village,
            Predicate<ItemStack> item,
            int quantity,
            boolean essential) {
        return buyForTrade(folk, village, item, quantity, essential);
    }

    public static ItemStack buyForTrade(
            TownsfolkEntity folk, Village village, Predicate<ItemStack> item, int quantity) {
        return buyForTrade(folk, village, item, quantity, false);
    }

    private static ItemStack buyForTrade(
            TownsfolkEntity folk,
            Village village,
            Predicate<ItemStack> item,
            int quantity,
            boolean essential) {
        ItemStack carried = takeFromInventory(folk, item, quantity);
        if (!carried.isEmpty()) return carried;
        if (folk.getVillage() != village) return ItemStack.EMPTY;
        FetchSupplyGoal.request(folk, item, quantity, essential);
        return ItemStack.EMPTY;
    }

    public static void refundTrade(TownsfolkEntity folk, Village village, ItemStack stack) {
        if (!stack.isEmpty() && folk.getVillage() == village) {
            ItemStack rest = folk.addToInventory(stack);
            if (!rest.isEmpty()) folk.spawnAtLocation(rest);
        }
    }

    public static boolean stocksWorkplace(TownsfolkEntity folk) {
        Profession role = folk.getProfession();
        return role.keepsShop() || role == Profession.GUARD_COOK || role == Profession.APOTHECARY;
    }

    public static boolean hasStockFor(TownsfolkEntity folk, Building building) {
        if (building == null
                || !folk.getProfession().worksAt(building.type)
                || !folk.stocksWorkplace()) return false;
        for (int amount : HouseholdStorage.offers(folk)) if (amount > 0) return true;
        return false;
    }

    public static boolean stockShop(TownsfolkEntity folk, Building building) {
        if (!(folk.level() instanceof ServerLevel level)
                || folk.getVillage() == null
                || !hasStockFor(folk, building)) return false;
        if (folk.getProfession().keepsShop()) {
            if (!Shops.isKeeperOf(folk.getVillage(), building, folk) || building.shopBusy)
                return false;
        } else {
            var job = folk.getVillage().farms.get(folk.getUUID());
            if (job == null || job.building() != building.framePos.asLong()) return false;
        }
        var containers =
                StorageAccess.positions(level, building.containers).stream()
                        .filter(pos -> NavigationTargets.atInteraction(folk, pos, null, 2.8))
                        .toList();
        if (containers.isEmpty()) return false;

        boolean changed = false;
        int[] amounts = HouseholdStorage.offers(folk);
        for (int slot = 0; slot < folk.inventory.getContainerSize(); slot++) {
            ItemStack stack = folk.inventory.getItem(slot);
            int offered = amounts[slot];
            if (offered <= 0) continue;
            ItemStack goods = ModComponents.mark(stack.copyWithCount(offered));
            ItemStack rest = StorageAccess.put(level, containers, goods);
            int stocked = offered - rest.getCount();
            if (stocked > 0) {
                stack.shrink(stocked);
                folk.inventory.setChanged();
                changed = true;
            }
        }
        if (changed) {
            folk.getVillage().contentsChanged();
        }
        return changed;
    }

    public static void dropInventory(TownsfolkEntity folk) {
        for (ItemStack stack : folk.inventory.removeAllItems()) {
            if (!stack.isEmpty()) {
                folk.spawnAtLocation(stack);
            }
        }
    }

    public static void dropIssuedKit(TownsfolkEntity folk) {
        if (!folk.level().isClientSide) {
            for (EquipmentSlot slot :
                    new EquipmentSlot[] {
                        EquipmentSlot.HEAD,
                        EquipmentSlot.CHEST,
                        EquipmentSlot.LEGS,
                        EquipmentSlot.FEET,
                        EquipmentSlot.MAINHAND,
                        EquipmentSlot.OFFHAND
                    }) {
                ItemStack itemBySlot = folk.getItemBySlot(slot);
                if (!itemBySlot.isEmpty()) {
                    folk.setItemSlot(slot, ItemStack.EMPTY);
                    folk.spawnAtLocation(itemBySlot);
                }
            }
        }
    }

    /** Inventory slots, tool and equipped items in the order expected by the client. */
    public static String snapshot(TownsfolkEntity folk) {
        StringBuilder buffer = new StringBuilder();

        for (int index = 0; index < folk.inventory.getContainerSize(); index++) {
            if (index > 0) {
                buffer.append(';');
            }

            append(buffer, folk.inventory.getItem(index));
        }

        buffer.append('|');
        append(buffer, folk.getTool());
        buffer.append(';');
        append(buffer, folk.getItemBySlot(EquipmentSlot.MAINHAND));

        for (EquipmentSlot slot :
                new EquipmentSlot[] {
                    EquipmentSlot.OFFHAND,
                    EquipmentSlot.HEAD,
                    EquipmentSlot.CHEST,
                    EquipmentSlot.LEGS,
                    EquipmentSlot.FEET
                }) {
            buffer.append(';');
            append(buffer, folk.getItemBySlot(slot));
        }

        return buffer.toString();
    }

    private static void append(StringBuilder buffer, ItemStack stack) {
        if (stack != null && !stack.isEmpty()) {
            buffer.append(BuiltInRegistries.ITEM.getKey(stack.getItem()))
                    .append('*')
                    .append(stack.getCount())
                    .append('*')
                    .append(ModComponents.isMarked(stack) ? 1 : 0);
        }
    }
}
