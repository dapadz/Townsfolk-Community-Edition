package com.eli.townsfolk.village.hospitality;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

class InnRoomsTest {
    @Test
    void existingRoomsAndRatesSurviveAnUpgradeAndSubsequentChanges() {
        var policy = new VenuePolicy(BuildingType.INN);
        policy.load(new CompoundTag());
        assertEquals(500, policy.rooms.defaultPrice());
        assertEquals(300, new VenuePolicy(BuildingType.TAVERN).rooms.defaultPrice());
        assertEquals(50, policy.rooms.price(InnRooms.Grade.DORM));
        assertEquals(100, policy.rooms.price(InnRooms.Grade.SIMPLE));
        assertFalse(policy.configure("room_luxury", -1));
        assertFalse(policy.configure("room_family", 150));
        assertFalse(policy.configure("room_family", 450));
        assertFalse(policy.configure("room_dorm", 80));
        assertFalse(new VenuePolicy(BuildingType.PUB).configure("room_simple", 150));
        assertTrue(policy.configure("room_family", 250));
        assertTrue(policy.configure("room_simple", 200));
        var reloaded = new VenuePolicy(BuildingType.INN);
        reloaded.load(policy.save());
        assertEquals(250, reloaded.rooms.price(InnRooms.Grade.FAMILY));
        assertEquals(200, reloaded.rooms.price(InnRooms.Grade.SIMPLE));
    }

    @Test
    void fifteenBedsOnThreeStoreysAreClassifiedAndReservedIndividually() {
        var town = new Village(UUID.randomUUID(), "Greymoor", BlockPos.ZERO);
        var inn =
                new Building(
                        BuildingType.INN,
                        BlockPos.ZERO,
                        BlockPos.ZERO,
                        Direction.WEST,
                        BoundingBox.fromCorners(BlockPos.ZERO, new BlockPos(12, 12, 10)),
                        true);
        town.buildings.put(inn.framePos.asLong(), inn);
        for (int storey = 0; storey < 3; storey++)
            for (int n = 1; n <= 5; n++) inn.beds.add(new BlockPos(n * 2, storey * 4, 3));
        var reserve = inn.beds.getLast();
        assertTrue(InnRooms.edit(town, inn, "room_guests", reserve.asLong(), 1));
        assertTrue(InnRooms.edit(town, inn, "room_preset", BuildingType.INN.ordinal(), 1));
        assertFalse(InnRooms.edit(town, inn, "room_grade", BlockPos.ZERO.asLong(), 0));
        var seen = java.util.EnumSet.noneOf(InnRooms.Grade.class);
        var policy = new VenuePolicy(BuildingType.INN);
        policy.load(inn.venuePolicy.save());
        for (int i = 0; i < inn.beds.size(); i++) {
            var bed = inn.beds.get(i);
            assertEquals(1 + i / 5, InnRooms.floor(town, inn, bed));
            seen.add(policy.rooms.grade(bed));
            assertEquals(bed.equals(reserve), policy.rooms.visitorsOnly(bed));
            var suite = policy.rooms.suite(town, inn, bed);
            assertTrue(
                    suite.size() <= 4
                            && suite.contains(bed)
                            && suite.stream().allMatch(p -> p.getY() == bed.getY()));
        }
        assertEquals(java.util.EnumSet.allOf(InnRooms.Grade.class), seen);
    }

    @Test
    void malformedRepeatedLeasesNeverGiveOneRoomToTwoResidents() {
        var town = new Village(UUID.randomUUID(), "Room", BlockPos.ZERO);
        var id = UUID.randomUUID();
        var rows = new ListTag();
        for (int i = 0; i < 3; i++) {
            var row = new CompoundTag();
            row.putUUID("tenant", i == 1 ? UUID.randomUUID() : id);
            row.putLong("bed", i == 2 ? BlockPos.ZERO.east().asLong() : BlockPos.ZERO.asLong());
            row.putLong("day", 3);
            row.putInt("rate", 100);
            rows.add(row);
        }
        town.rentals.load(rows);
        assertEquals(1, town.rentals.save().size());
        assertEquals(id, town.rentals.holder(BlockPos.ZERO));
        assertNull(town.rentals.holder(BlockPos.ZERO.east()));
        var home =
                new Building(
                        BuildingType.HOUSE_SMALL,
                        BlockPos.ZERO.east(),
                        BlockPos.ZERO.east(),
                        Direction.WEST,
                        new BoundingBox(BlockPos.ZERO.east()),
                        true);
        town.assignHome(id, home, BlockPos.ZERO.east());
        assertNull(town.rentals.holder(BlockPos.ZERO));
        assertFalse(town.rentals.rents(id));
    }
}
