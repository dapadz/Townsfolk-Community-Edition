package com.eli.townsfolk.village.family;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.farming.FarmPlots;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A home is never a sales counter. Only the producer carries its surplus back to work. */
public final class HouseholdStorage {
    private HouseholdStorage() {}

    public static final double REACH = 2.8;
    private static final int SHELF_TARGET = 16;

    /** Keep a second, bedside chest in a live-in workshop separate from production. */
    public static void partition(ServerLevel level, Building building) {
        var previous = List.copyOf(building.domesticContainers);
        building.domesticContainers.clear();
        if (BedUse.of(building.type) != BedUse.WORKER
                || !Shops.isShopType(building.type)
                || building.beds.isEmpty()) return;
        var chests = StorageAccess.positions(level, building.containers);
        if (chests.size() < 2) return;
        BlockPos privateChest =
                chests.stream()
                        .filter(
                                p ->
                                        previous.contains(p)
                                                || building.beds.stream()
                                                        .anyMatch(bed -> bed.distSqr(p) <= 9))
                        .min(
                                Comparator.<BlockPos, Boolean>comparing(p -> !previous.contains(p))
                                        .thenComparingDouble(
                                                p ->
                                                        building.beds.stream()
                                                                .mapToDouble(p::distSqr)
                                                                .min()
                                                                .orElseThrow()))
                        .orElse(null);
        if (privateChest == null) return;
        building.containers.removeIf(p -> StorageAccess.canonical(level, p).equals(privateChest));
        building.domesticContainers.add(privateChest);
    }

    public static List<BlockPos> chests(TownsfolkEntity folk) {
        Village village = folk.getVillage();
        if (village == null || !(folk.level() instanceof ServerLevel level)) return List.of();
        Building home = village.homeOf(folk.getUUID());
        if (home == null) return List.of();
        var personal = Village.isFamilyHome(home.type) ? home.containers : home.domesticContainers;
        if (personal.isEmpty()) return List.of();
        // Legacy emblems can have overlapping bounds. A public chest is never private.
        return StorageAccess.positions(level, personal).stream()
                .filter(
                        pos ->
                                village.buildingsAt(pos).stream()
                                        .noneMatch(
                                                b ->
                                                        b != home
                                                                && !Village.isFamilyHome(b.type)
                                                                && b.containers.stream()
                                                                        .anyMatch(
                                                                                p ->
                                                                                        StorageAccess
                                                                                                .canonical(
                                                                                                        level,
                                                                                                        p)
                                                                                                .equals(
                                                                                                        pos))))
                .toList();
    }

    public static boolean forRestock(ItemStack stack) {
        return stack.has(ModComponents.RESTOCK_OWNER.get());
    }

    /** The same allowance is used for planning, selecting a chest and transferring stacks. */
    private static int[] spare(TownsfolkEntity folk) {
        var role = folk.getProfession();
        int meals = role == Profession.CHEF || role == Profession.GUARD_COOK ? 0 : 3;
        // Even three separate meals and three kinds of seed leave two slots for a crop and its
        // seed.
        var savedSeeds = role == Profession.FARMER ? new HashSet<Item>() : null;
        var village = savedSeeds == null ? null : folk.getVillage();
        var job = village == null ? null : village.farms.get(folk.getUUID());
        Building farm = job == null ? null : village.buildings.get(job.building());
        int[] spare = new int[folk.inventory.getContainerSize()];
        for (int i = 0; i < spare.length; i++) {
            ItemStack stack = folk.inventory.getItem(i);
            if (stack.isEmpty() || forRestock(stack)) continue;
            int count = stack.getCount();
            if (savedSeeds != null
                    && savedSeeds.size() < 3
                    && (FarmGoods.fieldSeed(stack) || FarmPlots.seed(stack))
                    && savedSeeds.add(stack.getItem())) {
                int reserve = farm == null ? 0 : AgriculturalFields.reserve(farm, stack);
                count -=
                        Math.min(
                                Math.max(FarmGoods.fieldSeed(stack) ? 8 : 2, Math.min(16, reserve)),
                                count);
            }
            if (meals > 0 && VillageEconomy.meal(stack)) {
                int keep = Math.min(meals, count);
                count -= keep;
                meals -= keep;
            }
            spare[i] = count;
        }
        return spare;
    }

    public static int[] offers(TownsfolkEntity folk) {
        int[] amounts = spare(folk);
        for (int i = 0; i < amounts.length; i++) {
            if (!Shops.produces(folk.getProfession(), folk.inventory.getItem(i))) amounts[i] = 0;
        }
        return amounts;
    }

    private static ItemStack toStore(TownsfolkEntity folk, int slot, int count) {
        ItemStack stack = folk.inventory.getItem(slot);
        if (count <= 0
                || stack.isDamageableItem() && !Shops.isStock(folk.getProfession(), stack)
                || stack.is(Items.EMERALD)
                || stack.is(Items.ARROW)) return ItemStack.EMPTY;
        boolean product = folk.stocksWorkplace() && Shops.produces(folk.getProfession(), stack);
        // Paid inputs may still be needed to finish a recipe.
        if (!product && WorkSupplies.cost(stack) > 0 && !folk.inventoryFull())
            return ItemStack.EMPTY;
        ItemStack stored = stack.copyWithCount(count);
        if (product) stored.set(ModComponents.RESTOCK_OWNER.get(), folk.getUUID().toString());
        return stored;
    }

    public static boolean accepts(TownsfolkEntity folk, Container store) {
        int[] spare = spare(folk);
        for (int i = 0; i < spare.length; i++) {
            var sample = toStore(folk, i, Math.min(1, spare[i]));
            if (!sample.isEmpty() && WorkSupplies.room(store, sample)) return true;
        }
        return false;
    }

    public static boolean store(TownsfolkEntity folk, BlockPos chest) {
        Container store = accessed(folk, chest);
        if (store == null) return false;
        int[] spare = spare(folk);
        boolean changed = false;
        for (int i = 0; i < spare.length; i++) {
            var stack = toStore(folk, i, spare[i]);
            if (stack.isEmpty()) continue;
            int moved = spare[i] - Village.insert(store, stack).getCount();
            if (moved > 0) {
                folk.inventory.removeItem(i, moved);
                changed = true;
            }
        }
        if (changed) folk.getVillage().contentsChanged();
        return changed;
    }

    private static Container accessed(TownsfolkEntity folk, BlockPos chest) {
        if (!chests(folk).contains(chest)
                || !NavigationTargets.atInteraction(
                        folk, chest, folk.getVillage().homeOf(folk.getUUID()), REACH)) return null;
        return StorageAccess.container((ServerLevel) folk.level(), chest);
    }

    /** Probe or collect one batch. No item is removed until there is room in both inventories. */
    public static boolean restock(
            TownsfolkEntity folk, Building shop, BlockPos chest, boolean collect) {
        if (shop == null
                || shop.shopBusy
                || !folk.stocksWorkplace()
                || folk.getVillage() == null
                || !Shops.isKeeperOf(folk.getVillage(), shop, folk)) return false;
        var level = (ServerLevel) folk.level();
        Container store = collect ? accessed(folk, chest) : StorageAccess.container(level, chest);
        if (store == null) return false;
        for (int i = 0; i < store.getContainerSize(); i++) {
            ItemStack stack = store.getItem(i);
            if (!folk.getUUID().toString().equals(stack.get(ModComponents.RESTOCK_OWNER.get()))
                    || !Shops.produces(folk.getProfession(), stack)) continue;
            int need = SHELF_TARGET - Shops.count(level, shop, s -> s.is(stack.getItem()));
            if (need <= 0) continue;
            var batch = ModComponents.mark(stack.copyWithCount(Math.min(need, stack.getCount())));
            batch.remove(ModComponents.RESTOCK_OWNER.get());
            if (!WorkSupplies.room(folk.inventory, batch) || !Shops.hasRoom(level, shop, batch))
                continue;
            if (collect) {
                store.removeItem(i, batch.getCount());
                store.setChanged();
                Village.insert(folk.inventory, batch);
                folk.getVillage().contentsChanged();
            }
            return true;
        }
        return false;
    }
}
