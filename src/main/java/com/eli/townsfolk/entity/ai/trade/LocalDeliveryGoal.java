package com.eli.townsfolk.entity.ai.trade;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.logistics.LocalDeliveries;
import com.eli.townsfolk.village.logistics.LocalDeliveries.Order;
import com.eli.townsfolk.village.logistics.LocalDeliveries.Parcel;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;

/**
 * Local routes outrank expeditions. Each leg starts afresh so that visiting a new chest is not a
 * stuck retry.
 */
public final class LocalDeliveryGoal extends TownsfolkGoal {
    private final DeliveryMount mount;
    private final Set<BlockPos> blocked = new HashSet<>();
    private LocalDeliveries board;
    private Building stable;
    private Order pickup;
    private Parcel parcel;
    private BlockPos target;
    private boolean returning, finished;
    private int retry, ticks, stops, handling;

    public LocalDeliveryGoal(TownsfolkEntity folk) {
        super(folk);
        mount = new DeliveryMount(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (--retry > 0) return false;
        retry = 8;
        board = village() == null ? null : village().deliveries;
        boolean ready =
                board != null
                        && LocalDeliveries.fit(folk)
                        && phase() == Schedule.Activity.WORK
                        && board.hasWork(folk);
        stable = ready ? board.stable(folk) : null;
        mount.recoverInterrupted(folk.services.parcels.isEmpty() ? null : stable);
        return ready && (stable != null || !folk.services.parcels.isEmpty());
    }

    @Override
    public void start() {
        folk.services.onDelivery = true;
        ticks = stops = 0;
        finished = returning = false;
        blocked.clear();
        if (stable != null) mount.start(stable);
        next();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return !finished
                && village() != null
                && village().deliveries == board
                && LocalDeliveries.fit(folk)
                && (phase() == Schedule.Activity.WORK
                        || !folk.services.parcels.isEmpty() && phase() != Schedule.Activity.SLEEP);
    }

    private void next() {
        folk.getNavigation().stop();
        handling = 0;
        target = null;
        pickup = null;
        parcel = null;
        int load = 0;
        double distance = Double.MAX_VALUE;
        for (Parcel p : folk.services.parcels) {
            load += p.goods().getCount();
            Building site = village().buildings.get(p.destination().asLong());
            if (site == null) continue;
            for (BlockPos chest : site.containers) {
                if (blocked.contains(chest) || !LoadedChunks.contains(level(), chest)) continue;
                double d = folk.distanceToSqr(chest.getCenter());
                if (d >= distance) continue;
                var store = StorageAccess.container(level(), chest);
                if (store == null || !WorkSupplies.room(store, p.goods())) continue;
                target = chest;
                parcel = p;
                distance = d;
            }
        }
        // If a customer has no usable shelf, try handing the paid lot to the customer in person.
        if (parcel == null)
            for (Parcel p : folk.services.parcels) {
                if (p.returning()) continue;
                var owner = board.resident(level(), p.buyer());
                if (owner == null
                        || blocked.contains(owner.blockPosition())
                        || !WorkSupplies.room(owner.inventory, p.goods())) continue;
                target = owner.blockPosition();
                distance = folk.distanceToSqr(owner);
                parcel = p;
                break;
            }
        if (stops < 8 && ticks < 1500) {
            Order order = board.next(folk, (mount.hasCart() ? 32 : 16) - load);
            if (order != null
                    && folk.distanceToSqr(order.quote().chest().getCenter()) <= distance) {
                pickup = order;
                target = order.quote().chest();
                parcel = null;
            }
        }
        if (target == null) {
            returning = true;
            if (stable == null || !folk.services.parcels.isEmpty()) finished = true;
        }
        startTrip();
    }

    @Override
    public void tick() {
        if (finished) return;
        int load = 0;
        for (var p : folk.services.parcels) load += p.goods().getCount();
        folk.showCargo(mount.cartId(), load);
        if (parcel != null && !folk.services.parcels.contains(parcel)) {
            next();
            return;
        }
        if (++ticks > 3600) {
            finished = true;
            return;
        }
        if (returning) {
            if (!mount.rideTo(stable.center())) finished = true;
            return;
        }
        if (pickup != null && board.order(level(), pickup.buyer()) != pickup) {
            next();
            return;
        }
        if (target == null || !LoadedChunks.contains(level(), target)) {
            failLeg();
            return;
        }
        folk.setWorkStatus(
                Text.t(
                        pickup != null
                                ? "village.delivery.pickup"
                                : parcel.returning()
                                        ? "village.courier.return"
                                        : "village.delivery.dropoff",
                        (pickup != null ? pickup.quote().product() : parcel.goods())
                                .getHoverName()));
        if (mount.rideTo(target)) return;
        if (NavigationTargets.atInteraction(folk, target, null, LocalDeliveries.REACH)) {
            if (++handling <= 10) {
                folk.getLookControl()
                        .setLookAt(target.getX() + .5, target.getY() + .5, target.getZ() + .5);
                if (handling == 1) folk.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                return;
            }
            if (pickup != null) {
                var buyer = board.resident(level(), pickup.buyer());
                if (buyer == null || !board.collect(folk, pickup)) {
                    failLeg();
                    return;
                }
                FetchSupplyGoal.collected(buyer);
            } else if (!board.deliver(folk, parcel, target)) {
                failLeg();
                return;
            }
            stops++;
            next();
        } else if (!continueTrip(() -> approachForTrip(target, null, LocalDeliveries.REACH, .7)))
            failLeg();
    }

    private void failLeg() {
        if (pickup != null) board.cancel(pickup);
        if (target != null) blocked.add(target);
        stops++;
        next();
    }

    @Override
    public void stop() {
        mount.stop();
        folk.showCargo(-1, 0);
        folk.getNavigation().stop();
        folk.services.onDelivery = false;
        // An interrupted unpaid order is immediately available for self collection.
        if (board != null) board.release(folk.getUUID());
        retry = folk.services.parcels.isEmpty() ? 8 : 40;
        target = null;
        pickup = null;
        parcel = null;
    }
}
