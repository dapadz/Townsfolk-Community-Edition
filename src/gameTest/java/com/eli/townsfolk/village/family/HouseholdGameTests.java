package com.eli.townsfolk.village.family;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ai.social.DonateGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.culture.ChurchFunds;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.family.FamilyHousingGameTests.Scene;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.work.ResidentRoutine;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class HouseholdGameTests {
    @GameTest(template = "service_test", batch = "household_stores")
    public static void realChestsAndPrivateSurplus(GameTestHelper h) {
        var scene = new Scene(h, BuildingType.HOUSE_SMALL);
        var level = h.getLevel();
        var v = scene.v;
        scene.bed(4);
        var local = new BlockPos(3, 2, 4);
        BlockPos chest = h.absolutePos(local);
        h.setBlock(local, Blocks.CHEST);
        BuildingScanner.refreshFully(level, scene.home);
        h.assertTrue(scene.home.containers.contains(chest), "No storage at the small house");
        var fisherman = scene.person(Profession.FISHERMAN, false);
        var bed = scene.home.beds.getFirst();
        v.assignHome(fisherman.getUUID(), scene.home, bed);
        fisherman.setHomeBed(bed);
        var localStore = new BlockPos(0, 2, 4);
        h.setBlock(localStore, Blocks.BARREL);
        BlockPos shelf = h.absolutePos(localStore);
        BlockPos door = h.absolutePos(new BlockPos(1, 2, 5));
        Building dock = null;
        for (var type :
                List.of(
                        BuildingType.FARM,
                        BuildingType.MINE,
                        BuildingType.LUMBERYARD,
                        BuildingType.DOCK)) {
            dock =
                    new Building(
                            type,
                            door,
                            door,
                            Direction.EAST,
                            BoundingBox.fromCorners(
                                    h.absolutePos(new BlockPos(0, 1, 2)),
                                    h.absolutePos(new BlockPos(1, 4, 8))),
                            false);
            BuildingScanner.refreshFully(level, dock);
            h.assertTrue(dock.containers.contains(shelf), "Missing registered storage for " + type);
        }
        v.buildings.put(door.asLong(), dock);
        v.farms.assignHire(fisherman.getUUID(), door.asLong());
        var home = StorageAccess.container(level, chest);
        var shop = StorageAccess.container(level, shelf);
        for (int i = 0; i < shop.getContainerSize(); i++)
            shop.setItem(i, new ItemStack(Items.STONE, 64));
        fisherman.inventory.setItem(0, new ItemStack(Items.COD, 24));
        fisherman.inventory.setItem(1, new ItemStack(Items.BREAD, 9));
        h.assertTrue(HouseholdStorage.store(fisherman, chest), "Could not unload inside the house");
        h.assertTrue(
                home.countItem(Items.COD) == 24
                        && home.countItem(Items.BREAD) == 6
                        && fisherman.inventory.countItem(Items.BREAD) == 3,
                "Wrong personal food reserve or lost fish");
        h.assertTrue(
                Shops.countForSale(level, v, s -> s.is(Items.COD)) == 0
                        && !HouseholdStorage.restock(fisherman, dock, chest, true),
                "Sold at home or collected for a full shop");
        shop.clearContent();
        h.assertTrue(
                HouseholdStorage.restock(fisherman, dock, chest, true)
                        && home.countItem(Items.COD) == 8,
                "Restock did not collect exactly one batch");
        h.assertTrue(!fisherman.stockShop(dock), "Deposited goods from across the village");
        fisherman.moveTo(door.getX() + .5, door.getY(), door.getZ() + .5, 0, 0);
        h.assertTrue(
                fisherman.stockShop(dock)
                        && shop.countItem(Items.COD) == 16
                        && shop.countItem(Items.BREAD) == 0
                        && Shops.countForSale(level, v, s -> s.is(Items.COD)) == 16,
                "Goods were lost or personal food was sold");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "household_workshop")
    public static void workshopBedsideChestIsNotAShop(GameTestHelper h) {
        var s = new Scene(h, BuildingType.WORKSHOP);
        s.bed(4);
        var bedside = new BlockPos(3, 2, 7);
        var counter = new BlockPos(10, 2, 6);
        h.setBlock(bedside, Blocks.CHEST);
        BuildingScanner.refreshFully(h.getLevel(), s.home);
        h.assertTrue(
                s.home.domesticContainers.isEmpty() && s.home.containers.size() == 1,
                "Only stock chest was privatized");
        h.setBlock(counter, Blocks.BARREL);
        BuildingScanner.refreshFully(h.getLevel(), s.home);
        h.assertTrue(
                s.home.domesticContainers.equals(List.of(h.absolutePos(bedside)))
                        && s.home.containers.equals(List.of(h.absolutePos(counter))),
                "Failed to isolate bedside chest");
        var saved = Village.load(s.v.save()).buildings.get(s.home.framePos.asLong());
        h.assertTrue(
                saved.domesticContainers.equals(s.home.domesticContainers),
                "Private chest lost on save");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "church_funds")
    public static void priestCanOnlyDistributePhysicalDonations(GameTestHelper h) {
        var s = new Scene(h, BuildingType.CHURCH);
        var level = h.getLevel();
        long time = level.getDayTime();
        long day = Calendar.day(level);
        try {
            level.setDayTime(6000);
            VillageClock.get(level).setDay(7);
            var box = new BlockPos(3, 2, 4);
            h.setBlock(box, Blocks.BARREL);
            BuildingScanner.refreshFully(level, s.home);
            var donor = s.person(Profession.UNEMPLOYED, false);
            var priest = s.person(Profession.PRIEST, true);
            var hungry = s.person(Profession.UNEMPLOYED, true);
            var tag = new CompoundTag();
            hungry.addAdditionalSaveData(tag);
            tag.putLong("BrokeSince", level.getGameTime());
            tag.putInt("Hunger", 10);
            hungry.readAdditionalSaveData(tag);
            s.v.coffers = 1000;
            priest.credit(600);
            donor.credit(VillageEconomy.FOOD_RESERVE + 100);
            h.assertTrue(
                    hungry.needsAlms() && ChurchFunds.giveAlms(priest, s.home, hungry) == 0,
                    "Empty church used public funds or the priest's purse");
            var donation = new DonateGoal(donor);
            h.assertTrue(donation.canUse(), "A solvent adult could not donate on Sunday");
            donation.start();
            donation.tick();
            donation.stop();
            h.assertTrue(
                    ChurchFunds.balance(level, s.home) == 1
                            && s.v.tithesToday == 1
                            && donor.getPurse() == VillageEconomy.FOOD_RESERVE,
                    "Donation was not debited and deposited once");
            donor.credit(500);
            h.assertTrue(!new DonateGoal(donor).canUse(), "Double donation");
            StorageAccess.container(level, h.absolutePos(box))
                    .setItem(1, new ItemStack(Items.EMERALD));
            h.assertTrue(
                    ChurchFunds.giveAlms(priest, s.home, hungry) == 200
                            && hungry.getPurse() == 200
                            && priest.getPurse() == 600
                            && s.v.coffers == 1000
                            && ChurchFunds.balance(level, s.home) == 0
                            && !hungry.needsAlms(),
                    "Alms did not match actual funds");
        } finally {
            level.setDayTime(time);
            VillageClock.get(level).setDay(day);
        }
        s.finish();
    }

    @GameTest(template = "service_test", batch = "household_status")
    public static void nightAndBedCoordinatesDoNotImplySleep(GameTestHelper h) {
        var s = new Scene(h, BuildingType.HOUSE_MEDIUM);
        long time = h.getLevel().getDayTime();
        try {
            h.getLevel().setDayTime(16000);
            var person = s.person(Profession.UNEMPLOYED, false);
            s.bed(3);
            var bed = s.home.beds.getFirst();
            s.v.assignHome(person.getUUID(), s.home, bed);
            person.setHomeBed(bed);
            h.assertTrue(
                    ResidentRoutine.lodging(person)
                                    .equals(
                                            Text.t(
                                                    "village.profile.lodging",
                                                    s.home.type.displayName,
                                                    bed.toShortString()))
                            && !person.describeActivity()
                                    .equals(
                                            Text.t(
                                                    "text.townsfolk.townsfolkentity.sleeping.dd43b5")),
                    "Standing outside reported as sleeping");
            h.setBlock(new BlockPos(3, 2, 7), Blocks.AIR);
            h.assertTrue(
                    ResidentRoutine.lodging(person).equals(Text.t("village.sleep.bed_missing")),
                    "Displayed the coordinates of a missing bed");
        } finally {
            h.getLevel().setDayTime(time);
        }
        s.finish();
    }
}
