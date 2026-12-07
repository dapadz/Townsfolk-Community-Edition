package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.neoforge.common.Tags;
import org.jspecify.annotations.Nullable;

/** Shared by the survey, job selection and harvest. No optional mod classes are loaded here. */
public final class FarmPlots {
    private FarmPlots() {}

    public static boolean soil(BlockState state) {
        return state.getBlock() instanceof FarmBlock || state.is(Tags.Blocks.VILLAGER_FARMLANDS);
    }

    private static final ResourceLocation RICE = ResourceLocation.parse("farmersdelight:rice");
    private static final ResourceLocation PANICLES =
            ResourceLocation.parse("farmersdelight:rice_panicles");
    private static final ResourceLocation TOMATO_HEAD =
            ResourceLocation.parse("farm_and_charm:tomato_crop");
    private static final ResourceLocation TOMATO_BODY =
            ResourceLocation.parse("farm_and_charm:tomato_crop_body");

    private static ResourceLocation id(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock());
    }

    public static boolean riceRoot(BlockState state) {
        return !state.isAir() && RICE.equals(id(state));
    }

    public static boolean riceGround(ServerLevel level, BlockPos soil) {
        return riceRoot(level.getBlockState(soil.above()));
    }

    public static boolean bed(ServerLevel level, BlockPos pos) {
        return soil(level.getBlockState(pos)) || riceGround(level, pos);
    }

    public static boolean fruitSpace(ServerLevel level, BlockPos plot) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos neighbour = plot.relative(side);
            if (!LoadedChunks.contains(level, neighbour)
                    || FarmGoods.stem(level.getBlockState(neighbour))) return true;
        }
        return false;
    }

    /**
     * An unplanted water source is a bed only on a designated rice field. Never drain irrigation.
     */
    public static boolean paddy(ServerLevel level, BlockPos soil) {
        BlockState ground = level.getBlockState(soil);
        if (!ground.is(BlockTags.DIRT) && !soil(ground)) return false;
        var pos = soil.above();
        BlockState water = level.getBlockState(pos);
        if (!water.is(Blocks.WATER)
                || !water.getFluidState().isSource()
                || !level.isEmptyBlock(pos.above())) return false;
        var root = BuiltInRegistries.BLOCK.getOptional(RICE);
        return root.isPresent() && root.get().defaultBlockState().canSurvive(level, pos);
    }

    private record Fruit(
            ResourceLocation item, int reset, @Nullable ResourceLocation rotten, boolean extra) {
        Fruit(String namespace, String name, int reset, boolean extra) {
            this(
                    ResourceLocation.fromNamespaceAndPath(namespace, name),
                    reset,
                    name.equals("tomato")
                            ? ResourceLocation.fromNamespaceAndPath(namespace, "rotten_tomato")
                            : null,
                    extra);
        }
    }

    private static final Fruit TOMATO = new Fruit("farmersdelight", "tomato", 0, true);
    private static final Fruit CLIMBING_TOMATO = new Fruit("farm_and_charm", "tomato", 1, false);
    private static final Fruit STRAWBERRY = new Fruit("farm_and_charm", "strawberry", 1, false);
    private static final ResourceLocation BUDDING_TOMATOES =
            ResourceLocation.parse("farmersdelight:budding_tomatoes");
    private static final Map<ResourceLocation, Fruit> FRUITS =
            Map.of(
                    ResourceLocation.parse("farmersdelight:tomatoes"),
                    TOMATO,
                    ResourceLocation.parse("farmersdelight:tomatoes_on_rope"),
                    TOMATO,
                    TOMATO_HEAD,
                    CLIMBING_TOMATO,
                    TOMATO_BODY,
                    CLIMBING_TOMATO,
                    ResourceLocation.parse("farm_and_charm:strawberry_crop"),
                    STRAWBERRY);

    private static @Nullable Fruit fruit(BlockState state) {
        return FRUITS.get(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    private static @Nullable IntegerProperty age(BlockState state) {
        return state.getBlock().getStateDefinition().getProperty("age")
                        instanceof IntegerProperty property
                ? property
                : null;
    }

    public static boolean crop(BlockState state) {
        return state.getBlock() instanceof CropBlock
                || !state.isAir()
                        && (fruit(state) != null
                                || riceRoot(state)
                                || BUDDING_TOMATOES.equals(id(state))
                                || FarmGoods.stem(state));
    }

    public static boolean giant(BlockState state) {
        if (!(state.getBlock().getStateDefinition().getProperty("giant")
                        instanceof BooleanProperty giant)
                || !state.getValue(giant)) return false;
        // Farm & Charm 1.1 uses an ordinary single-block loot table for these two large variants.
        ResourceLocation crop = id(state);
        return !crop.getNamespace().equals("farm_and_charm")
                || !(crop.getPath().equals("lettuce_crop") || crop.getPath().equals("onion_crop"));
    }

    public static boolean mature(BlockState state) {
        if (giant(state)) return false;
        if (state.getBlock() instanceof CropBlock crop) return crop.isMaxAge(state);
        if (state.isAir() || fruit(state) == null) return false;
        IntegerProperty age = age(state);
        return age != null
                && state.getValue(age).equals(java.util.Collections.max(age.getPossibleValues()));
    }

    public static boolean seed(ItemStack stack) {
        return planted(stack) != null;
    }

    public static boolean seedFor(ItemStack stack, BlockState mature) {
        BlockState plant = planted(stack);
        return plant != null && plant.is(mature.getBlock());
    }

    public static @Nullable BlockState planted(ItemStack seed) {
        if (seed.isEmpty() || !(seed.getItem() instanceof BlockItem item)) return null;
        BlockState plant = item.getBlock().defaultBlockState();
        // These decorative crops become a different block at maturity.
        if (plant.is(Blocks.PITCHER_CROP)
                || plant.is(Blocks.TORCHFLOWER_CROP)
                || PANICLES.equals(id(plant))
                || TOMATO_BODY.equals(id(plant))) return null;
        return crop(plant) ? plant : null;
    }

    public static @Nullable Item plantingItem(BlockState state) {
        if (state.is(Blocks.ATTACHED_PUMPKIN_STEM)) return Items.PUMPKIN_SEEDS;
        if (state.is(Blocks.ATTACHED_MELON_STEM)) return Items.MELON_SEEDS;
        if (!crop(state)) return null;
        Fruit fruit = fruit(state);
        if (fruit == TOMATO || fruit == CLIMBING_TOMATO)
            return BuiltInRegistries.ITEM
                    .getOptional(id(state).withPath("tomato_seeds"))
                    .orElse(null);
        return AgriculturalFields.plantingItem(state.getBlock());
    }

    public static boolean canPlant(ServerLevel level, BlockPos plot, ItemStack seed) {
        BlockState plant = planted(seed);
        if (plant == null) return false;
        if (riceRoot(plant)) return paddy(level, plot.below());
        return level.isEmptyBlock(plot) && plant.canSurvive(level, plot);
    }

    /**
     * Harvest the fruit, not necessarily the block next to the soil. Upper tiers must be part of
     * this farm.
     */
    public static @Nullable BlockPos ripePart(
            ServerLevel level, Village village, Building farm, BlockPos soil, BlockState root) {
        BlockPos plot = soil.above();
        if (FarmGoods.stem(root)) return FarmGoods.attachedFruit(level, village, farm, plot, root);
        if (root.isAir() || giant(root)) return null;
        if (riceRoot(root)) {
            BlockPos top = plot.above();
            BlockState head = level.getBlockState(top);
            return farm.ownsPointsAt(top) && PANICLES.equals(id(head)) && mature(head) ? top : null;
        }
        if (mature(root) && plantingItem(root) != null) return plot;
        Fruit kind = fruit(root);
        if (kind != TOMATO && kind != CLIMBING_TOMATO) return null;
        for (int height = 1; height <= 8; height++) {
            BlockPos tier = plot.above(height);
            if (!farm.ownsPointsAt(tier)) break;
            BlockState section = level.getBlockState(tier);
            if (fruit(section) != kind) break;
            if (mature(section)) return tier;
        }
        return null;
    }

    public static boolean perennial(BlockState state) {
        return fruit(state) != null || riceRoot(state) || FarmGoods.stem(state);
    }

    public static @Nullable BlockState afterHarvest(
            ServerLevel level, BlockPos pos, BlockState mature) {
        if (TOMATO_BODY.equals(id(mature))
                && TOMATO_HEAD.equals(id(level.getBlockState(pos.above())))) {
            IntegerProperty age = age(mature);
            if (age != null && age.getPossibleValues().contains(2)) return mature.setValue(age, 2);
        }
        return afterHarvest(mature);
    }

    /** Pick berries and tomatoes without breaking a support or dropping the plant's seeds. */
    public static @Nullable BlockState afterHarvest(BlockState mature) {
        Fruit fruit = fruit(mature);
        IntegerProperty age = age(mature);
        if (fruit == null
                || age == null
                || !age.getPossibleValues().contains(fruit.reset)
                || !BuiltInRegistries.ITEM.containsKey(fruit.item)) return null;
        return mature.setValue(age, fruit.reset);
    }

    public static List<ItemStack> drops(
            ServerLevel level, BlockPos pos, BlockState mature, TownsfolkEntity folk) {
        Fruit fruit = fruit(mature);
        if (fruit == null || afterHarvest(mature) == null)
            return Block.getDrops(mature, level, pos, null, folk, folk.getMainHandItem());
        var drops = new ArrayList<ItemStack>(2);
        if (fruit.rotten != null
                && BuiltInRegistries.ITEM.containsKey(fruit.rotten)
                && level.random.nextFloat() < .05F) {
            drops.add(new ItemStack(BuiltInRegistries.ITEM.get(fruit.rotten)));
            if (!fruit.extra) return drops;
        }
        drops.add(
                new ItemStack(BuiltInRegistries.ITEM.get(fruit.item), 1 + level.random.nextInt(2)));
        return drops;
    }
}
