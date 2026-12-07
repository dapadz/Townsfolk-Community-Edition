package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.community.FestivalGoods;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.farming.Orchard;
import com.eli.townsfolk.village.food.DrinkProduction;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * Computes reference prices from items, quantities and stock levels. These calculations do not
 * transfer items or debit accounts.
 */
public final class Economy {
    public static final int PENNY = 1;
    public static final int EMERALD = 100;
    public static final float BUY_RATE = 0.8F;
    public static final float SELL_RATE = 1.25F;
    public static final float EXPORT_RATE = 0.92F;
    public static final float MERCHANT_RATE = 1.05F;
    public static final float COST_RATE = 0.95F;
    private static final Map<Item, Integer> PRICES = new HashMap<>();

    private static void p(Item item, int count) {
        PRICES.put(item, count);
    }

    private Economy() {}

    public static int base(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        } else {
            Integer number = PRICES.get(stack.getItem());
            if (number != null) {
                return number;
            } else if (DrinkProduction.wine(stack)) {
                return 65;
            } else if (DrinkProduction.beer(stack)) {
                return 45;
            } else if (DrinkProduction.softDrink(stack)) {
                return 24;
            } else if (DrinkProduction.grapes(stack) || Orchard.fruit(stack)) {
                return 12;
            } else if (AgriculturalDemand.flour(stack)) {
                return 16;
            } else if (FarmGoods.fieldSeed(stack)) {
                return 3;
            } else if (FarmGoods.produce(stack)) {
                return FarmGoods.feedGrain(stack) ? 10 : 8;
            } else if (stack.is(ItemTags.LOGS)) {
                return 12;
            } else if (stack.is(ItemTags.PLANKS)) {
                return 4;
            } else if (stack.is(ItemTags.SAPLINGS)) {
                return 10;
            } else if (stack.is(ItemTags.LEAVES)) {
                return 1;
            } else if (stack.is(ItemTags.WOOL)) {
                return 25;
            } else if (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.HOES)) {
                return 180;
            } else if (stack.is(ItemTags.PICKAXES)
                    || stack.is(ItemTags.AXES)
                    || stack.is(ItemTags.SHOVELS)) {
                return 265;
            } else if (stack.is(ItemTags.HEAD_ARMOR)) {
                return 420;
            } else if (stack.is(ItemTags.FOOT_ARMOR)) {
                return 340;
            } else if (stack.is(ItemTags.LEG_ARMOR)) {
                return 580;
            } else if (stack.is(ItemTags.CHEST_ARMOR)) {
                return 660;
            } else {
                return stack.getItem().components().has(DataComponents.FOOD) ? 20 : 5;
            }
        }
    }

    public static int worth(ItemStack stack) {
        int count = base(stack);
        ItemEnchantments itemEnchantments = stack.get(DataComponents.ENCHANTMENTS);
        int total = 0;
        if (itemEnchantments != null) {
            for (var entry : itemEnchantments.entrySet()) {
                total += entry.getIntValue();
            }
        }

        ItemEnchantments itemEnchantments2 = stack.get(DataComponents.STORED_ENCHANTMENTS);
        if (itemEnchantments2 != null) {
            for (var entry2 : itemEnchantments2.entrySet()) {
                total += entry2.getIntValue();
            }
        }

        return count + total * 45;
    }

    public static float stockFactor(int count) {
        if (count <= 8) {
            return 1.35F;
        } else if (count <= 32) {
            return 1.15F;
        } else if (count <= 96) {
            return 1.0F;
        } else if (count <= 256) {
            return 0.9F;
        } else {
            return count <= 512 ? 0.8F : 0.72F;
        }
    }

    public static int buyPrice(ItemStack stack, int count, int quantity) {
        return stack.is(Items.EMERALD)
                ? 100 * count
                : Math.max(0, Math.round(worth(stack) * count * 0.8F * stockFactor(quantity)));
    }

    public static int sellPrice(ItemStack stack, int count, int quantity) {
        return stack.is(Items.EMERALD)
                ? 100 * count
                : Math.max(1, Math.round(worth(stack) * count * 1.25F * stockFactor(quantity)));
    }

    public static int costPrice(ItemStack stack, int count, int quantity) {
        if (stack.is(Items.EMERALD)) {
            return 100 * count;
        }

        float factor = Math.max(0.95F, Math.min(1.15F, stockFactor(quantity)));
        return Math.max(1, Math.round(worth(stack) * count * 0.95F * factor));
    }

    public static int exportPrice(ItemStack stack, int count) {
        return Math.max(0, Math.round(base(stack) * count * 0.92F));
    }

    public static int merchantPrice(ItemStack stack, int count) {
        return Math.max(0, Math.round(base(stack) * count * 1.05F));
    }

    public static int toEmeralds(int count) {
        return count / 100;
    }

    public static String format(int count) {
        return (count < 0 ? "-" : "")
                + String.format("%d.%02d", Math.abs(count) / 100, Math.abs(count % 100));
    }

    static {
        p(ModItems.HOP_SEEDS.get(), 6);
        p(ModItems.FLOWER_SEEDS.get(), 6);
        p(ModItems.HOPS.get(), 12);
        p(ModItems.GRAPES.get(), 12);
        p(ModItems.GRAPE_SEEDS.get(), 6);
        p(ModItems.FLOUR.get(), 16);
        p(ModItems.MIXED_FEED.get(), 13);
        p(ModItems.CHEESE.get(), 58);
        p(ModItems.CREAM.get(), 39);
        p(ModItems.COTTAGE_CHEESE.get(), 45);
        p(ModItems.YOGURT.get(), 47);
        p(ModItems.BUTTER.get(), 49);
        net.minecraft.core.registries.BuiltInRegistries.ITEM
                .getOptional(
                        net.minecraft.resources.ResourceLocation.parse(
                                "farmersdelight:milk_bottle"))
                .ifPresent(item -> p(item, 38));
        net.minecraft.core.registries.BuiltInRegistries.ITEM
                .getOptional(
                        net.minecraft.resources.ResourceLocation.parse("farm_and_charm:butter"))
                .ifPresent(item -> p(item, 49));
        p(ModItems.FRIED_EGG.get(), 34);
        p(ModItems.WINE.get(), 65);
        p(ModItems.WOOL_CLOTHES.get(), 135);
        p(ModItems.HERBAL_REMEDY.get(), 65);
        p(ModItems.HERBAL_TEA.get(), 25);
        p(ModItems.FEVER_TONIC.get(), 60);
        p(ModItems.BANDAGE.get(), 30);
        p(ModItems.HEALING_SALVE.get(), 50);
        p(ModItems.SPLINT.get(), 80);
        p(ModItems.RECOVERY_BROTH.get(), 40);
        p(ModItems.POTENT_REMEDY.get(), 130);
        p(ModItems.MILLSTONE.get(), 150);

        p(Items.WHEAT, 10);
        p(Items.WHEAT_SEEDS, 3);
        p(Items.CARROT, 8);
        p(Items.POTATO, 8);
        p(Items.BEETROOT, 8);
        p(Items.BEETROOT_SEEDS, 3);
        p(Items.PUMPKIN, 14);
        p(Items.MELON_SLICE, 5);
        p(Items.SUGAR_CANE, 6);
        p(Items.SUGAR, 10);
        p(Items.BAMBOO, 3);
        p(Items.COCOA_BEANS, 8);
        p(Items.NETHER_WART, 20);
        p(Items.BREAD, 55);
        p(Items.BAKED_POTATO, 18);
        p(Items.COOKED_BEEF, 45);
        p(Items.COOKED_PORKCHOP, 45);
        p(Items.COOKED_MUTTON, 40);
        p(Items.COOKED_CHICKEN, 35);
        p(Items.COOKED_RABBIT, 35);
        p(Items.COOKED_COD, 32);
        p(Items.COOKED_SALMON, 36);
        p(Items.PUMPKIN_PIE, 55);
        p(Items.CAKE, 120);
        p(Items.MUSHROOM_STEW, 40);
        p(Items.RABBIT_STEW, 60);
        p(Items.BEETROOT_SOUP, 40);
        p(Items.GOLDEN_CARROT, 200);
        p(Items.BEEF, 25);
        p(Items.PORKCHOP, 25);
        p(Items.MUTTON, 22);
        p(Items.CHICKEN, 18);
        p(Items.RABBIT, 18);
        p(Items.COD, 18);
        p(Items.SALMON, 20);
        p(Items.TROPICAL_FISH, 35);
        p(Items.PUFFERFISH, 30);
        p(Items.EGG, 12);
        p(Items.MILK_BUCKET, 150);
        p(Items.FEATHER, 8);
        p(Items.LEATHER, 30);
        p(Items.RABBIT_HIDE, 14);
        p(Items.BONE, 12);
        p(Items.STRING, 12);
        p(ModItems.MUG_OF_BEER.get(), 45);
        p(Items.STICK, 2);
        p(Items.COBBLESTONE, 3);
        p(Items.STONE, 5);
        p(Items.DEEPSLATE, 5);
        p(Items.COBBLED_DEEPSLATE, 4);
        p(Items.GRAVEL, 3);
        p(Items.SAND, 3);
        p(Items.DIRT, 1);
        p(Items.FLINT, 8);
        p(Items.CLAY_BALL, 6);
        p(Items.COAL, 14);
        p(Items.CHARCOAL, 12);
        p(Items.RAW_COPPER, 16);
        p(Items.COPPER_INGOT, 27);
        p(Items.RAW_IRON, 30);
        p(Items.IRON_INGOT, 52);
        p(Items.IRON_NUGGET, 5);
        p(Items.RAW_GOLD, 60);
        p(Items.GOLD_INGOT, 105);
        p(Items.REDSTONE, 20);
        p(Items.LAPIS_LAZULI, 35);
        p(Items.DIAMOND, 400);
        p(Items.AMETHYST_SHARD, 40);
        p(Items.QUARTZ, 30);
        p(Items.PAPER, 12);
        p(Items.BOOK, 115);
        p(Items.ENCHANTED_BOOK, 600);
        p(Items.EXPERIENCE_BOTTLE, 80);
        p(Items.DRIED_KELP, 12);
        p(Items.FLOWER_POT, 45);
        p(Items.PAINTING, 90);
        p(Items.ITEM_FRAME, 45);
        p(Items.WHITE_WOOL, 30);
        p(Items.BUCKET, 85);
        p(Items.SHEARS, 100);
        p(Items.FISHING_ROD, 60);

        for (FestivalGoods.Good good : FestivalGoods.all()) {
            p(good.item(), good.price());
        }

        p(Items.STONE_HOE, 65);
        p(Items.STONE_AXE, 90);
        p(Items.STONE_PICKAXE, 90);
        p(Items.STONE_SHOVEL, 48);
        p(Items.STONE_SWORD, 70);
        p(Items.IRON_HOE, 180);
        p(Items.IRON_SHOVEL, 115);
        p(Items.SHIELD, 110);
        p(Items.SADDLE, 400);
        p(Items.IRON_HORSE_ARMOR, 450);
        p(Items.GOLDEN_HORSE_ARMOR, 700);
        p(Items.DIAMOND_HORSE_ARMOR, 1600);
        p(Items.NAUTILUS_SHELL, 350);
        p(Items.NAME_TAG, 500);
        p(Items.PRISMARINE_SHARD, 40);
        p(Items.KELP, 4);
        p(Items.BOW, 120);
        p(Items.CROSSBOW, 200);
        p(Items.ARROW, 10);
        p(ModItems.FLUTE.get(), 80);
        p(ModItems.HOLY_SYMBOL.get(), 60);
        p(ModItems.CHAIR.get(), 40);
        p(ModItems.SPRUCE_CHAIR.get(), 40);
        p(ModItems.DARK_OAK_CHAIR.get(), 40);
        p(ModItems.SCHOOL_DESK.get(), 60);
        p(ModItems.SPRUCE_SCHOOL_DESK.get(), 60);
        p(ModItems.DARK_OAK_SCHOOL_DESK.get(), 60);
        p(Items.EMERALD, 100);
    }
}
