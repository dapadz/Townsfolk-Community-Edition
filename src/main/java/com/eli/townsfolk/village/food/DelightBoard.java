package com.eli.townsfolk.village.food;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.food.KitchenRecipes.Dish;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.jspecify.annotations.Nullable;

/**
 * Use a real cutting board and a supplied utensil. Keep the actual portions rolled by Farmer's
 * Delight.
 */
@EventBusSubscriber(modid = "townsfolk")
public final class DelightBoard {
    private DelightBoard() {}

    static final ResourceLocation TYPE = ResourceLocation.parse("farmersdelight:cutting");
    private static final ResourceLocation BOARD =
            ResourceLocation.parse("farmersdelight:cutting_board");
    private static final TagKey<Item> TOOL =
            TagKey.create(Registries.ITEM, ResourceLocation.parse("c:tools/knife"));
    private static final GameProfile COOK =
            new GameProfile(UUID.fromString("6b957731-0a6d-4c7b-8f84-ecbb760f62c8"), "[TFBoard]");

    private record Capture(ServerLevel level, Vec3 outlet, List<ItemEntity> drops) {}

    private static final ThreadLocal<Capture> ACTIVE = new ThreadLocal<>();

    static boolean station(BlockState state) {
        return BOARD.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    static @Nullable Dish describe(ServerLevel level, RecipeHolder<?> holder) {
        var recipe = holder.value();
        var result = recipe.getResultItem(level.registryAccess());
        if (result.isEmpty()
                || recipe.getIngredients().size() != 1
                || !DelightKitchen.preparation(result) && !DelightKitchen.meal(result)) return null;
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        var encoded = Recipe.CODEC.encodeStart(ops, recipe).result().orElse(null);
        if (encoded == null || !encoded.isJsonObject() || !encoded.getAsJsonObject().has("tool"))
            return null;
        var accepts =
                Ingredient.CODEC
                        .parse(ops, encoded.getAsJsonObject().get("tool"))
                        .result()
                        .orElse(null);
        if (accepts == null) return null;
        var usable =
                java.util.Arrays.stream(Ingredient.of(TOOL).getItems())
                        .filter(accepts::test)
                        .toList();
        if (usable.isEmpty()) return null;
        return new Dish(
                holder.id(),
                TYPE.toString(),
                List.of(recipe.getIngredients().getFirst(), Ingredient.of(usable.stream())),
                result,
                24);
    }

    static boolean free(ServerLevel level, BlockPos pos) {
        if (!station(level.getBlockState(pos))) return false;
        var board = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.UP);
        return board != null && board.getSlots() == 1 && board.getStackInSlot(0).isEmpty();
    }

    @SubscribeEvent
    public static void onPortion(EntityJoinLevelEvent event) {
        var capture = ACTIVE.get();
        if (capture != null
                && event.getLevel() == capture.level
                && !event.loadedFromDisk()
                && event.getEntity() instanceof ItemEntity item
                && item.position().distanceToSqr(capture.outlet) < 1E-10) capture.drops.add(item);
    }

    static boolean cut(
            ServerLevel level,
            TownsfolkEntity chef,
            Building kitchen,
            BlockPos pos,
            Dish dish,
            List<ItemStack> inputs) {
        if (inputs.size() != 2 || !free(level, pos) || ACTIVE.get() != null) return false;
        var board = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.UP);
        var food = KitchenRecipes.material(inputs.get(0));
        var utensil = inputs.get(1).copy();
        if (!dish.ingredients().getFirst().test(food)
                || !dish.ingredients().getLast().test(utensil)) return false;
        var cook = FakePlayerFactory.get(level, COOK);
        if (cook.isCreative()
                || !cook.getInventory().isEmpty()
                || board == null
                || !board.insertItem(0, food, true).isEmpty()
                || !board.insertItem(0, food, false).isEmpty()) return false;
        var state = level.getBlockState(pos);
        var outlet = state.getValue(BlockStateProperties.HORIZONTAL_FACING).getCounterClockWise();
        var capture =
                new Capture(
                        level,
                        Vec3.atBottomCenterOf(pos).add(0, .2, 0).relative(outlet, .2),
                        new ArrayList<>());
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        cook.moveTo(chef.getX(), chef.getY(), chef.getZ(), chef.getYRot(), 0);
        cook.setItemInHand(InteractionHand.MAIN_HAND, utensil);
        ACTIVE.set(capture);
        try {
            state.useItemOn(cook.getMainHandItem(), level, cook, InteractionHand.MAIN_HAND, hit);
            utensil = cook.getMainHandItem().copy();
        } finally {
            ACTIVE.remove();
            cook.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
        if (!board.getStackInSlot(0).isEmpty()) {
            // The installed recipe rejected the operation. Only refund once the original input
            // leaves the board.
            if (!board.extractItem(0, 1, false).isEmpty()) return false;
            WorkSupplies.keep(chef, utensil);
            return true;
        }
        long cost =
                WorkSupplies.cost(inputs.getFirst())
                        + (utensil.isEmpty() ? WorkSupplies.cost(inputs.getLast()) : 0);
        WorkSupplies.keep(chef, utensil);
        for (var item : capture.drops) {
            if (!item.isAlive()
                    || level.getEntity(item.getUUID()) != item
                    || !item.getItem().is(dish.result().getItem())) continue;
            var portions = WorkSupplies.withCost(item.getItem().copy(), cost);
            item.discard();
            if (DelightKitchen.preparation(portions)) WorkSupplies.keep(chef, portions);
            else WorkSupplies.product(chef, kitchen, portions);
            cost = 0;
        }
        // Secondary byproducts stay in the world exactly where the block ejected them.
        return true;
    }
}
