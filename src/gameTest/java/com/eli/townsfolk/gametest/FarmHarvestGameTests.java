package com.eli.townsfolk.gametest;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.farming.FarmerWorkGoal;
import com.eli.townsfolk.entity.ai.farming.HarvestJobGoal;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.farming.FarmPlots;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class FarmHarvestGameTests {
    private static CropBlock variety(int x, int z) {
        return (CropBlock)
                switch ((x + z) % 4) {
                    case 0 -> Blocks.CARROTS;
                    case 1 -> Blocks.WHEAT;
                    case 2 -> Blocks.POTATOES;
                    default -> Blocks.BEETROOTS;
                };
    }

    private static TownsfolkEntity spawn(
            GameTestHelper h, Village village, Profession job, BlockPos start) {
        TownsfolkEntity resident = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        resident.moveTo(start.getX() + .5, start.getY(), start.getZ() + .5, 0, 0);
        resident.setProfession(job);
        resident.setVillageId(village.id);
        resident.setOnGround(true);
        h.getLevel().addFreshEntity(resident);
        village.noteResident(resident);
        return resident;
    }

    @GameTest(template = "service_test", batch = "harvest_stems")
    public static void attachedFruitLeavesStemsDecorationsAndFieldMarginsIntact(GameTestHelper h) {
        var level = h.getLevel();
        level.setDayTime(2200);
        var origin = h.absolutePos(new BlockPos(0, 2, 0));
        var village = new Village(UUID.randomUUID(), "Fruit", origin);
        VillageSavedData.get(level).villages.put(village.id, village);
        for (int x = 1; x <= 14; x++)
            for (int z = 1; z <= 13; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);

        var pumpkin = new BlockPos(5, 2, 5);
        var melon = new BlockPos(7, 2, 6);
        var decoration = new BlockPos(4, 2, 4);
        var outside = new BlockPos(13, 2, 4);
        var fieldEdge = new BlockPos(9, 1, 10);
        var attached =
                Blocks.ATTACHED_PUMPKIN_STEM
                        .defaultBlockState()
                        .setValue(AttachedStemBlock.FACING, Direction.EAST);
        for (var fruit : List.of(pumpkin, melon, outside)) {
            h.setBlock(fruit.below(), Blocks.DIRT);
            h.setBlock(fruit.west().below(), Blocks.FARMLAND);
            h.setBlock(fruit, fruit.equals(melon) ? Blocks.MELON : Blocks.PUMPKIN);
            h.setBlock(
                    fruit.west(),
                    fruit.equals(melon)
                            ? Blocks.ATTACHED_MELON_STEM
                                    .defaultBlockState()
                                    .setValue(AttachedStemBlock.FACING, Direction.EAST)
                            : attached);
        }
        h.setBlock(decoration.below(), Blocks.DIRT);
        h.setBlock(decoration, Blocks.PUMPKIN);
        // The pumpkin occupies an otherwise perfect hole. The grass border only has a row to its
        // north.
        for (var bed :
                List.of(
                        pumpkin.north(),
                        pumpkin.east(),
                        pumpkin.south(),
                        fieldEdge.above().north(),
                        fieldEdge.above().north().east(),
                        fieldEdge.above().north().west())) {
            h.setBlock(bed.below(), Blocks.FARMLAND);
            h.setBlock(bed, Blocks.WHEAT);
        }
        h.setBlock(fieldEdge, Blocks.GRASS_BLOCK);
        var area = BoundingBox.fromCorners(origin.offset(2, -1, 2), origin.offset(12, 2, 12));
        var farm =
                BuildingZones.register(
                                level,
                                village,
                                BuildingType.FARM,
                                null,
                                List.of(area),
                                List.of(
                                        new Building.Entrance(
                                                origin.offset(2, 0, 6), Direction.WEST)))
                        .building();
        h.assertTrue(farm != null, "Could not register the pumpkin field");
        var farmer = spawn(h, village, Profession.FARMER, origin.offset(5, 0, 6));
        village.residentsCache = List.of(farmer);
        village.farms.assignHire(farmer.getUUID(), farm.framePos.asLong());
        class Field extends FarmerWorkGoal {
            Field() {
                super(farmer);
                workplace = farm;
            }

            BlockPos choose() {
                return findTarget();
            }

            void reap(BlockPos pos) {
                performAction(pos);
            }

            boolean unsupported() {
                return idleReason()
                        .equals(com.eli.townsfolk.text.Text.t("village.work.farm_unsupported"));
            }
        }
        var goal = new Field();
        var first = h.absolutePos(pumpkin);
        var second = h.absolutePos(melon);
        h.assertTrue(first.equals(goal.choose()), "The attached pumpkin was not selected first");
        h.setBlock(pumpkin.west(), Blocks.PUMPKIN_STEM);
        goal.reap(first);
        h.assertTrue(
                level.getBlockState(first).is(Blocks.PUMPKIN) && farmer.inventoryEmpty(),
                "The farmer collected a pumpkin after its stem was detached");
        h.setBlock(pumpkin.west(), attached);
        h.assertTrue(first.equals(goal.choose()), "The attached pumpkin was not reconsidered");
        goal.reap(first);
        h.assertTrue(second.equals(goal.choose()), "The attached melon was not selected");
        goal.reap(second);
        h.assertTrue(
                level.getBlockState(first).isAir()
                        && level.getBlockState(second).isAir()
                        && farmer.inventory.countItem(Items.PUMPKIN) == 1
                        && farmer.inventory.countItem(Items.MELON_SLICE) > 0,
                "Harvest did not deliver the two fruits");
        h.assertTrue(
                level.getBlockState(first.west()).is(Blocks.PUMPKIN_STEM)
                        && level.getBlockState(second.west()).is(Blocks.MELON_STEM)
                        && level.getBlockState(first.west()).getValue(StemBlock.AGE)
                                == StemBlock.MAX_AGE
                        && level.getBlockState(second.west()).getValue(StemBlock.AGE)
                                == StemBlock.MAX_AGE,
                "Fruit collection destroyed or reset a mature stem");
        h.assertTrue(
                goal.choose() == null
                        && level.getBlockState(h.absolutePos(decoration)).is(Blocks.PUMPKIN)
                        && level.getBlockState(h.absolutePos(outside)).is(Blocks.PUMPKIN)
                        && level.getBlockState(first.below()).is(Blocks.DIRT)
                        && level.getBlockState(h.absolutePos(fieldEdge)).is(Blocks.GRASS_BLOCK),
                "A decoration, a neighbour's fruit, a stem's growing space or the grass margin was targeted");
        // A genuine gap inside a row should still be repaired.
        var gap = new BlockPos(9, 1, 4);
        for (var side : Direction.Plane.HORIZONTAL) {
            h.setBlock(gap.relative(side), Blocks.FARMLAND);
            h.setBlock(gap.relative(side).above(), Blocks.WHEAT);
            farm.rememberFarmBed(h.absolutePos(gap.relative(side)));
        }
        h.setBlock(gap, Blocks.DIRT);
        var repair = new Field();
        h.assertTrue(
                h.absolutePos(gap).equals(repair.choose()),
                "Interior damage was mistaken for a field edge");
        repair.reap(h.absolutePos(gap));
        h.assertTrue(
                level.getBlockState(h.absolutePos(gap)).is(Blocks.FARMLAND),
                "The trampled patch was not repaired");
        for (BlockPos bed : farm.farmBeds(level))
            level.setBlock(bed.above(), Blocks.OAK_FENCE_GATE.defaultBlockState(), 3);
        h.assertTrue(
                repair.choose() == null && repair.unsupported(),
                "Existing beds with unsupported plants were reported as missing");
        farmer.discard();
        VillageSavedData.get(level).villages.remove(village.id);
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "harvest_helper")
    public static void fullBagPlantsAndOwnFarmRespectsSeedReservations(GameTestHelper h) {
        var level = h.getLevel();
        level.setDayTime(2200);
        var origin = h.absolutePos(new BlockPos(0, 2, 0));
        var village = new Village(UUID.randomUUID(), "Seed reserve", origin);
        VillageSavedData.get(level).villages.put(village.id, village);
        for (int x = 3; x <= 10; x++)
            for (int z = 3; z <= 9; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        h.setBlock(new BlockPos(7, 1, 6), Blocks.FARMLAND);
        h.setBlock(new BlockPos(6, 2, 5), Blocks.BARREL);
        var chest = origin.offset(6, 0, 5);
        var plot = origin.offset(7, 0, 6);
        var area = BoundingBox.fromCorners(origin.offset(3, -1, 3), origin.offset(10, 2, 9));
        var farm =
                BuildingZones.register(
                                level,
                                village,
                                BuildingType.FARM,
                                null,
                                List.of(area),
                                List.of(
                                        new Building.Entrance(
                                                origin.offset(3, 0, 6), Direction.WEST)))
                        .building();
        h.assertTrue(farm != null, "Could not register the seed farm");
        var farmer = spawn(h, village, Profession.FARMER, origin.offset(6, 0, 6));
        var buyer = spawn(h, village, Profession.UNEMPLOYED, origin.offset(7, 0, 5));
        village.residentsCache = List.of(farmer, buyer);
        village.farms.assignHire(farmer.getUUID(), farm.framePos.asLong());
        buyer.credit(10000);
        for (int i = 0; i < 8; i++)
            farmer.inventory.setItem(i, new ItemStack(Items.WHEAT_SEEDS, i == 0 ? 1 : 8));
        class Field extends FarmerWorkGoal {
            Field() {
                super(farmer);
                workplace = farm;
            }

            void sow() {
                h.assertTrue(
                        plot.equals(findTarget()) && !needDeposit(),
                        "A full seed bag prevented planting");
                performAction(plot);
            }
        }
        new Field().sow();
        h.assertTrue(
                level.getBlockState(plot).is(Blocks.WHEAT)
                        && farmer.stockShop(farm)
                        && Shops.count(level, farm, s -> s.is(Items.WHEAT_SEEDS)) == 48
                        && farmer.inventory.countItem(Items.WHEAT_SEEDS) == 8,
                "Inventory did not keep one seed reserve and stock the surplus");
        // Simulate spending the remaining eight on the field. Another buyer reserves all but two.
        farmer.takeFromInventory(s -> s.is(Items.WHEAT_SEEDS), 8);
        var quote =
                village.economy.quote(
                        buyer, chest, farm, s -> s.is(Items.WHEAT_SEEDS), 46, buyer.inventory);
        h.assertTrue(
                quote != null && quote.quantity() == 46,
                "The farm's seed surplus was unavailable to customers");
        FetchSupplyGoal.request(farmer, FarmPlots::seed, 8, false);
        var fetch = new FetchSupplyGoal(farmer);
        h.assertTrue(fetch.canUse(), "Farmer ignored unreserved seed on the farm's shelf");
        fetch.start();
        fetch.tick();
        fetch.stop();
        h.assertTrue(
                farmer.inventory.countItem(Items.WHEAT_SEEDS) == 2
                        && farmer.getPurse() == 0
                        && village.economy.complete(buyer, quote, 2.5).getCount() == 46
                        && farmer.getPurse() > 0,
                "Recovery of local seed charged the farmer or consumed a customer's reserved stock");
        farmer.discard();
        buyer.discard();
        VillageSavedData.get(level).villages.remove(village.id);
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "harvest_helper")
    public static void helperPicksNearestFreeCropAndIsPaidOnlyAfterHarvest(GameTestHelper h) {
        var level = h.getLevel();
        level.setDayTime(2200);
        var origin = h.absolutePos(new BlockPos(0, 2, 0));
        var village = new Village(UUID.randomUUID(), "Harvest helpers", origin);
        VillageSavedData.get(level).villages.put(village.id, village);
        for (int x = 1; x <= 14; x++)
            for (int z = 2; z <= 9; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        var carrots = (CropBlock) Blocks.CARROTS;
        var ripe = carrots.getStateForAge(carrots.getMaxAge());
        for (int x : new int[] {3, 4, 5, 11, 12}) {
            h.setBlock(new BlockPos(x, 1, 7), Blocks.FARMLAND);
            h.setBlock(new BlockPos(x, 2, 7), ripe);
        }
        h.setBlock(new BlockPos(10, 2, 4), Blocks.BARREL);
        var area = BoundingBox.fromCorners(origin.offset(2, -1, 3), origin.offset(14, 2, 9));
        var farm =
                BuildingZones.register(
                                level,
                                village,
                                BuildingType.FARM,
                                null,
                                List.of(area),
                                List.of(
                                        new Building.Entrance(
                                                origin.offset(2, 0, 6), Direction.WEST)))
                        .building();
        h.assertTrue(farm != null, "Could not register the helper's farm");
        var farmer = spawn(h, village, Profession.FARMER, origin.offset(13, 0, 6));
        var helper = spawn(h, village, Profession.UNEMPLOYED, origin.offset(11, 0, 6));
        village.residentsCache = List.of(farmer, helper);
        village.farms.assignHire(farmer.getUUID(), farm.framePos.asLong());
        farmer.credit(200);
        var reserved = origin.offset(11, 0, 7);
        var available = origin.offset(12, 0, 7);
        village.farms.claim(reserved, farmer.getUUID(), level.getGameTime());
        var job = new HarvestJobGoal(helper);
        h.assertTrue(job.canUse(), "Helper could not select ripe carrots");
        job.start();
        job.tick();
        job.stop();
        h.assertTrue(
                level.getBlockState(reserved).equals(ripe)
                        && level.getBlockState(available).equals(carrots.getStateForAge(0))
                        && farmer.inventory.countItem(Items.CARROT) > 0
                        && farmer.getPurse() == 192
                        && helper.getPurse() == 8,
                "The helper must respect the claim, harvest and replant the nearest other crop, then receive one payment");

        h.setBlock(new BlockPos(12, 2, 7), ripe);
        job = new HarvestJobGoal(helper);
        h.assertTrue(job.canUse(), "The helper could not start a second job");
        job.start();
        // A player picked the crop while it was claimed.
        h.setBlock(new BlockPos(12, 2, 7), Blocks.AIR);
        job.tick();
        job.stop();
        h.assertTrue(
                farmer.getPurse() == 192 && helper.getPurse() == 8,
                "An invalidated crop was paid for twice");
        farmer.discard();
        helper.discard();
        VillageSavedData.get(level).villages.remove(village.id);
        h.succeed();
    }

    @GameTest(template = "village_strip", batch = "large_field_harvest", timeoutTicks = 1400)
    public static void twoFarmersHarvestAndRestockFromFullyRipeMarkedField(GameTestHelper h) {
        var level = h.getLevel();
        level.setDayTime(2200);
        BlockPos hall = h.absolutePos(new BlockPos(0, 2, 0));
        var village = new Village(UUID.randomUUID(), "Harvest", hall);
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
        BuildingZones.register(
                level,
                village,
                BuildingType.TOWN_HALL,
                hall.asLong(),
                List.of(BoundingBox.fromCorners(hall.below(), hall.offset(1, 2, 1))),
                List.of(new Building.Entrance(hall, Direction.WEST)));
        VillageSavedData.get(level).villages.put(village.id, village);

        var soil = Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7);
        for (int x = 0; x <= 63; x++)
            for (int z = 0; z <= 11; z++) {
                var crop = new BlockPos(x, 2, z);
                if (x >= 5 && x <= 62 && z >= 2 && z <= 10) {
                    var plant = variety(x, z);
                    h.setBlock(crop.below(), soil);
                    h.setBlock(crop, plant.getStateForAge(plant.getMaxAge()));
                } else {
                    h.setBlock(crop.below(), Blocks.STONE);
                    if (x >= 3 && z >= 1 && (x == 3 && z != 6 || x == 63 || z == 1 || z == 11))
                        h.setBlock(crop, Blocks.OAK_FENCE);
                }
            }
        h.setBlock(new BlockPos(4, 2, 6), Blocks.BARREL);
        // The player marked the visible plants, not the topsoil block beneath their feet.
        var area = BoundingBox.fromCorners(hall.offset(3, 0, 1), hall.offset(63, 2, 11));
        var result =
                BuildingZones.register(
                        level,
                        village,
                        BuildingType.FARM,
                        null,
                        List.of(area),
                        List.of(new Building.Entrance(hall.offset(3, 0, 6), Direction.WEST)));
        Building farm = result.building();
        h.assertTrue(
                farm != null && farm.farmBeds(level).size() == 58 * 9,
                "The marked field lost rows at crop height: "
                        + (farm == null ? result.failure() : farm.workstations.size()));

        // A stale rock and another worker's claim must not mask all remaining ripe plots.
        farm.workstations.addFirst(hall.offset(4, -1, 3));
        var colleague = UUID.randomUUID();
        var reserved = hall.offset(5, 0, 3);
        village.farms.claim(reserved, colleague, level.getGameTime());
        var workers = new ArrayList<TownsfolkEntity>();
        for (int z : new int[] {3, 9}) {
            var farmer = spawn(h, village, Profession.FARMER, hall.offset(4, 0, z));
            farmer.setTool(new ItemStack(Items.STONE_HOE));
            workers.add(farmer);
            village.farms.assignHire(farmer.getUUID(), farm.framePos.asLong());
            h.assertTrue(farmer.inventoryEmpty(), "Farmers should start without any seeds");
        }
        village.residentsCache = List.copyOf(workers);

        h.startSequence()
                .thenWaitUntil(
                        () -> {
                            village.farms.claim(reserved, colleague, level.getGameTime());
                            int replanted = 0;
                            for (int x = 5; x <= 12; x++)
                                for (int z = 2; z <= 10; z++) {
                                    var plant = variety(x, z);
                                    var current = level.getBlockState(hall.offset(x, 0, z));
                                    if (current.is(plant) && !plant.isMaxAge(current)) replanted++;
                                }
                            int stocked = Shops.count(level, farm, FarmGoods::produce);
                            h.assertTrue(
                                    workers.stream().allMatch(f -> f.getXp() >= 6)
                                            && replanted >= 5
                                            && stocked > 0,
                                    "Expected both farmers to harvest, replant and supply the farm. Replanted="
                                            + replanted
                                            + ", stocked="
                                            + stocked
                                            + ", workers="
                                            + workers.stream()
                                                    .map(
                                                            f ->
                                                                    f.position()
                                                                            + " xp="
                                                                            + f.getXp()
                                                                            + " "
                                                                            + f.getWorkStatus()
                                                                                    .getString())
                                                    .toList());
                        })
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    variety(5, 3).isMaxAge(level.getBlockState(reserved)),
                                    "A competing claim was ignored");
                            h.assertTrue(
                                    level.getBlockState(hall.offset(4, -1, 3)).is(Blocks.STONE),
                                    "A stale bed was tilled");
                            workers.forEach(TownsfolkEntity::discard);
                            VillageSavedData.get(level).villages.remove(village.id);
                        })
                .thenSucceed();
    }
}
