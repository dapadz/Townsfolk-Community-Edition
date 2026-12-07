package com.eli.townsfolk.village.food;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jspecify.annotations.Nullable;

/**
 * Immutable server recipes and short-lived work orders. Native kitchen blocks own their timers and
 * output.
 */
public final class KitchenRecipes {
    private KitchenRecipes() {}

    public record Dish(
            ResourceLocation id,
            String type,
            List<Ingredient> ingredients,
            ItemStack result,
            int workTicks) {
        public Dish {
            ingredients = List.copyOf(ingredients);
            result = result.copy();
        }
    }

    private record Catalog(
            Collection<RecipeHolder<?>> source,
            Map<ResourceLocation, Dish> dishes,
            Set<Item> materials) {}

    private static volatile Catalog current;

    private static Catalog catalog(ServerLevel level) {
        var source = level.getRecipeManager().getRecipes();
        var existing = current;
        if (existing != null && existing.source == source) return existing;
        var recipes = new LinkedHashMap<ResourceLocation, Dish>();
        var materials = new HashSet<Item>();
        for (var holder : source) {
            var key = BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType());
            if (key == null) continue;
            Dish dish =
                    holder.value().getType()
                                    == net.minecraft.world.item.crafting.RecipeType.CRAFTING
                            ? KitchenTable.describe(level, holder)
                            : key.getNamespace().equals("farm_and_charm")
                                    ? CharmKitchen.describe(level, holder)
                                    : DelightKitchen.describe(level, holder, key);
            if (dish == null
                    || dish.ingredients().isEmpty()
                    || dish.ingredients().size() > 16
                    || dish.result().isEmpty()
                    || !dish.result().isItemEnabled(level.enabledFeatures())) continue;
            recipes.put(holder.id(), dish);
            for (Ingredient ingredient : dish.ingredients()) {
                for (var item : ingredient.getItems())
                    if (!item.isEmpty()) materials.add(item.getItem());
            }
        }
        var result = new Catalog(source, recipes, materials);
        current = result;
        return result;
    }

    public static boolean ingredient(ItemStack stack) {
        var server = ServerLifecycleHooks.getCurrentServer();
        return server != null
                && server.overworld() != null
                && catalog(server.overworld()).materials.contains(stack.getItem());
    }

    static boolean preparation(ItemStack food) {
        return DelightKitchen.preparation(food)
                || CharmKitchen.preparation(food)
                || KitchenTable.fishPreparation(food);
    }

    public static boolean station(BlockState state) {
        return KitchenTable.station(state)
                || DelightKitchen.station(state)
                || CharmKitchen.station(state);
    }

    static Collection<Dish> dishes(ServerLevel level) {
        return catalog(level).dishes.values();
    }

    private static boolean present(ServerLevel level, Building kitchen, BlockPos pos) {
        return LoadedChunks.contains(level, pos)
                && kitchen.ownsPointsAt(pos)
                && kitchen.workstations.contains(pos);
    }

    private static boolean accepts(ServerLevel level, BlockPos pos, Dish dish) {
        if (dish.type.equals(KitchenTable.TYPE))
            return KitchenTable.station(level.getBlockState(pos));
        if (dish.type.startsWith("farm_and_charm:"))
            return CharmKitchen.station(level.getBlockState(pos))
                    && CharmKitchen.accepts(level, pos, dish);
        return DelightKitchen.accepts(level, pos, dish);
    }

    private static ItemStack ready(ServerLevel level, Building kitchen, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (DelightKitchen.station(state)) return DelightKitchen.ready(level, kitchen, pos);
        if (CharmKitchen.station(state)) return CharmKitchen.ready(level, kitchen, pos);
        return ItemStack.EMPTY;
    }

    /**
     * Pick up completed orders before starting new food, even when the daily stock target is met.
     */
    public static @Nullable Task pickup(
            ServerLevel level,
            TownsfolkEntity chef,
            Building kitchen,
            Predicate<BlockPos> blocked) {
        BlockPos manual = null;
        for (var pos : kitchen.workstations) {
            if (!present(level, kitchen, pos) || blocked.test(pos)) continue;
            var meal = ready(level, kitchen, pos);
            if (!meal.isEmpty() && room(chef, kitchen, meal))
                return new Task(pos, null, meal, List.of());
            if (meal.isEmpty() && manual == null && CharmPrep.inProgress(level, kitchen, pos))
                manual = pos;
        }
        return manual == null ? null : new Task(manual, null, ItemStack.EMPTY, List.of());
    }

    private static boolean room(TownsfolkEntity chef, Building kitchen, ItemStack stack) {
        return preparation(stack)
                ? WorkSupplies.room(chef.services.supplies, stack)
                : WorkSupplies.outputRoom(chef, kitchen, stack);
    }

    public static @Nullable Task plan(
            ServerLevel level,
            TownsfolkEntity chef,
            Building kitchen,
            Predicate<BlockPos> blocked,
            List<Item> recent) {
        var stations =
                kitchen.workstations.stream()
                        .filter(
                                pos ->
                                        present(level, kitchen, pos)
                                                && !blocked.test(pos)
                                                && station(level.getBlockState(pos)))
                        .sorted(
                                Comparator.comparingDouble(
                                        pos -> pos.distSqr(chef.blockPosition())))
                        .toList();
        if (stations.isEmpty()) return null;
        var pantry = new KitchenPantry(level, chef, kitchen, recent);
        Task best = null;
        int bestScore = Integer.MIN_VALUE;
        for (var recipe : dishes(level)) {
            var choice = pantry.match(recipe);
            if (choice == null || choice.score() < bestScore) continue;
            if (best != null
                    && choice.score() == bestScore
                    && recipe.id.compareTo(best.dish.id) >= 0) continue;
            // These trays still need their own campfire recipe and a working stove.
            if (recipe.type.equals(KitchenTable.TYPE)
                    && KitchenTable.fishPreparation(recipe.result)
                    && (!ingredient(recipe.result)
                            || stations.stream().noneMatch(pos -> DelightStove.free(level, pos))))
                continue;
            for (var pos : stations) {
                if (!accepts(level, pos, recipe)) continue;
                if (!room(chef, kitchen, recipe.result)) break;
                best = new Task(pos, recipe, recipe.result, choice.assigned());
                bestScore = choice.score();
                break;
            }
        }
        return best;
    }

    /**
     * Keep potion contents and other recipe components, ignoring the shop stamp and per-lot price.
     */
    public static ItemStack material(ItemStack stack) {
        var item = stack.copyWithCount(1);
        item.remove(ModComponents.UNIT_COST.get());
        if (ModComponents.isMarked(item)) ModComponents.unmark(item);
        return item;
    }

    private static Predicate<ItemStack> sameMaterial(ItemStack sample) {
        var key = material(sample);
        return stack ->
                stack.is(key.getItem())
                        && !HouseholdStorage.forRestock(stack)
                        && ItemStack.isSameItemSameComponents(key, material(stack));
    }

    public static final class Task {
        private final BlockPos pos;
        private final @Nullable Dish dish;
        private final ItemStack product;
        private final List<Predicate<ItemStack>> slots;
        private final List<WorkSupplies.Input> inputs;

        private Task(
                BlockPos pos, @Nullable Dish dish, ItemStack result, List<ItemStack> assigned) {
            this.pos = pos;
            this.dish = dish;
            this.product = result.copy();
            slots = new ArrayList<>();
            inputs = new ArrayList<>();
            // A repeated ingredient must produce one order for its full quantity.
            for (var stack : assigned) {
                var group =
                        inputs.stream()
                                .filter(input -> input.matches().test(stack))
                                .findFirst()
                                .orElse(null);
                if (group == null) {
                    group = new WorkSupplies.Input(sameMaterial(stack), 1);
                    inputs.add(group);
                } else {
                    inputs.set(
                            inputs.indexOf(group),
                            new WorkSupplies.Input(group.matches(), group.count() + 1));
                }
                slots.add(group.matches());
            }
        }

        public BlockPos pos() {
            return pos;
        }

        public Item result() {
            return product.getItem();
        }

        public int duration() {
            return manual() ? 20 : dish == null ? 16 : Math.max(12, dish.workTicks);
        }

        public boolean manual() {
            return dish == null && product.isEmpty();
        }

        public void operate(ServerLevel level, TownsfolkEntity chef, Building kitchen) {
            if (manual() && valid(level, kitchen)) CharmPrep.operate(level, chef, kitchen, pos);
        }

        public boolean pickup() {
            return dish == null;
        }

        public List<WorkSupplies.Input> inputs() {
            return inputs;
        }

        public boolean valid(ServerLevel level, Building kitchen) {
            if (!present(level, kitchen, pos)) return false;
            if (manual()) return CharmPrep.inProgress(level, kitchen, pos);
            if (dish == null) return ItemStack.matches(product, ready(level, kitchen, pos));
            return catalog(level).dishes.get(dish.id) == dish && accepts(level, pos, dish);
        }

        public boolean prepare(TownsfolkEntity chef, Building kitchen) {
            if (manual()) return true;
            if (!room(chef, kitchen, product)) return false;
            // A carrier can hand over goods in a different order than they appear in the recipe.
            for (var ingredient : inputs) {
                if (WorkSupplies.count(chef.inventory, ingredient.matches()) > 0
                        && WorkSupplies.count(chef.services.supplies, ingredient.matches())
                                        + WorkSupplies.count(chef.inventory, ingredient.matches())
                                >= ingredient.count())
                    WorkSupplies.obtain(chef, kitchen, ingredient);
            }
            for (var ingredient : inputs)
                if (!WorkSupplies.obtain(chef, kitchen, ingredient)) return false;
            return true;
        }

        public boolean perform(ServerLevel level, TownsfolkEntity chef, Building kitchen) {
            if (!valid(level, kitchen)) return false;
            if (manual()) return true;
            if (!room(chef, kitchen, product)) return false;
            if (dish == null) {
                var meal =
                        CharmKitchen.station(level.getBlockState(pos))
                                ? CharmKitchen.collect(level, kitchen, pos)
                                : DelightKitchen.collect(level, kitchen, pos);
                if (meal.isEmpty()) return false;
                if (preparation(meal)) WorkSupplies.keep(chef, meal);
                else WorkSupplies.product(chef, kitchen, meal);
                return true;
            }
            List<ItemStack> ingredients = new ArrayList<>(slots.size());
            for (var slot : slots) {
                var taken = WorkSupplies.take(chef.services.supplies, slot, 1);
                if (taken.isEmpty()) break;
                ingredients.add(taken);
            }
            if (ingredients.size() == slots.size()) {
                boolean started =
                        dish.type.equals(KitchenTable.TYPE)
                                ? KitchenTable.assemble(level, chef, kitchen, dish, ingredients)
                                : dish.type.startsWith("farm_and_charm:")
                                        ? CharmKitchen.start(
                                                level, chef, kitchen, pos, dish, ingredients)
                                        : DelightKitchen.start(
                                                level, chef, kitchen, pos, dish, ingredients);
                if (started) return true;
            }
            for (var stack : ingredients) WorkSupplies.keep(chef, stack);
            return false;
        }
    }
}
