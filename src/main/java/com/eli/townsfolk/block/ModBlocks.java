package com.eli.townsfolk.block;

import java.util.function.Function;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredRegister.Blocks;

/** Registers building fixtures, workstations and decorative blocks. */
public final class ModBlocks {
    public static final Blocks BLOCKS = DeferredRegister.createBlocks("townsfolk");
    public static final DeferredBlock<Block> CHAIR = furniture("chair", ChairBlock::new, 1.6F);
    public static final DeferredBlock<Block> SPRUCE_CHAIR =
            furniture("spruce_chair", ChairBlock::new, 1.6F);
    public static final DeferredBlock<Block> DARK_OAK_CHAIR =
            furniture("dark_oak_chair", ChairBlock::new, 1.6F);
    public static final DeferredBlock<Block> SCHOOL_DESK =
            furniture("school_desk", SchoolDeskBlock::new, 1.8F);
    public static final DeferredBlock<Block> SPRUCE_SCHOOL_DESK =
            furniture("spruce_school_desk", SchoolDeskBlock::new, 1.8F);
    public static final DeferredBlock<Block> DARK_OAK_SCHOOL_DESK =
            furniture("dark_oak_school_desk", SchoolDeskBlock::new, 1.8F);
    public static final DeferredBlock<Block> PEW = furniture("pew", PewBlock::new, 1.8F);
    public static final DeferredBlock<Block> SPRUCE_PEW =
            furniture("spruce_pew", PewBlock::new, 1.8F);
    public static final DeferredBlock<Block> DARK_OAK_PEW =
            furniture("dark_oak_pew", PewBlock::new, 1.8F);
    public static final DeferredBlock<Block> GRAVESTONE =
            BLOCKS.register(
                    "gravestone",
                    () ->
                            new GravestoneBlock(
                                    Properties.of()
                                            .mapColor(MapColor.STONE)
                                            .strength(1.6F, 6.0F)
                                            .requiresCorrectToolForDrops()
                                            .sound(SoundType.STONE)
                                            .noOcclusion()));
    public static final DeferredBlock<GraveBedBlock> GRAVE_BED =
            BLOCKS.register(
                    "grave_bed",
                    () ->
                            new GraveBedBlock(
                                    Properties.of()
                                            .mapColor(MapColor.DIRT)
                                            .strength(0.6F)
                                            .sound(SoundType.GRAVEL)
                                            .noOcclusion()
                                            .noLootTable()
                                            .pushReaction(PushReaction.BLOCK)
                                            .lightLevel(GraveBedBlock::light)));
    public static final DeferredBlock<Block> MISSION_BOARD =
            BLOCKS.register(
                    "mission_board",
                    () ->
                            new MissionBoardBlock(
                                    Properties.of()
                                            .mapColor(MapColor.WOOD)
                                            .strength(2.0F)
                                            .sound(SoundType.WOOD)
                                            .ignitedByLava()
                                            .noOcclusion()));
    public static final DeferredBlock<Block> JAIL_DOOR =
            BLOCKS.register(
                    "jail_door",
                    () ->
                            new JailDoorBlock(
                                    Properties.of()
                                            .mapColor(MapColor.METAL)
                                            .strength(5.0F, 6.0F)
                                            .requiresCorrectToolForDrops()
                                            .sound(SoundType.METAL)
                                            .noOcclusion()
                                            .pushReaction(PushReaction.DESTROY)));
    public static final DeferredBlock<Block> MARKET_STALL =
            furniture("market_stall", MarketStallBlock::new, 1.6F);
    public static final DeferredBlock<Block> SPRUCE_MARKET_STALL =
            furniture("spruce_market_stall", MarketStallBlock::new, 1.6F);
    public static final DeferredBlock<Block> DARK_OAK_MARKET_STALL =
            furniture("dark_oak_market_stall", MarketStallBlock::new, 1.6F);
    // Only the event scheduler places these blocks. Neither yields an item when broken.
    public static final DeferredBlock<MarketTentBlock> MARKET_TENT =
            BLOCKS.register(
                    "market_tent",
                    () ->
                            new MarketTentBlock(
                                    Properties.of()
                                            .mapColor(MapColor.WOOD)
                                            .strength(0.8F)
                                            .sound(SoundType.WOOD)
                                            .noOcclusion()
                                            .noLootTable()
                                            .pushReaction(PushReaction.DESTROY)
                                            .lightLevel(MarketTentBlock::light)));
    public static final DeferredBlock<FestivalDecorationBlock> FESTIVAL_DECORATION =
            BLOCKS.register(
                    "festival_decoration",
                    () ->
                            new FestivalDecorationBlock(
                                    Properties.of()
                                            .mapColor(MapColor.WOOL)
                                            .strength(0.2F)
                                            .sound(SoundType.WOOL)
                                            .noOcclusion()
                                            .noCollission()
                                            .noLootTable()
                                            .pushReaction(PushReaction.DESTROY)
                                            .lightLevel(FestivalDecorationBlock::light)));
    public static final DeferredBlock<Block> WASHING_LINE =
            BLOCKS.register(
                    "washing_line",
                    () ->
                            new WashingLineBlock(
                                    Properties.of()
                                            .randomTicks()
                                            .mapColor(MapColor.WOOL)
                                            .strength(0.4F)
                                            .sound(SoundType.WOOL)
                                            .ignitedByLava()
                                            .noCollission()
                                            .noOcclusion()));
    public static final DeferredBlock<Block> TRADE_SIGN =
            BLOCKS.register(
                    "trade_sign",
                    () ->
                            new TradeSignBlock(
                                    Properties.of()
                                            .mapColor(MapColor.WOOD)
                                            .strength(1.0F)
                                            .sound(SoundType.WOOD)
                                            .ignitedByLava()
                                            .noCollission()
                                            .noOcclusion()));
    public static final DeferredBlock<Block> POSTER =
            BLOCKS.register(
                    "poster",
                    () ->
                            new PosterBlock(
                                    Properties.of()
                                            .mapColor(MapColor.TERRACOTTA_WHITE)
                                            .strength(0.2F)
                                            .sound(SoundType.WOOL)
                                            .ignitedByLava()
                                            .noCollission()
                                            .noOcclusion()));

    public static final DeferredBlock<Block> MILLSTONE =
            BLOCKS.register(
                    "millstone",
                    () ->
                            new MillstoneBlock(
                                    Properties.of()
                                            .mapColor(MapColor.STONE)
                                            .strength(3.0F)
                                            .sound(SoundType.STONE)
                                            .noOcclusion()));
    public static final DeferredBlock<GrapeCropBlock> GRAPE_CROP =
            BLOCKS.register(
                    "grape_crop",
                    () ->
                            new GrapeCropBlock(
                                    Properties.of()
                                            .noCollission()
                                            .randomTicks()
                                            .instabreak()
                                            .sound(SoundType.CROP)));

    public static final DeferredBlock<GardenCropBlock> HOP_CROP = gardenCrop("hop_crop");
    public static final DeferredBlock<GardenCropBlock> FLOWER_CROP = gardenCrop("flower_crop");

    private static DeferredBlock<Block> furniture(
            String name, Function<Properties, Block> factory, float strength) {
        return BLOCKS.register(
                name,
                () ->
                        factory.apply(
                                Properties.of()
                                        .mapColor(MapColor.WOOD)
                                        .strength(strength)
                                        .sound(SoundType.WOOD)
                                        .ignitedByLava()
                                        .noOcclusion()));
    }

    private static DeferredBlock<GardenCropBlock> gardenCrop(String name) {
        return BLOCKS.register(
                name,
                () ->
                        new GardenCropBlock(
                                Properties.of()
                                        .noCollission()
                                        .randomTicks()
                                        .instabreak()
                                        .sound(SoundType.CROP)));
    }

    private ModBlocks() {}
}
