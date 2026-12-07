package com.eli.townsfolk.gametest;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class HomeSleepGameTests {
    private static final String TEMPLATE = "service_test";

    @GameTest(template = TEMPLATE, batch = "home_entrance", timeoutTicks = 600)
    public static void residentWalksThroughTheOtherDoorToTheirBedAndWakes(GameTestHelper h) {
        Scene scene = new Scene(h);
        Building home = scene.house(BuildingType.HOUSE_MEDIUM);
        TownsfolkEntity resident = scene.resident(Profession.UNEMPLOYED, 2, 4);
        BlockPos bed = scene.assign(resident, home);
        scene.wallAtDoor(4);
        scene.night(resident);

        h.startSequence()
                .thenWaitUntil(() -> scene.assertAsleepAt(resident, bed))
                .thenExecute(() -> scene.level.setDayTime(0))
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        !resident.isSleeping()
                                                && !scene.level
                                                        .getBlockState(bed)
                                                        .getValue(BedBlock.OCCUPIED),
                                        "The resident or their bed did not wake at dawn"))
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    scene.village.homeOf(resident.getUUID()) == home
                                            && bed.equals(resident.getHomeBed()),
                                    "Sleeping changed the permanent home");
                            scene.cleanUp();
                        })
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "home_blocked", timeoutTicks = 800)
    public static void residentWaitsForTheirOwnDoorWithAnotherHomeAvailable(GameTestHelper h) {
        Scene scene = new Scene(h);
        Building home = scene.house(BuildingType.HOUSE_MEDIUM);
        TownsfolkEntity resident = scene.resident(Profession.UNEMPLOYED, 2, 4);
        BlockPos bed = scene.assign(resident, home);
        BlockPos otherBed = scene.bed(3, 10);
        Building other =
                scene.register(
                        BuildingType.HOUSE_SMALL,
                        scene.at(2, 3, 10),
                        BoundingBox.fromCorners(scene.at(1, 1, 9), scene.at(4, 4, 12)),
                        false);
        other.beds.add(otherBed);
        TownsfolkEntity neighbour = scene.resident(Profession.UNEMPLOYED, 2, 11);
        h.assertTrue(
                otherBed.equals(scene.village.claimBed(neighbour)),
                "The neighbour's bed was not assigned");
        scene.wallAtDoor(4);
        scene.wallAtDoor(8);
        scene.night(resident);

        h.startSequence()
                .thenExecuteFor(
                        230,
                        () -> {
                            h.assertTrue(
                                    !resident.isSleeping(),
                                    "The blocked resident slept outside their home");
                            h.assertTrue(
                                    bed.equals(resident.getHomeBed())
                                            && scene.village.homeOf(resident.getUUID()) == home,
                                    "A blocked door caused eviction or reassignment");
                            h.assertTrue(
                                    neighbour
                                            .getUUID()
                                            .equals(scene.village.bedOwners.get(otherBed.asLong())),
                                    "Another resident's reservation was disturbed");
                        })
                .thenExecute(() -> scene.door(8))
                .thenWaitUntil(() -> scene.assertAsleepAt(resident, bed))
                .thenExecute(scene::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "home_reach", timeoutTicks = 300)
    public static void residentCompletesLastStepAfterVanillaPathFinishes(GameTestHelper h) {
        Scene scene = new Scene(h);
        Building home = scene.house(BuildingType.HOUSE_MEDIUM);
        TownsfolkEntity resident = scene.resident(Profession.UNEMPLOYED, 8, 6);
        BlockPos bed = scene.assign(resident, home);
        BlockPos startingTile = scene.at(8, 2, 6);
        resident.moveTo(
                startingTile.getX() + 0.1, startingTile.getY(), startingTile.getZ() + 0.5, 0, 0);
        h.assertTrue(
                !NavigationTargets.atInteraction(resident, bed, home, 2.2),
                "Test resident is already within reach");
        scene.night(resident);
        h.startSequence()
                .thenWaitUntil(() -> scene.assertAsleepAt(resident, bed))
                .thenExecute(scene::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "home_occupied", timeoutTicks = 700)
    public static void residentLetsAnOccupantWakeAndKeepsTheirOwnBed(GameTestHelper h) {
        Scene scene = new Scene(h);
        Building home = scene.house(BuildingType.HOUSE_MEDIUM);
        TownsfolkEntity resident = scene.resident(Profession.UNEMPLOYED, 9, 6);
        BlockPos bed = scene.assign(resident, home);
        home.beds.add(scene.bed(10, 8));
        TownsfolkEntity occupant = scene.resident(Profession.VISITOR, 8, 8);
        occupant.startSleeping(bed);
        scene.night(resident);

        h.startSequence()
                .thenExecuteFor(
                        260,
                        () -> {
                            h.assertTrue(
                                    !resident.isSleeping()
                                            && occupant.getSleepingPos()
                                                    .filter(bed::equals)
                                                    .isPresent(),
                                    "A resident displaced a sleeper or took a spare bed");
                            h.assertTrue(
                                    resident.getUUID()
                                            .equals(scene.village.bedOwners.get(bed.asLong())),
                                    "Occupancy changed the assigned bed owner");
                        })
                .thenExecute(
                        () -> {
                            occupant.stopSleeping();
                            occupant.discard();
                        })
                .thenWaitUntil(() -> scene.assertAsleepAt(resident, bed))
                .thenExecute(scene::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "home_unassigned", timeoutTicks = 650)
    public static void nightDoesNotEnrollAHomelessResident(GameTestHelper h) {
        Scene scene = new Scene(h);
        Building home = scene.house(BuildingType.HOUSE_SMALL);
        TownsfolkEntity resident = scene.resident(Profession.UNEMPLOYED, 2, 5);
        resident.goalSelector.removeAllGoals(goal -> goal instanceof WaterAvoidingRandomStrollGoal);
        scene.night(resident);

        h.startSequence()
                .thenExecuteFor(
                        230,
                        () -> {
                            h.assertTrue(
                                    resident.getHomeBed() == null
                                            && !resident.isSleeping()
                                            && scene.village.bedOwners.isEmpty(),
                                    "The sleep task assigned a home at night");
                        })
                .thenExecute(() -> scene.level.setDayTime(0))
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        scene.village.homeOf(resident.getUUID()) == home
                                                && resident.getHomeBed() != null,
                                        "The daytime housing process did not assign the available home"))
                .thenExecute(scene::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "home_guard_meal", timeoutTicks = 800)
    public static void hungryGuardEatsBeforeSleepingInTheirOwnBarracks(GameTestHelper h) {
        Scene scene = new Scene(h);
        Building barracks = scene.house(BuildingType.BARRACKS);
        TownsfolkEntity guard = scene.resident(Profession.GUARD, 2, 4);
        BlockPos bed = scene.assign(guard, barracks);
        scene.hunger(guard, 5);
        guard.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        guard.inventory.addItem(new ItemStack(Items.BREAD));
        scene.night(guard);

        h.startSequence()
                .thenWaitUntil(() -> scene.assertAsleepAt(guard, bed))
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    guard.getHunger() >= 12
                                            && guard.inventory.countItem(Items.BREAD) == 0,
                                    "Sleep beat a critical carried meal");
                            h.assertTrue(
                                    guard.getMainHandItem().is(Items.IRON_SWORD),
                                    "Meal cleanup removed the guard's weapon");
                            scene.cleanUp();
                        })
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "home_shared_door", timeoutTicks = 1100)
    public static void residentsThroughOneDoorEachSleepInTheirOwnBed(GameTestHelper h) {
        Scene scene = new Scene(h);
        Building home = scene.house(BuildingType.HOUSE_LARGE);
        for (int x : List.of(8, 10))
            for (int z : List.of(3, 6, 8)) {
                if (x != 10 || z != 6) {
                    home.beds.add(scene.bed(x, z));
                }
            }
        scene.wallAtDoor(8);
        List<TownsfolkEntity> people = new ArrayList<>();
        for (int z = 3; z <= 8; z++) {
            TownsfolkEntity resident = scene.resident(Profession.UNEMPLOYED, 2, z);
            scene.assign(resident, home);
            people.add(resident);
        }
        people.forEach(scene::night);
        h.startSequence()
                .thenWaitUntil(
                        () -> {
                            for (TownsfolkEntity resident : people) {
                                scene.assertAsleepAt(
                                        resident, scene.village.bedOf(resident.getUUID()));
                            }
                        })
                .thenExecute(scene::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "meal_access", timeoutTicks = 600)
    public static void hungryResidentChoosesAccessibleFoodWhenWarehouseIsSealed(GameTestHelper h) {
        Scene scene = new Scene(h);
        BlockPos warehouseChest = scene.at(3, 2, 4);
        Building warehouse =
                scene.register(
                        BuildingType.STORAGE,
                        scene.at(2, 3, 4),
                        new BoundingBox(warehouseChest),
                        false);
        scene.food(warehouse, warehouseChest, new ItemStack(Items.BREAD, 8));
        for (int x = 2; x <= 4; x++)
            for (int z = 3; z <= 5; z++)
                for (int y = 2; y <= 4; y++) {
                    if (x != 3 || y != 2 || z != 4) {
                        h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                    }
                }
        BlockPos shopChest = scene.at(8, 2, 8);
        Building shop =
                scene.register(
                        BuildingType.GENERAL_STORE,
                        scene.at(8, 3, 8),
                        BoundingBox.fromCorners(scene.at(8, 1, 7), scene.at(11, 4, 10)),
                        false);
        ItemStack forSale = new ItemStack(Items.BAKED_POTATO, 4);
        ModComponents.mark(forSale);
        scene.food(shop, shopChest, forSale);
        TownsfolkEntity seller = scene.resident(Profession.SHOPKEEPER, 9, 8);
        scene.village.farms.assignHire(seller.getUUID(), shop.framePos.asLong());
        scene.village.shopOwners.put(shop.framePos, seller.getUUID());
        TownsfolkEntity resident = scene.resident(Profession.UNEMPLOYED, 3, 8);
        resident.credit(100);
        scene.village.residentsCache = List.of(seller, resident);
        scene.hunger(resident, 5);
        scene.night(resident);

        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        resident.getNavigation().isInProgress(),
                                        "The resident did not set off for the shop"))
                .thenExecute(() -> resident.getNavigation().stop())
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        resident.getHunger() >= 12,
                                        "Resident did not reach the shop and eat at "
                                                + resident.blockPosition()
                                                + " coins "
                                                + resident.getPurse()
                                                + " hunger "
                                                + resident.getHunger()
                                                + " owner "
                                                + Shops.isKeeperOf(scene.village, shop, seller)
                                                + " status "
                                                + resident.getWorkStatus().getString()))
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    StorageAccess.container(scene.level, shopChest)
                                                            .countItem(Items.BAKED_POTATO)
                                                    == 1
                                            && resident.inventory.countItem(Items.BAKED_POTATO)
                                                    == 2,
                                    "The accessible shop should sell three meals, one eaten and two carried");
                            h.assertTrue(
                                    StorageAccess.container(scene.level, warehouseChest)
                                                    .getItem(0)
                                                    .getCount()
                                            == 8,
                                    "A meal was taken through the warehouse walls");
                            scene.cleanUp();
                        })
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "home_identity")
    public static void routeProbeAndSaveKeepTheOriginalHome(GameTestHelper h) {
        Scene scene = new Scene(h);
        Building home = scene.house(BuildingType.HOUSE_MEDIUM);
        TownsfolkEntity resident = scene.resident(Profession.UNEMPLOYED, 9, 4);
        BlockPos bed = scene.assign(resident, home);
        var navigation = resident.getNavigation();
        BlockPos otherDestination = scene.at(8, 2, 8);
        var route = navigation.createPath(otherDestination, 0);
        h.assertTrue(
                route != null && navigation.moveTo(route, 0.6), "Could not start the first route");
        h.assertTrue(
                NavigationTargets.interactionPath(resident, bed, home, 2.2) != null
                        && NavigationTargets.reachable(resident, bed, null),
                "Could not probe the bed");
        h.assertTrue(
                navigation.getPath() == route && otherDestination.equals(navigation.getTargetPos()),
                "A query changed the destination of a running route");

        CompoundTag legacy = scene.village.save();
        legacy.getList("beds", 10).getCompound(0).remove("home");
        Village migrated = Village.load(legacy);
        h.assertTrue(
                migrated.homeForBed(resident.getUUID(), bed).framePos.equals(home.framePos),
                "A pre-existing save lost its home");

        Building overlap =
                scene.register(BuildingType.HOUSE_SMALL, scene.at(4, 3, 3), home.bounds, true);
        overlap.beds.add(bed);
        home.beds.remove(bed);
        scene.village.validateBeds(
                scene.level, java.util.Set.of(resident.getUUID()), Calendar.day(scene.level));
        Village restored = Village.load(scene.village.save());
        h.assertTrue(
                restored.homeForBed(resident.getUUID(), bed).framePos.equals(home.framePos),
                "An overlapping building changed the home after a save and reload");
        scene.cleanUp();
        h.succeed();
    }

    private static final class Scene {
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final Village village;
        private final List<Entity> entities = new ArrayList<>();

        private Scene(GameTestHelper helper) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.level.setDayTime(0);
            for (int x = 0; x <= 12; x++)
                for (int z = 0; z <= 12; z++)
                    for (int y = 1; y <= 5; y++) {
                        helper.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
                    }
            BlockPos townHall = this.at(0, 3, 6);
            this.village = new Village(UUID.randomUUID(), "Home sleep test", townHall);
            this.village.officialsSpawned = true;
            this.village.lastOfficialCheck = Integer.MAX_VALUE;
            this.village.lastSocialDay = Calendar.day(this.level);
            this.register(BuildingType.TOWN_HALL, townHall, new BoundingBox(townHall), false);
            VillageSavedData.get(this.level).villages.put(this.village.id, this.village);
        }

        private BlockPos at(int x, int y, int z) {
            return this.helper.absolutePos(new BlockPos(x, y, z));
        }

        private Building house(BuildingType type) {
            for (int x = 6; x <= 12; x++)
                for (int z = 2; z <= 10; z++)
                    for (int y = 2; y <= 5; y++) {
                        if (x == 6 || x == 12 || z == 2 || z == 10 || y == 5) {
                            this.helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                        }
                    }
            this.door(4);
            this.door(8);
            BlockPos bed = this.bed(10, 6);
            ItemFrame frame = this.emblem(type, this.at(5, 4, 4));
            Building house = BuildingScanner.scan(this.level, frame);
            this.helper.assertTrue(
                    house != null && house.enclosed && house.beds.contains(bed),
                    "Could not register the test home");
            this.village.buildings.put(house.framePos.asLong(), house);
            this.village.invalidateCaches();
            return house;
        }

        private Building register(
                BuildingType type, BlockPos frame, BoundingBox bounds, boolean enclosed) {
            this.emblem(type, frame);
            var building = new Building(type, frame, frame, Direction.WEST, bounds, enclosed);
            this.village.buildings.put(frame.asLong(), building);
            this.village.invalidateCaches();
            return building;
        }

        private ItemFrame emblem(BuildingType type, BlockPos position) {
            var frame = new ItemFrame(this.level, position, Direction.WEST);
            frame.setItem(ModItems.EMBLEMS.get(type).toStack());
            CompoundTag tag = new CompoundTag();
            frame.addAdditionalSaveData(tag);
            tag.putBoolean("Fixed", true);
            frame.readAdditionalSaveData(tag);
            this.level.addFreshEntity(frame);
            this.entities.add(frame);
            return frame;
        }

        private void door(int z) {
            var door =
                    Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.WEST);
            this.helper.setBlock(new BlockPos(6, 2, z), door);
            this.helper.setBlock(
                    new BlockPos(6, 3, z), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        }

        private void wallAtDoor(int z) {
            this.helper.setBlock(new BlockPos(6, 2, z), Blocks.STONE);
            this.helper.setBlock(new BlockPos(6, 3, z), Blocks.STONE);
        }

        private BlockPos bed(int x, int z) {
            var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
            this.helper.setBlock(
                    new BlockPos(x, 2, z + 1), bed.setValue(BedBlock.PART, BedPart.FOOT));
            this.helper.setBlock(new BlockPos(x, 2, z), bed.setValue(BedBlock.PART, BedPart.HEAD));
            return this.at(x, 2, z);
        }

        private TownsfolkEntity resident(Profession profession, int x, int z) {
            TownsfolkEntity resident = ModEntities.TOWNSFOLK.get().create(this.level);
            BlockPos position = this.at(x, 2, z);
            resident.moveTo(position.getX() + 0.5, position.getY(), position.getZ() + 0.5, 0, 0);
            resident.setOnGround(true);
            resident.setNoAi(true);
            resident.setVillageId(this.village.id);
            resident.setProfession(profession);
            this.level.addFreshEntity(resident);
            this.entities.add(resident);
            return resident;
        }

        private BlockPos assign(TownsfolkEntity resident, Building home) {
            BlockPos bed = this.village.claimBed(resident);
            this.helper.assertTrue(
                    bed != null && this.village.homeOf(resident.getUUID()) == home,
                    "Could not assign the test home");
            resident.setHomeBed(bed);
            return bed;
        }

        private void hunger(TownsfolkEntity resident, int hunger) {
            CompoundTag tag = new CompoundTag();
            resident.addAdditionalSaveData(tag);
            tag.putInt("Hunger", hunger);
            resident.readAdditionalSaveData(tag);
        }

        private void food(Building building, BlockPos position, ItemStack stack) {
            this.level.setBlock(position, Blocks.BARREL.defaultBlockState(), 3);
            building.containers.add(position);
            StorageAccess.container(this.level, position).setItem(0, stack);
            this.village.invalidateCaches();
        }

        private void night(TownsfolkEntity resident) {
            this.level.setDayTime(13000);
            resident.setNoAi(false);
        }

        private void assertAsleepAt(TownsfolkEntity resident, BlockPos bed) {
            this.helper.assertTrue(
                    resident.getSleepingPos().filter(bed::equals).isPresent(),
                    "Resident did not reach their bed. Position="
                            + resident.blockPosition()
                            + " status="
                            + resident.getWorkStatus().getString());
        }

        private void cleanUp() {
            this.entities.forEach(Entity::discard);
            VillageSavedData.get(this.level).villages.remove(this.village.id);
        }
    }
}
