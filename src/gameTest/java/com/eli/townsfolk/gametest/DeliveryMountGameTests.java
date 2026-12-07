package com.eli.townsfolk.gametest;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ai.trade.DeliveryMount;
import com.eli.townsfolk.entity.ai.trade.LocalDeliveryGoal;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.Stock;
import com.eli.townsfolk.village.logistics.CarrierCart;
import com.eli.townsfolk.village.logistics.LocalDeliveries;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class DeliveryMountGameTests {
    private static void wideGate(GameTestHelper h) {
        for (int z : new int[] {6, 7})
            h.setBlock(
                    new BlockPos(9, 2, z),
                    Blocks.OAK_FENCE_GATE
                            .defaultBlockState()
                            .setValue(FenceGateBlock.FACING, Direction.EAST));
    }

    @GameTest(template = "service_test", batch = "local_mount")
    public static void deliveryBorrowsOnlyFreeStockAndReleasesActualCart(GameTestHelper h) {
        var scene = new HusbandryGameTests.Scene(h, BuildingType.STABLE);
        var carrier = scene.worker(Profession.CARRIER, scene.farm);
        carrier.inventory.addItem(new ItemStack(Items.SADDLE));
        var transport = new DeliveryMount(carrier);
        var horse = h.spawnWithNoFreeWill(EntityType.HORSE, 7, 2, 6);
        horse.setOnGround(true);
        var owner = UUID.randomUUID();
        horse.setTamed(true);
        horse.setOwnerUUID(owner);
        h.assertTrue(
                !transport.start(scene.farm) && owner.equals(horse.getOwnerUUID()),
                "Used a private horse");
        Stock.claim(horse);
        var guard = scene.worker(Profession.GUARD, scene.farm);
        guard.setMountId(horse.getUUID());
        h.assertTrue(!transport.start(scene.farm), "Borrowed a guard's mount");
        guard.setMountId(null);
        wideGate(h);
        var type =
                BuiltInRegistries.ENTITY_TYPE
                        .getOptional(ResourceLocation.parse("farm_and_charm:cart"))
                        .orElse(null);
        var cart = type == null ? null : type.create(scene.level);
        if (cart != null) {
            cart.moveTo(scene.at(5, 5), 0, 0);
            scene.level.addFreshEntity(cart);
        }
        h.assertTrue(
                transport.start(scene.farm) && !transport.hasCart(),
                "Could not reserve a free horse");
        h.assertTrue(
                transport.rideTo(scene.at(14, 6))
                        && carrier.getVehicle() == horse
                        && horse.isSaddled(),
                "Carrier failed to ride through a double gate");
        h.assertTrue(
                transport.hasCart() == (cart != null), "Capacity did not match the physical cart");
        carrier.services.parcels.add(
                new LocalDeliveries.Parcel(
                        guard.getUUID(),
                        scene.farm.framePos,
                        new ItemStack(Items.WHEAT, 3),
                        33,
                        scene.level.getGameTime()));
        var saved = carrier.saveWithoutId(new CompoundTag());
        carrier.load(saved);
        var resumed = new LocalDeliveryGoal(carrier);
        h.assertTrue(
                resumed.canUse()
                        && carrier.getVehicle() == horse
                        && carrier.services.parcels.size() == 1,
                "Paid local cargo lost its mount on reload");
        resumed.start();
        resumed.stop();
        resumed.stop();
        h.assertTrue(
                !carrier.isPassenger()
                        && carrier.getMountId() == null
                        && !transport.hasCart()
                        && Stock.isVillageStock(horse)
                        && Husbandry.herd(scene.level, scene.farm).contains(horse)
                        && (cart == null
                                || CarrierCart.find(scene.level, scene.farm, horse) == cart),
                "An interruption stole stable stock or stranded a hitched cart");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "local_mount")
    public static void reloadedCarrierWithoutPaidCargoReleasesMount(GameTestHelper h) {
        var scene = new HusbandryGameTests.Scene(h, BuildingType.STABLE);
        wideGate(h);
        var carrier = scene.worker(Profession.CARRIER, scene.farm);
        var horse = h.spawnWithNoFreeWill(EntityType.HORSE, 7, 2, 6);
        horse.setOnGround(true);
        Stock.claim(horse);
        carrier.inventory.addItem(new ItemStack(Items.SADDLE));
        var transport = new DeliveryMount(carrier);
        h.assertTrue(
                transport.start(scene.farm)
                        && transport.rideTo(scene.at(14, 6))
                        && carrier.getVehicle() == horse,
                "Did not mount before interruption");
        carrier.load(carrier.saveWithoutId(new CompoundTag()));
        h.assertTrue(
                !new LocalDeliveryGoal(carrier).canUse()
                        && !carrier.isPassenger()
                        && carrier.getMountId() == null
                        && Stock.isVillageStock(horse),
                "Reload left an unpaid rider or reservation on the horse");
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "local_mount")
    public static void deliveryGivesUpOnNarrowGateWithoutForcingPassage(GameTestHelper h) {
        var scene = new HusbandryGameTests.Scene(h, BuildingType.STABLE);
        var carrier = scene.worker(Profession.CARRIER, scene.farm);
        var horse = h.spawnWithNoFreeWill(EntityType.HORSE, 7, 2, 6);
        horse.setOnGround(true);
        Stock.claim(horse);
        var transport = new DeliveryMount(carrier);
        h.assertTrue(!transport.start(scene.farm), "Invented a saddle");
        carrier.inventory.addItem(new ItemStack(Items.SADDLE));
        h.assertTrue(transport.start(scene.farm), "Setup failed");
        var target = scene.at(14, 6);
        boolean moving = transport.rideTo(target);
        var path = horse.getNavigation().getPath();
        h.assertTrue(
                !moving
                        && !transport.rideTo(target)
                        && !carrier.isPassenger()
                        && !scene.level.getBlockState(scene.at(2, 5)).getValue(FenceGateBlock.OPEN),
                "Carrier was stuck at a one-block gate or left the pen open. Riding "
                        + carrier.isPassenger()
                        + ", distance "
                        + carrier.distanceTo(horse)
                        + ", path "
                        + (path == null
                                ? "none"
                                : java.util.stream.IntStream.range(0, path.getNodeCount())
                                        .mapToObj(i -> path.getNodePos(i).subtract(target))
                                        .toList()));
        transport.stop();
        scene.finish();
    }

    @GameTest(template = "service_test", batch = "local_mount", timeoutTicks = 280)
    public static void deliveryRidesOutAndBackAndParksAtTheSameStable(GameTestHelper h) {
        var scene = new HusbandryGameTests.Scene(h, BuildingType.STABLE);
        wideGate(h);
        var carrier = scene.worker(Profession.CARRIER, scene.farm);
        carrier.inventory.addItem(new ItemStack(Items.SADDLE));
        carrier.setNoAi(false);
        carrier.goalSelector.removeAllGoals(g -> true);
        carrier.targetSelector.removeAllGoals(g -> true);
        var horse = EntityType.HORSE.create(scene.level);
        horse.moveTo(scene.at(6, 6), 0, 0);
        horse.setOnGround(true);
        Stock.claim(horse);
        scene.level.addFreshEntity(horse);
        var transport = new DeliveryMount(carrier);
        h.assertTrue(transport.start(scene.farm), "No stable horse");
        var street = scene.at(14, 6);
        boolean[] returning = {false};
        h.onEachTick(
                () -> {
                    if (transport.rideTo(returning[0] ? scene.farm.center() : street)) return;
                    h.assertTrue(
                            !carrier.isPassenger(),
                            "Carrier stayed mounted while approaching an indoor chest");
                    if (!returning[0]) {
                        h.assertTrue(
                                street.closerToCenterThan(horse.position(), 4.1)
                                        && !scene.farm.ownsPointsAt(horse.blockPosition())
                                        && !transport.rideTo(street),
                                "Did not ride through the double gate " + horse.position());
                        returning[0] = true;
                        return;
                    }
                    transport.stop();
                    h.assertTrue(
                            scene.farm.ownsPointsAt(horse.blockPosition())
                                    && carrier.getMountId() == null,
                            "Did not bring horse back " + horse.position());
                    for (int z : new int[] {6, 7})
                        h.assertTrue(
                                !scene.level
                                        .getBlockState(scene.at(9, z))
                                        .getValue(FenceGateBlock.OPEN),
                                "Gate remained open on return");
                    scene.finish();
                });
    }
}
