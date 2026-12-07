package com.eli.townsfolk.village.food;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.food.KitchenRecipes.Dish;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.world.LoadedChunks;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.jspecify.annotations.Nullable;

/**
 * Farm &amp; Charm manual food preparation. The native blocks own their inputs, progress and
 * outputs.
 */
@EventBusSubscriber(modid = "townsfolk")
public final class CharmPrep {
    private CharmPrep() {}

    private static final String MIXER = "farm_and_charm:crafting_bowl";
    private static final String MINCER = "farm_and_charm:mincer";
    private static final String BOARD = "farm_and_charm:cutting_board";
    private static final String ASSEMBLY = "farm_and_charm:cutting_board_assembly";
    private static final String BATCH = "townsfolk:prep";
    private static final TagKey<Item> TOOL =
            TagKey.create(Registries.ITEM, ResourceLocation.parse("c:tools/knife"));
    private static final GameProfile OPERATOR =
            new GameProfile(UUID.fromString("99b45553-9bf9-4edd-bd74-8a3e32804eac"), "[TFKitchen]");

    private static String kind(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    static boolean station(BlockState state) {
        return switch (kind(state)) {
            case MIXER, MINCER, BOARD -> true;
            default -> false;
        };
    }

    static boolean preparation(ItemStack stack) {
        return switch (BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()) {
            case "farm_and_charm:butter",
                    "farm_and_charm:dough",
                    "farm_and_charm:flour",
                    "farm_and_charm:raw_pasta",
                    "farm_and_charm:bacon",
                    "farm_and_charm:lamb_ham",
                    "farm_and_charm:chicken_parts",
                    "farm_and_charm:minced_beef",
                    "minecraft:sugar",
                    "minecraft:brown_mushroom",
                    "minecraft:red_mushroom",
                    "bakery:cake_dough",
                    "bakery:sweet_dough" ->
                    true;
            default -> false;
        };
    }

    static @Nullable Dish describe(ServerLevel level, RecipeHolder<?> holder) {
        var recipe = holder.value();
        String type = String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType()));
        int limit =
                switch (type) {
                    case MIXER -> 4;
                    case MINCER, BOARD -> 1;
                    case ASSEMBLY -> 5;
                    default -> 0;
                };
        if (limit == 0) return null;
        var result = recipe.getResultItem(level.registryAccess());
        if (result.isEmpty() || !preparation(result) && !VillageEconomy.meal(result)) return null;
        String id = BuiltInRegistries.ITEM.getKey(result.getItem()).getPath();
        if (id.endsWith("_feed")
                || id.endsWith("_fodder")
                || id.startsWith("dog_food")
                || id.startsWith("cat_food")) return null;
        // The assembly recipe's getIngredients() already appends its optional finisher.
        var inputs = recipe.getIngredients().stream().filter(i -> !i.isEmpty()).toList();
        if (inputs.isEmpty()
                || inputs.size() > limit
                || inputs.stream().anyMatch(i -> i.getItems().length == 0)) return null;
        return new Dish(holder.id(), type, inputs, result, 16 + 4 * inputs.size());
    }

    private static ItemStack saved(ServerLevel level, CompoundTag data, String key) {
        return ItemStack.parseOptional(level.registryAccess(), data.getCompound(key));
    }

    static boolean accepts(ServerLevel level, BlockPos pos, Dish dish) {
        if (!LoadedChunks.contains(level, pos)) return false;
        String kind = kind(level.getBlockState(pos));
        if (!(kind.equals(BOARD) && dish.type().equals(ASSEMBLY)) && !kind.equals(dish.type()))
            return false;
        var machine = level.getBlockEntity(pos);
        if (machine == null) return false;
        var tag = machine.getPersistentData().getCompound(BATCH);
        if (ejected(level, pos, tag) != null) return false;
        if (kind.equals(BOARD)) {
            var data = machine.saveWithoutMetadata(level.registryAccess());
            if (!data.getList("Items", Tag.TAG_COMPOUND).isEmpty() || data.contains("Pending"))
                return false;
            var tool = saved(level, data, "Knife");
            return dish.type().equals(ASSEMBLY) ? tool.isEmpty() : tool.is(TOOL);
        }
        int slots = kind.equals(MIXER) ? 5 : kind.equals(MINCER) ? 2 : 0;
        if (slots == 0 || !(machine instanceof WorldlyContainer c) || c.getContainerSize() != slots)
            return false;
        for (int i = 0; i < slots; i++) if (!c.getItem(i).isEmpty()) return false;
        return true;
    }

    static boolean start(
            ServerLevel level,
            TownsfolkEntity chef,
            Building kitchen,
            BlockPos pos,
            Dish dish,
            List<ItemStack> ingredients) {
        if (!accepts(level, pos, dish) || ingredients.size() != dish.ingredients().size())
            return false;
        var machine = level.getBlockEntity(pos);
        var inputs = ingredients.stream().map(KitchenRecipes::material).toList();
        var stacks = new ListTag();
        for (int i = 0; i < inputs.size(); i++) {
            var stack = inputs.get(i);
            if (ingredients.get(i).getCount() != 1 || !dish.ingredients().get(i).test(stack))
                return false;
            if (machine instanceof WorldlyContainer c
                    && !c.canPlaceItemThroughFace(i, stack, Direction.UP)) return false;
            stacks.add(stack.save(level.registryAccess()));
        }
        var batch = new CompoundTag();
        batch.putLong("Kitchen", kitchen.framePos.asLong());
        batch.putUUID("Chef", chef.getUUID());
        batch.putLong("Cost", ingredients.stream().mapToLong(WorkSupplies::cost).sum());
        batch.putString("Type", dish.type());
        batch.put("Product", dish.result().save(level.registryAccess()));
        batch.put("Inputs", stacks);
        if (machine instanceof WorldlyContainer c) {
            for (int i = 0; i < inputs.size(); i++) c.setItem(i, inputs.get(i));
            machine.getPersistentData().put(BATCH, batch);
        } else {
            // Assembly takes several interactions. Roll back a rejected prefix before the caller
            // refunds it.
            var snapshot = machine.saveWithoutMetadata(level.registryAccess());
            machine.getPersistentData().put(BATCH, batch);
            for (var input : inputs) {
                if (!click(level, chef, pos, input)) {
                    machine.loadWithComponents(snapshot, level.registryAccess());
                    machine.getPersistentData().remove(BATCH);
                    machine.setChanged();
                    return false;
                }
            }
        }
        machine.setChanged();
        return true;
    }

    private static boolean click(
            ServerLevel level, TownsfolkEntity chef, BlockPos pos, ItemStack stack) {
        var player = FakePlayerFactory.get(level, OPERATOR);
        if (player.isCreative() || !player.getInventory().isEmpty()) return false;
        player.moveTo(chef.getX(), chef.getY(), chef.getZ(), chef.getYRot(), chef.getXRot());
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var state = level.getBlockState(pos);
        if (stack.isEmpty()) return state.useWithoutItem(level, player, hit).consumesAction();
        player.setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
        try {
            state.useItemOn(
                    player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, hit);
            return player.getMainHandItem().isEmpty();
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
    }

    private static @Nullable CompoundTag order(ServerLevel level, Building kitchen, BlockPos pos) {
        if (!LoadedChunks.contains(level, pos) || !station(level.getBlockState(pos))) return null;
        var machine = level.getBlockEntity(pos);
        if (machine == null || !machine.getPersistentData().contains(BATCH)) return null;
        var batch = machine.getPersistentData().getCompound(BATCH);
        return batch.getLong("Kitchen") == kitchen.framePos.asLong() ? batch : null;
    }

    /**
     * Re-check the actual slots before each click. Never operate on a player's replacement batch.
     */
    static boolean inProgress(ServerLevel level, Building kitchen, BlockPos pos) {
        var batch = order(level, kitchen, pos);
        if (batch == null || batch.hasUUID("Output")) return false;
        var machine = level.getBlockEntity(pos);
        var inputs = batch.getList("Inputs", Tag.TAG_COMPOUND);
        if (inputs.isEmpty()) return false;
        if (machine instanceof WorldlyContainer c) {
            if (inputs.size() >= c.getContainerSize()) return false;
            for (int i = 0; i < c.getContainerSize(); i++) {
                var expected =
                        i < inputs.size()
                                ? ItemStack.parseOptional(
                                        level.registryAccess(), inputs.getCompound(i))
                                : ItemStack.EMPTY;
                if (!ItemStack.matches(expected, c.getItem(i))) return false;
            }
            return true;
        }
        var data = machine.saveWithoutMetadata(level.registryAccess());
        if (batch.getString("Type").equals(ASSEMBLY))
            return !data.contains("Knife")
                    && inputs.equals(data.getList("Items", Tag.TAG_COMPOUND));
        return saved(level, data, "Knife").is(TOOL)
                && inputs.getCompound(0).equals(data.getCompound("Pending"));
    }

    static void operate(ServerLevel level, TownsfolkEntity chef, Building kitchen, BlockPos pos) {
        if (inProgress(level, kitchen, pos)) click(level, chef, pos, ItemStack.EMPTY);
    }

    /**
     * Farm &amp; Charm ejects the board output immediately and the mincer output on the next tick.
     * Identify the new entity by the exact outlet and batch, never search the floor for lookalikes.
     */
    @SubscribeEvent
    public static void onEjection(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof ItemEntity item)
                || event.loadedFromDisk()
                || !(event.getLevel() instanceof ServerLevel level)
                || item.getOwner() != null) return;
        var origin = item.blockPosition();
        double y = item.getY() - origin.getY();
        if (Math.abs(y - .2) < 1E-7) {
            if (item.position().distanceToSqr(Vec3.atBottomCenterOf(origin).add(0, .2, 0)) < 1E-12)
                attach(level, origin, item, BOARD);
        } else if (Math.abs(y - .34375) < 1E-7) {
            for (var side : Direction.Plane.HORIZONTAL) {
                var pos = origin.relative(side.getOpposite());
                if (item.position()
                                .distanceToSqr(
                                        Vec3.atCenterOf(pos).relative(side, .7).add(0, -.15625, 0))
                        > 1E-12) continue;
                if (LoadedChunks.contains(level, pos)
                        && level.getBlockState(pos)
                                .getOptionalValue(BlockStateProperties.HORIZONTAL_FACING)
                                .map(f -> f.getClockWise() == side)
                                .orElse(false)) attach(level, pos, item, MINCER);
                return;
            }
        }
    }

    private static void attach(ServerLevel level, BlockPos pos, ItemEntity item, String source) {
        if (!LoadedChunks.contains(level, pos) || !kind(level.getBlockState(pos)).equals(source))
            return;
        var machine = level.getBlockEntity(pos);
        if (machine == null || !machine.getPersistentData().contains(BATCH)) return;
        var batch = machine.getPersistentData().getCompound(BATCH);
        if (batch.hasUUID("Output")
                || !ItemStack.matches(saved(level, batch, "Product"), item.getItem())) return;
        batch.putUUID("Output", item.getUUID());
        // A staffed mincer can otherwise throw its output beyond the counter before the cook's next
        // action.
        if (source.equals(MINCER))
            item.setDeltaMovement(item.getDeltaMovement().multiply(.2, 1, .2));
        item.setPickUpDelay(60);
        machine.setChanged();
    }

    private static @Nullable ItemEntity ejected(
            ServerLevel level, BlockPos pos, CompoundTag batch) {
        if (!batch.hasUUID("Output")
                || !(level.getEntity(batch.getUUID("Output")) instanceof ItemEntity item)
                || !item.isAlive()
                || !item.blockPosition().closerThan(pos, 4)
                || !ItemStack.matches(item.getItem(), saved(level, batch, "Product"))) return null;
        return item;
    }

    static ItemStack ready(ServerLevel level, Building kitchen, BlockPos pos) {
        var batch = order(level, kitchen, pos);
        if (batch == null) return ItemStack.EMPTY;
        ItemStack actual;
        if (batch.getString("Type").equals(MIXER)) {
            if (!(level.getBlockEntity(pos) instanceof WorldlyContainer c)
                    || c.getContainerSize() != 5) return ItemStack.EMPTY;
            actual = c.getItem(4);
            if (!ItemStack.matches(actual, saved(level, batch, "Product"))) return ItemStack.EMPTY;
        } else {
            var output = ejected(level, pos, batch);
            if (output == null) return ItemStack.EMPTY;
            actual = output.getItem();
        }
        return WorkSupplies.withCost(actual.copy(), batch.getLong("Cost"));
    }

    static ItemStack collect(ServerLevel level, Building kitchen, BlockPos pos) {
        if (ready(level, kitchen, pos).isEmpty()) return ItemStack.EMPTY;
        var machine = level.getBlockEntity(pos);
        var batch = machine.getPersistentData().getCompound(BATCH);
        ItemStack result;
        if (batch.getString("Type").equals(MIXER)) {
            var c = (WorldlyContainer) machine;
            result = c.removeItem(4, c.getItem(4).getCount());
            var inputs = batch.getList("Inputs", Tag.TAG_COMPOUND);
            for (int i = 0; i < inputs.size(); i++) {
                var input = ItemStack.parseOptional(level.registryAccess(), inputs.getCompound(i));
                var rest = c.getItem(i);
                if (rest.isEmpty()
                        || !input.hasCraftingRemainingItem()
                        || !ItemStack.matches(input.getCraftingRemainingItem(), rest)) continue;
                ItemStack returned = c.removeItem(i, rest.getCount());
                if (level.getEntity(batch.getUUID("Chef")) instanceof TownsfolkEntity owner
                        && owner.blockPosition().closerThan(pos, 4))
                    WorkSupplies.keep(owner, returned);
                else Block.popResource(level, pos, returned);
            }
        } else {
            var entity = ejected(level, pos, batch);
            if (entity == null) return ItemStack.EMPTY;
            result = entity.getItem().copy();
            entity.discard();
        }
        machine.getPersistentData().remove(BATCH);
        machine.setChanged();
        return WorkSupplies.withCost(result, batch.getLong("Cost"));
    }
}
