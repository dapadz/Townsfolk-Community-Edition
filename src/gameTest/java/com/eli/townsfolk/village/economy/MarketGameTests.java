package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.block.FestivalDecorationBlock;
import com.eli.townsfolk.block.MarketStallBlock;
import com.eli.townsfolk.block.MarketStallBlock.Display;
import com.eli.townsfolk.block.MarketTentBlock;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class MarketGameTests {
    private static Village plaza(GameTestHelper h) {
        BlockPos center = h.absolutePos(new BlockPos(6, 2, 6));
        for (BlockPos pos :
                BlockPos.betweenClosed(center.offset(-5, -1, -5), center.offset(5, 3, 5))) {
            h.getLevel()
                    .setBlockAndUpdate(
                            pos,
                            (pos.getY() < center.getY() ? Blocks.STONE : Blocks.AIR)
                                    .defaultBlockState());
        }
        var village = new Village(UUID.randomUUID(), "Market", center.north(6));
        // A one-layer survey of the paving, with no residents and no bell.
        var square =
                new Building(
                        BuildingType.TOWN_SQUARE,
                        center,
                        center,
                        Direction.NORTH,
                        BoundingBox.fromCorners(center.offset(-4, -1, -4), center.offset(4, -1, 4)),
                        false);
        village.buildings.put(center.asLong(), square);
        return village;
    }

    @GameTest(template = "service_test")
    public static void tentsFollowSurveyAndNeverRemovePlayerBlocks(GameTestHelper h) {
        var level = h.getLevel();
        var village = plaza(h);
        var square = village.buildingsOf(BuildingType.TOWN_SQUARE).getFirst();
        BlockPos base = square.framePos.west(2);
        BlockPos busy = square.framePos.east(2);
        BlockPos banner = square.framePos.north(3);
        square.stallSpots.addAll(List.of(base, busy));
        level.setBlockAndUpdate(busy, ModBlocks.MARKET_STALL.get().defaultBlockState());
        level.setBlockAndUpdate(banner, Blocks.WHITE_BANNER.defaultBlockState());
        // Old saves may still list shop furniture and vanilla banners.
        village.stalls.add(busy.asLong());
        village.raisedStalls.addAll(List.of(busy.asLong(), banner.asLong()));
        village.decorPos.add(banner.asLong());
        village.decorBlock.add("minecraft:white_banner");
        village.decorDay = village.marketDay = 4;
        var legacy = village.save();
        legacy.remove("eventBlocks");
        village = Village.load(legacy);
        h.assertTrue(
                village.stalls.isEmpty()
                        && village.decorPos.isEmpty()
                        && village.raisedStalls.isEmpty()
                        && village.decorDay == -1
                        && village.marketDay == -1,
                "Legacy market ownership survived migration");
        village.agendaHours.put(VillageAgenda.Slot.MARKET, new VillageAgenda.Window(5000, 7000));
        Market.update(level, village, 4, 4999);
        h.assertTrue(
                village.stalls.isEmpty() && Market.keeperSpot(level, busy) == null,
                "Shop became a market booth");
        h.assertTrue(
                Market.update(level, village, 4, 5000) == 1
                        && Market.stalls(village).equals(List.of(base)),
                "Missed a marked pitch or substituted an unmarked pitch");
        var tent = level.getBlockState(base);
        h.assertTrue(
                tent.is(ModBlocks.MARKET_TENT.get())
                        && !ProfessionBuildings.shopCounter(tent)
                        && tent.getValue(MarketTentBlock.HALF) == DoubleBlockHalf.LOWER
                        && level.getBlockState(base.above()).getValue(MarketTentBlock.HALF)
                                == DoubleBlockHalf.UPPER
                        && Market.keeperSpot(level, base) != null,
                "Invalid two-block tent");
        h.assertTrue(!village.decorPos.isEmpty(), "Market lights are missing");
        BlockPos decoration = BlockPos.of(village.decorPos.getFirst());
        level.setBlockAndUpdate(decoration, Blocks.GOLD_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(base, ModBlocks.SPRUCE_MARKET_STALL.get().defaultBlockState());
        h.assertTrue(level.getBlockState(base.above()).isAir(), "Orphaned tent roof");
        Village loaded = Village.load(village.save());
        Market.update(level, loaded, 4, 7000);
        h.assertTrue(
                level.getBlockState(decoration).is(Blocks.GOLD_BLOCK)
                        && level.getBlockState(banner).is(Blocks.WHITE_BANNER)
                        && level.getBlockState(busy).is(ModBlocks.MARKET_STALL.get())
                        && level.getBlockState(base).is(ModBlocks.SPRUCE_MARKET_STALL.get()),
                "Cleanup destroyed a replacement or a legacy block");
        h.assertTrue(
                loaded.decorPos.isEmpty()
                        && loaded.raisedStalls.isEmpty()
                        && loaded.stalls.isEmpty(),
                "Cleanup not saved");
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void allSevenFestivalsDecorateAndCleanAnEmptyVillage(GameTestHelper h) {
        var level = h.getLevel();
        var village = plaza(h);
        village.agendaHours.put(VillageAgenda.Slot.FESTIVAL, new VillageAgenda.Window(8500, 10500));
        for (var festival : Calendar.Festival.values()) {
            int day = festival.dayOfYear;
            var theme = FestivalDecorationBlock.Theme.valueOf(festival.name());
            Market.update(level, village, day, 8499);
            h.assertTrue(
                    village.decorPos.isEmpty() && village.stalls.isEmpty(),
                    "Early setup for " + festival);
            Market.update(level, village, day, 8500);
            boolean tents =
                    switch (festival) {
                        case HARVEST, SPRING_FAIR, MIDSUMMER, CHRISTMAS -> true;
                        default -> false;
                    };
            var props = village.decorPos.stream().map(BlockPos::of).toList();
            var bases = Market.stalls(village);
            h.assertTrue(
                    !props.isEmpty()
                            && props.stream()
                                    .allMatch(
                                            pos ->
                                                    level.getBlockState(pos)
                                                                    .getValue(
                                                                            FestivalDecorationBlock
                                                                                    .THEME)
                                                            == theme),
                    "Wrong or absent theme for " + festival);
            h.assertTrue(
                    tents == !bases.isEmpty()
                            && bases.stream()
                                    .allMatch(
                                            pos ->
                                                    level.getBlockState(pos)
                                                                    .getValue(MarketTentBlock.THEME)
                                                            == theme),
                    "Wrong festival booths for " + festival);
            h.assertTrue(
                    props.stream()
                                    .anyMatch(
                                            pos ->
                                                    level.getBlockState(pos)
                                                                    .getValue(
                                                                            FestivalDecorationBlock
                                                                                    .KIND)
                                                            == FestivalDecorationBlock.Kind.GARLAND)
                            == (festival != Calendar.Festival.ALL_SOULS),
                    "Wrong lights for " + festival);
            village = Village.load(village.save());
            Market.update(level, village, day, 10499);
            h.assertTrue(
                    props.size() == village.decorPos.size() && bases.equals(Market.stalls(village)),
                    "Duplicate setup after reload");
            Market.update(level, village, day, 10500);
            h.assertTrue(
                    props.stream().allMatch(pos -> level.getBlockState(pos).isAir())
                            && bases.stream()
                                    .allMatch(
                                            pos ->
                                                    level.getBlockState(pos).isAir()
                                                            && level.getBlockState(pos.above())
                                                                    .isAir()),
                    "Leftovers at the end of " + festival);
        }
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void saleStockUpdatesBothCounterAndAssignedTentWithoutConsumingIt(
            GameTestHelper h) {
        var level = h.getLevel();
        var village = plaza(h);
        var square = village.buildingsOf(BuildingType.TOWN_SQUARE).getFirst();
        BlockPos base = square.framePos.west(2);
        square.stallSpots.add(base);
        BlockPos counter = square.framePos.east(3);
        BlockPos chest = counter.east();
        var shop =
                new Building(
                        BuildingType.GENERAL_STORE,
                        counter,
                        counter,
                        Direction.WEST,
                        BoundingBox.fromCorners(counter, chest.above()),
                        true);
        village.buildings.put(counter.asLong(), shop);
        village.invalidateCaches();
        level.setBlockAndUpdate(counter, ModBlocks.DARK_OAK_MARKET_STALL.get().defaultBlockState());
        level.setBlockAndUpdate(chest, Blocks.BARREL.defaultBlockState());
        BuildingScanner.refreshFully(level, shop);
        var keeper = ModEntities.TOWNSFOLK.get().create(level);
        keeper.setProfession(Profession.SHOPKEEPER);
        village.shopOwners.put(counter, keeper.getUUID());
        village.residentsCache = List.of(keeper);
        var store = StorageAccess.container(level, chest);
        store.setItem(0, new ItemStack(Items.DIAMOND));
        var privateBatch = ModComponents.mark(new ItemStack(Items.APPLE, 8));
        privateBatch.set(ModComponents.RESTOCK_OWNER.get(), keeper.getUUID().toString());
        store.setItem(1, privateBatch);
        Market.update(level, village, 4, 4200);
        h.assertTrue(
                Market.stallOf(village, keeper) == null
                        && Market.busiestStall(village, level.random) == null,
                "An unmarked or reserved stack drew customers");
        for (var item :
                List.of(Items.APPLE, Items.BREAD, ModItems.WINE.get(), Items.DIAMOND, Items.AIR)) {
            var batch = ModComponents.mark(new ItemStack(item, 5));
            store.setItem(2, batch);
            Market.refreshCounters(level, village);
            Market.refreshKeepers(level, village);
            var expected =
                    item == Items.APPLE
                            ? Display.PRODUCE
                            : item == Items.BREAD
                                    ? Display.BREAD
                                    : item == ModItems.WINE.get()
                                            ? Display.DRINKS
                                            : item == Items.DIAMOND ? Display.GOODS : Display.EMPTY;
            h.assertTrue(
                    (expected != Display.EMPTY) == base.equals(Market.stallOf(village, keeper))
                            && (expected != Display.EMPTY)
                                    == base.equals(Market.busiestStall(village, level.random)),
                    "Empty booth attracted visitors");
            for (var pos : List.of(base, base.above(), counter)) {
                h.assertTrue(
                        level.getBlockState(pos).getValue(MarketStallBlock.DISPLAY) == expected,
                        "Wrong display at " + pos + " for " + item);
            }
            h.assertTrue(
                    store.getItem(2).getCount() == (item == Items.AIR ? 0 : 5)
                            && store.getItem(1).getCount() == 8,
                    "The display consumed stock");
        }
        Market.strike(level, village);
        h.assertTrue(
                level.getBlockState(counter).is(ModBlocks.DARK_OAK_MARKET_STALL.get()),
                "Permanent counter was struck");
        keeper.discard();
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void aMarkedRowReservesBothAislesAndHonoursFestivalPrecedence(GameTestHelper h) {
        var level = h.getLevel();
        var village = plaza(h);
        var square = village.buildingsOf(BuildingType.TOWN_SQUARE).getFirst();
        for (int x = -3; x <= 3; x++) square.stallSpots.add(square.framePos.east(x));
        Market.update(level, village, 4, 4200);
        h.assertTrue(
                Market.stalls(village).equals(square.stallSpots), "Fewer tents than marked places");
        for (BlockPos pos : square.stallSpots) {
            var keeper = Market.keeperSpot(level, pos);
            var customer = MarketStallBlock.customerSpot(level.getBlockState(pos), pos);
            h.assertTrue(
                    keeper != null
                            && level.getBlockState(keeper).isAir()
                            && level.getBlockState(customer).isAir(),
                    "The next pitch blocked an aisle");
        }
        h.assertTrue(
                Market.busiestStall(village, level.random) == null,
                "A row without vendors drew shoppers");
        long remembrance = Calendar.Festival.ALL_SOULS.dayOfYear;
        while (!Calendar.isMarketDay(remembrance)) remembrance += Calendar.YEAR;
        Market.update(level, village, remembrance, 4200);
        h.assertTrue(
                !Market.hasTents(remembrance)
                        && village.stalls.isEmpty()
                        && !village.decorPos.isEmpty(),
                "Thursday trade overrode a day of remembrance");
        long spring = Calendar.Festival.SPRING_FAIR.dayOfYear;
        while (!Calendar.isMarketDay(spring)) spring += Calendar.YEAR;
        village.raining = true;
        Market.update(level, village, spring, 9000);
        h.assertTrue(
                !Market.isMarketDay(spring)
                        && Market.hasTents(spring)
                        && village.stalls.size() == 7,
                "The spring fair used ordinary market hours or weather");
        Market.update(level, village, spring, 10000);
        h.assertTrue(
                village.raisedStalls.isEmpty() && village.decorPos.isEmpty(),
                "Festival cleanup missed Thursday booths");
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void blockedPitchesRainAndUnloadedCleanupAreSafe(GameTestHelper h) {
        var level = h.getLevel();
        var village = plaza(h);
        var square = village.buildingsOf(BuildingType.TOWN_SQUARE).getFirst();
        var pitch = square.framePos;
        square.stallSpots.add(pitch);
        level.setBlockAndUpdate(pitch.below(), Blocks.COBBLESTONE.defaultBlockState());
        h.assertTrue(!Market.canPlaceTent(level, pitch), "A narrow road was obstructed");
        level.setBlockAndUpdate(pitch.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pitch.north(), Blocks.OAK_FENCE_GATE.defaultBlockState());
        h.assertTrue(!Market.canPlaceTent(level, pitch), "A gateway was obstructed");
        level.setBlockAndUpdate(pitch.north(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pitch.above(), Blocks.LANTERN.defaultBlockState());
        h.assertTrue(!Market.canPlaceTent(level, pitch), "A hanging fixture was replaced");
        level.setBlockAndUpdate(pitch.above(), Blocks.AIR.defaultBlockState());
        h.assertTrue(Market.canPlaceTent(level, pitch), "Clear pitch rejected");
        village.raining = true;
        Market.update(level, village, 4, 4200);
        h.assertTrue(village.stalls.isEmpty(), "Rain did not stop the regular market");
        village.raining = false;
        Market.update(level, village, 4, 4900);
        h.assertTrue(village.stalls.size() == 1, "Market did not recover when the rain stopped");
        level.removeBlock(pitch.above(), false);
        h.assertTrue(level.getBlockState(pitch).isAir(), "Roof removal left a ghost booth");
        var far = pitch.east(65536);
        village.raisedStalls.add(far.asLong());
        village.decorPos.add(far.asLong());
        village.decorBlock.add("townsfolk:festival_decoration#4");
        Market.update(level, village, 5, 0);
        h.assertTrue(
                !LoadedChunks.contains(level, far)
                        && village.raisedStalls.contains(far.asLong())
                        && village.decorPos.equals(List.of(far.asLong())),
                "Cleanup forced or forgot an unloaded chunk");
        h.succeed();
    }
}
