package com.eli.townsfolk.village.food;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.food.KitchenRecipes.Dish;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.world.LoadedChunks;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.wrapper.RecipeWrapper;
import org.jspecify.annotations.Nullable;

/**
 * Farmer's Delight 1.3.x exposes six ingredients from above and the serving container + output from
 * the side.
 */
final class DelightKitchen {
    private DelightKitchen() {}

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath("farmersdelight", key);
    }

    private static final ResourceLocation POT = id("cooking_pot");
    private static final ResourceLocation COOKING = id("cooking");
    private static final TagKey<Block> HEAT = TagKey.create(Registries.BLOCK, id("heat_sources"));
    private static final TagKey<Block> CONDUCTOR =
            TagKey.create(Registries.BLOCK, id("heat_conductors"));
    private static final int BOWL_SLOT = 7, OUTPUT = 8;
    private static final String BATCH = "townsfolk:pot_batch";
    private static final String LEGACY = "townsfolk:rice_batch";

    static boolean station(BlockState state) {
        return POT.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()))
                || DelightStove.station(state)
                || DelightBoard.station(state);
    }

    static boolean preparation(ItemStack stack) {
        return switch (AgriculturalDemand.id(stack)) {
            case "farmersdelight:tomato_sauce",
                    "farmersdelight:raw_pasta",
                    "farmersdelight:rice",
                    "farmersdelight:pumpkin_slice",
                    "farmersdelight:cabbage_leaf",
                    "farmersdelight:bacon",
                    "farmersdelight:minced_beef",
                    "farmersdelight:chicken_cuts",
                    "farmersdelight:cod_slice",
                    "farmersdelight:salmon_slice",
                    "farmersdelight:mutton_chops" ->
                    true;
            default -> false;
        };
    }

    static boolean meal(ItemStack stack) {
        if (!VillageEconomy.meal(stack)) return false;
        var path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        if (path.endsWith("_feed")
                || path.endsWith("_fodder")
                || path.endsWith("_cider")
                || path.equals("dog_food")
                || path.equals("cat_food")
                || path.equals("animal_food")
                || path.equals("pet_food")) return false;
        var food = stack.get(DataComponents.FOOD);
        return food != null
                && food.effects().stream()
                        .noneMatch(
                                effect ->
                                        effect.effect().getEffect().value().getCategory()
                                                == MobEffectCategory.HARMFUL);
    }

    static @Nullable Dish describe(
            ServerLevel level, RecipeHolder<?> holder, ResourceLocation type) {
        var recipe = holder.value();
        if (type.equals(DelightBoard.TYPE)) return DelightBoard.describe(level, holder);
        if (recipe.getType() == RecipeType.CAMPFIRE_COOKING
                && BuiltInRegistries.BLOCK.containsKey(DelightStove.STOVE)) {
            var meal = recipe.getResultItem(level.registryAccess());
            return meal(meal) && recipe.getIngredients().size() == 1
                    ? new Dish(holder.id(), DelightStove.TYPE, recipe.getIngredients(), meal, 20)
                    : null;
        }
        if (!COOKING.equals(type)) return null;
        var result = recipe.getResultItem(level.registryAccess());
        var ingredients = new ArrayList<>(recipe.getIngredients());
        if (result.isEmpty()
                || !preparation(result) && !meal(result)
                || ingredients.isEmpty()
                || ingredients.size() > 6) return null;
        // A datapack can override the ordinary bowl or bottle returned by consuming the meal.
        var vessel = result.getCraftingRemainingItem();
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        var json = Recipe.CODEC.encodeStart(ops, recipe).result().orElse(null);
        if (json == null || !json.isJsonObject()) return null;
        var override = json.getAsJsonObject().get("container");
        if (override != null) {
            var replacement = ItemStack.OPTIONAL_CODEC.parse(ops, override).result().orElse(null);
            if (replacement == null) return null;
            if (!replacement.isEmpty()) vessel = replacement;
        }
        if (!vessel.isEmpty()) {
            if (result.getCount() > vessel.getMaxStackSize()) return null;
            for (int i = 0; i < result.getCount(); i++)
                ingredients.add(Ingredient.of(vessel.getItem()));
        }
        return new Dish(holder.id(), type.toString(), ingredients, result, 24);
    }

    private static boolean heated(ServerLevel level, BlockPos pos) {
        BlockState heat = level.getBlockState(pos.below());
        if (!heat.is(HEAT) && heat.is(CONDUCTOR)) heat = level.getBlockState(pos.below(2));
        return heat.is(HEAT)
                && (!heat.hasProperty(BlockStateProperties.LIT)
                        || heat.getValue(BlockStateProperties.LIT));
    }

    private record Pot(BlockEntity entity, IItemHandler above, IItemHandler side) {
        boolean empty() {
            for (int i = 0; i <= OUTPUT; i++) if (!above.getStackInSlot(i).isEmpty()) return false;
            return true;
        }

        void clear() {
            entity.getPersistentData().remove(BATCH);
            entity.getPersistentData().remove(LEGACY);
            entity.setChanged();
        }

        ItemStack serving(Building kitchen, boolean simulate) {
            var data = entity.getPersistentData();
            boolean old = !data.contains(BATCH) && data.contains(LEGACY);
            var batch = data.getCompound(old ? LEGACY : BATCH);
            if (!batch.contains("kitchen") || batch.getLong("kitchen") != kitchen.framePos.asLong())
                return ItemStack.EMPTY;
            if (empty()) {
                // A player or hopper already collected it. Do not claim a later serving as this
                // batch.
                clear();
                return ItemStack.EMPTY;
            }
            int expected = old ? 1 : batch.getInt("count");
            String product = old ? "farmersdelight:cooked_rice" : batch.getString("product");
            var stack = side.getStackInSlot(OUTPUT);
            if (stack.isEmpty()
                    || stack.getCount() != expected
                    || !product.equals(AgriculturalDemand.id(stack))) return ItemStack.EMPTY;
            var meal = side.extractItem(OUTPUT, expected, simulate);
            if (meal.isEmpty()) return ItemStack.EMPTY;
            if (!simulate) clear();
            return WorkSupplies.withCost(meal.copy(), batch.getLong("cost"));
        }
    }

    private static @Nullable Pot access(ServerLevel level, BlockPos pos) {
        if (!LoadedChunks.contains(level, pos)
                || !POT.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock())))
            return null;
        var entity = level.getBlockEntity(pos);
        var above = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.UP);
        var side = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.DOWN);
        if (entity == null
                || above == null
                || side == null
                || above.getSlots() != 9
                || side.getSlots() != 9) return null;
        return new Pot(entity, above, side);
    }

    static boolean accepts(ServerLevel level, BlockPos pos, Dish dish) {
        if (dish.type().equals(DelightBoard.TYPE.toString())) return DelightBoard.free(level, pos);
        if (dish.type().equals(DelightStove.TYPE)) return DelightStove.free(level, pos);
        if (DelightStove.station(level.getBlockState(pos))) return false;
        var pot = access(level, pos);
        return pot != null && pot.empty() && heated(level, pos);
    }

    static ItemStack ready(ServerLevel level, Building kitchen, BlockPos pos) {
        if (DelightStove.station(level.getBlockState(pos)))
            return DelightStove.serving(level, kitchen, pos, true);
        var pot = access(level, pos);
        return pot == null ? ItemStack.EMPTY : pot.serving(kitchen, true);
    }

    static ItemStack collect(ServerLevel level, Building kitchen, BlockPos pos) {
        if (DelightStove.station(level.getBlockState(pos)))
            return DelightStove.serving(level, kitchen, pos, false);
        var pot = access(level, pos);
        return pot == null ? ItemStack.EMPTY : pot.serving(kitchen, false);
    }

    private static boolean matches(
            ServerLevel level, Dish dish, RecipeType<?> type, ItemStackHandler inputs) {
        // The optional mod's cooking recipes take a RecipeWrapper. The registry erases its type.
        if (!COOKING.equals(BuiltInRegistries.RECIPE_TYPE.getKey(type))) return false;
        @SuppressWarnings("unchecked")
        var cooking = (RecipeType<Recipe<RecipeWrapper>>) type;
        // Two recipes may accept the same tag members. Check the recipe actually selected by the
        // native block.
        var selected =
                level.getRecipeManager().getRecipeFor(cooking, new RecipeWrapper(inputs), level);
        return selected.isPresent() && selected.get().id().equals(dish.id());
    }

    static boolean start(
            ServerLevel level,
            TownsfolkEntity chef,
            Building kitchen,
            BlockPos pos,
            Dish dish,
            List<ItemStack> ingredients) {
        if (dish.type().equals(DelightBoard.TYPE.toString()))
            return DelightBoard.cut(level, chef, kitchen, pos, dish, ingredients);
        if (dish.type().equals(DelightStove.TYPE))
            return ingredients.size() == 1
                    && DelightStove.start(level, chef, kitchen, pos, dish, ingredients.getFirst());
        var pot = access(level, pos);
        var holder = level.getRecipeManager().byKey(dish.id()).orElse(null);
        if (holder == null || pot == null || !pot.empty() || !heated(level, pos)) return false;
        int food = holder.value().getIngredients().size();
        if (food < 1
                || food > 6
                || ingredients.size() < food
                || ingredients.size() != dish.ingredients().size()) return false;
        var trial = new ItemStackHandler(6);
        for (int i = 0; i < food; i++) {
            var item = KitchenRecipes.material(ingredients.get(i));
            if (!pot.above.insertItem(i, item, true).isEmpty()) return false;
            trial.setStackInSlot(i, item);
        }
        if (!matches(level, dish, holder.value().getType(), trial)) return false;
        int count = ingredients.size() - food;
        var bowl =
                count == 0
                        ? ItemStack.EMPTY
                        : KitchenRecipes.material(ingredients.get(food)).copyWithCount(count);
        if (count > 0 && !pot.side.insertItem(BOWL_SLOT, bowl, true).isEmpty()) return false;

        // Only the six ingredient slots permit extraction. Insert the serving vessels last.
        int filled = 0;
        while (filled < food
                && pot.above.insertItem(filled, trial.getStackInSlot(filled), false).isEmpty())
            filled++;
        if (filled < food || count > 0 && !pot.side.insertItem(BOWL_SLOT, bowl, false).isEmpty()) {
            for (int i = 0; i < filled; i++) pot.above.extractItem(i, 1, false);
            return false;
        }
        var batch = new CompoundTag();
        batch.putLong("kitchen", kitchen.framePos.asLong());
        batch.putString("product", AgriculturalDemand.id(dish.result()));
        batch.putInt("count", dish.result().getCount());
        batch.putLong("cost", ingredients.stream().mapToLong(WorkSupplies::cost).sum());
        pot.entity.getPersistentData().put(BATCH, batch);
        pot.entity.setChanged();
        // Native cookingTick handles heat, time, consumed ingredients and ejected empty containers.
        return true;
    }
}
