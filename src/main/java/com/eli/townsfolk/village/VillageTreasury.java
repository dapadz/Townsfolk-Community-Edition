package com.eli.townsfolk.village;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.village.book.BookAccounts;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Tracks liquid funds and marked emeralds, settles withdrawals and posts ledger entries. */
final class VillageTreasury {
    private final Village village;

    VillageTreasury(Village village) {
        this.village = village;
    }

    private static final int CASH_FLOAT = 800;
    private static final int AUTO_DEPOSIT_THRESHOLD = 1600;
    private int coinCache;
    private long coinCacheAt;
    private boolean coinCacheValid;

    void invalidate() {
        coinCacheValid = false;
    }

    /** Persist the last complete balance so a partially loaded village retains its estimate. */
    void saveBalance(CompoundTag tag) {
        tag.putInt("LastCoinCount", coinCache);
    }

    void loadBalance(CompoundTag tag) {
        coinCache = Math.clamp(tag.getInt("LastCoinCount"), 0, Integer.MAX_VALUE / 100);
        invalidate();
    }

    /** Unloaded chests may hide coins. Only a full scan may reduce the stored estimate. */
    int wealth(ServerLevel level) {
        long now = level.getGameTime();
        if (!this.coinCacheValid || Math.abs(now - coinCacheAt) >= 40L) {
            coinCacheAt = now;
            this.coinCacheValid = true;
            int loadedCoins = countCoins(level);
            if (this.allCoinChunksLoaded(level) || loadedCoins > coinCache) {
                coinCache = loadedCoins;
            }
        }

        return village.coffers + this.coinCache * 100;
    }

    private boolean allCoinChunksLoaded(ServerLevel level) {
        for (BlockPos pos : village.storageContainers()) {
            if (!level.isLoaded(pos)) {
                return false;
            }
        }

        for (BlockPos position : village.treasuryContainers()) {
            if (!level.isLoaded(position)) {
                return false;
            }
        }

        return true;
    }

    /**
     * Never combine a home or church chest with public funds, including double chests crossing a
     * zone boundary.
     */
    private List<BlockPos> publicCoinPositions(ServerLevel level, Collection<BlockPos> positions) {
        if (positions.isEmpty()) return List.of();
        var protectedChests = new HashSet<BlockPos>();
        for (Building building : village.buildings.values()) {
            if (Village.isFamilyHome(building.type) || building.type == BuildingType.CHURCH) {
                for (BlockPos pos : building.containers)
                    protectedChests.add(StorageAccess.canonical(level, pos));
            }
            for (BlockPos pos : building.domesticContainers)
                protectedChests.add(StorageAccess.canonical(level, pos));
        }
        return StorageAccess.positions(level, positions).stream()
                .filter(pos -> !protectedChests.contains(pos))
                .toList();
    }

    /**
     * Loaded, canonical public chests. A home or church takes precedence over overlapping zones.
     */
    List<BlockPos> publicVaults(ServerLevel level) {
        var positions = new HashSet<>(village.storageContainers());
        positions.addAll(village.treasuryContainers());
        return publicCoinPositions(level, positions);
    }

    private int countCoins(ServerLevel level) {
        int total = 0;
        for (Container container : Village.containersAt(level, publicVaults(level))) {
            for (int index = 0; index < container.getContainerSize(); index++) {
                ItemStack item = container.getItem(index);
                if (item.is(Items.EMERALD) && ModComponents.isMarked(item)) {
                    total += item.getCount();
                }
            }
        }

        return total;
    }

    int withdraw(ServerLevel level, int count) {
        return withdraw(level, count, BookAccounts.Flow.OUT, true);
    }

    int withdraw(ServerLevel level, int count, BookAccounts.Flow flow, boolean allowPartial) {
        if (count <= 0) {
            return 0;
        }

        while (village.coffers < count) {
            int quantity = Math.max(1, (count - village.coffers + 100 - 1) / 100);
            ItemStack currentStack = this.takeFromTreasury(level, quantity);
            if (currentStack.isEmpty()) {
                currentStack =
                        StorageAccess.take(
                                level,
                                publicCoinPositions(level, village.storageContainers()),
                                stack -> stack.is(Items.EMERALD) && ModComponents.isMarked(stack),
                                quantity);
            }

            if (currentStack.isEmpty()) {
                break;
            }

            village.coffers += currentStack.getCount() * 100;
            // The last full count may also include vaults outside simulation distance.
            this.coinCache = Math.max(0, this.coinCache - currentStack.getCount());
            this.coinCacheValid = false;
        }

        int paid = Math.max(0, Math.min(village.coffers, count));
        // Public purchases settle in full, without reporting a partial payment and its refund.
        if (!allowPartial && paid < count) {
            if (paid > AUTO_DEPOSIT_THRESHOLD) this.bank(level);
            return 0;
        }
        village.coffers -= paid;
        village.economy.book.post(level, flow, paid);
        return paid;
    }

    void receiveFine(ServerLevel level, int amount) {
        earn(level, amount, BookAccounts.Flow.FINE);
    }

    void receiveRestitution(ServerLevel level, int amount) {
        earn(level, amount, BookAccounts.Flow.RESTITUTION);
    }

    void earn(ServerLevel level, int count) {
        earn(level, count, BookAccounts.Flow.OTHER);
    }

    void earn(ServerLevel level, int count, BookAccounts.Flow flow) {
        if (count > 0) {
            village.economy.book.post(level, flow, count);
            village.coffers += count;
            if (village.coffers > AUTO_DEPOSIT_THRESHOLD) {
                this.bank(level);
            }
        }
    }

    /** Convert the surplus into marked emeralds, retaining cash for small expenses. */
    void bank(ServerLevel level) {
        if (village.coffers > 900) {
            int amount = (village.coffers - CASH_FLOAT) / 100;
            if (amount > 0) {
                amount = Math.min(amount, 256);
                ItemStack stack = new ItemStack(Items.EMERALD, amount);
                ModComponents.mark(stack);
                ItemStack currentStack = this.depositToTreasury(level, stack);
                int deposited = amount - currentStack.getCount();
                village.coffers -= deposited * 100;
            }
        }
    }

    private ItemStack takeFromTreasury(ServerLevel level, int count) {
        village.coinsChanged();

        for (BlockPos pos : publicCoinPositions(level, village.treasuryContainers())) {
            Container container = StorageAccess.container(level, pos);
            if (container != null) {
                for (int index = 0; index < container.getContainerSize(); index++) {
                    ItemStack item = container.getItem(index);
                    if (item.is(Items.EMERALD) && ModComponents.isMarked(item)) {
                        ItemStack stack = item.split(Math.min(count, item.getCount()));
                        if (item.isEmpty()) {
                            container.setItem(index, ItemStack.EMPTY);
                        }

                        container.setChanged();
                        return stack;
                    }
                }
            }
        }

        return ItemStack.EMPTY;
    }

    ItemStack depositToTreasury(ServerLevel level, ItemStack stack) {
        village.coinsChanged();

        for (BlockPos pos : publicCoinPositions(level, village.treasuryContainers())) {
            Container container = StorageAccess.container(level, pos);
            if (container != null) {
                stack = Village.insert(container, stack);
                if (stack.isEmpty()) {
                    break;
                }
            }
        }

        return stack;
    }
}
