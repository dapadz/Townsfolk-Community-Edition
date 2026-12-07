package com.eli.townsfolk.village.food;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.jspecify.annotations.Nullable;

/** One snapshot per menu decision, even for kitchens with dozens of mod recipes. */
final class KitchenPantry {
    private record Lot(ItemStack sample, int count, int unitPrice, long basis, boolean held) {}

    record Choice(List<ItemStack> assigned, int score) {}

    private final List<Lot> lots = new ArrayList<>();
    private final Map<Item, Integer> meals = new HashMap<>();
    private final Map<Item, Integer> prepared = new HashMap<>();
    private final Map<String, Integer> demand = new HashMap<>();
    private final List<Item> recent;
    private final int budget;

    KitchenPantry(ServerLevel level, TownsfolkEntity chef, Building kitchen, List<Item> recent) {
        this.recent = recent;
        var village = chef.getVillage();
        var prior = village == null ? null : village.economy.orders(level).get(chef.getUUID());
        budget =
                Math.max(
                        0,
                        chef.spendable()
                                - (prior == null ? 0 : prior.quantity() * prior.unitPrice()));
        local(chef.services.supplies, true, true);
        local(chef.inventory, true, true);
        boolean publicStock = chef.getProfession() == Profession.GUARD_COOK;
        for (var chest : Shops.chests(level, kitchen)) local(chest, false, publicStock);
        if (village == null) return;
        int n = 0;
        for (var sale : village.economy.recentSales()) {
            if (++n > 40) break;
            if (sale.purpose() == VillageEconomy.Purpose.MEAL)
                demand.merge(sale.item(), sale.count(), Integer::sum);
        }
        if (publicStock || budget == 0) return;
        Set<BlockPos> visited = new HashSet<>(StorageAccess.positions(level, kitchen.containers));
        for (var seller : village.buildings.values()) {
            if (seller == kitchen
                    || seller.shopBusy
                    || !Shops.isShopType(seller.type)
                    || Shops.isKeeperOf(village, seller, chef)
                    || Shops.keeper(village, seller) == null) continue;
            Map<Item, Integer> farmLimit = new HashMap<>();
            for (var pos : StorageAccess.positions(level, seller.containers)) {
                if (!visited.add(pos)) continue;
                var store = StorageAccess.container(level, pos);
                if (store == null) continue;
                List<ItemStack> counted = new ArrayList<>();
                for (int i = 0; i < store.getContainerSize(); i++) {
                    var stack = store.getItem(i);
                    if (!VillageEconomy.saleStock(stack)
                            || !KitchenRecipes.ingredient(stack)
                            || counted.stream()
                                    .anyMatch(s -> ItemStack.isSameItemSameComponents(s, stack)))
                        continue;
                    counted.add(stack);
                    int stock = village.economy.forSale(level, seller, pos, stack);
                    if (stock <= 0) continue;
                    int price = VillageEconomy.price(stack, 1, stock);
                    if (price > budget) continue;
                    if (seller.type == BuildingType.FARM
                            && AgriculturalFields.reserve(seller, stack) > 0) {
                        // The planting allowance belongs to the whole farm, not each component or
                        // chest.
                        int left =
                                farmLimit.computeIfAbsent(
                                        stack.getItem(),
                                        item ->
                                                Shops.count(
                                                                level,
                                                                seller,
                                                                s ->
                                                                        s.is(item)
                                                                                && VillageEconomy
                                                                                        .saleStock(
                                                                                                s))
                                                        - village.economy.reserved(
                                                                level, seller, item)
                                                        - AgriculturalFields.reserve(
                                                                seller, stack));
                        stock = Math.min(stock, left);
                        if (stock <= 0) continue;
                        farmLimit.put(stack.getItem(), left - stock);
                    }
                    lots.add(
                            new Lot(
                                    KitchenRecipes.material(stack),
                                    stock,
                                    price,
                                    (long) price * WorkSupplies.COST_SCALE,
                                    false));
                }
            }
        }
        lots.sort(Comparator.comparingInt(Lot::unitPrice).thenComparingLong(Lot::basis));
    }

    private void local(Container source, boolean held, boolean useMarked) {
        for (int i = 0; i < source.getContainerSize(); i++) {
            var stack = source.getItem(i);
            if (stack.isEmpty() || HouseholdStorage.forRestock(stack)) continue;
            if (ModComponents.isMarked(stack)) {
                meals.merge(stack.getItem(), stack.getCount(), Integer::sum);
                if (!useMarked) continue;
            }
            if (KitchenRecipes.ingredient(stack)) {
                lots.add(
                        new Lot(
                                KitchenRecipes.material(stack),
                                stack.getCount(),
                                0,
                                WorkSupplies.cost(stack) / stack.getCount(),
                                held));
                prepared.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }
    }

    @Nullable Choice match(KitchenRecipes.Dish dish) {
        var ingredients = dish.ingredients();
        boolean intermediate = KitchenRecipes.preparation(dish.result());
        if (DrinkProduction.softDrink(dish.result())
                && meals.getOrDefault(dish.result().getItem(), 0) >= 6) return null;
        if (intermediate
                && prepared.getOrDefault(dish.result().getItem(), 0)
                        >= Math.max(4, dish.result().getCount())) return null;
        int[] from = new int[ingredients.size()];
        Arrays.fill(from, -1);
        int matched = 0, price = 0, held = 0, ordered = 0;
        long basis = 0;
        for (int i = 0; i < lots.size() && matched < from.length; i++) {
            var lot = lots.get(i);
            if (lot.unitPrice > budget - price) break;
            for (int unit = 0; unit < lot.count && matched < from.length; unit++) {
                if (lot.unitPrice > budget - price
                        || !assign(i, ingredients, from, new boolean[from.length])) break;
                matched++;
                price += lot.unitPrice;
                basis += lot.basis;
                if (lot.held) held++;
                if (lot.unitPrice > 0) ordered++;
            }
        }
        if (matched < from.length) return null;
        var assigned = new ArrayList<ItemStack>(from.length);
        for (int lot : from) assigned.add(lots.get(lot).sample);
        var result = dish.result();
        var food = result.get(DataComponents.FOOD);
        int nutrition = food == null ? 0 : food.nutrition();
        int onShelf = meals.getOrDefault(result.getItem(), 0);
        int sold = demand.getOrDefault(AgriculturalDemand.id(result), 0);
        // Prefer useful local batches. A shelf already full of one meal should not crowd out every
        // other recipe.
        long unitCost = basis / WorkSupplies.COST_SCALE / result.getCount();
        long loss =
                Math.max(
                        0, unitCost - VillageEconomy.price(result, 1, onShelf + result.getCount()));
        int score =
                8 * Math.min(5, sold)
                        + 2 * nutrition
                        + 3 * Math.min(6, from.length)
                        + 2 * Math.min(4, result.getCount())
                        + 6 * held
                        - 6 * ordered
                        - Math.min(36, price / result.getCount())
                        - (int) Math.min(40, loss + unitCost / 4)
                        - 8 * Math.min(12, onShelf)
                        - (intermediate ? 100 : 0);
        for (int i = 0; i < recent.size(); i++)
            if (recent.get(i) == result.getItem()) score -= 56 / (i + 1);
        return new Choice(assigned, score);
    }

    /**
     * Move a flexible match aside for a stricter ingredient. Every successful call consumes exactly
     * one unit.
     */
    private boolean assign(int lot, List<Ingredient> ingredients, int[] from, boolean[] visited) {
        for (int i = 0; i < from.length; i++) {
            if (visited[i] || !ingredients.get(i).test(lots.get(lot).sample)) continue;
            visited[i] = true;
            if (from[i] == -1 || assign(from[i], ingredients, from, visited)) {
                from[i] = lot;
                return true;
            }
        }
        return false;
    }
}
