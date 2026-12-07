package com.eli.townsfolk.village.economy;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

final class MarketDemandTest {
    @Test
    void twoDayForecastSubtractsServedStockAndOrdersExactlyOnce() {
        var saved = new TavernAccount().save();
        saved.putLong("Day", 7);
        saved.putInt("Forecast", 6);
        saved.putIntArray("Sold", new int[] {8, 1, 0, 3});
        var venue = new TavernAccount();
        venue.load(saved);
        venue.planBanquet(8, 5);
        venue.planBanquet(8, 5);
        assertEquals(17, venue.forecast(7, 2));
        assertEquals(0, venue.missing(7, 1));
        venue.observeStock(7, 4);
        assertEquals(8, venue.missing(7, 2));
        assertEquals(0, venue.missing(7, 20));
        var restored = new TavernAccount();
        restored.load(venue.save());
        assertEquals(8, restored.missing(7, 2));
        assertEquals(0, restored.missing(10, 0));
    }

    @Test
    void smallFarmsKeepAtLeastTheAdultReserveAndLimitHelpers() {
        var farm =
                new Building(
                        BuildingType.COWSHED,
                        BlockPos.ZERO,
                        BlockPos.ZERO,
                        Direction.WEST,
                        new BoundingBox(BlockPos.ZERO),
                        true);
        farm.sellAnimals = true;
        farm.setAnimalLimits(12, 6);
        assertEquals(10, LivestockMarket.target(farm));
        farm.setAnimalLimits(3, 3);
        assertEquals(3, LivestockMarket.target(farm));
        farm.setAnimalLimits(12, 6);
        farm.sellAnimals = false;
        assertEquals(12, LivestockMarket.target(farm));
        var town = new Village(UUID.randomUUID(), "Field", BlockPos.ZERO);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        town.farms.startHarvest(farm, a, 0);
        town.farms.startHarvest(farm, b, 0);
        assertFalse(town.farms.helperRoom(farm, c, 10));
        town.farms.release(a);
        assertTrue(town.farms.helperRoom(farm, c, 10));
        town.farms.startHarvest(farm, c, 10);
        assertTrue(town.farms.helperRoom(farm, a, 500));
    }
}
