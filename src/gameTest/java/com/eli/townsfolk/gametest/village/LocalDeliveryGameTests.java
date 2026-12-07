package com.eli.townsfolk.gametest.village;

import static com.eli.townsfolk.gametest.village.VillageTestScene.ROOM;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.entity.ai.trade.LocalDeliveryGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.book.VillageOverview;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.logistics.LocalDeliveries;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks courier assignment, payment, persistence and collection of paid parcels. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class LocalDeliveryGameTests {
    private static final class DeliveryRoute {
        final VillageTestScene s;
        final TownsfolkEntity farmer, miller, baker, carrier;
        final net.minecraft.world.Container farmStock, millStock, bakeryStock;

        DeliveryRoute(GameTestHelper h) {
            s = new VillageTestScene(h);
            for (int x : new int[] {3, 9})
                for (int z : new int[] {3, 9}) h.setBlock(new BlockPos(x, 2, z), Blocks.BARREL);
            var farm =
                    s.register(
                            BuildingType.FARM, List.of(s.box(2, 1, 2, 5, 4, 5)), s.entrance(2, 4));
            var mill =
                    s.register(
                            BuildingType.MILL, List.of(s.box(8, 1, 2, 12, 4, 5)), s.entrance(8, 4));
            var bakery =
                    s.register(
                            BuildingType.BAKERY,
                            List.of(s.box(8, 1, 8, 12, 4, 11)),
                            s.entrance(8, 10));
            var stable =
                    s.register(
                            BuildingType.STABLE,
                            List.of(s.box(2, 1, 8, 5, 4, 11)),
                            s.entrance(2, 10));
            farmer = worker(Profession.FARMER, farm, 4, 4);
            miller = worker(Profession.MILLER, mill, 12, 4);
            baker = worker(Profession.BAKER, bakery, 12, 10);
            s.village.deliveries.setRange(
                    1); // Simulate distant purchases inside this small structure.
            carrier = worker(Profession.COURIER, stable, 3, 8);
            miller.credit(500);
            baker.credit(500);
            carrier.goalSelector.removeAllGoals(g -> true);
            carrier.targetSelector.removeAllGoals(g -> true);
            carrier.goalSelector.addGoal(0, new LocalDeliveryGoal(carrier));
            carrier.setNoAi(false);
            farmStock = StorageAccess.container(s.level, s.at(3, 2, 3));
            millStock = StorageAccess.container(s.level, s.at(9, 2, 3));
            bakeryStock = StorageAccess.container(s.level, s.at(9, 2, 9));
            farmStock.setItem(0, ModComponents.mark(new ItemStack(Items.WHEAT, 12)));
        }

        TownsfolkEntity worker(Profession role, Building shop, int x, int z) {
            var resident = s.folk(role, x, z);
            s.village.farms.assignHire(resident.getUUID(), shop.framePos.asLong());
            return resident;
        }

        FetchSupplyGoal request(TownsfolkEntity buyer, int count) {
            FetchSupplyGoal.request(buyer, stack -> stack.is(Items.WHEAT), count, false);
            return new FetchSupplyGoal(buyer);
        }
    }

    @GameTest(template = ROOM, batch = "local_delivery", timeoutTicks = 80)
    public static void routeThresholdUsesTheCrossingBetweenDoors(GameTestHelper h) {
        var r = new DeliveryRoute(h);
        var board = r.s.village.deliveries;
        var mill = r.s.village.buildingsOf(BuildingType.MILL).getFirst();
        board.setRange(7); // The entrances are six blocks apart. The only crossing is at z=9.
        for (int z = 0; z < 9; z++)
            for (int y = 2; y < 6; y++) h.setBlock(new BlockPos(6, y, z), Blocks.STONE);
        h.startSequence()
                .thenWaitUntil(
                        () -> {
                            var plan =
                                    board.plan(
                                            r.miller,
                                            mill,
                                            item -> item.is(Items.WHEAT),
                                            3,
                                            b -> b.type == BuildingType.FARM,
                                            false,
                                            true);
                            h.assertTrue(
                                    plan.sent() && plan.blocks() > 7,
                                    "The courier was selected by straight-line distance instead of walking distance: "
                                            + plan.blocks());
                            board.setRange(plan.blocks());
                            h.assertTrue(
                                    !board.hasWork(r.carrier)
                                            && r.farmStock.countItem(Items.WHEAT) == 12,
                                    "Raising the inclusive pickup range did not release an unpaid reservation");
                        })
                .thenExecute(r.s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "local_delivery")
    public static void nearbyMillCollectsAtTheFarmWithAnIdleCourier(GameTestHelper h) {
        var r = new DeliveryRoute(h);
        var board = r.s.village.deliveries;
        board.setRange(48);
        var request = r.request(r.miller, 3);
        h.assertTrue(
                request.canUse()
                        && board.order(r.s.level, r.miller.getUUID()) == null
                        && !board.hasWork(r.carrier),
                "A short grain run called a courier");
        var before = r.carrier.getPurse();
        request.start();
        r.miller.moveTo(r.s.at(3, 2, 4), 0, 0);
        request.tick();
        request.stop();
        h.assertTrue(
                r.miller.inventory.countItem(Items.WHEAT) == 3 && r.carrier.getPurse() == before,
                "Self collection lost grain or charged a fee");
        r.s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "local_delivery")
    public static void buyerKeepsLastCoinsForGoodsAndBookTracksOnlyRealDeliveries(
            GameTestHelper h) {
        var r = new DeliveryRoute(h);
        var s = r.s;
        int cost =
                com.eli.townsfolk.village.economy.VillageEconomy.price(
                        r.farmStock.getItem(0), 3, 12);
        r.miller.spend(r.miller.getPurse() - cost);
        var direct = r.request(r.miller, 3);
        h.assertTrue(
                direct.canUse() && s.village.deliveries.order(s.level, r.miller.getUUID()) == null,
                "An unaffordable delivery replaced a possible self-purchase");
        direct.start();
        r.miller.moveTo(s.at(3, 2, 4), 0, 0);
        direct.tick();
        direct.stop();
        h.assertTrue(
                r.miller.inventory.countItem(Items.WHEAT) == 3 && r.miller.getPurse() == 0,
                "A buyer with exact change could not collect the goods");
        h.assertTrue(!r.request(r.baker, 2).canUse(), "No transport order");
        var order = s.village.deliveries.order(s.level, r.baker.getUUID());
        h.assertTrue(order != null, "Missing carrier reservation");
        for (boolean pickedUp : new boolean[] {false, true}) {
            if (pickedUp) {
                r.carrier.moveTo(s.at(3, 2, 4), 0, 0);
                h.assertTrue(
                        s.village.deliveries.collect(r.carrier, order),
                        "Failed to collect reserved order");
            }
            var sites = VillageOverview.build(s.level, s.village).getAsJsonArray("buildings");
            var recipient =
                    java.util.stream.StreamSupport.stream(sites.spliterator(), false)
                            .map(el -> el.getAsJsonObject())
                            .filter(row -> row.get("type").getAsString().equals("bakery"))
                            .findFirst()
                            .orElseThrow();
            var shown = recipient.getAsJsonArray("orders").get(0).getAsJsonObject();
            h.assertTrue(
                    shown.has("enRoute") == pickedUp
                            && shown.get("quantity").getAsInt() == 2
                            && shown.get("carrier").getAsString().equals(r.carrier.getFullName())
                            && shown.get("fee").getAsInt() == LocalDeliveries.fee(order.price()),
                    "Incorrect book status or charge");
        }
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "local_delivery", timeoutTicks = 450)
    public static void oneCarrierCollectsTwoOrdersAndEarnsRoundedFeesAtDelivery(GameTestHelper h) {
        var r = new DeliveryRoute(h);
        var s = r.s;
        int seller = r.farmer.getPurse(), courier = r.carrier.getPurse();
        int mill = r.miller.getPurse(), bakery = r.baker.getPurse();
        var orders = s.village.deliveries;
        h.assertTrue(
                !r.request(r.miller, 3).canUse() && !r.request(r.baker, 5).canUse(),
                "Buyers ignored the idle carrier");
        var a = orders.order(s.level, r.miller.getUUID());
        var b = orders.order(s.level, r.baker.getUUID());
        h.assertTrue(
                a != null
                        && b != null
                        && a.carrier().equals(r.carrier.getUUID())
                        && a.carrier().equals(b.carrier()),
                "The same carrier did not reserve both orders");
        int aFee = (a.price() + 9) / 10, bFee = (b.price() + 9) / 10;
        h.assertTrue(
                !orders.collect(r.carrier, a)
                        && r.farmStock.countItem(Items.WHEAT) == 12
                        && r.miller.getPurse() == mill
                        && r.farmer.getPurse() == seller,
                "Paid or moved grain remotely");
        h.startSequence()
                .thenWaitUntil(
                        () -> {
                            h.assertTrue(
                                    r.carrier.services.parcels.size() == 2,
                                    "Carrier did not combine the orders at the farm "
                                            + r.carrier.position());
                        })
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    r.farmStock.countItem(Items.WHEAT) == 4
                                            && r.farmer.getPurse() == seller + a.price() + b.price()
                                            && r.carrier.getPurse() == courier
                                            && orders.inTransit(r.miller)
                                            && orders.inTransit(r.baker)
                                            && r.carrier.services.cargo.isEmpty(),
                                    "Wrong stock, seller payment or premature delivery commission");
                        })
                .thenWaitUntil(
                        () -> {
                            h.assertTrue(
                                    r.carrier.services.parcels.isEmpty()
                                            && !r.carrier.services.onDelivery,
                                    "The courier never finished the two-stop route "
                                            + r.carrier.position());
                        })
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    r.millStock.countItem(Items.WHEAT) == 3
                                            && r.bakeryStock.countItem(Items.WHEAT) == 5
                                            && !ModComponents.isMarked(r.millStock.getItem(0))
                                            && !ModComponents.isMarked(r.bakeryStock.getItem(0))
                                            && r.farmStock.countItem(Items.WHEAT) == 4,
                                    "Orders were swapped, resold or duplicated");
                            h.assertTrue(
                                    r.carrier.getPurse() == courier + aFee + bFee
                                            && r.miller.getPurse() == mill - a.price() - aFee
                                            && r.baker.getPurse() == bakery - b.price() - bFee
                                            && !orders.inTransit(r.baker)
                                            && !orders.inTransit(r.miller)
                                            && s.village.economy.orders(s.level).isEmpty(),
                                    "Incorrect per-order rounding, payment or release");
                            s.cleanUp();
                        })
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "local_delivery")
    public static void paidParcelSurvivesSavingAndPaysCarrierOnlyOnce(GameTestHelper h) {
        var r = new DeliveryRoute(h);
        var s = r.s;
        var board = s.village.deliveries;
        int vendor = r.farmer.getPurse(),
                buyer = r.miller.getPurse(),
                courier = r.carrier.getPurse();
        h.assertTrue(!r.request(r.miller, 3).canUse(), "Missing order");
        var order = board.order(s.level, r.miller.getUUID());
        r.carrier.moveTo(s.at(3, 2, 4), 0, 0);
        h.assertTrue(order != null && board.collect(r.carrier, order), "No paid parcel to save");
        var original = r.carrier.services.parcels.getFirst();
        var sleeping = Village.load(s.village.save());
        h.assertTrue(
                sleeping.residents().isEmpty()
                        && sleeping.deliveries.range() == 1
                        && sleeping.deliveries.committed(
                                        order.destination(), item -> item.is(Items.WHEAT))
                                == 3,
                "The village lost a paid parcel while the courier was unloaded");
        var carrierTag = r.carrier.saveWithoutId(new CompoundTag());
        var buyerTag = r.miller.saveWithoutId(new CompoundTag());
        var sellerTag = r.farmer.saveWithoutId(new CompoundTag());
        // Clear all live evidence before reloading the three entity records under their existing
        // UUIDs.
        r.carrier.services.parcels.clear();
        r.miller.services.deliveryCarrier = null;
        r.miller.services.deliveryUntil = 0;
        r.carrier.credit(40);
        r.miller.credit(40);
        r.farmer.credit(40);
        r.carrier.load(carrierTag);
        r.miller.load(buyerTag);
        r.farmer.load(sellerTag);
        h.assertTrue(
                board.inTransit(r.miller)
                        && board.hasWork(r.carrier)
                        && r.carrier.services.parcels.size() == 1
                        && r.carrier.services.cargo.isEmpty()
                        && r.carrier.getPurse() == courier
                        && r.farmer.getPurse() == vendor + order.price()
                        && !board.collect(r.carrier, order),
                "Reload duplicated a payment or lost the link to the buyer");
        var restored = r.carrier.services.parcels.getFirst();
        h.assertTrue(
                restored.buyer().equals(r.miller.getUUID())
                        && restored.destination().equals(order.destination())
                        && order.quote().seller().framePos.equals(restored.source())
                        && restored.blocks() == order.blocks()
                        && restored.price() == order.price()
                        && restored.collected() == original.collected()
                        && board.committed(order.destination(), item -> item.is(Items.WHEAT)) == 3
                        && ItemStack.matches(restored.goods(), original.goods()),
                "Parcel contents, cost or destination changed on load");
        var shelf = s.at(9, 2, 3);
        h.assertTrue(!board.deliver(r.carrier, restored, shelf), "Delivered remotely after reload");
        r.carrier.moveTo(shelf.south(), 0, 0);
        h.assertTrue(
                board.deliver(r.carrier, restored, shelf)
                        && !board.deliver(r.carrier, restored, shelf),
                "Delivered twice");
        int fee = (order.price() + 9) / 10;
        var saved = r.carrier.saveWithoutId(new CompoundTag());
        r.carrier.load(saved);
        h.assertTrue(
                !board.inTransit(r.miller)
                        && !board.hasWork(r.carrier)
                        && r.carrier.services.parcels.isEmpty()
                        && r.farmStock.countItem(Items.WHEAT) == 9
                        && r.millStock.countItem(Items.WHEAT) == 3
                        && r.miller.getPurse() == buyer - order.price() - fee
                        && r.farmer.getPurse() == vendor + order.price()
                        && r.carrier.getPurse() == courier + fee,
                "Completed delivery reappeared, duplicated goods or paid twice");
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "local_delivery")
    public static void buyerCanRetrievePaidParcelFromAnUnavailableCarrier(GameTestHelper h) {
        var route = new DeliveryRoute(h);
        var scene = route.s;
        var board = scene.village.deliveries;
        int before = route.miller.getPurse(), feeBefore = route.carrier.getPurse();
        var request = route.request(route.miller, 3);
        h.assertTrue(!request.canUse(), "Missing route");
        var order = board.order(scene.level, route.miller.getUUID());
        route.carrier.moveTo(scene.at(3, 2, 4), 0, 0);
        h.assertTrue(
                order != null && board.collect(route.carrier, order),
                "Could not collect paid stock");
        h.assertTrue(
                route.miller.spendable()
                        == before - order.price() - LocalDeliveries.fee(order.price()),
                "Buyer could spend the same coins on the trip and another purchase");
        var lot = route.carrier.services.parcels.removeFirst();
        route.carrier.services.parcels.add(
                new LocalDeliveries.Parcel(
                        lot.buyer(),
                        lot.destination(),
                        lot.goods(),
                        lot.price(),
                        scene.level.getGameTime() - 300));
        route.carrier.setNoAi(true);
        h.assertTrue(
                !board.retrieve(route.miller, route.carrier), "Remote pickup of a stranded order");
        route.miller.moveTo(scene.at(4, 2, 4), 0, 0);
        h.assertTrue(
                board.retrieve(route.miller, route.carrier)
                        && !board.retrieve(route.miller, route.carrier)
                        && route.miller.inventory.countItem(Items.WHEAT) == 3
                        && route.farmStock.countItem(Items.WHEAT) == 9
                        && route.miller.spendable() == before - order.price()
                        && route.carrier.getPurse() == feeBefore
                        && route.carrier.services.parcels.isEmpty()
                        && !board.inTransit(route.miller),
                "Self-collection duplicated the parcel or charged for delivery");
        scene.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "local_delivery")
    public static void buyersCollectWithoutCarrierOrAfterCarrierLeaves(GameTestHelper h) {
        var r = new DeliveryRoute(h);
        var s = r.s;
        int seller = r.farmer.getPurse(), mill = r.miller.getPurse(), bakery = r.baker.getPurse();
        var first = r.request(r.miller, 3);
        h.assertTrue(
                !first.canUse() && s.village.deliveries.order(s.level, r.miller.getUUID()) != null,
                "Missing initial order");
        r.carrier.discard();
        h.assertTrue(
                s.village.deliveries.order(s.level, r.miller.getUUID()) == null
                        && s.village.economy.orders(s.level).isEmpty()
                        && r.farmStock.countItem(Items.WHEAT) == 12,
                "Departed carrier kept unpaid stock reserved");
        var second = r.request(r.baker, 5);
        for (var goal : List.of(first, second)) {
            boolean ready = false;
            for (int n = 0; n < 16 && !ready; n++) ready = goal.canUse();
            h.assertTrue(ready, "Buyer did not resume self-collection");
            goal.start();
            var buyer = goal == first ? r.miller : r.baker;
            var point = s.at(3, 2, 4);
            buyer.moveTo(point.getX() + .5, point.getY(), point.getZ() + .5, 0, 0);
            goal.tick();
            goal.stop();
        }
        h.assertTrue(
                r.miller.inventory.countItem(Items.WHEAT) == 3
                        && r.baker.inventory.countItem(Items.WHEAT) == 5
                        && r.farmStock.countItem(Items.WHEAT) == 4
                        && r.farmer.getPurse() > seller
                        && r.farmer.getPurse() - seller
                                == mill + bakery - r.miller.getPurse() - r.baker.getPurse()
                        && s.village.economy.orders(s.level).isEmpty(),
                "Self-collection lost goods or charged a delivery fee");
        s.cleanUp();
        h.succeed();
    }
}
