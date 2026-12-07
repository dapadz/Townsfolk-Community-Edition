package com.eli.townsfolk.village.food;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.food.KitchenRecipes.Dish;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jspecify.annotations.Nullable;

/**
 * Farm & Charm 1.1 uses three distinct inventories. Native block entities own heat, time, yields
 * and remainders.
 */
final class CharmKitchen {
    private CharmKitchen() {}

    private static final String BATCH = "townsfolk:charm_meal";
    private static final String POT = "farm_and_charm:pot_cooking";
    private static final String ROASTER = "farm_and_charm:roaster";
    private static final String STOVE = "farm_and_charm:stove";
    private static final TagKey<Block> HEAT =
            TagKey.create(
                    Registries.BLOCK, ResourceLocation.parse("farm_and_charm:allows_cooking"));

    private static String type(BlockState state) {
        return switch (BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()) {
            case "farm_and_charm:cooking_pot" -> POT;
            case ROASTER -> ROASTER;
            case STOVE -> STOVE;
            default -> "";
        };
    }

    static boolean station(BlockState state) {
        return !type(state).isEmpty() || CharmPrep.station(state);
    }

    static boolean preparation(ItemStack result) {
        return BuiltInRegistries.ITEM
                        .getKey(result.getItem())
                        .toString()
                        .equals("farm_and_charm:yeast")
                || CharmPrep.preparation(result);
    }

    static @Nullable Dish describe(ServerLevel level, RecipeHolder<?> holder) {
        var recipe = holder.value();
        String key =
                String.valueOf(BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer()));
        if (!key.equals(POT) && !key.equals(ROASTER) && !key.equals(STOVE))
            return CharmPrep.describe(level, holder);
        var inputs = new ArrayList<>(recipe.getIngredients());
        boolean stove = key.equals(STOVE);
        if (inputs.isEmpty()
                || inputs.size() > (stove ? 3 : 6)
                || inputs.stream().anyMatch(Ingredient::isEmpty)) return null;
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        var encoded = Recipe.CODEC.encodeStart(ops, recipe).result();
        if (encoded.isEmpty() || !encoded.get().isJsonObject()) return null;
        var data = encoded.get().getAsJsonObject();
        // NPCs never bypass recipes gated by an individual player's progression.
        if (data.has("requiresLearning") && data.get("requiresLearning").getAsBoolean())
            return null;
        if (stove) inputs.add(Ingredient.of(Items.COAL, Items.CHARCOAL));
        else if (key.equals(ROASTER)
                || data.has("requireContainer") && data.get("requireContainer").getAsBoolean()) {
            if (!data.has("container")) return null;
            ItemStack bowl =
                    ItemStack.CODEC
                            .parse(ops, data.get("container"))
                            .result()
                            .orElse(ItemStack.EMPTY);
            if (bowl.isEmpty() || bowl.getCount() != 1) return null;
            inputs.add(Ingredient.of(bowl));
        }
        return new Dish(
                holder.id(),
                key,
                inputs,
                recipe.getResultItem(level.registryAccess()),
                20 + 4 * inputs.size());
    }

    private static boolean empty(Container inventory) {
        for (int i = 0; i < inventory.getContainerSize(); i++)
            if (!inventory.getItem(i).isEmpty()) return false;
        return true;
    }

    static boolean accepts(ServerLevel level, BlockPos pos, Dish dish) {
        String kind = type(level.getBlockState(pos));
        if (kind.isEmpty()) return CharmPrep.accepts(level, pos, dish);
        if (!kind.equals(dish.type())
                || !(level.getBlockEntity(pos) instanceof Container inv)
                || inv.getContainerSize() != (STOVE.equals(kind) ? 5 : 8)
                || !empty(inv)) return false;
        if (STOVE.equals(kind)) {
            var data = ((BlockEntity) inv).saveWithoutMetadata(level.registryAccess());
            return !data.getBoolean("ManuallyExtinguished")
                    && data.getCompound("Grill").getList("Items", 10).isEmpty();
        }
        BlockState heat = level.getBlockState(pos.below());
        return heat.is(HEAT)
                && (!heat.hasProperty(BlockStateProperties.LIT)
                        || heat.getValue(BlockStateProperties.LIT));
    }

    static boolean start(
            ServerLevel level,
            TownsfolkEntity chef,
            Building kitchen,
            BlockPos pos,
            Dish dish,
            List<ItemStack> ingredients) {
        if (type(level.getBlockState(pos)).isEmpty())
            return CharmPrep.start(level, chef, kitchen, pos, dish, ingredients);
        if (ingredients.size() != dish.ingredients().size() || !accepts(level, pos, dish))
            return false;
        var recipe = level.getRecipeManager().byKey(dish.id()).orElse(null);
        if (recipe == null || !(level.getBlockEntity(pos) instanceof Container inventory))
            return false;
        int n = recipe.value().getIngredients().size();
        boolean stove = dish.type().equals(STOVE);
        long cost = 0;
        var batch = new CompoundTag();
        batch.putLong("Kitchen", kitchen.framePos.asLong());
        batch.putString(
                "Product", BuiltInRegistries.ITEM.getKey(dish.result().getItem()).toString());
        batch.putUUID("Chef", chef.getUUID());
        for (int i = 0; i < ingredients.size(); i++) {
            var stack = ingredients.get(i);
            if (stack.getCount() != 1
                    || !dish.ingredients().get(i).test(KitchenRecipes.material(stack)))
                return false;
            cost += WorkSupplies.cost(stack);
        }
        for (int i = 0; i < ingredients.size(); i++) {
            int slot = i < n ? (stove ? i + 1 : i) : (stove ? 4 : 6);
            ItemStack stack = KitchenRecipes.material(ingredients.get(i));
            inventory.setItem(slot, stack);
            if (stack.hasCraftingRemainingItem()) {
                var rest = stack.getCraftingRemainingItem();
                if (!rest.isEmpty()) batch.put("Return" + slot, rest.save(level.registryAccess()));
            }
            if (stove && slot == 4) {
                batch.put("Return4", stack.save(level.registryAccess()));
                batch.putLong("Fuel", WorkSupplies.cost(ingredients.get(i)));
            }
        }
        batch.putLong("Cost", cost);
        ((BlockEntity) inventory).getPersistentData().put(BATCH, batch);
        inventory.setChanged();
        return true;
    }

    static ItemStack ready(ServerLevel level, Building kitchen, BlockPos pos) {
        String kind = type(level.getBlockState(pos));
        if (kind.isEmpty()) return CharmPrep.ready(level, kitchen, pos);
        if (!(level.getBlockEntity(pos) instanceof Container inv)) return ItemStack.EMPTY;
        var entity = (BlockEntity) inv;
        var batch = entity.getPersistentData().getCompound(BATCH);
        if (batch.isEmpty() || batch.getLong("Kitchen") != kitchen.framePos.asLong())
            return ItemStack.EMPTY;
        boolean stove = STOVE.equals(kind);
        ItemStack result = inv.getItem(stove ? 0 : 7);
        if (empty(inv)
                || !result.isEmpty()
                        && !batch.getString("Product")
                                .equals(
                                        BuiltInRegistries.ITEM
                                                .getKey(result.getItem())
                                                .toString())) {
            entity.getPersistentData().remove(BATCH);
            entity.setChanged();
            return ItemStack.EMPTY;
        }
        if (result.isEmpty()) return ItemStack.EMPTY;
        long cost = batch.getLong("Cost");
        if (stove && !inv.getItem(4).isEmpty()) cost -= batch.getLong("Fuel");
        return WorkSupplies.withCost(result.copy(), cost);
    }

    static ItemStack collect(ServerLevel level, Building kitchen, BlockPos pos) {
        String kind = type(level.getBlockState(pos));
        if (kind.isEmpty()) return CharmPrep.collect(level, kitchen, pos);
        ItemStack meal = ready(level, kitchen, pos);
        if (meal.isEmpty() || !(level.getBlockEntity(pos) instanceof Container inv))
            return ItemStack.EMPTY;
        var entity = (BlockEntity) inv;
        var batch = entity.getPersistentData().getCompound(BATCH);
        int out = STOVE.equals(kind) ? 0 : 7;
        inv.removeItem(out, meal.getCount());
        // Take only real recipe remainders. Other slots, including player-inserted ingredients, are
        // untouched.
        if (batch.hasUUID("Chef")
                && level.getEntity(batch.getUUID("Chef")) instanceof TownsfolkEntity owner
                && pos.closerToCenterThan(owner.position(), 4)) {
            for (int slot = 0; slot < inv.getContainerSize(); slot++) {
                if (!batch.contains("Return" + slot)) continue;
                var rest =
                        ItemStack.parseOptional(
                                level.registryAccess(), batch.getCompound("Return" + slot));
                if (rest.isEmpty() || !ItemStack.matches(rest, inv.getItem(slot))) continue;
                if (slot == 4 && out == 0) WorkSupplies.withCost(rest, batch.getLong("Fuel"));
                if (!WorkSupplies.room(owner.services.supplies, rest)) continue;
                inv.removeItem(slot, rest.getCount());
                WorkSupplies.keep(owner, rest);
            }
        }
        entity.getPersistentData().remove(BATCH);
        inv.setChanged();
        return meal;
    }
}
