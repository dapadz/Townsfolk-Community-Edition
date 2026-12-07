package com.eli.townsfolk.village.food;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.farming.FarmPlots;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** Registry and tag boundary for optional drink producers. No optional classes are linked. */
public final class DrinkProduction {
    private DrinkProduction() {}

    private static TagKey<Item> tag(String name) {
        return TagKey.create(Registries.ITEM, ResourceLocation.parse(name));
    }

    private static final TagKey<Item> GRAPES = tag("c:grapes");
    private static final TagKey<Item> SEEDS = tag("vinery:grape_seeds");
    private static final TagKey<Item> JUICE = tag("vinery:grapejuice");
    private static final TagKey<Item> RED = tag("vinery:red_wine");
    private static final TagKey<Item> WHITE = tag("vinery:white_wine");
    private static final TagKey<Item> BEER = tag("brewery:beer");
    private static final TagKey<Item> HOPS = tag("c:crops/hops");

    public static String id(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    public static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    public static boolean grapes(ItemStack stack) {
        return stack.is(ModItems.GRAPES.get()) || stack.is(GRAPES);
    }

    public static boolean grapeSeed(ItemStack stack) {
        return stack.is(ModItems.GRAPE_SEEDS.get()) || stack.is(SEEDS);
    }

    public static boolean hops(ItemStack stack) {
        return stack.is(ModItems.HOPS.get()) || stack.is(HOPS);
    }

    public static boolean wine(ItemStack stack) {
        return stack.is(ModItems.WINE.get())
                || stack.is(ModItems.MULLED_WINE.get())
                || stack.is(RED)
                || stack.is(WHITE);
    }

    public static boolean beer(ItemStack stack) {
        return stack.is(ModItems.MUG_OF_BEER.get()) || stack.is(BEER);
    }

    public static boolean alcohol(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (wine(stack) || beer(stack)) return true;
        String name = id(stack);
        return name.startsWith("brewery:whiskey_") || name.equals("brewery:dark_brew");
    }

    public static boolean juice(ItemStack stack) {
        return stack.is(JUICE) || id(stack).equals("vinery:apple_juice");
    }

    public static boolean softDrink(ItemStack stack) {
        return juice(stack)
                || switch (id(stack)) {
                    case "farm_and_charm:nettle_tea",
                            "farm_and_charm:ribwort_tea",
                            "farm_and_charm:strawberry_tea",
                            "farm_and_charm:nettle_tea_cup",
                            "farm_and_charm:ribwort_tea_cup",
                            "farm_and_charm:strawberry_tea_cup",
                            "farmersdelight:melon_juice",
                            "farmersdelight:apple_cider",
                            "herbalbrews:coffee",
                            "herbalbrews:milk_coffee",
                            "herbalbrews:black_tea",
                            "herbalbrews:green_tea",
                            "herbalbrews:hibiscus_tea",
                            "herbalbrews:lavender_tea",
                            "herbalbrews:oolong_tea",
                            "herbalbrews:rooibos_tea",
                            "herbalbrews:yerba_mate_tea" ->
                            true;
                    default -> false;
                };
    }

    public static boolean vineSoil(BlockState state) {
        return FarmPlots.soil(state)
                || prefersWineStation()
                        && (state.is(Blocks.DIRT)
                                || state.is(Blocks.COARSE_DIRT)
                                || state.is(Blocks.PODZOL));
    }

    public static boolean vine(BlockState state) {
        if (state.is(ModBlocks.GRAPE_CROP.get())) return true;
        String name = id(state);
        return name.startsWith("vinery:")
                && (name.contains("grape_bush") || name.endsWith("_lattice"));
    }

    public static boolean wineStation(BlockState state) {
        return switch (id(state)) {
            case "vinery:grapevine_pot", "vinery:fermentation_barrel" -> true;
            case "vinery:apple_press" -> applePressHalf(state, DoubleBlockHalf.LOWER);
            default -> false;
        };
    }

    // Both halves have an inventory in Vinery. Only the bottom is the player's actual machine.
    static boolean applePressHalf(BlockState state, DoubleBlockHalf half) {
        var prop = state.getBlock().getStateDefinition().getProperty("half");
        return prop != null
                && id(state).equals("vinery:apple_press")
                && state.getValue(prop) == half;
    }

    public static boolean beerStation(BlockState state) {
        return switch (id(state)) {
            case "brewery:brew_kettle",
                    "brewery:wooden_brewingstation",
                    "brewery:copper_brewingstation",
                    "brewery:netherite_brewingstation" ->
                    true;
            default -> false;
        };
    }

    public static boolean beerAuxiliary(BlockState state) {
        return switch (id(state)) {
            case "farm_and_charm:silo_wood",
                    "farm_and_charm:silo_copper",
                    "brewery:hops_crop",
                    "brewery:hops_crop_body" ->
                    true;
            default -> false;
        };
    }

    public static boolean prefersWineStation() {
        return BuiltInRegistries.BLOCK.containsKey(
                ResourceLocation.parse("vinery:fermentation_barrel"));
    }

    public static boolean prefersBeerStation() {
        return BuiltInRegistries.BLOCK.containsKey(
                ResourceLocation.parse("brewery:wooden_brewingstation"));
    }

    public static boolean vessel(ItemStack stack) {
        return stack.is(Items.GLASS_BOTTLE)
                || id(stack).equals("vinery:wine_bottle")
                || id(stack).equals("brewery:beer_mug");
    }

    public static ItemStack emptyVessel(ItemStack drink) {
        if (drink.is(ModItems.WINE.get())) return new ItemStack(Items.GLASS_BOTTLE);
        if (id(drink).startsWith("vinery:") && (wine(drink) || juice(drink)))
            return new ItemStack(item("vinery:wine_bottle"));
        if (drink.is(BEER)) return new ItemStack(item("brewery:beer_mug"));
        if (id(drink).startsWith("farm_and_charm:")
                && id(drink).endsWith("_tea")
                && softDrink(drink)) return new ItemStack(Items.GLASS_BOTTLE);
        var food = drink.get(net.minecraft.core.component.DataComponents.FOOD);
        if (food != null && food.usingConvertsTo().isPresent())
            return food.usingConvertsTo().get().copy();
        if (drink.hasCraftingRemainingItem()) return drink.getCraftingRemainingItem();
        return (id(drink).startsWith("herbalbrews:") || id(drink).startsWith("farmersdelight:"))
                        && softDrink(drink)
                ? new ItemStack(Items.GLASS_BOTTLE)
                : ItemStack.EMPTY;
    }
}
