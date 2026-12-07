package com.eli.townsfolk.village.security;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.family.FamilyHousingGameTests;
import com.eli.townsfolk.village.farming.AnimalCare;
import com.eli.townsfolk.village.farming.AnimalCareGameTests;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.Stock;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class CityDefenseGameTests {
    private static void ticks(FamilyHousingGameTests.Scene scene, int count) {
        for (int i = 0; i < count; i++) scene.v.defense.tick(scene.h.getLevel());
    }

    @GameTest(template = "service_test", batch = "watch_forge")
    public static void forgeAcceptsOneOrderAndCommitsOnlyOnce(GameTestHelper h) {
        var level = h.getLevel();
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.FORGE);
        var town = scene.v;
        long before = level.getDayTime();
        try {
            level.setDayTime(3000);
            var smith = scene.person(Profession.BLACKSMITH, true);
            town.farms.assign(smith.getUUID(), scene.home.framePos.asLong());
            var chest = new BlockPos(4, 2, 4);
            var furnace = chest.east();
            h.setBlock(furnace, Blocks.FURNACE);
            h.setBlock(chest, Blocks.CHEST);
            scene.home.containers.add(h.absolutePos(chest));
            scene.home.workstations.add(h.absolutePos(furnace));
            var inventory = StorageAccess.container(level, h.absolutePos(chest));
            inventory.setItem(0, new ItemStack(Items.IRON_INGOT, 35));
            inventory.setItem(1, new ItemStack(Items.CARVED_PUMPKIN));
            town.coffers = 10_000;
            int balance = town.wealth(level), purse = smith.getPurse();
            town.defense.configure("city_golems", smith.getUUID(), 1);
            ticks(scene, 10);
            int price = town.defense.reserved();
            h.assertTrue(
                    price > 0 && town.wealth(level) == balance,
                    "A quote must reserve cash, not spend it");
            h.assertTrue(
                    inventory.getItem(0).getCount() == 35 && !inventory.getItem(1).isEmpty(),
                    "Incomplete kit consumed");
            inventory.setItem(2, new ItemStack(Items.IRON_INGOT));
            ticks(scene, 400);
            town.defense.load(town.defense.save());
            ticks(scene, 410);
            h.assertTrue(
                    inventory.isEmpty() && town.defense.reserved() == 0,
                    "Assembly missed a stack or left its hold");
            h.assertTrue(
                    town.wealth(level) == balance - price && smith.getPurse() == purse + price,
                    "Payment was not balanced");
            var roster = town.defense.save().getList("Units", 10);
            h.assertTrue(roster.size() == 1, "Expected one accepted golem");
            var golem = (IronGolem) level.getEntity(roster.getCompound(0).getUUID("Id"));
            h.assertTrue(
                    golem != null && golem.isPlayerCreated(),
                    "The golem must be physically present");
            town.defense.load(town.defense.save());
            ticks(scene, 15);
            h.assertTrue(
                    town.defense.reserved() == 0 && town.wealth(level) == balance - price,
                    "Reload duplicated the order");
            golem.setHealth(45);
            inventory.setItem(0, new ItemStack(Items.IRON_INGOT, 2));
            int funds = town.wealth(level), earnings = smith.getPurse();
            ticks(scene, 10);
            h.assertTrue(
                    golem.getHealth() == 70 && inventory.getItem(0).getCount() == 1,
                    "Repair must spend one ingot and respect the cooldown");
            h.assertTrue(
                    town.wealth(level) < funds
                            && funds - town.wealth(level) == smith.getPurse() - earnings,
                    "Repair fee did not reach the blacksmith");
            golem.discard();
        } finally {
            level.setDayTime(before);
        }
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "watch_dogs")
    public static void kennelTrainsAnExistingWolfAndRetainsPair(GameTestHelper h) {
        var level = h.getLevel();
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.BARRACKS);
        var town = scene.v;
        long before = level.getDayTime();
        var dogs = new ArrayList<Wolf>();
        try {
            level.setDayTime(3000);
            var pen = AnimalCareGameTests.pen(h, BuildingType.PET_PASTURE, false);
            var entrance = h.absolutePos(new BlockPos(12, 2, 8));
            var barracks =
                    new Building(
                            BuildingType.BARRACKS,
                            entrance,
                            entrance,
                            Direction.WEST,
                            new BoundingBox(entrance),
                            true);
            town.buildings.clear();
            town.buildings.put(entrance.asLong(), barracks);
            town.buildings.put(pen.framePos.asLong(), pen);
            town.invalidateCaches();
            var chest = new BlockPos(6, 2, 4);
            h.setBlock(chest, Blocks.CHEST);
            pen.containers.add(h.absolutePos(chest));
            var tamer = scene.person(Profession.TAMER, false);
            var guard = scene.person(Profession.GUARD, true);
            town.farms.assign(tamer.getUUID(), pen.framePos.asLong());
            int purse = tamer.getPurse();
            town.coffers = 10000;
            for (int i = 0; i < 3; i++) {
                var dog = EntityType.WOLF.create(level);
                var pos = h.absolutePos(new BlockPos(4 + i, 2, 6));
                dog.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
                Stock.claim(dog);
                dog.setHealth(dog.getMaxHealth());
                level.addFreshEntity(dog);
                Husbandry.bind(level, pen, dog);
                AnimalCare.markFed(level, dog);
                dogs.add(dog);
            }
            town.defense.configure("guard_dogs", guard.getUUID(), 2);
            ticks(scene, 5);
            h.assertTrue(
                    town.defense.reserved() == 1100,
                    "Missing training order " + town.defense.describe(level));
            int balance = town.wealth(level);
            town.defense.load(town.defense.save());
            ticks(scene, 615);
            var roster = town.defense.save().getList("Units", 10);
            h.assertTrue(
                    roster.size() == 1 && Husbandry.herd(level, pen).size() == 2,
                    "Breeding pair was not retained");
            UUID id = roster.getCompound(0).getUUID("Id");
            Wolf dog = (Wolf) level.getEntity(id);
            h.assertTrue(
                    dogs.contains(dog)
                            && town.id.equals(dog.getOwnerUUID())
                            && dog.getCollarColor() == DyeColor.BLUE,
                    "Wrong wolf or ownership");
            h.assertTrue(
                    town.wealth(level) == balance - 1100 && tamer.getPurse() == purse + 1100,
                    "Kennel was not paid exactly once");
            h.assertTrue(
                    town.defense.dogFor(guard) == dog && !guard.hasPet(),
                    "A service dog occupied the private pet slot");
            var unit =
                    town.defense.describe(level).getAsJsonArray("units").get(0).getAsJsonObject();
            int dogId = unit.get("dogId").getAsInt();
            h.assertTrue(
                    dogId > 0
                            && !town.defense.configure("watch_dog", tamer.getUUID(), dogId)
                            && !town.defense.configure(
                                    "watch_dog", guard.getUUID(), Long.MAX_VALUE),
                    "A civilian or an invalid dog ID was accepted");
            h.assertTrue(
                    town.defense.configure("watch_dog", guard.getUUID(), dogId),
                    "Could not choose a service dog");
            town.defense.load(town.defense.save());
            unit = town.defense.describe(level).getAsJsonArray("units").get(0).getAsJsonObject();
            h.assertTrue(
                    unit.get("preferred").getAsString().equals(guard.getUUID().toString())
                            && unit.get("dogId").getAsInt() == dogId,
                    "Preferred pair did not survive reloading");
            var supplies = new BlockPos(12, 2, 9);
            h.setBlock(supplies, Blocks.BARREL);
            barracks.containers.add(h.absolutePos(supplies));
            var inventory = StorageAccess.container(level, h.absolutePos(supplies));
            inventory.setItem(0, new ItemStack(Items.BEEF, 3));
            inventory.setItem(1, new ItemStack(Items.WOLF_ARMOR));
            dog.moveTo(entrance.getX() + .5, entrance.getY(), entrance.getZ() + .5, 0, 0);
            dog.setHealth(dog.getMaxHealth() * .35f);
            float health = dog.getHealth();
            ticks(scene, 10);
            h.assertTrue(
                    dog.getHealth() == health + 6 && inventory.getItem(0).getCount() == 2,
                    "Recovery should consume one ration at the barracks");
            h.assertTrue(
                    inventory.getItem(1).isEmpty()
                            && dog.getItemBySlot(EquipmentSlot.BODY).is(Items.WOLF_ARMOR),
                    "The service dog did not equip the available armor");
            town.defense.load(town.defense.save());
            ticks(scene, 5);
            h.assertTrue(
                    town.defense.dogFor(guard) == null, "Wounded dog resumed patrol on reload");
            dog.setHealth(dog.getMaxHealth() * .8f);
            ticks(scene, 1);
            h.assertTrue(
                    town.defense.dogFor(guard) == dog, "Recovered dog failed to rejoin patrol");
            h.assertTrue(
                    town.defense.configure("watch_dog", guard.getUUID(), 0)
                            && town.defense
                                    .describe(level)
                                    .getAsJsonArray("units")
                                    .get(0)
                                    .getAsJsonObject()
                                    .get("preferred")
                                    .getAsString()
                                    .isEmpty(),
                    "Could not clear the preferred pair");
            town.defense.configure("guard_dogs", guard.getUUID(), 0);
            h.assertTrue(dog.isAlive(), "Lowering the cap destroyed the animal");
        } finally {
            dogs.forEach(Wolf::discard);
            level.setDayTime(before);
        }
        scene.finish();
    }
}
