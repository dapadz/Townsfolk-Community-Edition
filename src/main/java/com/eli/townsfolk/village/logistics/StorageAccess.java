package com.eli.townsfolk.village.logistics;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.pathfinder.Path;

/** All operations use loaded containers, canonical double-chest identities and physical access. */
public final class StorageAccess {
    private StorageAccess() {}

    public record Source(BlockPos chest, Building seller, boolean household) {
        public Source(BlockPos chest, Building seller) {
            this(chest, seller, false);
        }
    }

    public record Trip(Source source, Path route) {}

    private static final Map<TownsfolkEntity, Map<BlockPos, Long>> BLOCKED = new WeakHashMap<>();

    public static void blocked(TownsfolkEntity f, BlockPos p) {
        if (p != null)
            BLOCKED.computeIfAbsent(f, k -> new HashMap<>()).put(p, f.level().getGameTime() + 200);
    }

    public static BlockPos canonical(ServerLevel level, BlockPos p) {
        if (!LoadedChunks.contains(level, p)) return p;
        var state = level.getBlockState(p);
        if (state.getBlock() instanceof ChestBlock
                && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos other = p.relative(ChestBlock.getConnectedDirection(state));
            if (!LoadedChunks.contains(level, other)) return p;
            return p.asLong() < other.asLong() ? p : other;
        }
        return p;
    }

    public static Container container(ServerLevel level, BlockPos p) {
        if (!LoadedChunks.contains(level, p)) return null;
        var state = level.getBlockState(p);
        if (state.getBlock() instanceof ChestBlock
                && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                && !LoadedChunks.contains(
                        level, p.relative(ChestBlock.getConnectedDirection(state)))) return null;
        return HopperBlockEntity.getContainerAt(level, p);
    }

    public static List<BlockPos> positions(ServerLevel level, Collection<BlockPos> positions) {
        return positions.stream()
                .filter(chunkPosition -> LoadedChunks.contains(level, chunkPosition))
                .map(p -> canonical(level, p))
                .distinct()
                .sorted()
                .toList();
    }

    public static boolean publicFoodSource(Village village, TownsfolkEntity folk, BlockPos chest) {
        return village.buildings.values().stream()
                .anyMatch(
                        building ->
                                building.containers.contains(chest)
                                        && entitledToPantry(village, folk, building));
    }

    private static boolean entitledToPantry(
            Village village, TownsfolkEntity folk, Building building) {
        if (building.type == BuildingType.GUARD_KITCHEN
                && folk.getProfession() == com.eli.townsfolk.entity.Profession.GUARD
                && ResidentRoutine.phase(folk) == Schedule.Activity.BREAK) return true;
        if (building.type == BuildingType.HOSPITAL
                && (folk.services.hospitalBed != null
                                && folk.getUUID()
                                        .equals(village.medicalBeds.get(folk.services.hospitalBed))
                                && building.beds.contains(folk.services.hospitalBed)
                        || folk.isHungry()
                                && Hospital.needsCare(folk)
                                && building.contains(folk.blockPosition()))) return true;
        if (building.type == BuildingType.JAIL
                && folk.isJailed()
                && building.contains(folk.blockPosition())) return true;
        if (!WorkSupplies.publicStock(folk) || !folk.getProfession().worksAt(building.type))
            return false;
        var assignment = village.farms.get(folk.getUUID());
        return assignment != null
                ? assignment.building() == building.framePos.asLong()
                : building == village.nearest(building.type, folk.blockPosition());
    }

    public static Trip purchaseTrip(
            TownsfolkEntity folk,
            Village village,
            Predicate<ItemStack> item,
            Set<BlockPos> excluded,
            double reach,
            boolean includePantries) {
        return purchaseTrip(folk, village, item, excluded, reach, includePantries, seller -> true);
    }

    public static Trip purchaseTrip(
            TownsfolkEntity folk,
            Village village,
            Predicate<ItemStack> item,
            Set<BlockPos> excluded,
            double reach,
            boolean includePantries,
            Predicate<Building> supplier) {
        List<Source> sources = purchaseSources(folk, village, includePantries);
        sources.sort(
                Comparator.comparing((Source source) -> source.seller() != null)
                        .thenComparingDouble(
                                source -> source.chest().distSqr(folk.blockPosition())));
        ServerLevel level = (ServerLevel) folk.level();
        for (Source source : sources) {
            if (source.seller() != null && !supplier.test(source.seller())) continue;
            BlockPos chest = source.chest();
            if (excluded.contains(chest) || temporarilyBlocked(folk, chest, level)) continue;
            if (includePantries
                    ? !mealAvailable(folk, village, source, item)
                    : !canPurchase(level, village, folk, source, item)) continue;
            Building room = source.household() ? village.homeOf(folk.getUUID()) : null;
            if (NavigationTargets.atInteraction(folk, chest, room, reach))
                return new Trip(source, null);
            Path route = NavigationTargets.interactionPath(folk, chest, room, reach);
            if (route != null) return new Trip(source, route);
            if (NavigationTargets.deferred(folk)) return null;
        }
        if (includePantries) {
            BlockPos point = village.economy.importedMealPoint(level, folk);
            if (point != null
                    && !excluded.contains(point)
                    && !temporarilyBlocked(folk, point, level)) {
                if (NavigationTargets.atInteraction(folk, point, null, reach))
                    return new Trip(new Source(point, null), null);
                Path route = NavigationTargets.interactionPath(folk, point, null, reach);
                if (route != null) return new Trip(new Source(point, null), route);
            }
        }
        return null;
    }

    public static boolean hasMealStock(
            TownsfolkEntity folk,
            Village village,
            Predicate<ItemStack> meal,
            Set<BlockPos> excluded) {
        ServerLevel level = (ServerLevel) folk.level();
        BlockPos importPoint = village.economy.importedMealPoint(level, folk);
        return importPoint != null && !excluded.contains(importPoint)
                || purchaseSources(folk, village, true).stream()
                        .anyMatch(
                                source ->
                                        !excluded.contains(source.chest())
                                                && mealAvailable(folk, village, source, meal));
    }

    private static boolean personalMeal(ItemStack item) {
        return VillageEconomy.meal(item) && !HouseholdStorage.forRestock(item);
    }

    private static boolean mealAvailable(
            TownsfolkEntity folk, Village village, Source source, Predicate<ItemStack> item) {
        if (source.seller() != null)
            return village.economy.mealOffer(folk, source.chest(), source.seller(), 0) != null;
        ServerLevel level = (ServerLevel) folk.level();
        if (!source.household()) return folk.isHungry() && stocked(level, source, item);
        Container chest = container(level, source.chest());
        return chest != null
                && WorkSupplies.count(
                                chest,
                                stack ->
                                        personalMeal(stack)
                                                && VillageEconomy.mealCapacity(folk, stack, 1) > 0)
                        > 0;
    }

    public static ItemStack takeHomeMeals(TownsfolkEntity folk, BlockPos pos, double reach) {
        ServerLevel level = (ServerLevel) folk.level();
        if (!HouseholdStorage.chests(folk).contains(pos)
                || !NavigationTargets.atInteraction(
                        folk, pos, folk.getVillage().homeOf(folk.getUUID()), reach))
            return ItemStack.EMPTY;
        Container chest = container(level, pos);
        if (chest == null) return ItemStack.EMPTY;
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack stack = chest.getItem(i);
            if (!personalMeal(stack)) continue;
            int count = VillageEconomy.mealCapacity(folk, stack, stack.getCount());
            if (count <= 0) continue;
            ItemStack goods = chest.removeItem(i, count);
            chest.setChanged();
            if (folk.getVillage() != null) folk.getVillage().contentsChanged();
            return goods;
        }
        return ItemStack.EMPTY;
    }

    /** A loan only helps when there is a real meal out of reach financially. */
    public static boolean needsFoodCredit(TownsfolkEntity folk, Village village) {
        return needsFoodCredit(folk, village, ResourceLoan.CASH_EMERALDS * 100);
    }

    public static boolean needsFoodCredit(TownsfolkEntity folk, Village village, int principal) {
        if (principal <= 0
                || folk.isChild()
                || !folk.isHungry()
                || folk.services.hospitalBed != null
                || folk.inventoryHas(StorageAccess::personalMeal)
                || !village.has(BuildingType.BANK)) return false;
        ServerLevel level = (ServerLevel) folk.level();
        if (village.economy.importedMealPoint(level, folk) != null) return false;
        boolean available = village.economy.importedMealPoint(level, folk, principal) != null;
        for (Source source : purchaseSources(folk, village, true)) {
            if (mealAvailable(folk, village, source, VillageEconomy::meal)) return false;
            if (!available && source.seller() != null)
                available =
                        village.economy.mealOffer(folk, source.chest(), source.seller(), principal)
                                != null;
        }
        return available;
    }

    /**
     * Same sellers and reserves as a real purchase, without reserving or routing for every
     * candidate.
     */
    public static List<Item> availableSupplies(
            TownsfolkEntity buyer, Village village, Predicate<ItemStack> matches) {
        ServerLevel level = (ServerLevel) buyer.level();
        Set<Item> items = new LinkedHashSet<>();
        for (Source source : purchaseSources(buyer, village, false)) {
            Container stock = container(level, source.chest());
            if (source.seller() == null || stock == null) continue;
            for (int slot = 0; slot < stock.getContainerSize(); slot++) {
                ItemStack stack = stock.getItem(slot);
                if (VillageEconomy.saleStock(stack)
                        && !items.contains(stack.getItem())
                        && matches.test(stack)
                        && village.economy.tradeAmount(
                                        level,
                                        source.seller(),
                                        source.chest(),
                                        stack,
                                        buyer.getProfession())
                                > 0) {
                    items.add(stack.getItem());
                }
            }
        }
        return List.copyOf(items);
    }

    private static boolean canPurchase(
            ServerLevel level,
            Village village,
            TownsfolkEntity buyer,
            Source source,
            Predicate<ItemStack> item) {
        if (source.seller() == null) return stocked(level, source, item);
        Container stock = container(level, source.chest());
        if (stock == null) return false;
        for (int slot = 0; slot < stock.getContainerSize(); slot++) {
            var stack = stock.getItem(slot);
            if (VillageEconomy.saleStock(stack)
                    && item.test(stack)
                    && village.economy.tradeAmount(
                                    level,
                                    source.seller(),
                                    source.chest(),
                                    stack,
                                    buyer.getProfession())
                            > 0) return true;
        }
        return false;
    }

    private static boolean stocked(ServerLevel level, Source source, Predicate<ItemStack> item) {
        Container container = container(level, source.chest());
        return container != null
                && WorkSupplies.count(
                                container,
                                stack ->
                                        !stack.isEmpty()
                                                && item.test(stack)
                                                && (source.seller() == null
                                                        || VillageEconomy.saleStock(stack)))
                        > 0;
    }

    public static List<Source> purchaseSources(
            TownsfolkEntity folk, Village village, boolean includePantries) {
        List<Source> sources = new ArrayList<>();
        ServerLevel level = (ServerLevel) folk.level();
        Set<BlockPos> visited = new HashSet<>();
        if (includePantries) {
            for (BlockPos chest : HouseholdStorage.chests(folk)) {
                if (LoadedChunks.contains(level, chest) && visited.add(canonical(level, chest)))
                    sources.add(new Source(chest, null, true));
            }
        }
        for (Building building : village.buildings.values()) {
            // GuardLunchGoal owns the mess visit, the indoor check and the once-per-shift claim.
            if (building.type == BuildingType.GUARD_KITCHEN
                    && folk.getProfession() == com.eli.townsfolk.entity.Profession.GUARD) continue;
            boolean pantry = includePantries && entitledToPantry(village, folk, building);
            if (!pantry
                    && (!Shops.isShopType(building.type)
                            || building.shopBusy
                            || Shops.isKeeperOf(village, building, folk)
                            || Shops.keeper(village, building) == null)) continue;
            building.containers.stream()
                    .filter(chunkPosition -> LoadedChunks.contains(level, chunkPosition))
                    .sorted()
                    .forEach(
                            chest -> {
                                if (visited.add(canonical(level, chest)))
                                    sources.add(new Source(chest, pantry ? null : building));
                            });
        }
        return sources;
    }

    public static BlockPos select(
            TownsfolkEntity folk, Predicate<Container> accepts, Set<BlockPos> excluded) {
        return select(folk, folk.getVillage(), accepts, excluded);
    }

    public static BlockPos select(
            TownsfolkEntity folk, Village v, Predicate<Container> accepts, Set<BlockPos> excluded) {
        if (v == null) return null;
        ServerLevel level = (ServerLevel) folk.level();
        var positions = new ArrayList<>(v.storageContainers());
        positions.sort(Comparator.comparingDouble(p -> p.distSqr(folk.blockPosition())));
        for (BlockPos p : positions) {
            if (excluded.contains(p) || temporarilyBlocked(folk, p, level)) continue;
            Container c = container(level, p);
            if (c == null || !accepts.test(c)) continue;
            if (NavigationTargets.reachable(folk, p, null)) return p;
            if (NavigationTargets.deferred(folk)) return null;
        }
        return null;
    }

    public static boolean temporarilyBlocked(
            TownsfolkEntity folk, BlockPos chest, ServerLevel level) {
        return BLOCKED.getOrDefault(folk, Map.of()).getOrDefault(chest, 0L) > level.getGameTime();
    }

    public static BlockPos food(
            TownsfolkEntity folk, Predicate<ItemStack> item, Set<BlockPos> excluded) {
        return select(folk, c -> WorkSupplies.count(c, item) > 0, excluded);
    }

    public static BlockPos deposit(TownsfolkEntity folk, Set<BlockPos> excluded) {
        return select(
                folk,
                c -> {
                    int rations = 3;
                    for (int i = 0; i < folk.inventory.getContainerSize(); i++) {
                        ItemStack stack = folk.inventory.getItem(i);
                        if (stack.isEmpty()) continue;
                        if (com.eli.townsfolk.entity.TradeTables.isEdible(stack)) {
                            int keep = Math.min(rations, stack.getCount());
                            rations -= keep;
                            if (keep == stack.getCount()) continue;
                        }
                        ItemStack probe = stack.copyWithCount(1);
                        if (WorkSupplies.room(c, probe)) return true;
                    }
                    return false;
                },
                excluded);
    }

    public static List<BlockPos> nearby(TownsfolkEntity folk) {
        if (folk.getVillage() == null) return List.of();
        return positions((ServerLevel) folk.level(), folk.getVillage().storageContainers()).stream()
                .filter(
                        p ->
                                p.distSqr(folk.blockPosition()) <= 12
                                        && NavigationTargets.canInteract(folk, p))
                .toList();
    }

    public static ItemStack take(
            ServerLevel level,
            Collection<BlockPos> positions,
            Predicate<ItemStack> match,
            int amount) {
        ItemStack result = ItemStack.EMPTY;
        for (BlockPos p : positions(level, positions)) {
            Container c = container(level, p);
            if (c == null) continue;
            for (int i = 0; i < c.getContainerSize() && result.getCount() < amount; i++) {
                ItemStack stack = c.getItem(i);
                if (stack.isEmpty()
                        || !match.test(stack)
                        || (!result.isEmpty()
                                && !ItemStack.isSameItemSameComponents(result, stack))) continue;
                ItemStack part =
                        c.removeItem(i, Math.min(amount - result.getCount(), stack.getCount()));
                if (result.isEmpty()) result = part;
                else result.grow(part.getCount());
                c.setChanged();
            }
        }
        return result;
    }

    public static ItemStack put(
            ServerLevel level, Collection<BlockPos> positions, ItemStack stack) {
        for (BlockPos p : positions(level, positions)) {
            Container c = container(level, p);
            if (c != null) stack = Village.insert(c, stack);
            if (stack.isEmpty()) break;
        }
        return stack;
    }
}
