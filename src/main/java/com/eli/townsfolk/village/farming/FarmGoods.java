package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.world.LoadedChunks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;
import org.jspecify.annotations.Nullable;

/** Identifies the inputs and products handled by farm workers. */
public final class FarmGoods {
    private static final TagKey<Item> FEED_GRAINS =
            TagKey.create(Registries.ITEM, com.eli.townsfolk.Townsfolk.id("feed_grains"));

    private FarmGoods() {}

    public static boolean feedGrain(ItemStack stack) {
        return stack.is(FEED_GRAINS);
    }

    public static boolean stem(BlockState plant) {
        return plant.is(Blocks.PUMPKIN_STEM)
                || plant.is(Blocks.MELON_STEM)
                || plant.is(Blocks.ATTACHED_PUMPKIN_STEM)
                || plant.is(Blocks.ATTACHED_MELON_STEM);
    }

    /**
     * A pumpkin or melon only belongs to the field when its live stem points to this exact block.
     */
    public static @Nullable BlockPos attachedFruit(
            ServerLevel level, Village village, Building farm, BlockPos stem, BlockState plant) {
        boolean pumpkin = plant.is(Blocks.ATTACHED_PUMPKIN_STEM);
        if (!pumpkin && !plant.is(Blocks.ATTACHED_MELON_STEM)) return null;
        if (!LoadedChunks.contains(level, stem)
                || !farm.ownsFarmBed(village, stem.below())
                || !FarmPlots.soil(level.getBlockState(stem.below()))) return null;
        BlockPos fruit = stem.relative(plant.getValue(AttachedStemBlock.FACING));
        if (!LoadedChunks.contains(level, fruit)
                || !farm.ownsPointsAt(fruit)
                || !farm.ownsFarmBed(village, fruit.below())
                || !level.getBlockState(fruit).is(pumpkin ? Blocks.PUMPKIN : Blocks.MELON))
            return null;
        BlockState ground = level.getBlockState(fruit.below());
        return FarmPlots.soil(ground) || ground.is(BlockTags.DIRT) ? fruit : null;
    }

    public static boolean seed(ItemStack stack) {
        return fieldSeed(stack);
    }

    public static boolean fieldSeed(ItemStack stack) {
        return stack.is(Items.WHEAT_SEEDS)
                || stack.is(Items.BEETROOT_SEEDS)
                || stack.is(Items.PUMPKIN_SEEDS)
                || stack.is(Items.MELON_SEEDS)
                || stack.is(ModItems.GRAPE_SEEDS.get())
                || stack.is(ModItems.HOP_SEEDS.get())
                || stack.is(ModItems.FLOWER_SEEDS.get())
                || !stack.is(Tags.Items.CROPS)
                        && FarmPlots.seed(stack)
                        && (stack.is(Tags.Items.SEEDS)
                                || BuiltInRegistries.ITEM
                                        .getKey(stack.getItem())
                                        .getPath()
                                        .endsWith("_seeds")
                                || BuiltInRegistries.ITEM
                                        .getKey(stack.getItem())
                                        .getPath()
                                        .equals("kernels"));
    }

    public static boolean crop(ItemStack stack) {
        return produce(stack) || byproduct(stack) || fieldSeed(stack) || stack.is(Items.BONE_MEAL);
    }

    public static boolean produce(ItemStack stack) {
        // Farmer's Delight and Farm & Charm both publish their harvests through c:crops.
        if (stack.isEmpty()) return false;
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getNamespace().equals("farmersdelight")
                        && (id.getPath().equals("rice_panicle") || id.getPath().equals("rice"))
                || stack.is(ModItems.HOPS.get())
                || stack.is(ModItems.GRAPES.get())
                || stack.is(Items.POPPY)
                || stack.is(Items.DANDELION)
                || stack.is(Items.CORNFLOWER)
                || stack.is(Tags.Items.CROPS)
                || stack.is(Items.WHEAT)
                || stack.is(Items.CARROT)
                || stack.is(Items.POTATO)
                || stack.is(Items.BEETROOT)
                || stack.is(Items.PUMPKIN)
                || stack.is(Items.MELON_SLICE)
                || stack.is(Items.SUGAR_CANE)
                || stack.is(Items.SUGAR)
                || stack.is(Items.SWEET_BERRIES);
    }

    private static boolean byproduct(ItemStack stack) {
        if (stack.is(Items.POISONOUS_POTATO)) return true;
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getPath().equals("rotten_tomato")
                && (id.getNamespace().equals("farmersdelight")
                        || id.getNamespace().equals("farm_and_charm"));
    }
}
