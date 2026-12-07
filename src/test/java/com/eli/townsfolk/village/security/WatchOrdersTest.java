package com.eli.townsfolk.village.security;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.ResidentRoutine;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

class WatchOrdersTest {
    @Test
    void boundedRouteSurvivesSavingAndShiftChanges() {
        var orders =
                WatchOrders.DEFAULT
                        .edit("watch_role", WatchOrders.Role.HANDLER.ordinal(), null)
                        .edit("watch_shift", WatchOrders.Shift.NIGHT.ordinal(), null)
                        .edit("watch_wait", 20, null);
        assertFalse(orders.ride());
        assertFalse(orders.applies(ResidentRoutine.GuardShift.DAY));
        assertTrue(orders.applies(ResidentRoutine.GuardShift.NIGHT));
        for (int i = 0; i < WatchOrders.LIMIT; ++i)
            orders = orders.edit("watch_add", 0, BlockPos.ZERO.east(i));
        assertNull(orders.edit("watch_add", 0, BlockPos.ZERO.north()));
        assertNull(orders.edit("watch_remove", -1, null));
        assertNull(orders.edit("watch_wait", Long.MAX_VALUE, null));
        assertNull(orders.edit("watch_shift", 4, null));
        assertNull(orders.edit("watch_role", 99, null));
        assertEquals(orders, WatchOrders.load(orders.save()));
        assertEquals(WatchOrders.DEFAULT, WatchOrders.load(new CompoundTag()));
        var cleared = orders.edit("watch_clear", 0, null);
        assertTrue(cleared.points().isEmpty());
        assertEquals(WatchOrders.Role.HANDLER, cleared.role());
        assertEquals(WatchOrders.LIMIT, orders.points().size());
        var district = cleared.edit("watch_focus", 0, BlockPos.ZERO.east());
        assertEquals(district, WatchOrders.load(district.save()));
    }

    @Test
    void streetModeAllowsDepartureButNotAResidentialShortcut() {
        var town = new Village(UUID.randomUUID(), "Watch", BlockPos.ZERO);
        var house =
                new Building(
                        BuildingType.APARTMENT_BLOCK,
                        BlockPos.ZERO,
                        BlockPos.ZERO,
                        Direction.WEST,
                        new BoundingBox(0, 0, 0, 8, 12, 8),
                        true);
        town.buildings.put(0L, house);
        assertTrue(VillageWatch.streetStep(town, BlockPos.ZERO, BlockPos.ZERO.west()));
        assertFalse(VillageWatch.streetStep(town, BlockPos.ZERO.west(), BlockPos.ZERO));
        assertFalse(VillageWatch.isOutdoor(town, BlockPos.ZERO.above(8)));
        assertFalse(VillageWatch.isOutdoor(town, BlockPos.ZERO.above(16)));
        assertFalse(VillageWatch.streetStep(town, BlockPos.ZERO, BlockPos.ZERO.above()));
        assertTrue(VillageWatch.streetStep(town, BlockPos.ZERO.above(), BlockPos.ZERO));
        assertTrue(VillageWatch.isOutdoor(town, BlockPos.ZERO.above(8).west()));
        var trace = new VillageWatch.Trace(java.util.List.of(BlockPos.ZERO), 0, null, null, "");
        UUID guard = UUID.randomUUID();
        town.watch.trace(guard, trace);
        var other = new VillageWatch(town);
        other.load(town.watch.save());
        assertNull(other.trace(guard));
    }

    @Test
    void oldPersonalRouteSurvivesMissingSettings() {
        var old = new CompoundTag();
        old.putString("role", "RETIRED_ROLE");
        old.putString("shift", "NIGHT");
        old.putLongArray("points", new long[] {1, 1, 2});
        var order = WatchOrders.load(old);
        assertEquals(WatchOrders.Role.GENERAL, order.role());
        assertEquals(WatchOrders.Shift.NIGHT, order.shift());
        assertEquals(WatchOrders.DEFAULT.seconds(), order.seconds());
        assertTrue(order.train());
        assertEquals(java.util.List.of(BlockPos.of(1), BlockPos.of(2)), order.points());
    }

    @Test
    void irregularCourtyardIsNotPartOfTheRoof() {
        var town = new Village(UUID.randomUUID(), "Watch", BlockPos.ZERO);
        var house =
                new Building(
                        BuildingType.HOUSE_MEDIUM,
                        BlockPos.ZERO,
                        BlockPos.ZERO,
                        Direction.WEST,
                        new BoundingBox(0, 0, 0, 8, 4, 8),
                        true);
        house.mark(
                java.util.List.of(
                        new BoundingBox(0, 0, 0, 2, 4, 8), new BoundingBox(0, 0, 0, 8, 4, 2)),
                java.util.List.of());
        town.buildings.put(0L, house);
        assertTrue(VillageWatch.isOutdoor(town, new BlockPos(4, 1, 4)));
        assertFalse(VillageWatch.isOutdoor(town, new BlockPos(1, 6, 4)));
    }
}
