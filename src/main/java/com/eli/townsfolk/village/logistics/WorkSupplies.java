package com.eli.townsfolk.village.logistics;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Bank;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillagePayroll;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Small atomic inventory operations. Ingredients are committed only after all checks pass. */
public final class WorkSupplies {
    public record Input(Predicate<ItemStack> matches, int count) {
        public static Input of(Item item, int count) {
            return new Input(s -> s.is(item), count);
        }
    }

    private WorkSupplies() {}

    /**
     * A groom receives wages but shares the stable with a carrier whose marked cargo is private.
     */
    public static boolean publicStock(TownsfolkEntity folk) {
        return folk.getProfession() != Profession.GROOM
                && VillagePayroll.service(folk.getProfession());
    }

    public static int count(Container c, Predicate<ItemStack> test) {
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++)
            if (test.test(c.getItem(i))) n += c.getItem(i).getCount();
        return n;
    }

    public static ItemStack take(Container c, Predicate<ItemStack> test, int amount) {
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack stack = c.getItem(i);
            if (!stack.isEmpty() && test.test(stack)) {
                ItemStack result = c.removeItem(i, Math.min(amount, stack.getCount()));
                c.setChanged();
                return result;
            }
        }
        return ItemStack.EMPTY;
    }

    public static final int COST_SCALE = 1000;

    private record Consumption(SimpleContainer remaining, long cost) {}

    public static long cost(ItemStack stack) {
        return stack.getOrDefault(ModComponents.UNIT_COST.get(), 0L) * stack.getCount();
    }

    public static ItemStack withCost(ItemStack stack, long cost) {
        if (stack.isEmpty()) return stack;
        if (cost > 0) stack.set(ModComponents.UNIT_COST.get(), cost / stack.getCount());
        else stack.remove(ModComponents.UNIT_COST.get());
        return stack;
    }

    private static Consumption plan(Container container, List<Input> inputs) {
        SimpleContainer copy = copy(container);
        long cost = 0;
        for (Input input : inputs) {
            int left = input.count();
            while (left > 0) {
                ItemStack stack = take(copy, input.matches(), left);
                if (stack.isEmpty()) return null;
                left -= stack.getCount();
                cost += cost(stack);
            }
        }
        return new Consumption(copy, cost);
    }

    private static void commit(Container container, Consumption consumption) {
        for (int i = 0; i < container.getContainerSize(); i++)
            container.setItem(i, consumption.remaining().getItem(i));
        container.setChanged();
    }

    public static boolean consume(Container container, List<Input> inputs) {
        return consumeCost(container, inputs) >= 0;
    }

    public static long consumeCost(Container container, List<Input> inputs) {
        Consumption consumption = plan(container, inputs);
        if (consumption == null) return -1;
        commit(container, consumption);
        return consumption.cost();
    }

    public static ItemStack craft(
            TownsfolkEntity folk, Building workplace, List<Input> inputs, ItemStack result) {
        return craft(folk, workplace, inputs, result, ItemStack.EMPTY);
    }

    /** A product and its empty containers cannot both claim the same last slot. */
    public static ItemStack craft(
            TownsfolkEntity folk,
            Building workplace,
            List<Input> inputs,
            ItemStack result,
            ItemStack empties) {
        Consumption consumption = plan(folk.services.supplies, inputs);
        if (consumption == null) return ItemStack.EMPTY;
        ItemStack product = withCost(result.copy(), consumption.cost());
        if (empties.isEmpty()) {
            if (!outputRoom(folk, workplace, product)) return ItemStack.EMPTY;
        } else if (!batchRoom(folk, workplace, product, empties)) return ItemStack.EMPTY;
        commit(folk.services.supplies, consumption);
        return product;
    }

    private static boolean batchRoom(
            TownsfolkEntity folk, Building workplace, ItemStack product, ItemStack empties) {
        var stores = new java.util.ArrayList<SimpleContainer>();
        for (var pos : nearby(folk, workplace)) {
            var store = StorageAccess.container((ServerLevel) folk.level(), pos);
            if (store != null) stores.add(copy(store));
        }
        stores.add(copy(folk.inventory));
        for (var item : List.of(product, empties)) {
            var remainder = ModComponents.mark(item.copy());
            for (var store : stores) {
                remainder = Village.insert(store, remainder);
                if (remainder.isEmpty()) break;
            }
            if (!remainder.isEmpty()) return false;
        }
        return true;
    }

    public static SimpleContainer copy(Container c) {
        SimpleContainer copy = new SimpleContainer(c.getContainerSize());
        for (int i = 0; i < c.getContainerSize(); i++) copy.setItem(i, c.getItem(i).copy());
        return copy;
    }

    public static boolean room(Container c, ItemStack stack) {
        return Village.insert(copy(c), stack.copy()).isEmpty();
    }

    public static void keep(TownsfolkEntity folk, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack rest = Village.insert(folk.services.supplies, stack);
        if (!rest.isEmpty()) folk.spawnAtLocation(rest);
    }

    public static void product(TownsfolkEntity folk, Building workplace, ItemStack stack) {
        ModComponents.mark(stack);
        ItemStack rest =
                workplace != null && folk.level() instanceof ServerLevel level
                        ? StorageAccess.put(level, nearby(folk, workplace), stack)
                        : stack;
        if (!rest.isEmpty()) rest = folk.addToInventory(rest);
        if (!rest.isEmpty()) folk.spawnAtLocation(rest);
    }

    public static boolean outputRoom(TownsfolkEntity folk, Building workplace, ItemStack stack) {
        ItemStack stock = ModComponents.mark(stack.copy());
        return room(folk.inventory, stock)
                || workplace != null
                        && nearby(folk, workplace).stream()
                                .map(
                                        pos ->
                                                StorageAccess.container(
                                                        (ServerLevel) folk.level(), pos))
                                .anyMatch(container -> container != null && room(container, stock));
    }

    private static List<net.minecraft.core.BlockPos> nearby(
            TownsfolkEntity folk, Building workplace) {
        return StorageAccess.positions((ServerLevel) folk.level(), workplace.containers).stream()
                .filter(
                        pos ->
                                com.eli.townsfolk.entity.ai.nav.NavigationTargets.atInteraction(
                                        folk, pos, null, 2.8))
                .toList();
    }

    public static int available(
            TownsfolkEntity folk, Building workplace, Predicate<ItemStack> matches) {
        ServerLevel level = (ServerLevel) folk.level();
        int n = count(folk.inventory, matches) + count(folk.services.supplies, matches);
        for (Container chest : Shops.chests(level, workplace)) {
            n +=
                    count(
                            chest,
                            stack ->
                                    (publicStock(folk) || !ModComponents.isMarked(stack))
                                            && matches.test(stack));
        }
        Village village = folk.getVillage();
        if (village == null || publicStock(folk)) return n;
        int shopStock = Shops.countForSale(level, village, matches);
        if (workplace != null
                && (folk.getProfession() == Profession.GROOM || folk.getProfession().keepsShop())
                && !workplace.shopBusy
                && workplace.type != BuildingType.FARM) {
            shopStock -= Shops.count(level, workplace, matches);
        }
        return n + Math.max(0, shopStock);
    }

    public static boolean obtain(TownsfolkEntity folk, Building workplace, Input input) {
        int need = input.count() - count(folk.services.supplies, input.matches());
        if (need <= 0) return true;
        ServerLevel level = (ServerLevel) folk.level();
        // Accept supplies handed to the resident, then unmarked materials placed at work.
        var donated =
                workplace == null
                        ? List.<Container>of()
                        : Village.containersAt(level, nearby(folk, workplace));
        for (Container source :
                java.util.stream.Stream.concat(
                                java.util.stream.Stream.of(folk.inventory), donated.stream())
                        .toList()) {
            while (need > 0) {
                final boolean ownInventory = source == folk.inventory;
                ItemStack stack =
                        take(
                                source,
                                s ->
                                        input.matches().test(s)
                                                && (ownInventory
                                                        || publicStock(folk)
                                                        || !ModComponents.isMarked(s)),
                                need);
                if (stack.isEmpty()) break;
                if (!room(folk.services.supplies, stack)) {
                    Village.insert(source, stack);
                    return false;
                }
                keep(folk, stack);
                need = input.count() - count(folk.services.supplies, input.matches());
            }
        }
        if (need > 0
                && folk.getVillage() != null
                && !VillagePayroll.service(folk.getProfession())) {
            // Buy only when there is an available slot; bought ingredients remain owned on partial
            // fulfillment.
            if (java.util.stream.IntStream.range(0, folk.services.supplies.getContainerSize())
                    .noneMatch(
                            i ->
                                    folk.services.supplies.getItem(i).isEmpty()
                                            || input.matches()
                                                            .test(folk.services.supplies.getItem(i))
                                                    && folk.services.supplies.getItem(i).getCount()
                                                            < folk.services
                                                                    .supplies
                                                                    .getItem(i)
                                                                    .getMaxStackSize()))
                return false;
            ItemStack bought = folk.buyFromStorage(folk.getVillage(), input.matches(), need, false);
            keep(folk, bought);
            need = input.count() - count(folk.services.supplies, input.matches());
            if (need > 0
                    && !folk.getVillage().deliveries.inTransit(folk)
                    && folk.getVillage().deliveries.order(level, folk.getUUID()) == null
                    && Bank.lend(folk, input.matches(), need)) {
                com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal.supplied(folk, input.matches());
            }
        }
        if (need > 0 && workplace != null && VillagePayroll.service(folk.getProfession()))
            com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal.request(
                    folk, input.matches(), need, false);
        boolean ready = count(folk.services.supplies, input.matches()) >= input.count();
        if (!ready) folk.setWorkStatus(Text.t("text.townsfolk.services.no_supplies"));
        return ready;
    }
}
