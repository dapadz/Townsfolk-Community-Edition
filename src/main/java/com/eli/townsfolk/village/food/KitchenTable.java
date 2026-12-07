package com.eli.townsfolk.village.food;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.food.KitchenRecipes.Dish;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Use a marked kitchen's workbench for assembled food from the installed cooking packs. */
final class KitchenTable {
    private KitchenTable() {}

    static final String TYPE = "minecraft:crafting";
    private static final java.util.Set<String> PACKS =
            java.util.Set.of(
                    "farmersdelight",
                    "farm_and_charm",
                    "bakery",
                    "candlelight",
                    "meadow",
                    "lilis_lucky_lures");

    static boolean station(BlockState state) {
        return state.is(Blocks.CRAFTING_TABLE)
                && PACKS.stream().anyMatch(net.neoforged.fml.ModList.get()::isLoaded);
    }

    static boolean fishPreparation(ItemStack stack) {
        return switch (AgriculturalDemand.id(stack)) {
            case "lilis_lucky_lures:uncooked_cod_meal",
                    "lilis_lucky_lures:uncooked_tropical_fish",
                    "lilis_lucky_lures:uncooked_puffer_plater" ->
                    true;
            default -> false;
        };
    }

    static @Nullable Dish describe(ServerLevel level, RecipeHolder<?> holder) {
        var recipe = holder.value();
        if (!(recipe instanceof ShapedRecipe || recipe instanceof ShapelessRecipe)
                || recipe.isSpecial()
                || !recipe.canCraftInDimensions(3, 3)) return null;
        var result = recipe.getResultItem(level.registryAccess());
        var id = BuiltInRegistries.ITEM.getKey(result.getItem());
        if (!PACKS.contains(id.getNamespace())) return null;
        if (!fishPreparation(result)
                && (!DelightKitchen.meal(result) && !DrinkProduction.softDrink(result)
                        || id.getPath().endsWith("_food")
                        || id.getPath().endsWith("_feed")
                        || id.getPath().endsWith("_seeds")
                        || KitchenRecipes.preparation(result))) return null;
        var items = recipe.getIngredients().stream().filter(i -> !i.isEmpty()).toList();
        // Single-ingredient bag, crate and block unpacking is not a meal.
        if (items.size() < 2
                || items.size() > 9
                || items.stream().anyMatch(i -> i.getItems().length == 0)) return null;
        return new Dish(holder.id(), TYPE, items, result, 18 + 4 * items.size());
    }

    static boolean assemble(
            ServerLevel level,
            TownsfolkEntity chef,
            Building kitchen,
            Dish dish,
            List<ItemStack> items) {
        var holder = level.getRecipeManager().byKey(dish.id()).orElse(null);
        if (holder == null || !(holder.value() instanceof CraftingRecipe recipe)) return false;
        int width =
                recipe instanceof ShapedRecipe shaped
                        ? shaped.getWidth()
                        : Math.min(items.size(), 3);
        int height =
                recipe instanceof ShapedRecipe shaped ? shaped.getHeight() : (items.size() + 2) / 3;
        var grid = new ArrayList<ItemStack>();
        int index = 0;
        for (var slot : recipe.getIngredients()) {
            if (slot.isEmpty()) grid.add(ItemStack.EMPTY);
            else {
                if (index >= items.size()) return false;
                grid.add(KitchenRecipes.material(items.get(index++)));
            }
        }
        if (index != items.size() || grid.size() > width * height) return false;
        while (grid.size() < width * height) grid.add(ItemStack.EMPTY);
        var input = CraftingInput.of(width, height, grid);
        if (!recipe.matches(input, level)) return false;
        var result = recipe.assemble(input, level.registryAccess());
        if (!ItemStack.matches(result, dish.result())) return false;
        WorkSupplies.withCost(result, items.stream().mapToLong(WorkSupplies::cost).sum());
        boolean intermediate = fishPreparation(result);
        if (!intermediate && !WorkSupplies.outputRoom(chef, kitchen, result)) return false;
        var returns = recipe.getRemainingItems(input);
        var space = WorkSupplies.copy(chef.services.supplies);
        if (intermediate && !Village.insert(space, result.copy()).isEmpty()) return false;
        for (var stack : returns)
            if (!stack.isEmpty() && !Village.insert(space, stack.copy()).isEmpty()) return false;
        for (var stack : returns) if (!stack.isEmpty()) WorkSupplies.keep(chef, stack);
        if (intermediate) WorkSupplies.keep(chef, result);
        else WorkSupplies.product(chef, kitchen, result);
        return true;
    }
}
