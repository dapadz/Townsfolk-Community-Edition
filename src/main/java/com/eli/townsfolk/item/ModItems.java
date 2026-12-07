package com.eli.townsfolk.item;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.FestivalGoods;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.food.FoodProperties.Builder;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredRegister.Items;

/** Registers mod items, including building emblems and profession contracts. */
public class ModItems {
    public static final Items ITEMS = DeferredRegister.createItems("townsfolk");
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, "townsfolk");
    public static final Map<BuildingType, DeferredItem<EmblemItem>> EMBLEMS =
            new EnumMap<>(BuildingType.class);
    public static final Map<Profession, DeferredItem<ContractItem>> CONTRACTS =
            new EnumMap<>(Profession.class);
    public static final DeferredItem<Item> VILLAGE_LEDGER =
            ITEMS.registerItem(
                    "village_ledger",
                    properties2 ->
                            new VillageLedgerItem(properties2.stacksTo(1).rarity(Rarity.UNCOMMON)));
    public static final DeferredItem<WikiBookItem> WIKI_BOOK =
            ITEMS.registerItem("wiki_book", p -> new WikiBookItem());
    public static final DeferredItem<Item> SURVEY_TOOL =
            ITEMS.registerItem(
                    "survey_tool", properties -> new SurveyToolItem(properties.stacksTo(1)));
    public static final DeferredItem<Item> FLUTE =
            ITEMS.registerItem("flute", properties3 -> new Item(properties3.stacksTo(1)));
    public static final DeferredItem<Item> HOLY_SYMBOL =
            ITEMS.registerItem("holy_symbol", properties4 -> new Item(properties4.stacksTo(1)));
    public static final DeferredItem<Item> TOFFEE_APPLE = treat("toffee_apple", 5, 0.4F);
    public static final DeferredItem<Item> HOT_CROSS_BUN = treat("hot_cross_bun", 6, 0.5F);
    public static final DeferredItem<Item> HONEY_CAKE = treat("honey_cake", 6, 0.6F);
    public static final DeferredItem<Item> MIDSUMMER_PUNCH = treat("midsummer_punch", 4, 0.4F);
    public static final DeferredItem<Item> HARVEST_LOAF = treat("harvest_loaf", 8, 0.6F);
    public static final DeferredItem<Item> SOUL_CAKE = treat("soul_cake", 5, 0.4F);
    public static final DeferredItem<Item> MINCE_PIE = treat("mince_pie", 6, 0.5F);
    public static final DeferredItem<Item> MULLED_WINE = treat("mulled_wine", 4, 0.5F);
    public static final DeferredItem<Item> ROAST_GOOSE = treat("roast_goose", 10, 0.8F);
    public static final DeferredItem<Item> LUCKY_HORSESHOE = keepsake("lucky_horseshoe");
    public static final DeferredItem<Item> PAINTED_EGG = keepsake("painted_egg");
    public static final DeferredItem<Item> FLOWER_GARLAND = keepsake("flower_garland");
    public static final DeferredItem<Item> SUN_CHARM = keepsake("sun_charm");
    public static final DeferredItem<Item> CORN_DOLLY = keepsake("corn_dolly");
    public static final DeferredItem<Item> REMEMBRANCE_CANDLE = keepsake("remembrance_candle");
    public static final DeferredItem<Item> CHRISTMAS_BAUBLE = keepsake("christmas_bauble");
    public static final DeferredItem<Item> TREE_RIBBON =
            ITEMS.registerItem(
                    "tree_ribbon", properties5 -> new TreeRibbonItem(properties5.stacksTo(16)));
    public static final DeferredItem<Item> SPEAR =
            ITEMS.registerItem(
                    "spear",
                    properties6 ->
                            new SwordItem(
                                    Tiers.IRON,
                                    properties6.attributes(
                                            SwordItem.createAttributes(Tiers.IRON, 4, -3.1F))));
    public static final DeferredItem<Item> MUG_OF_BEER =
            ITEMS.registerItem(
                    "mug_of_beer",
                    properties7 ->
                            new Item(
                                    properties7
                                            .stacksTo(16)
                                            .food(
                                                    new Builder()
                                                            .nutrition(3)
                                                            .saturationModifier(0.3F)
                                                            .alwaysEdible()
                                                            .build())));
    public static final DeferredItem<BlockItem> CHAIR =
            ITEMS.registerSimpleBlockItem(ModBlocks.CHAIR);
    public static final DeferredItem<BlockItem> SPRUCE_CHAIR =
            ITEMS.registerSimpleBlockItem(ModBlocks.SPRUCE_CHAIR);
    public static final DeferredItem<BlockItem> DARK_OAK_CHAIR =
            ITEMS.registerSimpleBlockItem(ModBlocks.DARK_OAK_CHAIR);
    public static final DeferredItem<BlockItem> SCHOOL_DESK =
            ITEMS.registerSimpleBlockItem(ModBlocks.SCHOOL_DESK);
    public static final DeferredItem<BlockItem> SPRUCE_SCHOOL_DESK =
            ITEMS.registerSimpleBlockItem(ModBlocks.SPRUCE_SCHOOL_DESK);
    public static final DeferredItem<BlockItem> DARK_OAK_SCHOOL_DESK =
            ITEMS.registerSimpleBlockItem(ModBlocks.DARK_OAK_SCHOOL_DESK);
    public static final DeferredItem<BlockItem> JAIL_DOOR =
            ITEMS.registerSimpleBlockItem(ModBlocks.JAIL_DOOR);
    public static final DeferredItem<BlockItem> PEW = ITEMS.registerSimpleBlockItem(ModBlocks.PEW);
    public static final DeferredItem<BlockItem> SPRUCE_PEW =
            ITEMS.registerSimpleBlockItem(ModBlocks.SPRUCE_PEW);
    public static final DeferredItem<BlockItem> DARK_OAK_PEW =
            ITEMS.registerSimpleBlockItem(ModBlocks.DARK_OAK_PEW);
    public static final DeferredItem<BlockItem> GRAVESTONE =
            ITEMS.registerSimpleBlockItem(ModBlocks.GRAVESTONE);
    public static final DeferredItem<BlockItem> MISSION_BOARD =
            ITEMS.registerSimpleBlockItem(ModBlocks.MISSION_BOARD);
    public static final DeferredItem<BlockItem> MARKET_STALL =
            ITEMS.registerSimpleBlockItem(ModBlocks.MARKET_STALL);
    public static final DeferredItem<BlockItem> SPRUCE_MARKET_STALL =
            ITEMS.registerSimpleBlockItem(ModBlocks.SPRUCE_MARKET_STALL);
    public static final DeferredItem<BlockItem> DARK_OAK_MARKET_STALL =
            ITEMS.registerSimpleBlockItem(ModBlocks.DARK_OAK_MARKET_STALL);
    public static final DeferredItem<BlockItem> WASHING_LINE =
            ITEMS.registerSimpleBlockItem(ModBlocks.WASHING_LINE);
    public static final DeferredItem<BlockItem> TRADE_SIGN =
            ITEMS.registerSimpleBlockItem(ModBlocks.TRADE_SIGN);
    public static final DeferredItem<BlockItem> POSTER =
            ITEMS.registerSimpleBlockItem(ModBlocks.POSTER);
    public static final DeferredItem<Item> SPAWN_EGG =
            ITEMS.registerItem(
                    "townsfolk_spawn_egg", properties8 -> new TownsfolkSpawnEggItem(properties8));
    public static final DeferredItem<Item> HOPS = ITEMS.registerSimpleItem("hops");
    public static final DeferredItem<net.minecraft.world.item.ItemNameBlockItem> HOP_SEEDS =
            ITEMS.registerItem(
                    "hop_seeds",
                    p ->
                            new net.minecraft.world.item.ItemNameBlockItem(
                                    ModBlocks.HOP_CROP.get(), p));
    public static final DeferredItem<net.minecraft.world.item.ItemNameBlockItem> FLOWER_SEEDS =
            ITEMS.registerItem(
                    "flower_seeds",
                    p ->
                            new net.minecraft.world.item.ItemNameBlockItem(
                                    ModBlocks.FLOWER_CROP.get(), p));
    public static final DeferredItem<Item> GRAPES = treat("grapes", 2, 0.3F);
    public static final DeferredItem<Item> WINE =
            ITEMS.registerItem(
                    "wine",
                    p ->
                            new BottledGoodsItem(
                                    p.stacksTo(16)
                                            .food(
                                                    new Builder()
                                                            .nutrition(2)
                                                            .saturationModifier(0.2F)
                                                            .alwaysEdible()
                                                            .build())));
    public static final DeferredItem<Item> HERBAL_REMEDY =
            ITEMS.registerItem(
                    "herbal_remedy",
                    p ->
                            new BottledGoodsItem(
                                    p.stacksTo(16)
                                            .food(
                                                    new Builder()
                                                            .nutrition(0)
                                                            .saturationModifier(0)
                                                            .alwaysEdible()
                                                            .build())));
    public static final DeferredItem<Item> HERBAL_TEA = ITEMS.registerSimpleItem("herbal_tea");
    public static final DeferredItem<Item> FEVER_TONIC = ITEMS.registerSimpleItem("fever_tonic");
    public static final DeferredItem<Item> BANDAGE = ITEMS.registerSimpleItem("bandage");
    public static final DeferredItem<Item> HEALING_SALVE =
            ITEMS.registerSimpleItem("healing_salve");
    public static final DeferredItem<Item> SPLINT = ITEMS.registerSimpleItem("splint");
    public static final DeferredItem<Item> RECOVERY_BROTH =
            ITEMS.registerSimpleItem("recovery_broth");
    public static final DeferredItem<Item> POTENT_REMEDY =
            ITEMS.registerSimpleItem("potent_remedy");
    public static final DeferredItem<Item> FLOUR = ITEMS.registerSimpleItem("flour");
    public static final DeferredItem<Item> MIXED_FEED = ITEMS.registerSimpleItem("mixed_feed");
    public static final DeferredItem<Item> CHEESE = dairy("cheese", 6, 0.7F);
    public static final DeferredItem<Item> CREAM = dairy("cream", 3, 0.5F);
    public static final DeferredItem<Item> COTTAGE_CHEESE = dairy("cottage_cheese", 4, 0.6F);
    public static final DeferredItem<Item> YOGURT = dairy("yogurt", 4, 0.5F);
    public static final DeferredItem<Item> BUTTER = dairy("butter", 3, 0.7F);
    public static final DeferredItem<Item> FRIED_EGG = treat("fried_egg", 5, 0.6F);
    public static final DeferredItem<Item> WOOL_CLOTHES = ITEMS.registerSimpleItem("wool_clothes");
    public static final DeferredItem<BlockItem> MILLSTONE =
            ITEMS.registerSimpleBlockItem(ModBlocks.MILLSTONE);
    public static final DeferredItem<net.minecraft.world.item.ItemNameBlockItem> GRAPE_SEEDS =
            ITEMS.registerItem(
                    "grape_seeds",
                    p ->
                            new net.minecraft.world.item.ItemNameBlockItem(
                                    ModBlocks.GRAPE_CROP.get(), p));
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB;

    private static DeferredItem<Item> dairy(String name, int nutrition, float saturation) {
        return ITEMS.registerItem(
                name,
                p ->
                        new Item(
                                p.stacksTo(16)
                                        .food(
                                                new Builder()
                                                        .nutrition(nutrition)
                                                        .saturationModifier(saturation)
                                                        .build())));
    }

    private static DeferredItem<Item> treat(String text, int count, float factor) {
        return ITEMS.registerItem(
                text,
                properties ->
                        new Item(
                                properties
                                        .stacksTo(16)
                                        .food(
                                                new Builder()
                                                        .nutrition(count)
                                                        .saturationModifier(factor)
                                                        .alwaysEdible()
                                                        .build())));
    }

    private static DeferredItem<Item> keepsake(String text) {
        return ITEMS.registerItem(
                text, properties -> new Item(properties.stacksTo(16).rarity(Rarity.UNCOMMON)));
    }

    static {
        ITEMS.addAlias(
                com.eli.townsfolk.Townsfolk.id("emblem_pasture"),
                com.eli.townsfolk.Townsfolk.id("emblem_cowshed"));
        for (BuildingType buildingType : BuildingType.values()) {
            EMBLEMS.put(
                    buildingType,
                    ITEMS.registerItem(
                            "emblem_" + buildingType.key(),
                            properties9 ->
                                    new EmblemItem(
                                            buildingType,
                                            properties9
                                                    .stacksTo(16)
                                                    .rarity(
                                                            buildingType == BuildingType.TOWN_HALL
                                                                    ? Rarity.RARE
                                                                    : Rarity.COMMON))));
        }

        ITEMS.addAlias(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                        "townsfolk", "contract_doctor"),
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                        "townsfolk", "contract_nurse"));

        for (Profession profession : Profession.values()) {
            if (profession.assignable) {
                CONTRACTS.put(
                        profession,
                        ITEMS.registerItem(
                                "contract_" + profession.key(),
                                properties10 ->
                                        new ContractItem(profession, properties10.stacksTo(16))));
            }
        }

        TAB =
                TABS.register(
                        "townsfolk",
                        () ->
                                CreativeModeTab.builder()
                                        .title(Component.translatable("itemGroup.townsfolk"))
                                        .icon(() -> EMBLEMS.get(BuildingType.TOWN_HALL).toStack())
                                        .displayItems(
                                                (itemDisplayParameters, output) -> {
                                                    output.accept(VILLAGE_LEDGER.get());
                                                    output.accept(WIKI_BOOK.get());
                                                    output.accept(SURVEY_TOOL.get());
                                                    output.accept(HOP_SEEDS.get());
                                                    output.accept(HOPS.get());
                                                    output.accept(FLOWER_SEEDS.get());
                                                    output.accept(GRAPES.get());
                                                    output.accept(WINE.get());
                                                    output.accept(HERBAL_REMEDY.get());
                                                    output.accept(HERBAL_TEA.get());
                                                    output.accept(FEVER_TONIC.get());
                                                    output.accept(BANDAGE.get());
                                                    output.accept(HEALING_SALVE.get());
                                                    output.accept(SPLINT.get());
                                                    output.accept(RECOVERY_BROTH.get());
                                                    output.accept(POTENT_REMEDY.get());
                                                    output.accept(FLOUR.get());
                                                    output.accept(MIXED_FEED.get());
                                                    output.accept(CHEESE.get());
                                                    output.accept(CREAM.get());
                                                    output.accept(COTTAGE_CHEESE.get());
                                                    output.accept(YOGURT.get());
                                                    output.accept(BUTTER.get());
                                                    output.accept(FRIED_EGG.get());
                                                    output.accept(WOOL_CLOTHES.get());
                                                    output.accept(MILLSTONE.get());
                                                    output.accept(GRAPE_SEEDS.get());

                                                    output.accept(FLUTE.get());
                                                    output.accept(HOLY_SYMBOL.get());
                                                    output.accept(TREE_RIBBON.get());

                                                    for (FestivalGoods.Good good :
                                                            FestivalGoods.all()) {
                                                        output.accept(good.item());
                                                    }

                                                    output.accept(SPEAR.get());
                                                    output.accept(MUG_OF_BEER.get());
                                                    output.accept(CHAIR.get());
                                                    output.accept(SPRUCE_CHAIR.get());
                                                    output.accept(DARK_OAK_CHAIR.get());
                                                    output.accept(SCHOOL_DESK.get());
                                                    output.accept(SPRUCE_SCHOOL_DESK.get());
                                                    output.accept(DARK_OAK_SCHOOL_DESK.get());
                                                    output.accept(JAIL_DOOR.get());
                                                    output.accept(PEW.get());
                                                    output.accept(SPRUCE_PEW.get());
                                                    output.accept(DARK_OAK_PEW.get());
                                                    output.accept(GRAVESTONE.get());
                                                    output.accept(MISSION_BOARD.get());
                                                    output.accept(MARKET_STALL.get());
                                                    output.accept(SPRUCE_MARKET_STALL.get());
                                                    output.accept(DARK_OAK_MARKET_STALL.get());
                                                    output.accept(WASHING_LINE.get());
                                                    output.accept(TRADE_SIGN.get());
                                                    output.accept(POSTER.get());
                                                    output.accept(SPAWN_EGG.get());

                                                    for (BuildingType buildingType2 :
                                                            BuildingType.values()) {
                                                        output.accept(
                                                                EMBLEMS.get(buildingType2).get());
                                                    }

                                                    for (Profession profession2 :
                                                            Profession.values()) {
                                                        if (CONTRACTS.containsKey(profession2)) {
                                                            output.accept(
                                                                    CONTRACTS
                                                                            .get(profession2)
                                                                            .get());
                                                        }
                                                    }
                                                })
                                        .build());
    }
}
