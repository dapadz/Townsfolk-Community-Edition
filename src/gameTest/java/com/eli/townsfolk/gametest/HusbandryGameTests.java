package com.eli.townsfolk.gametest;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.farming.HusbandryWorkGoal;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.entity.ai.work.ButcherWorkGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.LivestockMarket;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.economy.VillagePayroll;
import com.eli.townsfolk.village.farming.AnimalCare;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.Stock;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.OddJobs;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class HusbandryGameTests {
    /** Build the test enclosure shared by livestock and guard navigation scenarios. */
    public static void pen(GameTestHelper h, int maxX, int maxZ) {
        for (int x = 2; x <= maxX; ++x)
            for (int z = 2; z <= maxZ; ++z) {
                if (x == 2 || x == maxX || z == 2 || z == maxZ)
                    h.setBlock(new BlockPos(x, 2, z), Blocks.OAK_FENCE);
            }
        h.setBlock(
                new BlockPos(2, 2, 5),
                Blocks.OAK_FENCE_GATE
                        .defaultBlockState()
                        .setValue(FenceGateBlock.FACING, Direction.WEST));
        if (AnimalCare.available()) {
            var feeder =
                    BuiltInRegistries.BLOCK
                            .getOptional(ResourceLocation.parse("farm_and_charm:feeding_trough"))
                            .orElseThrow();
            var drinker =
                    BuiltInRegistries.BLOCK
                            .getOptional(ResourceLocation.parse("farm_and_charm:water_trough"))
                            .orElseThrow();
            h.setBlock(new BlockPos(3, 2, maxZ - 1), feeder);
            var water = drinker.defaultBlockState();
            for (var property : water.getProperties())
                if (property instanceof IntegerProperty level && level.getName().equals("level"))
                    water = water.setValue(level, 3);
            h.setBlock(new BlockPos(maxX - 1, 2, 3), water);
        }
    }

    static final class Scene {
        final GameTestHelper h;
        final ServerLevel level;
        final Village village;
        final Building farm;
        final List<TownsfolkEntity> people = new ArrayList<>();

        Scene(GameTestHelper h, BuildingType type) {
            this.h = h;
            level = h.getLevel();
            level.setDayTime(2200);
            for (int x = 0; x <= 14; x++)
                for (int z = 0; z <= 13; z++)
                    for (int y = 1; y <= 5; y++)
                        h.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
            pen(h, 9, 10);
            h.setBlock(new BlockPos(3, 2, 4), Blocks.BARREL);
            var hall = at(0, 0);
            village = new Village(UUID.randomUUID(), "Animal tests", hall);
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
            farm = register(type, 2, 9);
            h.assertTrue(
                    ProfessionBuildings.equipped(level, farm),
                    "Test pen lacks a gate, enclosure, storage or water");
        }

        Building register(BuildingType type, int x0, int x1) {
            var area = BoundingBox.fromCorners(at(x0, 2).below(), at(x1, 10).above(2));
            var result =
                    BuildingZones.register(
                            level,
                            village,
                            type,
                            null,
                            List.of(area),
                            List.of(new Building.Entrance(at(x0, 5), Direction.WEST)));
            h.assertTrue(
                    result.building() != null,
                    "Could not register " + type + " (" + result.failure() + ")");
            return result.building();
        }

        BlockPos at(int x, int z) {
            return h.absolutePos(new BlockPos(x, 2, z));
        }

        TownsfolkEntity worker(Profession role, Building shop) {
            var resident = ModEntities.TOWNSFOLK.get().create(level);
            var point = at(5, 6);
            resident.moveTo(point.getX() + .5, point.getY(), point.getZ() + .5, 0, 0);
            resident.setProfession(role);
            resident.setVillageId(village.id);
            resident.setOnGround(true);
            resident.setNoAi(true);
            level.addFreshEntity(resident);
            village.noteResident(resident);
            people.add(resident);
            village.residentsCache = List.copyOf(people);
            village.farms.assignHire(resident.getUUID(), shop.framePos.asLong());
            return resident;
        }

        void finish() {
            people.forEach(TownsfolkEntity::discard);
            VillageSavedData.get(level).villages.remove(village.id);
            h.succeed();
        }
    }

    @GameTest(template = "service_test", batch = "mixed_pasture", timeoutTicks = 200)
    public static void tamerCompletesBothPairsAndUsesAvailableRations(GameTestHelper h) {
        var s = new Scene(h, BuildingType.PET_PASTURE);
        var tamer = s.worker(Profession.TAMER, s.farm);
        s.farm.breedAnimals = true;
        s.farm.buyAnimals = false;
        var a = h.spawnWithNoFreeWill(EntityType.WOLF, 4, 2, 6);
        var b = h.spawnWithNoFreeWill(EntityType.WOLF, 5, 2, 7);
        // Keep the cats' vanilla goals: the tamer supplies food but never spawns the kitten.
        var c = h.spawn(EntityType.CAT, 6, 2, 6);
        h.assertTrue(
                LivestockMarket.starterSpecies(s.farm, List.of(a, b, c), 3, 1) == EntityType.CAT,
                "Two wolves prevented the purchase of a second cat");
        h.assertTrue(
                LivestockMarket.starterSpecies(s.farm, List.of(a, b, c), 4, 3) == null,
                "Unknown unloaded animal was ignored");
        var d = h.spawn(EntityType.CAT, 5, 2, 5);
        for (var pet : List.of(a, b, c, d)) {
            Stock.claim(pet);
            AnimalCare.markFed(s.level, pet);
        }
        h.assertTrue(
                LivestockMarket.starterSpecies(s.farm, List.of(a, b, c, d), 4, 3) == null,
                "Ordered more animals despite two pairs");
        c.setOrderedToSit(true);
        d.setInSittingPose(true);
        tamer.services.supplies.setItem(0, new ItemStack(Items.COD, 2));
        var goal = new HusbandryWorkGoal(tamer, Profession.TAMER);
        h.assertTrue(goal.canUse(), "No attempt to breed cats with available fish");
        goal.start();
        goal.tick();
        goal.tick();
        goal.stop();
        h.assertTrue(
                c.isInLove()
                        && d.isInLove()
                        && c.canMate(d)
                        && !c.isOrderedToSit()
                        && !d.isInSittingPose()
                        && !a.isInLove()
                        && !b.isInLove()
                        && tamer.services.supplies.getItem(0).isEmpty(),
                "Tamer failed to prepare a compatible pair");
        h.startSequence()
                .thenWaitUntil(
                        () -> {
                            var herd = Husbandry.herd(s.level, s.farm);
                            h.assertTrue(
                                    herd.size() == 5
                                            && herd.stream()
                                                    .anyMatch(
                                                            pet ->
                                                                    pet.getType() == EntityType.CAT
                                                                            && pet.isBaby()
                                                                            && Stock.isVillageStock(
                                                                                    pet)),
                                    "Fed cats did not produce a village kitten");
                            h.assertTrue(
                                    c.getAge() > 0
                                            && d.getAge() > 0
                                            && Husbandry.pending(herd) == 0,
                                    "The kitten did not end its parents' courtship");
                        })
                .thenExecute(s::finish);
    }

    @GameTest(template = "service_test", batch = "livestock_fetch", timeoutTicks = 900)
    public static void keeperFetchesAnimalFeedFromDistantFarmChest(GameTestHelper h) {
        var s = new Scene(h, BuildingType.PIGSTY);
        var keeper = s.worker(Profession.SWINEHERD, s.farm);
        var pig = h.spawnWithNoFreeWill(EntityType.PIG, 7, 2, 7);
        s.farm.buyAnimals = false;
        s.farm.breedAnimals = false;
        var start = s.at(7, 8);
        keeper.moveTo(start.getX() + .5, start.getY(), start.getZ() + .5, 0, 0);
        var barrel = StorageAccess.container(s.level, s.at(3, 4));
        barrel.setItem(0, new ItemStack(Items.CARROT));
        int funds = keeper.getPurse();
        keeper.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () -> {
                            h.assertTrue(
                                    barrel.countItem(Items.CARROT) == 0
                                            && (AnimalCare.fed(s.level, pig)
                                                    || AnimalCare.status(s.level, s.farm).feed()
                                                            == 1),
                                    "Did not bring the farm's feed from the distant barrel: "
                                            + keeper.getWorkStatus().getString());
                            h.assertTrue(
                                    keeper.getPurse() == funds
                                            && keeper.inventory.countItem(Items.CARROT) == 0
                                            && keeper.services.supplies.countItem(Items.CARROT)
                                                    == 0,
                                    "Paid for a gift or duplicated a ration");
                        })
                .thenExecute(s::finish);
    }

    @GameTest(template = "service_test", batch = "livestock_birth")
    public static void herdTracksEscapesPendingBirthsAndMilkCooldown(GameTestHelper h) {
        var scene = new Scene(h, BuildingType.COWSHED);
        var farm = scene.farm;
        var level = scene.level;
        farm.setAnimalLimits(3, 2);
        var cow = h.spawnWithNoFreeWill(EntityType.COW, 4, 2, 6);
        var bull = h.spawnWithNoFreeWill(EntityType.COW, 6, 2, 6);
        var foreign = h.spawnWithNoFreeWill(EntityType.SHEEP, 5, 2, 5);
        var named = h.spawnWithNoFreeWill(EntityType.COW, 5, 2, 8);
        named.setCustomName(net.minecraft.network.chat.Component.literal("Player's cow"));
        h.assertTrue(
                Husbandry.count(level, farm) == 2 && Husbandry.adults(level, farm) == 2,
                "Claimed another species or a named animal");
        farm.produceMilk = false;
        AnimalCare.markFed(level, cow);
        AnimalCare.markFed(level, bull);
        h.assertTrue(
                !Husbandry.canMilk(level, scene.village, farm, cow),
                "Milked despite disabled setting");
        farm.produceMilk = true;
        h.assertTrue(
                Husbandry.canMilk(level, scene.village, farm, cow), "Fed cow could not be milked");
        Husbandry.milked(level, cow);
        h.assertTrue(
                !Husbandry.canMilk(level, scene.village, farm, cow)
                        && !Husbandry.canMilk(level, scene.village, farm, foreign),
                "Repeated milking or wrong species");
        cow.setInLove(null);
        bull.setInLove(null);
        h.assertTrue(
                Husbandry.pending(level, farm) == 1 && !Husbandry.canAdd(level, farm),
                "Ignored pending birth");
        farm.breedAnimals = false;
        cow.spawnChildFromBreeding(level, bull);
        h.assertTrue(Husbandry.count(level, farm) == 2, "Disabled breeding produced a child");
        cow.setAge(0);
        bull.setAge(0);
        farm.breedAnimals = true;
        cow.setInLove(null);
        bull.setInLove(null);
        cow.spawnChildFromBreeding(level, bull);
        h.assertTrue(
                Husbandry.count(level, farm) == 3 && Husbandry.adults(level, farm) == 2,
                "Baby not included in total or sold as adult");
        cow.setAge(0);
        bull.setAge(0);
        cow.spawnChildFromBreeding(level, bull);
        h.assertTrue(Husbandry.count(level, farm) == 3, "Birth event bypassed the cap");
        var escape = scene.at(11, 6);
        cow.moveTo(escape.getX() + .5, escape.getY(), escape.getZ() + .5, 0, 0);
        h.assertTrue(
                Husbandry.count(level, farm) == 3
                        && !Husbandry.canAdd(level, farm)
                        && !Husbandry.canMilk(level, scene.village, farm, cow),
                "Stray lost ownership or could be milked across a fence");
        h.assertTrue(Building.load(farm.save()).herd.equals(farm.herd), "Lost herd at save/load");
        cow.discard();
        h.assertTrue(Husbandry.count(level, farm) == 2, "Discarded animal still occupied a stall");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "livestock_start")
    public static void paidOrdersOnlyReplaceMissingStarterAnimals(GameTestHelper h) {
        var s = new Scene(h, BuildingType.PIGSTY);
        var keeper = s.worker(Profession.SWINEHERD, s.farm);
        var trader = s.worker(Profession.TRADER, s.village.townHall());
        int treasury = s.village.coffers;
        keeper.spend(keeper.getPurse());
        h.assertTrue(
                LivestockMarket.starter(keeper, s.farm) == null,
                "A penniless keeper could order livestock");
        keeper.credit(300);
        int total = keeper.getPurse() + trader.getPurse();
        var offer = LivestockMarket.starter(keeper, s.farm);
        h.assertTrue(
                offer != null && offer.seller() == trader,
                "A funded order could not find the village trader");
        s.farm.buyAnimals = false;
        h.assertTrue(
                !LivestockMarket.buyStarter(keeper, s.farm, offer),
                "Bought despite settings change on the way");
        s.farm.buyAnimals = true;
        h.assertTrue(
                LivestockMarket.buyStarter(keeper, s.farm, offer)
                        && LivestockMarket.buyStarter(keeper, s.farm, offer)
                        && !LivestockMarket.buyStarter(keeper, s.farm, offer),
                "Did not stop after the paid starter pair");
        h.assertTrue(
                Husbandry.count(s.level, s.farm) == 2
                        && trader.getPurse() > 0
                        && keeper.getPurse() + trader.getPurse() == total
                        && s.village.coffers == treasury
                        && java.util.stream.StreamSupport.stream(
                                                s.village.economy.recentSales().spliterator(),
                                                false)
                                        .count()
                                == 2,
                "Stock, payment or journal accounting mismatch");
        sceneFood(h, s, keeper);
        s.finish();
    }

    private static void sceneFood(GameTestHelper h, Scene scene, TownsfolkEntity keeper) {
        h.assertTrue(
                Husbandry.acceptsFood(BuildingType.PIGSTY, new ItemStack(ModItems.MIXED_FEED.get()))
                        && !Husbandry.acceptsFood(BuildingType.PIGSTY, new ItemStack(Items.WHEAT)),
                "Feed profile is ignored");
        if (AnimalCare.automatic(scene.farm)) return;
        var pigs = Husbandry.herd(scene.level, scene.farm);
        h.assertTrue(
                pigs.stream().noneMatch(a -> AnimalCare.fed(scene.level, a)),
                "Free meal appeared with a trade");
        keeper.addToInventory(new ItemStack(ModItems.MIXED_FEED.get()));
        var goal = new HusbandryWorkGoal(keeper, Profession.SWINEHERD);
        h.assertTrue(goal.canUse(), "Keeper refused a ration in their inventory");
        goal.start();
        goal.tick();
        goal.stop();
        h.assertTrue(
                pigs.stream().filter(a -> AnimalCare.fed(scene.level, a)).count() == 1
                        && keeper.inventory.countItem(ModItems.MIXED_FEED.get()) == 0
                        && keeper.services.supplies.countItem(ModItems.MIXED_FEED.get()) == 0,
                "One ration did not feed exactly one pig");
    }

    @GameTest(template = "service_test", batch = "livestock_pair")
    public static void muleDoesNotReplaceMissingMateAndGroomBuysJustOneHorse(GameTestHelper h) {
        var s = new Scene(h, BuildingType.STABLE);
        var groom = s.worker(Profession.GROOM, s.farm);
        var trader = s.worker(Profession.TRADER, s.village.townHall());
        groom.credit(300);
        var horse = h.spawnWithNoFreeWill(EntityType.HORSE, 4, 2, 6);
        var mule = h.spawnWithNoFreeWill(EntityType.MULE, 7, 2, 6);
        Stock.claim(horse);
        Stock.claim(mule);
        AnimalCare.markFed(s.level, horse);
        AnimalCare.markFed(s.level, mule);
        s.farm.setAnimalLimits(2, 2);
        h.assertTrue(
                LivestockMarket.starter(groom, s.farm) == null,
                "Ordered a mate despite a full stable");
        s.farm.setAnimalLimits(5, 2);
        var unloaded = UUID.randomUUID();
        s.farm.herd.add(unloaded);
        h.assertTrue(
                LivestockMarket.starter(groom, s.farm) == null,
                "Ordered a duplicate while an animal was unloaded");
        s.farm.herd.remove(unloaded);
        var offer = LivestockMarket.starter(groom, s.farm);
        h.assertTrue(
                offer != null && offer.seller() == trader,
                "A mule was counted as a breeding partner");
        var work = new HusbandryWorkGoal(groom, Profession.GROOM);
        h.assertTrue(work.canUse(), "Groom failed to request a missing horse");
        work.start();
        work.tick();
        work.stop();
        var herd = Husbandry.herd(s.level, s.farm);
        h.assertTrue(
                herd.size() == 3
                        && herd.contains(mule)
                        && herd.stream().filter(a -> a.getType() == EntityType.HORSE).count() == 2
                        && trader.getPurse() > 0
                        && trader.getPurse() + groom.getPurse() == 300
                        && LivestockMarket.starter(groom, s.farm) == null
                        && !LivestockMarket.buyStarter(groom, s.farm, offer),
                "The order did not create exactly one paid breeding pair or accepted a stale offer");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "livestock_caravan")
    public static void caravanHandsOverOneRealAnimalAndRemovesItFromItsManifest(GameTestHelper h) {
        var s = new Scene(h, BuildingType.STABLE);
        var groom = s.worker(Profession.GROOM, s.farm);
        var trader = s.worker(Profession.TRADER, s.village.townHall());
        var merchant = s.worker(Profession.MERCHANT, s.village.townHall());
        merchant.setVisitTarget(s.village.id, 6000);
        groom.credit(300);
        var horse = h.spawnWithNoFreeWill(EntityType.HORSE, 4, 2, 6);
        horse.setTamed(true);
        horse.setOwnerUUID(merchant.getUUID());
        merchant.getPackAnimals().add(horse.getUUID());
        horse.addTag(VillageManager.CARAVAN_STOCK_TAG);
        horse.getPersistentData().putUUID(Husbandry.VENDOR, merchant.getUUID());
        var own = h.spawnWithNoFreeWill(EntityType.HORSE, 7, 2, 7);
        var owner = UUID.randomUUID();
        own.setTamed(true);
        own.setOwnerUUID(owner);
        h.assertTrue(
                Husbandry.count(s.level, s.farm) == 0,
                "Claimed a player's horse or an unpaid caravan horse");
        var offer = LivestockMarket.starter(groom, s.farm);
        h.assertTrue(
                offer != null && offer.animal() == horse && offer.seller() == merchant,
                "Ignored real caravan stock in favour of an import");
        int funds = groom.getPurse() + merchant.getPurse();
        h.assertTrue(
                LivestockMarket.buyStarter(groom, s.farm, offer)
                        && !LivestockMarket.buyStarter(groom, s.farm, offer),
                "Reused a paid livestock offer");
        h.assertTrue(
                groom.getPurse() + merchant.getPurse() == funds
                        && merchant.getPurse() > 0
                        && trader.getPurse() == 0
                        && !merchant.getPackAnimals().contains(horse.getUUID())
                        && !horse.getTags().contains(VillageManager.CARAVAN_STOCK_TAG)
                        && Stock.isVillageStock(horse)
                        && owner.equals(own.getOwnerUUID())
                        && Husbandry.herd(s.level, s.farm).equals(List.of(horse)),
                "Caravan sale credited the wrong person, cloned a horse or left it on the departure manifest");
        horse.setOwnerUUID(owner);
        h.assertTrue(
                Husbandry.count(s.level, s.farm) == 0,
                "A rehomed horse still counted against the stable");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "livestock_groom")
    public static void salariedGroomUsesDonatedFeedAndBuysMoreWithoutTakingCarrierStock(
            GameTestHelper h) {
        var s = new Scene(h, BuildingType.STABLE);
        var groom = s.worker(Profession.GROOM, s.farm);
        var carrier = s.worker(Profession.CARRIER, s.farm);
        h.setBlock(new BlockPos(11, 2, 5), Blocks.BARREL);
        var field = s.register(BuildingType.FARM, 10, 14);
        var farmer = s.worker(Profession.FARMER, field);
        var local = StorageAccess.container(s.level, s.at(3, 4));
        local.setItem(0, ModComponents.mark(new ItemStack(Items.WHEAT, 6)));
        local.setItem(1, new ItemStack(Items.WHEAT, 1));
        var market = StorageAccess.container(s.level, s.at(11, 5));
        market.setItem(0, ModComponents.mark(new ItemStack(Items.WHEAT, 2)));
        groom.credit(100);
        var point = s.at(4, 5);
        groom.moveTo(point.getX() + .5, point.getY(), point.getZ() + .5, 0, 0);
        int funds = groom.getPurse(), treasury = s.village.coffers;
        var ration = WorkSupplies.Input.of(Items.WHEAT, 1);
        h.assertTrue(
                VillagePayroll.service(Profession.GROOM)
                        && !StorageAccess.publicFoodSource(s.village, groom, s.at(3, 4))
                        && WorkSupplies.obtain(groom, s.farm, ration)
                        && local.getItem(0).getCount() == 6
                        && local.getItem(1).isEmpty()
                        && WorkSupplies.consume(groom.services.supplies, List.of(ration)),
                "Groom mistook the carrier's goods for supplies");
        h.assertTrue(!WorkSupplies.obtain(groom, s.farm, ration), "Took paid goods directly");
        var fetch = new FetchSupplyGoal(groom);
        h.assertTrue(fetch.canUse(), "Groom could not order animal feed");
        fetch.start();
        h.assertTrue(
                groom.getPurse() == funds && market.countItem(Items.WHEAT) == 2,
                "Paid or took stock at a distance");
        point = s.at(11, 6);
        groom.moveTo(point.getX() + .5, point.getY(), point.getZ() + .5, 0, 0);
        fetch.tick();
        fetch.stop();
        h.assertTrue(
                groom.inventory.countItem(Items.WHEAT) == 1
                        && market.countItem(Items.WHEAT) == 1
                        && local.countItem(Items.WHEAT) == 6
                        && carrier.getPurse() == 0
                        && farmer.getPurse() > 0
                        && groom.getPurse() + farmer.getPurse() == funds
                        && s.village.coffers == treasury,
                "The carrier's cargo, farmer's receipt, groom's payment or treasury is wrong");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "livestock_export")
    public static void exportPaysOnlyForSurplusAndHonoursReservationsAndQuota(GameTestHelper h) {
        var s = new Scene(h, BuildingType.COWSHED);
        var keeper = s.worker(Profession.CATTLE_KEEPER, s.farm);
        var trader = s.worker(Profession.TRADER, s.village.townHall());
        s.farm.setAnimalLimits(3, 2);
        s.farm.sellAnimals = true;
        var named = h.spawnWithNoFreeWill(EntityType.COW, 4, 2, 6);
        named.setCustomName(net.minecraft.network.chat.Component.literal("Milka"));
        AnimalCare.markFed(s.level, named);
        var calf = h.spawnWithNoFreeWill(EntityType.COW, 5, 2, 6);
        calf.setBaby(true);
        AnimalCare.markFed(s.level, calf);
        for (int i = 0; i < 5; i++)
            AnimalCare.markFed(
                    s.level, h.spawnWithNoFreeWill(EntityType.COW, 4 + i % 3, 2, 5 + i / 3));
        var herd = Husbandry.herd(s.level, s.farm);
        s.village.exportLevel = 0;
        h.assertTrue(
                LivestockMarket.exportCandidate(keeper, s.farm, herd) == null,
                "Ignored export ban");
        s.village.exportLevel = 1;
        var cow = LivestockMarket.exportCandidate(keeper, s.farm, herd);
        h.assertTrue(
                cow != null && cow != named && cow != calf, "No safe adult offered for export");
        int funds = keeper.getPurse();
        trader.setClaimedAnimal(cow.getUUID());
        h.assertTrue(
                !LivestockMarket.export(keeper, s.farm, cow) && cow.isAlive(),
                "Sold another worker's animal");
        trader.setClaimedAnimal(null);
        h.assertTrue(
                LivestockMarket.export(keeper, s.farm, cow)
                        && !LivestockMarket.export(keeper, s.farm, cow)
                        && keeper.getPurse() == funds + 33,
                "Incorrect payment or duplicate sale");
        var second =
                LivestockMarket.exportCandidate(keeper, s.farm, Husbandry.herd(s.level, s.farm));
        h.assertTrue(
                second != null
                        && LivestockMarket.export(keeper, s.farm, second)
                        && LivestockMarket.exportCandidate(
                                        keeper, s.farm, Husbandry.herd(s.level, s.farm))
                                == null,
                "Daily export quota was not enforced");
        s.village.exportLevel = 4;
        s.farm.setAnimalLimits(6, 3);
        h.assertTrue(
                named.isAlive()
                        && calf.isAlive()
                        && LivestockMarket.exportCandidate(
                                        keeper, s.farm, Husbandry.herd(s.level, s.farm))
                                == null,
                "Protected animals or adult reserve lost");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "odd_jobs")
    public static void kitchenHelpPaysOnceAtTheStation(GameTestHelper h) {
        var s = new Scene(h, BuildingType.COWSHED);
        var station = s.at(12, 6);
        h.setBlock(new BlockPos(12, 2, 6), Blocks.FURNACE);
        h.setBlock(new BlockPos(13, 2, 5), Blocks.BARREL);
        var kitchen = s.register(BuildingType.KITCHEN, 10, 14);
        kitchen.workstations.clear();
        kitchen.workstations.add(station);
        var chef = s.worker(Profession.CHEF, kitchen);
        var worker = s.worker(Profession.UNEMPLOYED, kitchen);
        s.village.farms.remove(worker.getUUID());
        chef.credit(VillageEconomy.FOOD_RESERVE + 100);
        int budget = chef.getPurse();
        int wallet = worker.getPurse();
        var job = OddJobs.find(s.level, worker);
        h.assertTrue(
                job != null && !OddJobs.finish(s.level, worker, job),
                "No task or payment at a distance");
        worker.moveTo(station.getX() - .5, station.getY(), station.getZ() + .5, 0, 0);
        h.assertTrue(
                OddJobs.finish(s.level, worker, job)
                        && !OddJobs.finish(s.level, worker, job)
                        && kitchen.helpedToday(s.level)
                        && worker.getPurse() == wallet + OddJobs.PAY
                        && chef.getPurse() == budget - OddJobs.PAY,
                "Daily payment must transfer real money once");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "livestock_butcher")
    public static void butcherPaysKeeperAtPenAndKeepsAdultReserve(GameTestHelper h) {
        var s = new Scene(h, BuildingType.CHICKEN_COOP);
        h.setBlock(new BlockPos(11, 2, 5), Blocks.BARREL);
        var shop = s.register(BuildingType.BUTCHERY, 10, 14);
        var keeper = s.worker(Profession.POULTRY_KEEPER, s.farm);
        var butcher = s.worker(Profession.BUTCHER, shop);
        butcher.credit(100);
        int total = keeper.getPurse() + butcher.getPurse();
        s.farm.setAnimalLimits(8, 2);
        for (int x = 4; x <= 6; x++) {
            var hen = h.spawnWithNoFreeWill(EntityType.CHICKEN, x, 2, 5);
            AnimalCare.markFed(s.level, hen);
        }
        var baby = h.spawnWithNoFreeWill(EntityType.CHICKEN, 4, 2, 6);
        baby.setBaby(true);
        var loose = h.spawnItem(Items.FEATHER, 5.5F, 2.2F, 5.5F);
        var offer = LivestockMarket.local(butcher, null);
        h.assertTrue(offer != null && !offer.animal().isBaby(), "No eligible adult for sale");
        s.farm.animalReserve = 3;
        h.assertTrue(
                !LivestockMarket.buyForMeat(butcher, offer)
                        && keeper.getPurse() + butcher.getPurse() == total
                        && keeper.getPurse() == 0
                        && offer.animal().isAlive(),
                "Ignored changed reserve on arrival");
        s.farm.animalReserve = 2;
        var work = new ButcherWorkGoal(butcher);
        h.assertTrue(
                work.canUse(),
                "Butcher did not accept a farm's local sale "
                        + butcher.getWorkStatus().getString());
        work.start();
        work.tick();
        work.stop();
        // A single hand ration gives Farm & Charm saturation level 1, which rolls the vanilla loot
        // table twice.
        int meat = butcher.inventory.countItem(Items.CHICKEN);
        h.assertTrue(
                keeper.getPurse() > 0
                        && keeper.getPurse() + butcher.getPurse() == total
                        && meat == (AnimalCare.available() ? 2 : 1)
                        && loose.isAlive(),
                "Butchery: seller "
                        + keeper.getPurse()
                        + ", buyer "
                        + butcher.getPurse()
                        + ", meat "
                        + meat
                        + ", pre-existing loose feather left alone "
                        + loose.isAlive());
        h.assertTrue(
                Husbandry.adults(s.level, s.farm) == 2
                        && baby.isAlive()
                        && LivestockMarket.local(butcher, null) == null,
                "Sold below reserve or included a baby");
        s.finish();
    }
}
