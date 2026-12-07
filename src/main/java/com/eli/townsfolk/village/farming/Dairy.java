package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * A batch is planned at the counter and rechecked at the cauldron before any ingredients are spent.
 */
public final class Dairy {
    private static final ResourceLocation MILK_BOTTLE =
            ResourceLocation.parse("farmersdelight:milk_bottle");
    private static final net.minecraft.tags.TagKey<Item> CHEESES =
            net.minecraft.tags.TagKey.create(
                    net.minecraft.core.registries.Registries.ITEM,
                    ResourceLocation.parse("c:cheeses"));

    private Dairy() {}

    public static boolean station(BlockState state) {
        return state.is(Blocks.CAULDRON) || state.is(Blocks.WATER_CAULDRON);
    }

    public static boolean food(ItemStack stack) {
        return stack.is(ModItems.CHEESE.get())
                || stack.is(ModItems.CREAM.get())
                || stack.is(ModItems.BUTTER.get())
                || stack.is(ModItems.COTTAGE_CHEESE.get())
                || stack.is(ModItems.YOGURT.get())
                || stack.is(CHEESES) && VillageEconomy.meal(stack);
    }

    public static boolean ingredient(ItemStack stack) {
        return stack.is(Items.MILK_BUCKET)
                || stack.is(Items.BOWL)
                || stack.is(Items.SUGAR)
                || stack.is(Items.EGG)
                || stack.is(ModItems.CREAM.get())
                || MILK_BOTTLE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private record Recipe(Item item, int portions, @Nullable Item extra) {}

    public record Batch(List<WorkSupplies.Input> inputs, ItemStack product, ItemStack empties) {
        public boolean finish(TownsfolkEntity worker, Building dairy) {
            ItemStack made = WorkSupplies.craft(worker, dairy, inputs, product, empties);
            if (made.isEmpty()) return false;
            // Reserve half of a fresh batch for churning. A purchased batch is never taken back
            // from a shelf.
            if (made.is(ModItems.CREAM.get())
                    && stock(worker, dairy, ModItems.BUTTER.get()) < 4
                    && worker.services.supplies.countItem(ModItems.CREAM.get()) < 2
                    && WorkSupplies.room(worker.services.supplies, made.copyWithCount(2))) {
                WorkSupplies.keep(worker, made.split(2));
            }
            WorkSupplies.product(worker, dairy, made);
            if (!empties.isEmpty()) WorkSupplies.product(worker, dairy, empties.copy());
            return true;
        }
    }

    private static int stock(TownsfolkEntity worker, Building dairy, Item item) {
        return Shops.count((ServerLevel) worker.level(), dairy, stack -> stack.is(item))
                + worker.inventory.countItem(item);
    }

    public static @Nullable Batch next(TownsfolkEntity worker, Building dairy) {
        int cream =
                worker.services.supplies.countItem(ModItems.CREAM.get())
                        + worker.inventory.countItem(ModItems.CREAM.get());
        if (cream >= 2 && stock(worker, dairy, ModItems.BUTTER.get()) < 4) {
            return new Batch(
                    List.of(WorkSupplies.Input.of(ModItems.CREAM.get(), 2)),
                    new ItemStack(ModItems.BUTTER.get(), 2),
                    ItemStack.EMPTY);
        }

        Recipe best = null, missing = null;
        int least = Integer.MAX_VALUE;
        // Prefer a product with less than one batch left, keeping cheese available even without
        // extras.
        for (Recipe recipe :
                List.of(
                        new Recipe(ModItems.CHEESE.get(), 3, null),
                        new Recipe(ModItems.CREAM.get(), 4, Items.BOWL),
                        new Recipe(ModItems.COTTAGE_CHEESE.get(), 4, Items.EGG),
                        new Recipe(ModItems.YOGURT.get(), 4, Items.SUGAR))) {
            int amount = stock(worker, dairy, recipe.item);
            if (amount >= recipe.portions * 2 || amount >= least) continue;
            if (recipe.extra != null
                    && WorkSupplies.available(worker, dairy, s -> s.is(recipe.extra)) < 1) {
                if (missing == null) missing = recipe;
                continue;
            }
            best = recipe;
            least = amount;
        }
        if (best == null) best = missing;
        if (best == null) return null;

        var inputs = new ArrayList<WorkSupplies.Input>(2);
        var bottle = BuiltInRegistries.ITEM.getOptional(MILK_BOTTLE).orElse(null);
        // Farmer's Delight uses four bottles per milk bucket. Never treat a single bottle as a full
        // bucket.
        boolean bottled =
                bottle != null
                        && worker.services.supplies.countItem(Items.MILK_BUCKET) == 0
                        && worker.inventory.countItem(Items.MILK_BUCKET) == 0
                        && WorkSupplies.available(worker, dairy, s -> s.is(bottle)) >= 4;
        inputs.add(
                bottled
                        ? WorkSupplies.Input.of(bottle, 4)
                        : WorkSupplies.Input.of(Items.MILK_BUCKET, 1));
        if (best.extra != null) inputs.add(WorkSupplies.Input.of(best.extra, 1));
        return new Batch(
                inputs,
                new ItemStack(best.item, best.portions),
                bottled ? new ItemStack(Items.GLASS_BOTTLE, 4) : new ItemStack(Items.BUCKET));
    }
}
