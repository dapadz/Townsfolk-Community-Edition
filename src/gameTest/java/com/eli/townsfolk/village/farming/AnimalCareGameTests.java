package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class AnimalCareGameTests {
    private static BlockState fixture(String id) {
        return BuiltInRegistries.BLOCK
                .getOptional(ResourceLocation.parse("farm_and_charm:" + id))
                .orElseThrow()
                .defaultBlockState();
    }

    public static Building pen(GameTestHelper h, BuildingType type, boolean roof) {
        for (int x = 0; x <= 12; x++)
            for (int z = 0; z <= 12; z++) {
                boolean inside = x >= 2 && x <= 10 && z >= 2 && z <= 10;
                boolean edge = inside && (x == 2 || x == 10 || z == 2 || z == 10);
                h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                h.setBlock(
                        new BlockPos(x, 2, z),
                        edge ? (roof ? Blocks.STONE : Blocks.SPRUCE_FENCE) : Blocks.AIR);
                h.setBlock(
                        new BlockPos(x, 3, z),
                        edge && roof && (x != 2 || z != 6) ? Blocks.STONE : Blocks.AIR);
                h.setBlock(new BlockPos(x, 4, z), inside && roof ? Blocks.STONE : Blocks.AIR);
            }
        var gate = new BlockPos(2, 2, 6);
        h.setBlock(
                gate,
                Blocks.SPRUCE_FENCE_GATE
                        .defaultBlockState()
                        .setValue(FenceGateBlock.FACING, Direction.WEST));
        var entry = h.absolutePos(gate);
        var bounds =
                BoundingBox.fromCorners(
                        h.absolutePos(new BlockPos(2, 1, 2)),
                        h.absolutePos(new BlockPos(10, 4, 10)));
        var farm = new Building(type, entry, entry, Direction.WEST, bounds, false);
        farm.mark(List.of(bounds), List.of(new Building.Entrance(entry, Direction.WEST)));
        return farm;
    }

    private static TownsfolkEntity worker(GameTestHelper h, Profession job) {
        var worker = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        var pos = h.absolutePos(new BlockPos(5, 2, 6));
        worker.setNoAi(true);
        worker.setProfession(job);
        worker.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        h.getLevel().addFreshEntity(worker);
        return worker;
    }

    /**
     * Use the installed block's placement hook, including its pump block entity and two-block-deep
     * groundwater.
     */
    private static BlockPos well(GameTestHelper h, TownsfolkEntity keeper, int x, int z) {
        var foot = new BlockPos(x, 3, z);
        h.setBlock(foot.below(2), Blocks.WATER);
        h.setBlock(foot.below(), Blocks.STONE);
        h.setBlock(foot.north().below(), Blocks.STONE);
        var block = fixture("timber_well");
        h.setBlock(foot, block);
        var absolute = h.absolutePos(foot);
        block.getBlock().setPlacedBy(h.getLevel(), absolute, block, keeper, ItemStack.EMPTY);
        h.assertTrue(
                h.getLevel().getBlockEntity(absolute.north().above()) != null, "Well has no pump");
        return absolute;
    }

    @GameTest(template = "service_test", batch = "pen_pump", timeoutTicks = 900)
    public static void keeperFetchesBucketPumpsAndReturnsToTrough(GameTestHelper h) {
        if (!AnimalCare.available()) {
            h.succeed();
            return;
        }
        var level = h.getLevel();
        level.setDayTime(2200);
        var farm = pen(h, BuildingType.PIGSTY, false);
        farm.buyAnimals = farm.breedAnimals = false;
        var keeper = worker(h, Profession.SWINEHERD);
        var foot = well(h, keeper, 8, 8);
        var store = new BlockPos(3, 2, 4);
        h.setBlock(store, Blocks.BARREL);
        h.setBlock(new BlockPos(4, 2, 9), fixture("feeding_trough"));
        h.setBlock(new BlockPos(8, 2, 3), fixture("water_trough"));
        BuildingScanner.refreshFully(level, farm);
        var barrel = StorageAccess.container(level, h.absolutePos(store));
        barrel.setItem(0, new ItemStack(Items.WATER_BUCKET));
        var hall = h.absolutePos(new BlockPos(0, 2, 0));
        var village = new Village(UUID.randomUUID(), "Water", hall);
        village.officialsSpawned = true;
        village.lastOfficialCheck = Integer.MAX_VALUE;
        village.lastSocialDay = Calendar.day(level);
        village.buildings.put(
                hall.asLong(),
                new Building(
                        BuildingType.TOWN_HALL,
                        hall,
                        hall,
                        Direction.WEST,
                        new BoundingBox(hall),
                        true));
        village.buildings.put(farm.framePos.asLong(), farm);
        VillageSavedData.get(level).villages.put(village.id, village);
        keeper.setVillageId(village.id);
        keeper.setOnGround(true);
        village.noteResident(keeper);
        village.residentsCache = List.of(keeper);
        village.farms.assignHire(keeper.getUUID(), farm.framePos.asLong());
        // A loose animal used to monopolise the whole shift before the first drink.
        var loose = h.spawnWithNoFreeWill(EntityType.PIG, 12, 2, 6);
        Husbandry.bind(level, farm, loose);
        keeper.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () -> {
                            h.assertTrue(
                                    AnimalCare.status(level, farm).water() == 3,
                                    "Keeper did not refill the trough twice after using the donated water: "
                                            + keeper.getWorkStatus().getString()
                                            + " "
                                            + keeper.blockPosition()
                                            + " "
                                            + AnimalCare.status(level, farm));
                            h.assertTrue(
                                    barrel.isEmpty()
                                            && keeper.inventory.countItem(Items.BUCKET)
                                                            + keeper.services.supplies.countItem(
                                                                    Items.BUCKET)
                                                    == 1,
                                    "Bucket was lost or duplicated");
                            h.assertTrue(
                                    level.getBlockState(foot.below(2)).is(Blocks.WATER)
                                            && AnimalCare.waterLevel(level.getBlockState(foot))
                                                    == 0,
                                    "Keeper drained groundwater or left phantom well water");
                        })
                .thenExecute(
                        () -> {
                            keeper.discard();
                            VillageSavedData.get(level).villages.remove(village.id);
                            h.succeed();
                        });
    }

    @GameTest(template = "service_test", batch = "pen_shared_water")
    public static void sharedPumpReplacesUnreachableWaterAndOfflineUsesOneBucket(GameTestHelper h) {
        if (!AnimalCare.available()) {
            h.succeed();
            return;
        }
        var farm = pen(h, BuildingType.COWSHED, false);
        var keeper = worker(h, Profession.CATTLE_KEEPER);
        var level = h.getLevel();
        var own = well(h, keeper, 4, 6);
        var shared = well(h, keeper, 1, 5);
        h.setBlock(new BlockPos(6, 2, 6), fixture("water_trough"));
        h.setBlock(new BlockPos(6, 2, 7), fixture("feeding_trough"));
        BuildingScanner.refreshFully(level, farm);
        keeper.inventory.setItem(0, new ItemStack(Items.BUCKET));
        var target = AnimalCare.findMaintenance(keeper, farm, List.of(), 0);
        h.assertTrue(own.equals(target), "Keeper did not select the local pump: " + target);
        for (var part : List.of(own, own.north(), own.north().above()))
            AnimalCare.unreachable(level, farm, part);
        target = AnimalCare.findMaintenance(keeper, farm, List.of(), 0);
        h.assertTrue(
                shared.equals(target) && !AnimalCare.maintain(keeper, farm, target),
                "Did not choose the shared pump, or operated it remotely: " + target);
        h.assertTrue(
                !PenWater.of(farm).needsHelp(level.getGameTime()),
                "A working supply route requested player help");
        keeper.inventory.clearContent();
        var chest = new SimpleContainer(2);
        h.assertFalse(
                AnimalCare.refillOffline(level, farm, keeper, List.of(chest)),
                "Refilled without a bucket");
        long now = level.getGameTime();
        var supply = PenWater.of(farm);
        h.assertFalse(
                supply.unavailable(now) || supply.needsHelp(now + 200),
                "One failed attempt requested help");
        h.assertTrue(supply.unavailable(now + 200), "Persistent shortage was not reported");
        chest.setItem(0, new ItemStack(Items.BUCKET));
        h.assertTrue(
                AnimalCare.refillOffline(level, farm, keeper, List.of(chest))
                        && !AnimalCare.refillOffline(level, farm, keeper, List.of(chest))
                        && !supply.needsHelp(now + 200)
                        && chest.isEmpty()
                        && keeper.services.supplies.countItem(Items.BUCKET) == 1
                        && AnimalCare.status(level, farm).water() == 1
                        && level.getBlockState(shared.below(2)).is(Blocks.WATER),
                "Missed shift did not conserve real water and bucket counts");
        keeper.discard();
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "pen_shore", skyAccess = true)
    public static void dryWellFallsBackToRenewableShoreAndRechecksSource(GameTestHelper h) {
        if (!AnimalCare.available()) {
            h.succeed();
            return;
        }
        var level = h.getLevel();
        var keeper = worker(h, Profession.SWINEHERD);
        var farm = pen(h, BuildingType.PIGSTY, false);
        var dry = well(h, keeper, 8, 7);
        level.setBlockAndUpdate(dry.below(2), Blocks.STONE.defaultBlockState());
        h.setBlock(new BlockPos(6, 2, 6), fixture("water_trough"));
        h.setBlock(new BlockPos(6, 2, 7), fixture("feeding_trough"));
        for (int x = 0; x < 2; x++) {
            h.setBlock(new BlockPos(x, 2, 5), Blocks.STONE);
            for (int z = 3; z < 5; z++) h.setBlock(new BlockPos(x, 2, z), Blocks.WATER);
        }
        BuildingScanner.refreshFully(level, farm);
        keeper.inventory.setItem(0, new ItemStack(Items.BUCKET));
        var target = AnimalCare.findMaintenance(keeper, farm, List.of(), 0);
        var expected = h.absolutePos(new BlockPos(1, 2, 4));
        h.assertTrue(
                expected.equals(target),
                "Did not skip dry well for nearby renewable water: " + target);
        var bank = expected.south().above();
        keeper.moveTo(bank.getX() + .5, bank.getY(), bank.getZ() + .5, 0, 0);
        level.setBlockAndUpdate(expected.north(), Blocks.STONE.defaultBlockState());
        h.assertFalse(
                AnimalCare.maintain(keeper, farm, expected),
                "Drained a source that stopped being renewable");
        h.assertTrue(
                level.getBlockState(expected).is(Blocks.WATER)
                        && keeper.services.supplies.countItem(Items.BUCKET) == 1,
                "Lost the empty bucket or the remaining water");
        var other = AnimalCare.findMaintenance(keeper, farm, List.of(), 0);
        h.assertTrue(
                expected.west().equals(other)
                        && AnimalCare.maintain(keeper, farm, other)
                        && keeper.services.supplies.countItem(Items.WATER_BUCKET) == 1,
                "Could not switch to a working bank");
        keeper.discard();
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "animal_care")
    public static void realFencesAndCoveredBarnNeedAUsableEntrance(GameTestHelper h) {
        for (boolean roof : new boolean[] {false, true}) {
            var farm = pen(h, BuildingType.COWSHED, roof);
            var level = h.getLevel();
            h.assertTrue(
                    AnimalCare.enclosed(level, farm), "Closed pen not recognised, roof=" + roof);
            if (roof) {
                farm.bounds =
                        BoundingBox.fromCorners(
                                h.absolutePos(new BlockPos(2, 1, 2)),
                                h.absolutePos(new BlockPos(10, 8, 10)));
                farm.mark(List.of(farm.bounds), List.of());
                h.assertTrue(
                        AnimalCare.enclosed(level, farm),
                        "A tall manual area checked only the roof");
            }
            h.setBlock(new BlockPos(1, 2, 6), Blocks.STONE);
            h.setBlock(new BlockPos(1, 3, 6), Blocks.STONE);
            h.assertFalse(AnimalCare.enclosed(level, farm), "Obstructed gate accepted");
            h.setBlock(new BlockPos(1, 2, 6), Blocks.AIR);
            h.setBlock(new BlockPos(1, 3, 6), Blocks.AIR);
            h.setBlock(new BlockPos(10, 2, 8), Blocks.AIR);
            h.assertFalse(
                    AnimalCare.enclosed(level, farm),
                    "Manual area or roof hid a hole in the fence");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "animal_care")
    public static void emblemOwnsOnlyConnectedYardAndRecoversAfterFenceRepairs(GameTestHelper h) {
        var level = h.getLevel();
        var manual = pen(h, BuildingType.COWSHED, false);
        for (int i = 7; i <= 9; i++) {
            h.setBlock(new BlockPos(7, 2, i), Blocks.SPRUCE_FENCE);
            h.setBlock(new BlockPos(i, 2, 7), Blocks.SPRUCE_FENCE);
        }
        var shelf = h.absolutePos(new BlockPos(4, 2, 4));
        var otherShelf = h.absolutePos(new BlockPos(9, 2, 9));
        level.setBlockAndUpdate(shelf, Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(otherShelf, Blocks.BARREL.defaultBlockState());
        var cow = h.spawnWithNoFreeWill(EntityType.COW, 4, 2, 5);
        var other = h.spawnWithNoFreeWill(EntityType.COW, 8, 2, 8);
        var frame = new ItemFrame(level, h.absolutePos(new BlockPos(1, 2, 5)), Direction.WEST);
        frame.setItem(new ItemStack(ModItems.EMBLEMS.get(BuildingType.COWSHED).get()), false);
        var farm = BuildingScanner.scan(level, frame);
        h.assertTrue(
                farm != null
                        && !farm.manual()
                        && farm.doorPos.equals(manual.doorPos)
                        && farm.doorFacing == Direction.WEST
                        && AnimalCare.enclosed(level, farm),
                "Emblem missed adjacent gate");
        h.assertTrue(
                farm.contains(otherShelf)
                        && !farm.ownsPointsAt(otherShelf)
                        && farm.containers.equals(List.of(shelf))
                        && Husbandry.herd(level, farm).equals(List.of(cow))
                        && !farm.herd.contains(other.getUUID()),
                "The emblem captured a neighbouring yard within its rectangular bounds");
        BuildingScanner.refreshFully(level, manual);
        h.assertTrue(
                manual.ownsPointsAt(otherShelf) && manual.containers.contains(otherShelf),
                "Manual area was trimmed");

        var old =
                new Building(
                        BuildingType.COWSHED,
                        frame.blockPosition(),
                        frame.blockPosition(),
                        Direction.WEST,
                        new BoundingBox(frame.blockPosition()).inflatedBy(16),
                        false);
        old.animalTypePending = true;
        old.containers.add(otherShelf);
        h.assertTrue(
                BuildingScanner.prepareAnimalZone(level, old)
                        && old.ownsPointsAt(shelf)
                        && !old.ownsPointsAt(otherShelf)
                        && old.containers.isEmpty(),
                "Legacy migration used the broad radius");
        old.animalTypePending = false;
        var loaded = Building.load(old.save());
        var gap = new BlockPos(10, 2, 3);
        h.setBlock(gap, Blocks.AIR);
        BuildingScanner.refreshFully(level, loaded);
        h.assertTrue(
                loaded.containers.isEmpty()
                        && !loaded.ownsPointsAt(shelf)
                        && Husbandry.herd(level, loaded).isEmpty(),
                "An open yard acquired a chest or an animal");
        h.setBlock(gap, Blocks.SPRUCE_FENCE);
        BuildingScanner.refreshFully(level, loaded);
        h.assertTrue(
                loaded.containers.equals(List.of(shelf))
                        && loaded.ownsPointsAt(cow.blockPosition())
                        && !loaded.ownsPointsAt(other.blockPosition()),
                "Repaired yard was not rediscovered");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "animal_care")
    public static void replenishRealWaterAndFeedOnlyAtTheTrough(GameTestHelper h)
            throws ReflectiveOperationException {
        var farm = pen(h, BuildingType.COWSHED, false);
        var level = h.getLevel();
        var cow = h.spawnWithNoFreeWill(EntityType.COW, 7, 2, 6);
        if (!AnimalCare.available()) {
            h.assertFalse(
                    AnimalCare.automatic(farm) || AnimalCare.fed(level, cow),
                    "Automatic feeding without Farm & Charm");
            AnimalCare.markFed(level, cow);
            h.assertTrue(
                    AnimalCare.equipped(level, farm) && AnimalCare.ready(level, farm, cow),
                    "Manual feeding not recognised");
            h.succeed();
            return;
        }
        var worker = worker(h, Profession.CATTLE_KEEPER);
        var food = new BlockPos(6, 2, 6);
        var water = new BlockPos(5, 2, 5);
        var source = new BlockPos(4, 2, 6);
        var distant = new BlockPos(9, 2, 9);
        h.setBlock(food, fixture("feeding_trough"));
        h.setBlock(distant, fixture("feeding_trough"));
        h.setBlock(water, fixture("water_trough"));
        h.setBlock(
                source,
                Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3));
        BuildingScanner.refreshFully(level, farm);
        h.assertTrue(AnimalCare.equipped(level, farm), "Missing troughs in surveyed farm");
        worker.inventory.setItem(0, new ItemStack(Items.BUCKET));
        worker.inventory.setItem(1, new ItemStack(ModItems.MIXED_FEED.get(), 2));
        h.assertFalse(
                AnimalCare.maintain(worker, farm, h.absolutePos(distant)),
                "Deposited feed remotely");
        var herd = Husbandry.herd(level, farm);
        for (BlockPos pos : List.of(source, water, food)) {
            var target = AnimalCare.findMaintenance(worker, farm, herd, 0);
            h.assertTrue(
                    h.absolutePos(pos).equals(target),
                    "Wrong maintenance target " + target + " expected " + h.absolutePos(pos));
            h.assertTrue(
                    AnimalCare.maintain(worker, farm, target),
                    "Could not operate " + level.getBlockState(target));
        }
        var status = AnimalCare.status(level, farm);
        h.assertTrue(
                status.feed() == 1
                        && status.water() == 1
                        && level.getBlockState(h.absolutePos(source)).is(Blocks.CAULDRON)
                        && worker.inventory.countItem(ModItems.MIXED_FEED.get()) == 1
                        && worker.services.supplies.countItem(Items.BUCKET) == 1,
                "Trough contents or bucket balance incorrect " + status);
        var feeder = level.getBlockEntity(h.absolutePos(food));
        feeder.getClass().getMethod("onAnimalFed", Animal.class).invoke(feeder, cow);
        h.assertTrue(
                AnimalCare.ready(level, farm, cow) && AnimalCare.status(level, farm).feed() == 0,
                "Native Farm & Charm saturation was not recognised");
        h.assertFalse(
                AnimalCare.maintain(worker, farm, h.absolutePos(food)),
                "Charged a second meal for the same cow");
        worker.discard();
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "animal_care")
    public static void oneFreePlaceNeedsOnlyTwoTroughMealsIncludingHungryParents(GameTestHelper h)
            throws ReflectiveOperationException {
        if (!AnimalCare.available()) {
            h.succeed();
            return;
        }
        var farm = pen(h, BuildingType.COWSHED, false);
        farm.animalLimit = 5;
        var level = h.getLevel();
        var worker = worker(h, Profession.CATTLE_KEEPER);
        var pos = new BlockPos(6, 2, 6);
        h.setBlock(pos, fixture("feeding_trough"));
        BuildingScanner.refreshFully(level, farm);
        worker.inventory.setItem(0, new ItemStack(ModItems.MIXED_FEED.get(), 4));
        var hungry = h.spawnWithNoFreeWill(EntityType.COW, 7, 2, 6);
        for (int i = 0; i < 3; i++)
            AnimalCare.markFed(level, h.spawnWithNoFreeWill(EntityType.COW, 4 + i, 2, 4));
        var target = h.absolutePos(pos);
        h.assertTrue(
                AnimalCare.maintain(worker, farm, target)
                        && AnimalCare.status(level, farm).feed() == 2,
                "Counted a daily ration twice when reserving a breeding pair");
        var feeder = level.getBlockEntity(target);
        hungry.setInLove(null);
        feeder.getClass().getMethod("onAnimalFed", Animal.class).invoke(feeder, hungry);
        h.assertFalse(
                AnimalCare.maintain(worker, farm, target),
                "An unmatched parent triggered a second purchase");
        h.assertTrue(
                worker.inventory.countItem(ModItems.MIXED_FEED.get()) == 2
                        && AnimalCare.status(level, farm).feed() == 1,
                "Feeding a parent did not consume exactly one meal");
        worker.discard();
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "animal_care")
    public static void sharedStableTroughNeedsFoodSuitableForLlamas(GameTestHelper h) {
        if (!AnimalCare.available()) {
            h.succeed();
            return;
        }
        var farm = pen(h, BuildingType.STABLE, false);
        var level = h.getLevel();
        var worker = worker(h, Profession.GROOM);
        var pos = new BlockPos(6, 2, 6);
        h.setBlock(pos, fixture("feeding_trough"));
        BuildingScanner.refreshFully(level, farm);
        h.spawnWithNoFreeWill(EntityType.LLAMA, 7, 2, 6);
        h.spawnWithNoFreeWill(EntityType.HORSE, 7, 2, 4);
        worker.inventory.setItem(0, new ItemStack(Items.APPLE, 2));
        worker.inventory.setItem(1, new ItemStack(Items.WHEAT, 2));
        h.assertTrue(
                AnimalCare.maintain(worker, farm, h.absolutePos(pos))
                        && AnimalCare.status(level, farm).feed() == 2
                        && worker.inventory.countItem(Items.APPLE) == 2
                        && worker.inventory.countItem(Items.WHEAT) == 0,
                "Mixed stable received unsuitable feed");
        worker.discard();
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "animal_care")
    public static void storedHenStillOccupiesAPlaceAndEggCanOnlyBeTakenOnce(GameTestHelper h)
            throws ReflectiveOperationException {
        if (!AnimalCare.available()) {
            h.succeed();
            return;
        }
        var farm = pen(h, BuildingType.CHICKEN_COOP, false);
        var level = h.getLevel();
        var worker = worker(h, Profession.POULTRY_KEEPER);
        var pos = new BlockPos(6, 2, 6);
        h.setBlock(pos, fixture("chicken_coop"));
        BuildingScanner.refreshFully(level, farm);
        var coop = level.getBlockEntity(h.absolutePos(pos));
        var hen = h.spawnWithNoFreeWill(EntityType.CHICKEN, 7, 2, 6);
        h.assertTrue(Husbandry.count(level, farm) == 1, "Hen not in initial herd");
        coop.getClass().getMethod("addChicken", Chicken.class).invoke(coop, hen);
        h.assertTrue(
                AnimalCare.housedAdults(level, farm) == 1
                        && Husbandry.count(level, farm) == 1
                        && AnimalCare.status(level, farm).eggs() == 1,
                "Stored hen disappeared or was counted twice");
        h.assertTrue(
                AnimalCare.maintain(worker, farm, h.absolutePos(pos))
                        && !AnimalCare.maintain(worker, farm, h.absolutePos(pos))
                        && worker.inventory.countItem(Items.EGG) == 1,
                "Coop created duplicate eggs or lost the original");
        worker.discard();
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "animal_care")
    public static void birthLimitAppliesOnlyToManagedAnimals(GameTestHelper h) {
        var level = h.getLevel();
        var farm = pen(h, BuildingType.COWSHED, false);
        var village = new Village(UUID.randomUUID(), "Cattle", farm.framePos);
        village.buildings.put(farm.framePos.asLong(), farm);
        VillageSavedData.get(level).villages.put(village.id, village);
        try {
            var a = h.spawnWithNoFreeWill(EntityType.COW, 4, 2, 4);
            var b = h.spawnWithNoFreeWill(EntityType.COW, 5, 2, 4);
            farm.animalLimit = 2;
            farm.breedAnimals = true;
            h.assertTrue(Husbandry.count(level, farm) == 2, "Unregistered parents");
            a.spawnChildFromBreeding(level, b);
            h.assertTrue(
                    Husbandry.count(level, farm) == 2,
                    "A trough or vanilla birth exceeded the pen limit");
            var strayA = h.spawnWithNoFreeWill(EntityType.COW, 1, 2, 4);
            var strayB = h.spawnWithNoFreeWill(EntityType.COW, 1, 2, 5);
            strayA.spawnChildFromBreeding(level, strayB);
            h.assertTrue(
                    !level.getEntitiesOfClass(
                                    Animal.class,
                                    strayA.getBoundingBox().inflate(1.5),
                                    Animal::isBaby)
                            .isEmpty(),
                    "Birth outside the managed area was suppressed");
        } finally {
            VillageSavedData.get(level).villages.remove(village.id);
        }
        h.succeed();
    }
}
