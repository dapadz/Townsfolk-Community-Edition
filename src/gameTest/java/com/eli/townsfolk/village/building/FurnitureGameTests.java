package com.eli.townsfolk.village.building;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.SeatEntity;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class FurnitureGameTests {
    private static Building room(GameTestHelper h, BuildingType type) {
        BlockPos door = h.absolutePos(new BlockPos(4, 2, 2));
        for (BlockPos p : BlockPos.betweenClosed(door.offset(-2, -1, 0), door.offset(2, 2, 4))) {
            h.getLevel()
                    .setBlockAndUpdate(
                            p,
                            (p.getY() < door.getY() ? Blocks.STONE : Blocks.AIR)
                                    .defaultBlockState());
        }
        return new Building(
                type,
                door,
                door,
                Direction.NORTH,
                BoundingBox.fromCorners(door.offset(-2, -1, 0), door.offset(2, 2, 4)),
                true);
    }

    @GameTest(template = "service_test")
    public static void furnitureSeatsCountOnceAndSupportRiders(GameTestHelper h) {
        var level = h.getLevel();
        var room = room(h, BuildingType.GENERAL_STORE);
        BlockPos p = room.doorPos.south(2);
        for (String id :
                List.of(
                        "townsfolk:chair",
                        "townsfolk:pew",
                        "townsfolk:spruce_chair",
                        "townsfolk:spruce_pew",
                        "townsfolk:dark_oak_chair",
                        "townsfolk:dark_oak_pew",
                        "another_furniture:oak_chair",
                        "handcrafted:oak_dining_bench",
                        "mcwfurnitures:oak_chair",
                        "furniture:oak_desk_chair",
                        "bakery:iron_chair",
                        "brewery:bench",
                        "candlelight:oak_chair",
                        "meadow:pine_chair",
                        "vinery:dark_cherry_chair")) {
            var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id));
            if (block.isEmpty()) continue;
            // Dismounting starts a vanilla boarding cooldown. Each case needs its own guest.
            var guest = ModEntities.TOWNSFOLK.get().create(level);
            guest.setNoAi(true);
            guest.moveTo(p.getX() + .5, p.getY(), p.getZ() - .5, 0, 0);
            level.addFreshEntity(guest);
            try {
                var state = block.get().defaultBlockState();
                if (state.getBlock().getStateDefinition().getProperty("tucked")
                        instanceof BooleanProperty tucked) {
                    h.assertTrue(
                            !SitGoal.isSeat(state.setValue(tucked, true)),
                            "Chair under table selected " + id);
                    state = state.setValue(tucked, false);
                }
                if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
                    state =
                            state.setValue(
                                    BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
                    level.setBlock(
                            p.above(),
                            state.setValue(
                                    BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER),
                            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
                level.setBlock(p, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                BuildingScanner.refreshFully(level, room);
                h.assertTrue(
                        room.seats.equals(List.of(p)) && p.equals(SitGoal.freeChair(guest, room)),
                        "Wrong seat count " + id);
                h.assertTrue(
                        SitGoal.settle(guest, p, TownsfolkEntity.Action.SIT)
                                && guest.getVehicle() instanceof SeatEntity
                                && SitGoal.freeChair(guest, room) == null,
                        "Seat not occupied " + id);
                if (id.startsWith("townsfolk:"))
                    h.assertTrue(
                            guest.getVehicle().getDirection()
                                    == state.getValue(BlockStateProperties.HORIZONTAL_FACING)
                                            .getOpposite(),
                            "Rider faces backrest " + id);
                SitGoal.standUp(guest);
                h.assertTrue(!SeatEntity.occupied(level, p), "Seat not released " + id);
                level.removeBlock(p.above(), false);
                level.removeBlock(p, false);
            } finally {
                SitGoal.standUp(guest);
                guest.discard();
            }
        }
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void chairsRequireAnAisleAndRecheckItBeforeDismount(GameTestHelper h) {
        var level = h.getLevel();
        var room = room(h, BuildingType.GENERAL_STORE);
        BlockPos chair = room.doorPos.south(2);
        level.setBlockAndUpdate(chair, ModBlocks.CHAIR.get().defaultBlockState());
        for (Direction side : Direction.Plane.HORIZONTAL)
            level.setBlockAndUpdate(
                    chair.relative(side), Blocks.CRAFTING_TABLE.defaultBlockState());
        var guest = ModEntities.TOWNSFOLK.get().create(level);
        guest.setNoAi(true);
        guest.moveTo(chair.getX() + 1.5, chair.getY(), chair.getZ() - .5, 0, 0);
        level.addFreshEntity(guest);
        try {
            BuildingScanner.refreshFully(level, room);
            h.assertTrue(
                    room.seats.contains(chair) && SitGoal.freeChair(guest, room) == null,
                    "An enclosed seat was offered to a guest");
            guest.setClaimedSeat(chair);
            h.assertTrue(
                    !SitGoal.tryTakeSeat(guest, chair, TownsfolkEntity.Action.SIT)
                            && guest.getClaimedSeat() == null,
                    "A guest kept a reservation after the aisle was blocked");
            level.removeBlock(chair.north(), false);
            guest.moveTo(chair.getX() + .5, chair.getY(), chair.getZ() - .5, 0, 0);
            h.assertTrue(
                    SitGoal.settle(guest, chair, TownsfolkEntity.Action.SIT),
                    "Open aisle did not make the seat usable");
            level.setBlockAndUpdate(chair.north(), Blocks.CRAFTING_TABLE.defaultBlockState());
            level.removeBlock(chair.east(), false);
            SitGoal.standUp(guest);
            h.assertTrue(guest.blockPosition().equals(chair.east()), "Dismounted onto furniture");
        } finally {
            SitGoal.standUp(guest);
            guest.discard();
        }
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void wineFurnitureIsNeitherAnAisleNorAPlatform(GameTestHelper h) {
        var level = h.getLevel();
        var room = room(h, BuildingType.GENERAL_STORE);
        BlockPos p = room.doorPos.south(2);
        for (String id :
                List.of(
                        "townsfolk:chair",
                        "vinery:dark_cherry_big_table",
                        "vinery:dark_cherry_shelf",
                        "vinery:oak_wine_rack_small",
                        "vinery:spruce_wine_rack_mid",
                        "vinery:dark_cherry_wine_rack_big",
                        "vinery:wine_box")) {
            var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id));
            if (block.isEmpty()) continue;
            level.setBlock(
                    p,
                    block.get().defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            h.assertTrue(
                    Passages.obstructed(level, p)
                            && Passages.stand(level, p, .6, 1.95) == null
                            && Passages.stand(level, p.above(), .6, 1.95) == null,
                    "Traversable furniture " + id);
        }
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void furnitureCountersServeShopsWithoutBecomingMarketStalls(GameTestHelper h) {
        var level = h.getLevel();
        for (var type : List.of(BuildingType.GENERAL_STORE, BuildingType.JEWELRY_SHOP)) {
            var shop = room(h, type);
            BlockPos p = shop.doorPos.south(2);
            BlockPos stock = p.east();
            level.setBlockAndUpdate(stock, Blocks.BARREL.defaultBlockState());
            for (String id :
                    List.of(
                            "townsfolk:market_stall",
                            "townsfolk:spruce_market_stall",
                            "townsfolk:dark_oak_market_stall",
                            "another_furniture:oak_table",
                            "handcrafted:oak_counter",
                            "mcwfurnitures:oak_drawer_counter",
                            "furniture:cash_register",
                            "candlelight:stone_bricks_counter",
                            "bakery:brick_counter",
                            "brewery:bar_counter",
                            "meadow:pine_table",
                            "vinery:dark_cherry_table")) {
                var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id));
                if (block.isEmpty()) continue;
                level.setBlockAndUpdate(p, block.get().defaultBlockState());
                BuildingScanner.refreshFully(level, shop);
                h.assertTrue(
                        shop.workstations.equals(List.of(p))
                                && ProfessionBuildings.equipped(level, shop),
                        "Missing shop counter " + id);
                h.assertTrue(
                        Market.keeperSpot(level, p) == null,
                        "Furniture counted as temporary stall " + id);
                if (level.getBlockState(p).is(TownsfolkTags.VILLAGE_STORAGE)
                        && level.getBlockEntity(p) instanceof Container)
                    h.assertTrue(shop.containers.contains(p), "Lost built-in inventory " + id);
                level.removeBlock(p, false);
                h.assertTrue(
                        !ProfessionBuildings.equipped(level, shop),
                        "Removed counter stayed active " + id);
            }
        }
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void postersCraftWithPaperAndDyeAndOnlyDropForPlayers(GameTestHelper h) {
        var level = h.getLevel();
        var recipe =
                (CraftingRecipe)
                        level.getRecipeManager()
                                .byKey(ModBlocks.POSTER.getId())
                                .orElseThrow()
                                .value();
        var paper = Items.PAPER.getDefaultInstance();
        var input =
                CraftingInput.of(
                        3, 1, List.of(paper, paper.copy(), Items.LIME_DYE.getDefaultInstance()));
        var posters = recipe.assemble(input, level.registryAccess());
        h.assertTrue(
                recipe.matches(input, level)
                        && posters.is(ModBlocks.POSTER.get().asItem())
                        && posters.getCount() == 3,
                "Two sheets and a dye should produce three posters");
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        for (var block : List.of(ModBlocks.POSTER.get(), ModBlocks.TRADE_SIGN.get())) {
            var manual = block.defaultBlockState();
            var property =
                    block == ModBlocks.POSTER.get()
                            ? com.eli.townsfolk.block.PosterBlock.VILLAGE
                            : com.eli.townsfolk.block.TradeSignBlock.VILLAGE;
            var town = manual.setValue(property, true);
            h.assertTrue(
                    !Block.getDrops(manual, level, pos, null).isEmpty()
                            && Block.getDrops(town, level, pos, null).isEmpty(),
                    "Wrong decoration drops for " + block);
        }
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void schoolDesksCraftAndScanForEveryWood(GameTestHelper h) {
        var level = h.getLevel();
        var school = room(h, BuildingType.SCHOOL);
        var p = school.doorPos.south(2);
        var desks =
                List.of(
                        ModBlocks.SCHOOL_DESK,
                        ModBlocks.SPRUCE_SCHOOL_DESK,
                        ModBlocks.DARK_OAK_SCHOOL_DESK);
        var planks =
                List.of(
                        Items.OAK_PLANKS,
                        Items.SPRUCE_PLANKS,
                        Items.DARK_OAK_PLANKS,
                        Items.BIRCH_PLANKS);
        for (int i = 0; i < planks.size(); i++) {
            var wood = planks.get(i).getDefaultInstance();
            var input =
                    CraftingInput.of(
                            3,
                            3,
                            List.of(
                                    wood,
                                    wood,
                                    wood,
                                    wood,
                                    ItemStack.EMPTY,
                                    wood,
                                    wood,
                                    ItemStack.EMPTY,
                                    wood));
            for (int j = 0; j < desks.size(); j++) {
                var desk = desks.get(j);
                var recipe =
                        (CraftingRecipe)
                                level.getRecipeManager().byKey(desk.getId()).orElseThrow().value();
                boolean expected = i % desks.size() == j;
                h.assertTrue(
                        recipe.matches(input, level) == expected, "Wrong wood for " + desk.getId());
                if (!expected) continue;
                h.assertTrue(
                        recipe.assemble(input, level.registryAccess()).is(desk.get().asItem()),
                        "Wrong desk output");
                level.setBlockAndUpdate(p, desk.get().defaultBlockState());
                BuildingScanner.refreshFully(level, school);
                h.assertTrue(
                        school.seats.equals(List.of(p)) && !SitGoal.isSeat(level.getBlockState(p)),
                        "Desk missing or used as a chair " + desk.getId());
            }
        }
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void furnitureStorageRequiresUsableInventory(GameTestHelper h) {
        var level = h.getLevel();
        var room = room(h, BuildingType.STORAGE);
        var p = room.doorPos.south(2);
        for (String id :
                List.of(
                        "minecraft:barrel",
                        "farmersdelight:oak_cabinet",
                        "another_furniture:oak_drawer",
                        "handcrafted:oak_cupboard",
                        "mcwfurnitures:oak_drawer",
                        "furniture:oak_cabinet",
                        "bakery:cabinet",
                        "brewery:cabinet",
                        "candlelight:oak_cabinet",
                        "meadow:pine_cabinet",
                        "vinery:dark_cherry_cabinet")) {
            var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id));
            if (block.isEmpty()) continue;
            level.setBlockAndUpdate(p, block.get().defaultBlockState());
            BuildingScanner.refreshFully(level, room);
            h.assertTrue(
                    room.containers.equals(List.of(p)) && StorageAccess.container(level, p) != null,
                    "Unusable furniture storage " + id);
        }
        level.setBlockAndUpdate(p, Blocks.FURNACE.defaultBlockState());
        BuildingScanner.refreshFully(level, room);
        h.assertTrue(room.containers.isEmpty(), "A machine became general storage");
        h.succeed();
    }
}
