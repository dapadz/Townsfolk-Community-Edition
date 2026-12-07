package com.eli.townsfolk.village;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Locates public stores and maintains separate snapshots of warehouse and shop inventory. */
final class VillageStorage {
    private final Village village;

    VillageStorage(Village village) {
        this.village = village;
    }

    private List<BlockPos> storageCache;
    private List<ItemStack> stockSnapshot;
    private long stockAt = Long.MIN_VALUE;
    private List<ItemStack> shelfSnapshot;
    private long shelfAt;

    /** Rebuild storage locations on the next query, preserving the short-lived shop snapshot. */
    void invalidateLocations() {
        storageCache = null;
        stockSnapshot = null;
    }

    /** A point edit may also change the set of shop shelves. */
    void pointsChanged() {
        invalidateLocations();
        shelfSnapshot = null;
    }

    void invalidateStock() {
        stockSnapshot = null;
    }

    List<BlockPos> storageContainers() {
        if (this.storageCache != null) {
            return this.storageCache;
        }

        var positions = new ArrayList<BlockPos>();

        for (Building building : village.buildings.values()) {
            if (building.type == BuildingType.STORAGE) {
                positions.addAll(building.containers);
            }
        }

        if (positions.isEmpty()) {
            for (Building site : village.buildings.values()) {
                if (site.type == BuildingType.TOWN_HALL) {
                    positions.addAll(site.containers);
                }
            }
        }

        this.storageCache = positions.stream().distinct().toList();
        return this.storageCache;
    }

    @Nullable BlockPos nearestStorage(BlockPos pos) {
        BlockPos position = null;
        double bestDistance = Double.MAX_VALUE;

        for (BlockPos pos2 : this.storageContainers()) {
            double distanceSquared = pos2.distSqr(pos);
            if (distanceSquared < bestDistance) {
                bestDistance = distanceSquared;
                position = pos2;
            }
        }

        return position;
    }

    ItemStack deposit(ServerLevel level, ItemStack stack) {
        if (stack.isEmpty()) {
            return stack;
        }

        village.coinsChanged();

        return StorageAccess.put(level, this.storageContainers(), stack);
    }

    static ItemStack insert(Container container, ItemStack stack) {
        int containerSize = container.getContainerSize();

        for (int index = 0; index < containerSize && !stack.isEmpty(); index++) {
            ItemStack item = container.getItem(index);
            if (!item.isEmpty()
                    && ItemStack.isSameItemSameComponents(item, stack)
                    && item.getCount() < item.getMaxStackSize()) {
                int count = Math.min(stack.getCount(), item.getMaxStackSize() - item.getCount());
                item.grow(count);
                stack.shrink(count);
                container.setChanged();
            }
        }

        for (int index2 = 0; index2 < containerSize && !stack.isEmpty(); index2++) {
            if (container.getItem(index2).isEmpty() && container.canPlaceItem(index2, stack)) {
                int quantity = Math.min(stack.getMaxStackSize(), container.getMaxStackSize());
                ItemStack currentStack = stack.split(Math.min(quantity, stack.getCount()));
                container.setItem(index2, currentStack);
                container.setChanged();
            }
        }

        return stack;
    }

    /** Avoid rescanning every container for each work goal during a tick. */
    private List<ItemStack> stock(ServerLevel level) {
        long stockAt = level.getGameTime();
        if (this.stockSnapshot != null && Math.abs(stockAt - this.stockAt) < 30L) {
            return this.stockSnapshot;
        }

        var stockSnapshot = new ArrayList<ItemStack>();

        for (Container container : containersAt(level, this.storageContainers())) {
            for (int index = 0; index < container.getContainerSize(); index++) {
                ItemStack item = container.getItem(index);
                if (!item.isEmpty()) {
                    stockSnapshot.add(item);
                }
            }
        }

        this.stockSnapshot = stockSnapshot;
        this.stockAt = stockAt;
        return stockSnapshot;
    }

    static List<Container> containersAt(ServerLevel level, Collection<BlockPos> posList) {
        List<Container> result = new ArrayList<>();
        for (BlockPos p : StorageAccess.positions(level, posList)) {
            Container c = StorageAccess.container(level, p);
            if (c != null) result.add(c);
        }
        return result;
    }

    private List<ItemStack> shelves(ServerLevel level) {
        long shelfAt = level.getGameTime();
        if (this.shelfSnapshot != null && Math.abs(shelfAt - this.shelfAt) < 30L) {
            return this.shelfSnapshot;
        }

        var shelfSnapshot = new ArrayList<ItemStack>();

        for (Building building : village.buildings.values()) {
            if (Shops.isShopType(building.type) && !building.containers.isEmpty()) {
                for (Container container : Shops.chests(level, building)) {
                    for (int index = 0; index < container.getContainerSize(); index++) {
                        ItemStack item = container.getItem(index);
                        if (!item.isEmpty() && ModComponents.isMarked(item)) {
                            shelfSnapshot.add(item);
                        }
                    }
                }
            }
        }

        this.shelfSnapshot = shelfSnapshot;
        this.shelfAt = shelfAt;
        return shelfSnapshot;
    }

    int countForSale(ServerLevel level, Predicate<ItemStack> matches) {
        return this.countInStorage(level, matches) + Shops.countForSale(level, village, matches);
    }

    int countInStorage(ServerLevel level, Predicate<ItemStack> matches) {
        int total = 0;

        for (ItemStack stack : this.stock(level)) {
            if (matches.test(stack)) {
                total += stack.getCount();
            }
        }

        return total;
    }

    Map<Item, Integer> countItems(ServerLevel level, Set<Item> items) {
        HashMap<Item, Integer> map = new HashMap<>();

        for (ItemStack stack : this.shelves(level)) {
            if (items.contains(stack.getItem())) {
                map.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }

        for (ItemStack currentStack : this.stock(level)) {
            if (items.contains(currentStack.getItem())) {
                map.merge(currentStack.getItem(), currentStack.getCount(), Integer::sum);
            }
        }

        return map;
    }

    int[] countEach(ServerLevel level, List<Predicate<ItemStack>> matchesList) {
        int[] counts = new int[matchesList.size()];

        for (ItemStack stack : this.shelves(level)) {
            for (int index = 0; index < counts.length; index++) {
                if (matchesList.get(index).test(stack)) {
                    counts[index] += stack.getCount();
                }
            }
        }

        for (ItemStack currentStack : this.stock(level)) {
            for (int index2 = 0; index2 < counts.length; index2++) {
                if (matchesList.get(index2).test(currentStack)) {
                    counts[index2] += currentStack.getCount();
                }
            }
        }

        return counts;
    }

    ItemStack takeFromBuilding(
            ServerLevel level,
            @Nullable Building building,
            Predicate<ItemStack> matches,
            int count) {
        if (building == null) {
            return ItemStack.EMPTY;
        }

        village.coinsChanged();
        ItemStack stack = ItemStack.EMPTY;

        for (BlockPos pos : building.containers) {
            Container container = StorageAccess.container(level, pos);
            if (container != null) {
                for (int index = 0; index < container.getContainerSize(); index++) {
                    ItemStack item = container.getItem(index);
                    if (!item.isEmpty()
                            && matches.test(item)
                            && (stack.isEmpty()
                                    || ItemStack.isSameItemSameComponents(stack, item))) {
                        int amount = count - stack.getCount();
                        if (amount <= 0) {
                            return stack;
                        }

                        ItemStack currentStack = item.split(Math.min(amount, item.getCount()));
                        if (stack.isEmpty()) {
                            stack = currentStack;
                        } else {
                            stack.grow(currentStack.getCount());
                        }

                        container.setChanged();
                        if (stack.getCount() >= count) {
                            return stack;
                        }
                    }
                }
            }
        }

        return stack;
    }

    ItemStack takeFromStorage(ServerLevel level, Predicate<ItemStack> matches, int count) {
        village.coinsChanged();
        return StorageAccess.take(level, this.storageContainers(), matches, count);
    }

    ItemStack peekBuilding(
            ServerLevel level, @Nullable Building building, Predicate<ItemStack> matches) {
        if (building == null) {
            return ItemStack.EMPTY;
        }

        for (BlockPos pos : building.containers) {
            Container container = StorageAccess.container(level, pos);
            if (container != null) {
                for (int index = 0; index < container.getContainerSize(); index++) {
                    ItemStack item = container.getItem(index);
                    if (!item.isEmpty() && matches.test(item)) {
                        return item.copyWithCount(1);
                    }
                }
            }
        }

        return ItemStack.EMPTY;
    }

    ItemStack depositToBuilding(ServerLevel level, @Nullable Building building, ItemStack stack) {
        if (building != null && !stack.isEmpty()) {
            for (BlockPos pos : building.containers) {
                Container container = StorageAccess.container(level, pos);
                if (container != null) {
                    stack = insert(container, stack);
                    if (stack.isEmpty()) {
                        break;
                    }
                }
            }

            return stack;
        } else {
            return stack;
        }
    }

    ItemStack peekStorage(ServerLevel level, Predicate<ItemStack> matches) {
        for (BlockPos pos : this.storageContainers()) {
            Container container = StorageAccess.container(level, pos);
            if (container != null) {
                for (int index = 0; index < container.getContainerSize(); index++) {
                    ItemStack item = container.getItem(index);
                    if (!item.isEmpty() && matches.test(item)) {
                        return item.copyWithCount(1);
                    }
                }
            }
        }

        return ItemStack.EMPTY;
    }
}
