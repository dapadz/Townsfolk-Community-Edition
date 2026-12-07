package com.eli.townsfolk.village;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.ServiceExpeditions;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageArrivalGameTests {
    // The test harness normally adds a barrier roof, which would mask every tested surface.
    @GameTest(template = "service_test", batch = "village_arrivals", skyAccess = true)
    public static void travellersAvoidSlopingRoofsAndApartmentParapets(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos street = h.absolutePos(new BlockPos(7, 3, 7));
        var village = new Village(UUID.randomUUID(), "Arrivals", street);
        for (int x = 6; x <= 8; x++)
            for (int z = 6; z <= 8; z++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.DIRT);
                h.setBlock(new BlockPos(x, 2, z), Blocks.DIRT_PATH);
            }
        h.assertTrue(
                street.equals(VillageArrivals.outdoors(level, village, street)),
                "A dirt path was rejected");
        for (int x = 6; x <= 8; x++)
            for (int z = 6; z <= 8; z++) {
                h.setBlock(new BlockPos(x, 5, z), Blocks.SPRUCE_STAIRS);
            }
        h.assertTrue(
                VillageArrivals.outdoors(level, village, street) == null,
                "A stair roof counted as a road");
        for (int x = 6; x <= 8; x++)
            for (int z = 6; z <= 8; z++) {
                h.setBlock(new BlockPos(x, 4, z), Blocks.STONE);
                h.setBlock(new BlockPos(x, 5, z), Blocks.SMOOTH_STONE);
                h.setBlock(new BlockPos(x, 6, z), Blocks.MUD_BRICK_WALL);
            }
        h.assertTrue(
                VillageManager.get(level).spawnTownsfolk(street.above(4), Profession.VISITOR)
                        == null,
                "A visitor stood on a parapet or inside it");
        for (int x = 6; x <= 8; x++)
            for (int z = 6; z <= 8; z++) h.setBlock(new BlockPos(x, 6, z), Blocks.AIR);
        var apartment =
                new Building(
                        BuildingType.APARTMENT_BLOCK,
                        street,
                        street,
                        Direction.NORTH,
                        BoundingBox.fromCorners(street.offset(-1, -1, -1), street.offset(1, 2, 1)),
                        true);
        village.buildings.put(street.asLong(), apartment);
        village.invalidateCaches();
        h.assertTrue(
                VillageArrivals.outdoors(level, village, street) == null,
                "A flat roof above the surveyed volume counted as an outdoor destination");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "village_arrivals")
    public static void caravanCompanionsRecheckTheGroundByAnOccupiedArrival(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos street = h.absolutePos(new BlockPos(7, 3, 7));
        var village = new Village(UUID.randomUUID(), "Travellers", street);
        h.setBlock(new BlockPos(7, 1, 7), Blocks.DIRT);
        h.setBlock(new BlockPos(7, 2, 7), Blocks.GRASS_BLOCK);
        h.setBlock(new BlockPos(6, 2, 7), Blocks.SMOOTH_STONE);
        var merchant = VillageManager.get(level).spawnTownsfolk(street, Profession.MERCHANT);
        h.assertTrue(
                merchant != null && merchant.blockPosition().equals(street),
                "No merchant at the edge");
        var type = ModEntities.TOWNSFOLK.get();
        h.assertTrue(
                VillageArrivals.arrive(level, village, street, type) == null,
                "The companion overlapped the merchant or landed on an unsupported roof");
        h.setBlock(new BlockPos(8, 1, 7), Blocks.DIRT);
        h.setBlock(new BlockPos(8, 2, 7), Blocks.DIRT_PATH);
        var open = VillageArrivals.arrive(level, village, street, type);
        h.assertTrue(
                open != null && open.equals(street.east().getBottomCenter().add(0, -1.0 / 16, 0)),
                "The companion missed the adjacent path surface");
        merchant.discard();
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "village_arrivals")
    public static void blockedCradleWaitsForRoomOnItsOwnUpperFloor(GameTestHelper h) {
        var level = h.getLevel();
        var manager = VillageManager.get(level);
        BlockPos head = h.absolutePos(new BlockPos(7, 5, 7));
        var village = new Village(UUID.randomUUID(), "Upstairs", head.west(4));
        var home =
                new Building(
                        BuildingType.HOUSE_MEDIUM,
                        head.west(),
                        head.west(),
                        Direction.WEST,
                        BoundingBox.fromCorners(head.offset(-1, -1, -1), head.offset(1, 2, 1)),
                        true);
        village.buildings.put(home.framePos.asLong(), home);
        home.beds.add(head);
        for (int x = 5; x <= 9; x++)
            for (int z = 5; z <= 9; z++) {
                h.setBlock(new BlockPos(x, 4, z), Blocks.OAK_PLANKS);
                if (x != 5) h.setBlock(new BlockPos(x, 5, z), Blocks.STONE);
                if (x != 5) h.setBlock(new BlockPos(x, 7, z), Blocks.SPRUCE_STAIRS);
            }
        var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        h.setBlock(new BlockPos(7, 5, 8), bed.setValue(BedBlock.PART, BedPart.FOOT));
        h.setBlock(new BlockPos(7, 5, 7), bed.setValue(BedBlock.PART, BedPart.HEAD));
        h.assertTrue(
                manager.spawnResident(village, head, Profession.CHILD) == null,
                "A blocked cradle placed a child on a roof or outside the home");
        var balcony = manager.spawnTownsfolk(head.west(2), Profession.MAYOR);
        h.assertTrue(
                balcony != null && balcony.blockPosition().equals(head.west(2)),
                "The open upper landing became unusable");
        balcony.discard();
        h.setBlock(new BlockPos(8, 5, 7), Blocks.RED_CARPET);
        var child = manager.spawnResident(village, head, Profession.CHILD);
        h.assertTrue(
                child != null
                        && child.blockPosition().equals(head.east())
                        && level.noCollision(child),
                "A child missed the free carpeted space beside its upstairs bed");
        child.discard();
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "village_arrivals")
    public static void blockedReturnSurvivesReloadUntilTheEntranceClears(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos gate = h.absolutePos(new BlockPos(7, 2, 7));
        BlockPos door = gate.south();
        var village = new Village(UUID.randomUUID(), "Return", door);
        var hall =
                new Building(
                        BuildingType.TOWN_HALL,
                        door,
                        door,
                        Direction.NORTH,
                        new BoundingBox(door),
                        true);
        village.buildings.put(door.asLong(), hall);
        for (int x = 4; x <= 10; x++)
            for (int z = 4; z <= 10; z++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                h.setBlock(new BlockPos(x, 2, z), Blocks.STONE);
                h.setBlock(new BlockPos(x, 5, z), Blocks.SPRUCE_STAIRS);
            }
        var hunter = ModEntities.TOWNSFOLK.get().create(level);
        hunter.setProfession(Profession.HUNTER);
        hunter.services.supplies.addItem(new ItemStack(Items.BREAD, 3));
        hunter.services.supplies.addItem(new ItemStack(Items.ARROW, 4));
        h.assertTrue(
                ServiceExpeditions.depart(level, village, hunter, null),
                "Could not save an expedition");
        village.expeditions.getFirst().putLong("due", Calendar.day(level));
        var loaded = Village.load(village.save());
        ServiceExpeditions.tick(level, loaded);
        h.assertTrue(
                loaded.expeditions.size() == 1 && level.getEntity(hunter.getUUID()) == null,
                "A blocked entrance consumed the expedition or restored its hunter inside a block");
        h.setBlock(new BlockPos(7, 2, 7), Blocks.AIR);
        ServiceExpeditions.tick(level, loaded);
        ServiceExpeditions.tick(level, loaded);
        var returned = (TownsfolkEntity) level.getEntity(hunter.getUUID());
        h.assertTrue(
                loaded.expeditions.isEmpty()
                        && returned != null
                        && returned.blockPosition().equals(gate)
                        && returned.services.cargo.countItem(Items.BEEF) >= 6,
                "The returning hunter or saved cargo was lost");
        returned.discard();
        h.succeed();
    }
}
