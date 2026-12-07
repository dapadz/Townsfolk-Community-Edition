package com.eli.townsfolk.village.food;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.food.KitchenRecipes.Dish;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.world.LoadedChunks;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.jspecify.annotations.Nullable;

/** The native stove uses the server's campfire recipes. It ejects its output into the world. */
@EventBusSubscriber(modid = "townsfolk")
public final class DelightStove {
    private DelightStove() {}

    static final ResourceLocation STOVE = ResourceLocation.parse("farmersdelight:stove");
    static final String TYPE = "minecraft:campfire_cooking";
    private static final String BATCH = "townsfolk:stove_batch";
    private static final GameProfile COOK =
            new GameProfile(UUID.fromString("3201dd49-11e7-4aeb-84bc-18fcf8c78347"), "[TFStove]");

    static boolean station(BlockState state) {
        return STOVE.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    static boolean free(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!station(state)
                || !state.getOptionalValue(BlockStateProperties.LIT).orElse(false)
                || !level.isEmptyBlock(pos.above())) return false;
        var block = level.getBlockEntity(pos);
        if (block == null
                || output(level, pos, block.getPersistentData().getCompound(BATCH)) != null)
            return false;
        var inventory = block.saveWithoutMetadata(level.registryAccess()).getCompound("Inventory");
        return !inventory.isEmpty() && inventory.getList("Items", Tag.TAG_COMPOUND).isEmpty();
    }

    static boolean start(
            ServerLevel level,
            TownsfolkEntity chef,
            Building kitchen,
            BlockPos pos,
            Dish dish,
            ItemStack ingredient) {
        if (!free(level, pos)) return false;
        var input = new SingleRecipeInput(KitchenRecipes.material(ingredient));
        var recipe =
                level.getRecipeManager().getRecipeFor(RecipeType.CAMPFIRE_COOKING, input, level);
        if (recipe.isEmpty() || !recipe.get().id().equals(dish.id())) return false;
        var result = recipe.get().value().assemble(input, level.registryAccess());
        if (!ItemStack.matches(result, dish.result())) return false;
        var cook = FakePlayerFactory.get(level, COOK);
        if (cook.isCreative() || !cook.getInventory().isEmpty()) return false;
        cook.moveTo(chef.getX(), chef.getY(), chef.getZ(), chef.getYRot(), 0);
        cook.setItemInHand(InteractionHand.MAIN_HAND, KitchenRecipes.material(ingredient));
        var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, .5, 0), Direction.UP, pos, false);
        try {
            level.getBlockState(pos)
                    .useItemOn(cook.getMainHandItem(), level, cook, InteractionHand.MAIN_HAND, hit);
            if (!cook.getMainHandItem().isEmpty()) return false;
        } finally {
            cook.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
        var batch = new CompoundTag();
        batch.putLong("kitchen", kitchen.framePos.asLong());
        batch.putLong("cost", WorkSupplies.cost(ingredient));
        batch.put("result", result.save(level.registryAccess()));
        var block = level.getBlockEntity(pos);
        block.getPersistentData().put(BATCH, batch);
        block.setChanged();
        return true;
    }

    /**
     * Track only a fresh native ejection at this stove's exact outlet. No search for similar items
     * on the floor.
     */
    @SubscribeEvent
    public static void onOutput(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof ItemEntity item)
                || event.loadedFromDisk()
                || item.getOwner() != null
                || !(event.getLevel() instanceof ServerLevel level)) return;
        var origin = item.blockPosition();
        if (item.position().distanceToSqr(Vec3.atBottomCenterOf(origin)) > 1E-12) return;
        var pos = origin.below();
        if (!LoadedChunks.contains(level, pos) || !station(level.getBlockState(pos))) return;
        var block = level.getBlockEntity(pos);
        if (block == null) return;
        var batch = block.getPersistentData().getCompound(BATCH);
        if (!batch.contains("result")
                || batch.hasUUID("output")
                || !ItemStack.matches(
                        item.getItem(),
                        ItemStack.parseOptional(
                                level.registryAccess(), batch.getCompound("result")))) return;
        batch.putUUID("output", item.getUUID());
        item.setPickUpDelay(60);
        block.setChanged();
    }

    private static @Nullable ItemEntity output(ServerLevel level, BlockPos pos, CompoundTag batch) {
        if (!batch.hasUUID("output")
                || !(level.getEntity(batch.getUUID("output")) instanceof ItemEntity item)
                || !item.isAlive()
                || !item.blockPosition().closerThan(pos, 4)
                || !ItemStack.matches(
                        item.getItem(),
                        ItemStack.parseOptional(
                                level.registryAccess(), batch.getCompound("result")))) return null;
        return item;
    }

    static ItemStack serving(ServerLevel level, Building kitchen, BlockPos pos, boolean simulate) {
        var block = level.getBlockEntity(pos);
        if (block == null) return ItemStack.EMPTY;
        var batch = block.getPersistentData().getCompound(BATCH);
        if (!batch.contains("kitchen") || batch.getLong("kitchen") != kitchen.framePos.asLong())
            return ItemStack.EMPTY;
        var item = output(level, pos, batch);
        if (item == null) return ItemStack.EMPTY;
        var meal = WorkSupplies.withCost(item.getItem().copy(), batch.getLong("cost"));
        if (!simulate) {
            item.discard();
            block.getPersistentData().remove(BATCH);
            block.setChanged();
        }
        return meal;
    }
}
