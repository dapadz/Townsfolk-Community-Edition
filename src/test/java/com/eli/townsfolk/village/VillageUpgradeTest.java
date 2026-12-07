package com.eli.townsfolk.village;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.RussianNames;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.farming.FarmAssignments;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
class VillageUpgradeTest {
    private static Building house(int x) {
        return new Building(
                BuildingType.HOUSE_SMALL,
                new BlockPos(x, 64, 0),
                new BlockPos(x, 64, 0),
                Direction.NORTH,
                new BoundingBox(x, 64, 0, x + 10, 68, 10),
                true);
    }

    @Test
    void expansionUsesBuildingEdgesAndSurvivesDemolitionAndReload(MinecraftServer server) {
        Village v = new Village(UUID.randomUUID(), "Тест", new BlockPos(0, 64, 0));
        Building first = house(90);
        v.buildings.put(first.framePos.asLong(), first);
        v.territory.accept(first);
        assertEquals(4096, v.territory.attachmentDistance(house(164), v.townHallFrame));
        assertTrue(v.territory.attachmentDistance(house(165), v.townHallFrame) > 4096);
        Building second = house(164);
        v.buildings.put(second.framePos.asLong(), second);
        v.territory.accept(second);
        assertTrue(v.isInside(new BlockPos(238, 250, 5)));
        v.buildings.clear();
        Village restored = Village.load(v.save());
        assertTrue(restored.isInside(new BlockPos(238, -40, 5)));
        restored.territory.rebuild(restored.buildings.values());
        assertFalse(restored.isInside(new BlockPos(238, 64, 5)));
    }

    @Test
    void longChainDoesNotClaimItsEnclosingRectangle(MinecraftServer server) {
        Village v = new Village(UUID.randomUUID(), "Chain", BlockPos.ZERO);
        for (int x = 80; x <= 5000; x += 60) v.territory.accept(house(x));
        assertTrue(v.isInside(new BlockPos(5000, 200, 0)));
        assertFalse(v.isInside(new BlockPos(2500, 64, 200)));
        assertEquals(16, v.territory.nextChunks(v.townHallFrame, 16).size());
    }

    @Test
    void everyBedCountsOnceAndRepeatedClaimsAreIdempotent(MinecraftServer server) {
        Village v = new Village(UUID.randomUUID(), "Beds", BlockPos.ZERO);
        Building a = house(0), b = house(1);
        for (int i = 0; i < 8; i++) {
            BlockPos bed = new BlockPos(i, 64, 0);
            a.beds.add(bed);
            b.beds.add(bed);
        }
        v.buildings.put(0L, a);
        v.buildings.put(1L, b);
        assertEquals(8, v.totalBeds());
        assertEquals(8, v.houseBeds());
        assertEquals(8, v.freeBeds());
        UUID owner = UUID.randomUUID();
        BlockPos first = v.claimBedFor(owner, a);
        assertEquals(first, v.claimBedFor(owner, b));
        assertEquals(1, v.bedOwners.size());
        assertEquals(7, v.freeBeds());
        Village restored = Village.load(v.save());
        assertEquals(first, restored.bedOf(owner));
        restored.releaseBed(owner);
        assertEquals(8, restored.freeBeds());
    }

    @Test
    void calendarSleepAndRestartPreserveProgress(MinecraftServer server) {
        VillageClock c = new VillageClock();
        c.advance(23999);
        assertEquals(0, c.day());
        c.advance(1);
        assertEquals(1, c.day());
        c.advance(13000);
        c.sleep();
        assertEquals(2, c.day());
        assertEquals(0, c.progress());
        c.advance(20);
        VillageClock restored =
                VillageClock.load(
                        c.save(new CompoundTag(), server.registryAccess()),
                        server.registryAccess());
        assertEquals(2, restored.day());
        assertEquals(20, restored.progress());
        restored.advance(23980);
        assertEquals(3, restored.day());
    }

    @Test
    void namesMigrateDeterministicallyAndPreserveCustomNames() {
        String first = RussianNames.migrateFirst("Alder", false);
        assertNotEquals("Alder", first);
        assertEquals(first, RussianNames.migrateFirst(first, false));
        assertEquals("Мой персонаж", RussianNames.migrateFirst("Мой персонаж", false));
        assertEquals("Соколова", RussianNames.surnameFor("Соколов", true));
        assertEquals("Соколов", RussianNames.surnameFor("Соколова", false));
    }

    @Test
    void assignmentsAndCellLeasesSurviveOnlyAsIntended() {
        FarmAssignments farms = new FarmAssignments();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        BlockPos target = BlockPos.ZERO;
        farms.assign(a, 123L);
        assertTrue(farms.claim(target, a, 10));
        assertFalse(farms.claim(target, b, 20));
        assertTrue(farms.claim(target, b, 211));
        FarmAssignments restored = new FarmAssignments();
        restored.load(farms.save());
        assertTrue(restored.pinned(a));
        assertEquals(123, restored.get(a).building());
        assertTrue(restored.available(target, a, 212));
        restored.assign(a, null);
        assertNull(restored.get(a));
    }

    @Test
    void multipartReportsPreserveNamesAcrossUtf8Boundaries() {
        String report = "я".repeat(7999) + "🌳" + "Иван ".repeat(3000);
        var parts = com.eli.townsfolk.network.book.VillageViewPayload.split(report);
        assertEquals(report, String.join("", parts));
        var buffer =
                new net.minecraft.network.RegistryFriendlyByteBuf(
                        io.netty.buffer.Unpooled.buffer(),
                        net.minecraft.core.RegistryAccess.EMPTY,
                        net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
        try {
            for (int i = 0; i < parts.size(); i++) {
                var payload =
                        new com.eli.townsfolk.network.book.VillageViewPayload(
                                UUID.randomUUID(), i, parts.size(), false, parts.get(i));
                com.eli.townsfolk.network.book.VillageViewPayload.STREAM_CODEC.encode(
                        buffer, payload);
                assertEquals(
                        payload,
                        com.eli.townsfolk.network.book.VillageViewPayload.STREAM_CODEC.decode(
                                buffer));
            }
        } finally {
            buffer.release();
        }
    }
}
