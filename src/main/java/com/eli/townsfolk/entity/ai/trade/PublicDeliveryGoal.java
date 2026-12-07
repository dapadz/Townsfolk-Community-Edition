package com.eli.townsfolk.entity.ai.trade;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.MunicipalSupply;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Carries goods required by a municipal service to its destination. */
public final class PublicDeliveryGoal extends TownsfolkGoal {
    private static final double REACH = 2.8;

    private record Order(
            BlockPos source,
            Building destination,
            ItemStack product,
            int quantity,
            int unitPrice) {}

    private Order order;
    private BlockPos target;
    private long retryAt;
    private int ticks;

    public PublicDeliveryGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        var village = village();
        if (village == null
                || folk.services.publicCargo.isEmpty() && !folk.getProfession().keepsShop()
                || phase() != Schedule.Activity.WORK
                || folk.isSleeping()
                || folk.isIll()
                || folk.isJailed()
                || folk.isUnderArrest()
                || folk.getHunger() < 12
                || level().getGameTime() < retryAt) return false;
        retryAt = level().getGameTime() + 180;
        order = null;
        if (!folk.services.publicCargo.isEmpty()) {
            target = deliveryPoint(village);
        } else {
            order = findOrder(village);
            target = order == null ? null : order.source();
        }
        return target != null;
    }

    private Order findOrder(Village village) {
        Building supplier = ProfessionBuildings.workplace(folk);
        if (supplier == null || supplier.shopBusy || !Shops.isKeeperOf(village, supplier, folk))
            return null;
        int budget = village.economy.publicCash(level());
        if (budget <= 0) return null;
        var destinations = MunicipalSupply.destinations(village);
        for (BlockPos source : supplier.containers) {
            Container stock = StorageAccess.container(level(), source);
            if (stock == null) continue;
            for (int slot = 0; slot < stock.getContainerSize(); slot++) {
                ItemStack goods = stock.getItem(slot);
                if (!VillageEconomy.saleStock(goods)) continue;
                int unit = VillageEconomy.price(goods, 1, goods.getCount());
                if (unit > budget) continue;
                for (Building destination : destinations) {
                    int need = MunicipalSupply.missing(level(), village, destination, goods);
                    int quantity =
                            Math.min(
                                    Math.min(
                                            village.economy.unreserved(level(), source, goods),
                                            need),
                                    Math.min(16, budget / unit));
                    if (quantity > 0
                            && room(destination, goods.copyWithCount(1)) != null
                            && NavigationTargets.reachable(folk, source, null)) {
                        return new Order(
                                source, destination, goods.copyWithCount(1), quantity, unit);
                    }
                }
            }
        }
        return null;
    }

    private BlockPos room(Building building, ItemStack goods) {
        if (building == null) return null;
        return StorageAccess.positions(level(), building.containers).stream()
                .filter(
                        chest -> {
                            Container container = StorageAccess.container(level(), chest);
                            return container != null && WorkSupplies.room(container, goods);
                        })
                .min(java.util.Comparator.comparingDouble(pos -> pos.distSqr(folk.blockPosition())))
                .orElse(null);
    }

    private BlockPos deliveryPoint(Village village) {
        ItemStack cargo = folk.services.publicCargo;
        Building destination =
                folk.services.publicDestination == null
                        ? null
                        : village.buildings.get(folk.services.publicDestination.asLong());
        if (destination != null
                && MunicipalSupply.missing(level(), village, destination, cargo) > 0
                && village.economy.publicCash(level(), folk.getUUID())
                        >= folk.services.publicUnitPrice) {
            if (folk.services.publicUntil > level().getGameTime())
                return room(destination, cargo.copyWithCount(1));
        }
        village.economy.releasePublic(folk.getUUID());
        folk.services.publicDestination = null;
        Building supplier = ProfessionBuildings.workplace(folk);
        BlockPos shelf = room(supplier, cargo.copyWithCount(1));
        if (shelf == null && WorkSupplies.room(folk.inventory, cargo)) {
            folk.addToInventory(cargo);
            folk.services.publicCargo = ItemStack.EMPTY;
        }
        return shelf;
    }

    @Override
    public boolean canContinueToUse() {
        return target != null
                && village() != null
                && ticks < 900
                && !folk.isIll()
                && !folk.isSleeping()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && folk.getHunger() >= 10;
    }

    @Override
    public void start() {
        ticks = 0;
        resetStuck();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (target == null || village() == null) return;
        ticks++;
        folk.setWorkStatus(Text.t("village.economy.delivering"));
        if (!NavigationTargets.atInteraction(folk, target, null, REACH)) {
            if (roadNavigation().finishInteractionApproach() && !checkStuck(100)) return;
            if (ticks % 20 == 1 && (roadNavigation().isDone() || checkStuck(100))) {
                if (walkToInteraction(target, null, REACH, .65)) resetStuck();
                else if (!NavigationTargets.deferred(folk)) target = null;
            }
            return;
        }
        roadNavigation().stop();
        if (order != null) {
            pickUp();
        } else {
            deliver();
        }
    }

    private void pickUp() {
        Village village = village();
        Building supplier = ProfessionBuildings.workplace(folk);
        if (supplier == null
                || supplier.shopBusy
                || !supplier.containers.contains(order.source())
                || MunicipalSupply.missing(level(), village, order.destination(), order.product())
                        <= 0) {
            target = null;
            return;
        }
        int quantity =
                Math.min(
                        order.quantity(),
                        village.economy.unreserved(level(), target, order.product()));
        long expires = level().getGameTime() + 6000;
        if (!village.economy.holdPublic(
                level(), folk.getUUID(), quantity * order.unitPrice(), expires)) {
            target = null;
            return;
        }
        var product = order.product();
        ItemStack cargo =
                StorageAccess.take(
                        level(),
                        List.of(target),
                        stack -> ItemStack.isSameItemSameComponents(stack, product),
                        quantity);
        if (cargo.isEmpty()) {
            village.economy.releasePublic(folk.getUUID());
            target = null;
            return;
        }
        folk.services.publicCargo = cargo;
        folk.services.publicDestination = order.destination().framePos;
        folk.services.publicUnitPrice = order.unitPrice();
        folk.services.publicUntil = expires;
        village.contentsChanged();
        order = null;
        target = deliveryPoint(village);
        ticks = 0;
    }

    private void deliver() {
        Village village = village();
        ItemStack cargo = folk.services.publicCargo;
        if (folk.services.publicDestination == null) {
            var origin = ProfessionBuildings.workplace(folk);
            if (origin != null && origin.containers.contains(target)) {
                folk.services.publicCargo = StorageAccess.put(level(), List.of(target), cargo);
                village.contentsChanged();
            }
        } else {
            var destination = village.buildings.get(folk.services.publicDestination.asLong());
            if (destination != null && destination.containers.contains(target)) {
                int need = MunicipalSupply.missing(level(), village, destination, cargo);
                Container store = StorageAccess.container(level(), target);
                int price = folk.services.publicUnitPrice;
                int count =
                        Math.min(
                                cargo.getCount(),
                                Math.min(
                                        need,
                                        village.economy.publicCash(level(), folk.getUUID())
                                                / Math.max(1, price)));
                while (count > 0
                        && (store == null || !WorkSupplies.room(store, cargo.copyWithCount(count))))
                    count--;
                if (count > 0 && price > 0) {
                    ItemStack delivery = cargo.copyWithCount(count);
                    if (village.economy.payPublicDelivery(level(), folk, delivery, price * count)) {
                        Village.insert(store, delivery);
                        cargo.shrink(count);
                        if (cargo.isEmpty()) folk.services.publicCargo = ItemStack.EMPTY;
                        village.contentsChanged();
                    }
                }
            }
            village.economy.releasePublic(folk.getUUID());
            folk.services.publicDestination = null;
        }
        target = null;
    }

    @Override
    public void stop() {
        folk.getNavigation().stop();
        target = null;
        order = null;
    }
}
