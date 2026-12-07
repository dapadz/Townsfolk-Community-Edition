package com.eli.townsfolk.village;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
class BookIdentityTest {
    private static Building building(BuildingType type, int x) {
        BlockPos frame = new BlockPos(x, 64, 0);
        return new Building(
                type, frame, frame, Direction.NORTH, new BoundingBox(x, 64, 0, x + 5, 68, 5), true);
    }

    private static ResidentRecord resident(Village village, Profession role) {
        ResidentRecord person = new ResidentRecord();
        person.id = UUID.randomUUID();
        person.profession = role.key();
        person.position = BlockPos.ZERO;
        person.name = "Иван";
        person.status = "\"\"";
        village.roster.put(person.id, person);
        return person;
    }

    @Test
    void surveyLabelsKeepTheirIndicesAndSupportOldSaves() {
        Building farm = building(BuildingType.FARM, 10);
        farm.mark(List.of(farm.bounds, new BoundingBox(18, 64, 0, 20, 68, 5)), farm.entrances());
        var old = farm.save();
        assertFalse(old.contains("areaNames"));
        assertEquals(List.of("", ""), Building.load(old).surveyLabels(false));
        farm.setSurveyLabels(List.of("", " Амбар ", "Лишнее"), List.of("Калитка"));
        var restored = Building.load(farm.save());
        assertEquals(List.of("", "Амбар"), restored.surveyLabels(false));
        assertEquals(List.of("Калитка"), restored.surveyLabels(true));
        restored.setSurveyLabels(List.of("я".repeat(33)), List.of());
        assertFalse(restored.save().contains("areaNames"));
        assertFalse(restored.save().contains("doorNames"));
    }

    @Test
    void oldBuildingWithoutACustomNameCanBeRenamedAndReset() {
        var old = building(BuildingType.HOUSE_SMALL, 10).save();
        assertFalse(old.contains("villageName"));
        Building house = Building.load(old);
        assertEquals("", house.customName());
        house.rename("  Дом у реки  ");
        house.rename("Я".repeat(Building.NAME_LENGTH + 1));
        Building loaded = Building.load(house.save());
        assertEquals("Дом у реки", loaded.customName());
        loaded.rename("  ");
        assertFalse(loaded.save().contains("villageName"));
    }

    @Test
    void resurveyRetainsNameHerdAndPolicyUntilTypeChanges(MinecraftServer server) {
        Village village = new Village(UUID.randomUUID(), "Село", BlockPos.ZERO);
        Building barn = building(BuildingType.COWSHED, 10);
        barn.rename("Зелёный луг");
        barn.herd.add(UUID.randomUUID());
        barn.setAnimalLimits(19, 5);
        barn.produceMilk = false;
        VillageManager.registerEmblem(village, barn);
        var milker = resident(village, Profession.DAIRYMAN);
        var keeper = resident(village, Profession.CATTLE_KEEPER);
        long id = barn.framePos.asLong();
        village.farms.assign(milker.id, id);
        village.farms.assignHire(keeper.id, id);
        VillageManager.registerEmblem(village, building(BuildingType.COWSHED, 10));
        Village loaded = Village.load(village.save());
        Building surveyed = loaded.buildings.get(id);
        assertEquals("Зелёный луг", surveyed.customName());
        assertEquals(barn.herd, surveyed.herd);
        assertEquals(19, surveyed.animalLimit);
        assertEquals(5, surveyed.animalReserve);
        assertFalse(surveyed.produceMilk);
        assertTrue(loaded.farms.get(keeper.id).hired());

        Building goats = building(BuildingType.GOAT_PEN, 10);
        VillageManager.registerEmblem(loaded, goats);
        assertTrue(goats.herd.isEmpty());
        assertEquals("", goats.customName());
        assertNull(loaded.farms.get(keeper.id));
        assertTrue(loaded.farms.pinned(milker.id));
        assertSame(goats, loaded.hiring.workplace(loaded.roster.get(milker.id), null));
        goats.animalTypePending = true;
        assertNull(loaded.hiring.workplace(milker, null));
        assertTrue(loaded.farms.pinned(milker.id));
    }

    @Test
    void familyAndStaffLinksUseIdsEvenWhenNamesMatch() {
        Village village = new Village(UUID.randomUUID(), "Село", BlockPos.ZERO);
        Building first = building(BuildingType.BARRACKS, 10);
        Building second = building(BuildingType.BARRACKS, 20);
        Building shop = building(BuildingType.GENERAL_STORE, 30);
        for (Building place : new Building[] {first, second, shop}) {
            place.rename("Север");
            village.buildings.put(place.framePos.asLong(), place);
        }
        var guard = resident(village, Profession.GUARD);
        var merchant = resident(village, Profession.SHOPKEEPER);
        var child = resident(village, Profession.CHILD);
        var parent = resident(village, Profession.UNEMPLOYED);
        merchant.spouse = parent.id;
        parent.spouse = merchant.id;
        child.mother = parent.id;
        child.father = merchant.id;
        child.skin = 3;
        BlockPos bed = first.framePos.offset(1, 0, 1);
        first.beds.add(bed);
        village.assignHome(guard.id, first, bed);
        village.shopOwners.put(shop.framePos, merchant.id);

        Village loaded = Village.load(village.save());
        assertEquals(parent.id, loaded.roster.get(merchant.id).spouse);
        assertEquals(parent.id, loaded.roster.get(child.id).mother);
        assertEquals(merchant.id, loaded.roster.get(child.id).father);
        assertEquals(3, loaded.roster.get(child.id).skin);
        Building home = loaded.homes().get(guard.id);
        assertSame(
                loaded.buildings.get(first.framePos.asLong()),
                loaded.hiring.workplace(guard, home));
        loaded.farms.assign(guard.id, second.framePos.asLong());
        assertSame(
                loaded.buildings.get(second.framePos.asLong()),
                loaded.hiring.workplace(guard, home));
        loaded.farms.assign(merchant.id, first.framePos.asLong());
        assertSame(
                loaded.buildings.get(shop.framePos.asLong()),
                loaded.hiring.workplace(merchant, null));
        loaded.buildings.remove(shop.framePos.asLong());
        assertNull(loaded.hiring.workplace(merchant, null));
    }
}
