package com.eli.townsfolk.gametest;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ai.household.BuyPetGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.farming.AnimalCare;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.PenSettings;
import com.eli.townsfolk.village.farming.Stock;
import com.eli.townsfolk.village.work.VillageAgenda;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Wolf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class PenPolicyGameTests {
    private static Building legacy(HusbandryGameTests.Scene scene) {
        var tag = scene.farm.save();
        tag.putString("type", "pasture");
        tag.remove("animalLimit");
        var old = Building.load(tag);
        scene.village.buildings.put(old.framePos.asLong(), old);
        scene.village.invalidateCaches();
        return old;
    }

    @GameTest(template = "service_test", batch = "pen_legacy")
    public static void legacyHerdKeepsItsWorkerAnimalsAndMarker(GameTestHelper h) {
        var s = new HusbandryGameTests.Scene(h, BuildingType.SHEEPFOLD);
        var b = legacy(s);
        var worker = s.worker(Profession.SHEPHERD, b);
        var pig = h.spawnWithNoFreeWill(EntityType.PIG, 5, 2, 7);
        h.assertTrue(
                b.animalTypePending && !Husbandry.canAdd(s.level, b),
                "Legacy data used before classification");
        h.assertTrue(
                BuiltInRegistries.ITEM.get(Townsfolk.id("emblem_pasture"))
                        == ModItems.EMBLEMS.get(BuildingType.COWSHED).get(),
                "Missing alias for old emblem");
        PenSettings.migrate(s.level, s.village);
        h.assertTrue(
                !b.animalTypePending
                        && b.type == BuildingType.PIGSTY
                        && b.manual()
                        && s.village.buildingsOf(BuildingType.PIGSTY).contains(b)
                        && Husbandry.herd(s.level, b).contains(pig),
                "Single species was not migrated into the original pen");
        var job = s.village.farms.get(worker.getUUID());
        h.assertTrue(
                worker.getProfession() == Profession.SWINEHERD
                        && job != null
                        && job.building() == b.framePos.asLong(),
                "Lost the assigned keeper in migration");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "pen_legacy")
    public static void legacyMixedHerdWaitsForOneExplicitChoice(GameTestHelper h) {
        var s = new HusbandryGameTests.Scene(h, BuildingType.SHEEPFOLD);
        var b = legacy(s);
        var sheep = h.spawnWithNoFreeWill(EntityType.SHEEP, 5, 2, 7);
        var cow = h.spawnWithNoFreeWill(EntityType.COW, 4, 2, 6);
        PenSettings.migrate(s.level, s.village);
        h.assertTrue(
                b.animalTypePending
                        && b.animalSurveyed
                        && Husbandry.herd(s.level, b).isEmpty()
                        && Building.load(b.save()).animalTypePending,
                "Mixed pen selected a type without confirmation");
        h.assertFalse(
                PenSettings.convert(s.level, s.village, b, BuildingType.TOWN_HALL),
                "Allowed conversion to town hall");
        h.assertTrue(
                PenSettings.convert(s.level, s.village, b, BuildingType.SHEEPFOLD)
                        && !PenSettings.convert(s.level, s.village, b, BuildingType.COWSHED)
                        && Husbandry.herd(s.level, b).equals(java.util.List.of(sheep))
                        && cow.isAlive(),
                "Mixed pen lost an animal or converted twice");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "pen_limits")
    public static void limitsSurviveEditingReloadAndRejectInvalidRequests(GameTestHelper h) {
        var s = new HusbandryGameTests.Scene(h, BuildingType.COWSHED);
        var b = s.farm;
        var cow = h.spawnWithNoFreeWill(EntityType.COW, 4, 2, 7);
        var valid = PenSettings.encode(b.type, 21, 5, true, false, true, false);
        h.assertTrue(
                PenSettings.configure(s.level, s.village, b, valid)
                        && Husbandry.count(s.level, b) == 1,
                "Settings not applied");
        h.assertFalse(
                PenSettings.configure(
                                s.level,
                                s.village,
                                b,
                                PenSettings.encode(b.type, 2, 7, false, true, false, false))
                        || PenSettings.configure(
                                s.level,
                                s.village,
                                b,
                                PenSettings.encode(
                                        BuildingType.STABLE, 6, 3, false, true, false, false)),
                "Accepted an invalid reserve or stale form");
        var replacement =
                BuildingZones.register(
                                s.level,
                                s.village,
                                b.type,
                                b.framePos.asLong(),
                                b.areas(),
                                b.entrances())
                        .building();
        var copy = Building.load(replacement.save());
        h.assertTrue(
                copy.animalLimit == 21
                        && copy.animalReserve == 5
                        && copy.breedAnimals
                        && !copy.buyAnimals
                        && copy.sellAnimals
                        && !copy.produceMilk
                        && copy.herd.contains(cow.getUUID()),
                "Lost policy, boundaries or herd on edit");
        h.assertTrue(
                VillageAgenda.time(0).equals("06:00")
                        && VillageAgenda.time(6000).equals("12:00")
                        && VillageAgenda.time(18000).equals("00:00")
                        && VillageAgenda.time(23999).equals("05:59"),
                "Clock drift");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "pen_pet_sale")
    public static void petSalePreservesPairAndPaysOnlyAssignedTamer(GameTestHelper h) {
        var s = new HusbandryGameTests.Scene(h, BuildingType.PET_PASTURE);
        s.level.setDayTime(6200);
        var tamer = s.worker(Profession.TAMER, s.farm);
        var buyer = s.worker(Profession.UNEMPLOYED, s.farm);
        s.village.farms.remove(buyer.getUUID());
        buyer.credit(2000);
        var privatePet = h.spawnWithNoFreeWill(EntityType.WOLF, 5, 2, 6);
        UUID owner = UUID.randomUUID();
        privatePet.setTame(true, true);
        privatePet.setOwnerUUID(owner);
        var horse = h.spawnWithNoFreeWill(EntityType.HORSE, 6, 2, 6);
        Stock.claim(horse);
        for (int i = 0; i < 3; i++) {
            Wolf wolf = h.spawnWithNoFreeWill(EntityType.WOLF, 4 + i, 2, 5);
            Stock.claim(wolf);
            AnimalCare.markFed(s.level, wolf);
        }
        int cash = buyer.getPurse(), sales = tamer.getPurse();
        s.farm.sellAnimals = false;
        h.assertFalse(new BuyPetGoal(buyer).canUse(), "Bought with sales disabled");
        s.farm.sellAnimals = true;
        var goal = new BuyPetGoal(buyer);
        h.assertTrue(goal.canUse(), "Tamer could not offer the third village pet");
        goal.start();
        goal.tick();
        goal.stop();
        h.assertTrue(
                buyer.hasPet()
                        && s.level.getEntity(buyer.getPetId()) instanceof Wolf pet
                        && buyer.getUUID().equals(pet.getOwnerUUID())
                        && owner.equals(privatePet.getOwnerUUID())
                        && Stock.isVillageStock(horse)
                        && Husbandry.count(s.level, s.farm) == 2
                        && cash - buyer.getPurse() == 500
                        && tamer.getPurse() - sales == 500,
                "Incorrect pet, stock, price or payment recipient");
        var next = s.worker(Profession.UNEMPLOYED, s.farm);
        next.credit(2000);
        h.assertFalse(new BuyPetGoal(next).canUse(), "Breeding pair or private pet sold");
        s.finish();
    }
}
