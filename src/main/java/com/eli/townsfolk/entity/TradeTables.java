package com.eli.townsfolk.entity;

import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.food.DrinkProduction;
import java.util.ArrayList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.ItemLike;

/** Defines the trade offers available through resident professions. */
public final class TradeTables {
    private static final TagKey<Item> NEEDS_COOKING =
            TagKey.create(Registries.ITEM, ResourceLocation.parse("townsfolk:needs_cooking"));
    public static final Item[][] COOKABLE =
            new Item[][] {
                {Items.BEEF, Items.COOKED_BEEF},
                {Items.PORKCHOP, Items.COOKED_PORKCHOP},
                {Items.CHICKEN, Items.COOKED_CHICKEN},
                {Items.MUTTON, Items.COOKED_MUTTON},
                {Items.RABBIT, Items.COOKED_RABBIT},
                {Items.COD, Items.COOKED_COD},
                {Items.SALMON, Items.COOKED_SALMON},
                {Items.POTATO, Items.BAKED_POTATO},
                {Items.KELP, Items.DRIED_KELP}
            };

    private TradeTables() {}

    public static MerchantOffers build(TownsfolkEntity resident) {
        MerchantOffers merchantOffers = new MerchantOffers();
        int stat = resident.getStat(Stat.CHARISMA);
        int count = Math.max(0, (stat - 8) / 4);
        switch (resident.getProfession()) {
            case MAYOR:
                buildMayor(merchantOffers, count);
                break;
            case TRADER:
                buildTrader(merchantOffers, count);
                break;
            case MERCHANT:
                buildMerchant(merchantOffers, resident.getRandom(), resident.getStat(Stat.LUCK));
        }

        return merchantOffers;
    }

    private static MerchantOffer sell(ItemLike itemLike, int count, int quantity, int count2) {
        return new MerchantOffer(
                new ItemCost(Items.EMERALD, Math.max(1, quantity)),
                new ItemStack(itemLike, count),
                count2,
                2,
                0.05F);
    }

    private static MerchantOffer buy(ItemLike itemLike, int count, int quantity, int count2) {
        return new MerchantOffer(
                new ItemCost(itemLike, count),
                new ItemStack(Items.EMERALD, Math.max(1, quantity)),
                count2,
                2,
                0.05F);
    }

    private static void buildMayor(MerchantOffers merchantOffers, int count) {
        merchantOffers.add(sell(ModItems.VILLAGE_LEDGER.get(), 1, 1, 4));
        merchantOffers.add(sell(ModItems.MISSION_BOARD.get(), 1, Math.max(1, 8 - count), 4));

        for (Profession profession : Profession.values()) {
            if (profession.assignable) {
                int quantity = Math.max(1, contractPrice(profession) - count);
                merchantOffers.add(sell(ModItems.CONTRACTS.get(profession).get(), 1, quantity, 6));
            }
        }
    }

    private static int contractPrice(Profession profession) {
        return switch (profession) {
            case FARMER, LUMBERJACK, FISHERMAN -> 4;
            case BUTCHER, SHEPHERD, TAMER -> 5;
            case MINER, CHEF, TAVERN_KEEPER, BARD, ARTIST -> 6;
            case GUARD -> 8;
            case TEACHER, PRIEST -> 7;
            case BLACKSMITH, SCHOLAR, ENCHANTER, TOOLMAKER, ARMORER -> 9;
            default -> 6;
        };
    }

    private static void buildTrader(MerchantOffers merchantOffers, int count) {
        price(merchantOffers, BuildingType.HOUSE_SMALL, 6 - count);
        price(merchantOffers, BuildingType.HOUSE_MEDIUM, 12 - count);
        price(merchantOffers, BuildingType.HOUSE_LARGE, 20 - count);
        price(merchantOffers, BuildingType.JAIL, 10 - count);
        price(merchantOffers, BuildingType.GRAVEYARD, 6 - count);
        merchantOffers.add(sell(ModItems.JAIL_DOOR.get(), 1, 6 - count, 6));
        price(merchantOffers, BuildingType.FARM, 8 - count);
        price(merchantOffers, BuildingType.LUMBERYARD, 8 - count);
        price(merchantOffers, BuildingType.BUTCHERY, 8 - count);
        price(merchantOffers, BuildingType.COWSHED, 8 - count);
        price(merchantOffers, BuildingType.SHEEPFOLD, 8 - count);
        price(merchantOffers, BuildingType.PIGSTY, 8 - count);
        price(merchantOffers, BuildingType.GOAT_PEN, 8 - count);
        price(merchantOffers, BuildingType.RABBITRY, 8 - count);
        price(merchantOffers, BuildingType.CHEESE_DAIRY, 8 - count);
        price(merchantOffers, BuildingType.DOCK, 8 - count);
        price(merchantOffers, BuildingType.KITCHEN, 10 - count);
        price(merchantOffers, BuildingType.MINE, 12 - count);
        price(merchantOffers, BuildingType.TAVERN, 12 - count);
        price(merchantOffers, BuildingType.FORGE, 12 - count);
        price(merchantOffers, BuildingType.ARMOURY, 10 - count);
        price(merchantOffers, BuildingType.BARRACKS, 12 - count);
        price(merchantOffers, BuildingType.SCHOOL, 12 - count);
        price(merchantOffers, BuildingType.LIBRARY, 12 - count);
        price(merchantOffers, BuildingType.WORKSHOP, 10 - count);
        price(merchantOffers, BuildingType.CHURCH, 12 - count);
        price(merchantOffers, BuildingType.PET_PASTURE, 8 - count);
        price(merchantOffers, BuildingType.STABLE, 8 - count);
        price(merchantOffers, BuildingType.GUARD_POST, 4 - count);
        price(merchantOffers, BuildingType.TOWN_HALL, 32 - count);
        for (BuildingType type : BuildingType.values())
            if (type.ordinal() >= BuildingType.HOSPITAL.ordinal())
                price(merchantOffers, type, 12 - count);
        merchantOffers.add(sell(ModItems.MILLSTONE.get(), 1, 4, 8));
        merchantOffers.add(sell(ModItems.HOP_SEEDS.get(), 4, 1, 16));
        merchantOffers.add(sell(ModItems.FLOWER_SEEDS.get(), 4, 1, 16));
        merchantOffers.add(sell(ModItems.GRAPE_SEEDS.get(), 4, 1, 16));
        merchantOffers.add(sell(Items.STRING, 6, 1, 16));
        merchantOffers.add(sell(Items.POPPY, 8, 1, 12));
        merchantOffers.add(sell(Items.DANDELION, 8, 1, 12));
        merchantOffers.add(sell(Items.CORNFLOWER, 6, 1, 12));
        merchantOffers.add(sell(Items.BLUE_ORCHID, 4, 1, 8));
        merchantOffers.add(sell(Items.ALLIUM, 4, 1, 8));
        merchantOffers.add(sell(Items.ORANGE_TULIP, 6, 1, 8));
        merchantOffers.add(sell(Items.PINK_TULIP, 6, 1, 8));
        merchantOffers.add(sell(Items.LILY_OF_THE_VALLEY, 4, 1, 8));
        merchantOffers.add(sell(Items.OXEYE_DAISY, 6, 1, 8));
        merchantOffers.add(sell(Items.CACTUS, 4, 1, 8));
        merchantOffers.add(sell(Items.INK_SAC, 4, 1, 8));
        merchantOffers.add(sell(Items.COCOA_BEANS, 6, 1, 8));
        merchantOffers.add(sell(Items.BRICK, 8, 2, 10));
        merchantOffers.add(sell(ModItems.PEW.get(), 3, 2, 8));
        merchantOffers.add(sell(Items.SLIME_BALL, 2, 2, 8));
        merchantOffers.add(sell(Items.LEAD, 1, 3, 8));
        merchantOffers.add(sell(Items.BUCKET, 1, 3, 8));
        merchantOffers.add(sell(Items.SHEARS, 1, 4, 8));
        merchantOffers.add(sell(Items.SADDLE, 1, 8, 4));
        merchantOffers.add(sell(Items.IRON_INGOT, 2, 2, 12));
        merchantOffers.add(sell(Items.CAKE, 1, 3, 6));
    }

    private static void price(MerchantOffers merchantOffers, BuildingType buildingType, int count) {
        merchantOffers.add(sell(ModItems.EMBLEMS.get(buildingType).get(), 1, count, 8));
    }

    private static void buildMerchant(
            MerchantOffers merchantOffers, RandomSource random, int count) {
        ArrayList<MerchantOffer> list = new ArrayList<>();
        list.add(sell(Items.OAK_SAPLING, 4, 1, 8));
        list.add(sell(Items.BIRCH_SAPLING, 4, 1, 8));
        list.add(sell(Items.SPRUCE_SAPLING, 4, 1, 8));
        list.add(sell(Items.WHEAT_SEEDS, 12, 1, 8));
        list.add(sell(Items.CARROT, 8, 1, 8));
        list.add(sell(Items.POTATO, 8, 1, 8));
        list.add(sell(Items.BEETROOT_SEEDS, 8, 1, 8));
        list.add(sell(Items.PUMPKIN_SEEDS, 4, 1, 8));
        list.add(sell(Items.MELON_SEEDS, 4, 1, 8));
        list.add(sell(Items.SUGAR_CANE, 6, 1, 8));
        list.add(sell(Items.BAMBOO, 6, 1, 8));
        list.add(sell(Items.RED_BED, 1, 3, 4));
        list.add(sell(Items.CHEST, 2, 2, 6));
        list.add(sell(Items.ITEM_FRAME, 4, 2, 6));
        list.add(sell(Items.LANTERN, 4, 2, 6));
        list.add(sell(Items.CAKE, 1, 3, 4));
        list.add(sell(Items.SUGAR, 8, 1, 8));
        list.add(sell(Items.EGG, 8, 1, 8));
        list.add(sell(Items.IRON_INGOT, 3, 2, 6));
        list.add(sell(Items.NAME_TAG, 1, 8, 2));
        list.add(sell(Items.SADDLE, 1, 10, 1));
        list.add(sell(Items.GOLDEN_APPLE, 1, 12, 1));
        list.add(sell(Items.DIAMOND, 1, 16, 2));
        list.add(sell(Items.BOOK, 4, 2, 6));
        list.add(sell(Items.MUSIC_DISC_CAT, 1, 20, 1));
        list.add(sell(Items.ENCHANTED_BOOK, 1, 24, 1));
        list.add(sell(ModItems.EMBLEMS.get(BuildingType.HOUSE_SMALL).get(), 1, 5, 2));
        list.add(sell(ModItems.EMBLEMS.get(BuildingType.STORAGE).get(), 1, 5, 2));
        list.add(buy(Items.EMERALD_BLOCK, 1, 9, 4));
        list.add(buy(Items.GOLD_INGOT, 3, 1, 8));
        list.add(buy(Items.LEATHER, 8, 1, 8));
        list.add(buy(Items.STRING, 16, 1, 8));
        list.add(sell(Items.STRING, 8, 1, 10));
        list.add(sell(Items.SLIME_BALL, 3, 2, 6));
        list.add(sell(Items.LEAD, 2, 3, 4));
        list.add(sell(Items.SHEARS, 1, 4, 3));
        list.add(sell(Items.BUCKET, 2, 4, 3));
        list.add(sell(Items.LAPIS_LAZULI, 8, 2, 6));
        int amount = 5 + Math.min(3, count / 6);

        for (int index = 0; index < amount && !list.isEmpty(); index++) {
            merchantOffers.add(list.remove(random.nextInt(list.size())));
        }
    }

    public static boolean isRawCookable(ItemStack stack) {
        for (Item[] items : COOKABLE) {
            if (stack.is(items[0])) {
                return true;
            }
        }

        return false;
    }

    public static Item cookedOf(Item item) {
        for (Item[] items : COOKABLE) {
            if (items[0] == item) {
                return items[1];
            }
        }

        return item;
    }

    public static boolean isEdible(ItemStack stack) {
        if (stack.isEmpty()
                || stack.is(NEEDS_COOKING)
                || stack.is(ModItems.HERBAL_REMEDY.get())
                || DrinkProduction.alcohol(stack)
                || DrinkProduction.softDrink(stack)) return false;
        return !stack.getItem().components().has(DataComponents.FOOD)
                ? false
                : !stack.is(Items.ROTTEN_FLESH)
                                && !stack.is(Items.SPIDER_EYE)
                                && !stack.is(Items.PUFFERFISH)
                                && !stack.is(Items.POISONOUS_POTATO)
                                && !stack.is(Items.CHORUS_FRUIT)
                                && !stack.is(Items.GOLDEN_APPLE)
                                && !stack.is(Items.ENCHANTED_GOLDEN_APPLE)
                                && !stack.is(ItemTags.FISHES)
                        || stack.is(Items.COOKED_COD)
                        || stack.is(Items.COOKED_SALMON);
    }
}
