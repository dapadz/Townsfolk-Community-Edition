package com.eli.townsfolk.village.logistics;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
class CourierRulesTest {
    @Test
    void newAndLegacyVillagesKeepTheirRoutingPolicies(MinecraftServer server) {
        var town = new Village(UUID.randomUUID(), "Route", BlockPos.ZERO);
        assertEquals(48, town.deliveries.range());
        assertFalse(town.deliveries.setRange(0));
        assertFalse(town.deliveries.setRange(257));
        assertTrue(town.deliveries.setRange(71));
        var save = town.save();
        var fresh = Village.load(save);
        assertEquals(71, fresh.deliveries.range());
        assertFalse(fresh.deliveries.save().getBoolean("Legacy"));
        save.remove("Couriers");
        var migrated = Village.load(save);
        assertEquals(48, migrated.deliveries.range());
        assertTrue(Village.load(migrated.save()).deliveries.save().getBoolean("Legacy"));
        assertTrue(Profession.COURIER.worksAt(BuildingType.COURIER_YARD));
        assertTrue(Profession.COURIER.worksAt(BuildingType.STABLE));
        assertFalse(Profession.CARRIER.worksAt(BuildingType.COURIER_YARD));
    }

    @Test
    void perishableFoodAndEmergencyOrdersGoFirst(MinecraftServer server) {
        var grain = new ItemStack(Items.WHEAT);
        int food = SupplyRoutes.priority(new ItemStack(Items.BREAD), false);
        assertTrue(SupplyRoutes.priority(grain, true) > food);
        assertTrue(food > SupplyRoutes.priority(grain, false));
        assertTrue(
                SupplyRoutes.sameDirection(
                        BlockPos.ZERO,
                        BlockPos.ZERO.east(90),
                        BlockPos.ZERO.south(5),
                        BlockPos.ZERO.east(60).south(8)));
        assertFalse(
                SupplyRoutes.sameDirection(
                        BlockPos.ZERO,
                        BlockPos.ZERO.east(90),
                        BlockPos.ZERO.south(5),
                        BlockPos.ZERO.west(60).south(8)));
        assertEquals(1, LocalDeliveries.fee(10));
        assertEquals(2, LocalDeliveries.fee(11));
    }
}
