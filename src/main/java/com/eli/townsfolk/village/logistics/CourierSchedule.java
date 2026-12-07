package com.eli.townsfolk.village.logistics;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;

/**
 * Only the courier entity owns the paid stack. A village keeps a manifest and travel clock, never a
 * second item stack. Unpaid requests are re-quoted on load.
 */
public final class CourierSchedule {
    private final Village town;
    private final Map<UUID, Request> requests = new LinkedHashMap<>();
    private final Map<UUID, Leg> legs = new LinkedHashMap<>();

    private record Request(
            UUID buyer,
            long destination,
            long source,
            String product,
            int count,
            int unit,
            int priority,
            long until) {
        static Request of(LocalDeliveries.Order order) {
            var quote = order.quote();
            return new Request(
                    order.buyer(),
                    order.destination().asLong(),
                    quote.seller().framePos.asLong(),
                    AgriculturalDemand.id(quote.product()),
                    quote.quantity(),
                    quote.unitPrice(),
                    order.priority(),
                    quote.expires());
        }

        CompoundTag tag() {
            var t = new CompoundTag();
            t.putUUID("Buyer", buyer);
            t.putLong("To", destination);
            t.putLong("From", source);
            t.putString("Product", product);
            t.putInt("Count", count);
            t.putInt("Unit", unit);
            t.putInt("Priority", priority);
            t.putLong("Until", until);
            return t;
        }
    }

    public record Leg(
            UUID buyer,
            UUID courier,
            BlockPos from,
            BlockPos to,
            String item,
            int count,
            int price,
            int blocks,
            long collected,
            long eta,
            boolean remote) {
        CompoundTag tag() {
            var t = new CompoundTag();
            t.putUUID("Buyer", buyer);
            t.putUUID("Courier", courier);
            t.putLong("From", from.asLong());
            t.putLong("To", to.asLong());
            t.putString("Product", item);
            t.putInt("Count", count);
            t.putInt("Price", price);
            t.putInt("Blocks", blocks);
            t.putLong("Collected", collected);
            t.putLong("ETA", eta);
            t.putBoolean("Remote", remote);
            return t;
        }

        boolean matches(TownsfolkEntity f, LocalDeliveries.Parcel p) {
            return !p.returning()
                    && courier.equals(f.getUUID())
                    && collected == p.collected()
                    && buyer.equals(p.buyer())
                    && to.equals(p.destination())
                    && item.equals(AgriculturalDemand.id(p.goods()));
        }

        Leg remote(boolean value) {
            return new Leg(
                    buyer, courier, from, to, item, count, price, blocks, collected, eta, value);
        }
    }

    CourierSchedule(Village town) {
        this.town = town;
    }

    void accepted(UUID buyer) {
        requests.remove(buyer);
    }

    boolean awaiting(UUID id) {
        return requests.containsKey(id);
    }

    void defer(ServerLevel level, LocalDeliveries.Order order) {
        requests.put(order.buyer(), Request.of(order));
        VillageSavedData.get(level).setDirty();
    }

    void defer(
            ServerLevel level,
            UUID id,
            Building site,
            SupplyRoutes.Candidate source,
            int count,
            int priority,
            long until) {
        if (requests.containsKey(id)) return;
        requests.put(
                id,
                new Request(
                        id,
                        site.framePos.asLong(),
                        source.source().seller().framePos.asLong(),
                        AgriculturalDemand.id(source.sample()),
                        Math.min(16, count),
                        source.price(),
                        priority,
                        until));
        VillageSavedData.get(level).setDirty();
    }

    boolean travelling(UUID buyer) {
        return legs.containsKey(buyer);
    }

    void removeResident(UUID id) {
        requests.remove(id);
        legs.values().removeIf(leg -> id.equals(leg.courier()));
    }

    void reconcile(TownsfolkEntity buyer) {
        var leg = legs.get(buyer.getUUID());
        if (leg == null) return;
        // The entity and village can be loaded in either order. The manifest restores
        // only the buyer's link, never a stack or an additional debit.
        buyer.services.deliveryCarrier = leg.courier();
        buyer.services.deliveryUntil = Long.MAX_VALUE;
        buyer.services.deliveryFee = LocalDeliveries.fee(leg.price());
    }

    Collection<Leg> manifest() {
        return legs.values();
    }

    void pickedUp(ServerLevel level, TownsfolkEntity f, LocalDeliveries.Parcel p) {
        int ticksPerBlock = f.courierCartId() >= 0 || f.getMountId() != null ? 4 : 7;
        long arrival = p.collected() + Math.max(40, ticksPerBlock * p.blocks());
        legs.put(
                p.buyer(),
                new Leg(
                        p.buyer(),
                        f.getUUID(),
                        p.source(),
                        p.destination(),
                        AgriculturalDemand.id(p.goods()),
                        p.goods().getCount(),
                        p.price(),
                        p.blocks(),
                        p.collected(),
                        arrival,
                        false));
        VillageSavedData.get(level).setDirty();
    }

    void finished(ServerLevel level, LocalDeliveries.Parcel p) {
        if (!p.returning() && legs.remove(p.buyer()) != null)
            VillageSavedData.get(level).setDirty();
    }

    boolean arrived(TownsfolkEntity f, LocalDeliveries.Parcel p) {
        var leg = legs.get(p.buyer());
        return leg != null
                && leg.remote()
                && leg.matches(f, p)
                && f.level().getGameTime() >= leg.eta();
    }

    private boolean remote(ServerLevel level, BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        int n = 1 + Math.max(Math.abs(dx), Math.abs(dz)) / 8;
        if (n > 512) return true;
        for (int i = 0; i <= n; i++)
            if (!level.isPositionEntityTicking(from.offset(dx * i / n, 0, dz * i / n))) return true;
        return false;
    }

    void tick(ServerLevel level) {
        if (legs.isEmpty() && requests.isEmpty()) return;
        for (var leg : List.copyOf(legs.values())) {
            var f = town.deliveries.resident(level, leg.courier());
            boolean inactive =
                    f == null
                            || !level.isPositionEntityTicking(f.blockPosition())
                            || remote(level, f.blockPosition(), leg.to());
            // If simulation resumes before the ETA, finish this trip on foot or on horseback.
            if (inactive != leg.remote() && (inactive || level.getGameTime() < leg.eta())) {
                leg = leg.remote(inactive);
                legs.put(leg.buyer(), leg);
                VillageSavedData.get(level).setDirty();
            }
            if (f == null) continue;
            boolean present = false;
            for (var p : f.services.parcels)
                if (leg.matches(f, p)) {
                    present = true;
                    break;
                }
            if (!present) {
                legs.remove(leg.buyer());
                VillageSavedData.get(level).setDirty();
                continue;
            }
            if (!leg.remote() || level.getGameTime() < leg.eta() || !LocalDeliveries.fit(f))
                continue;
            var target = town.buildings.get(leg.to().asLong());
            if (target == null || !BuildingScanner.contentsLoaded(level, target)) continue;
            for (var parcel : List.copyOf(f.services.parcels)) {
                if (!leg.matches(f, parcel)) continue;
                for (var at : target.containers)
                    if (town.deliveries.deliver(f, parcel, at, true)) break;
                break;
            }
        }
        // Physical checkout is still required, with no price increase, stale assignment or
        // duplicate order.
        for (var r : List.copyOf(requests.values())) {
            var buyer = town.deliveries.resident(level, r.buyer());
            var target = town.buildings.get(r.destination());
            var seller = town.buildings.get(r.source());
            var job = town.farms.get(r.buyer());
            if (r.until() < level.getGameTime()
                    || target == null
                    || seller == null
                    || job == null
                    || job.building() != r.destination()
                    || travelling(r.buyer())) {
                requests.remove(r.buyer());
                continue;
            }
            if (buyer == null
                    || !BuildingScanner.contentsLoaded(level, seller)
                    || !BuildingScanner.contentsLoaded(level, target)) continue;
            var board = town.deliveries;
            if (board.order(level, r.buyer()) != null || board.inTransit(buyer)) {
                requests.remove(r.buyer());
                continue;
            }
            // Temporarily release the pending flag for this check only. A now-empty
            // seller must not keep the buyer waiting on an obsolete reservation.
            requests.remove(r.buyer());
            var restored =
                    board.plan(
                            buyer,
                            target,
                            s -> AgriculturalDemand.id(s).equals(r.product()),
                            r.count(),
                            b -> b == seller,
                            r.priority() == 2,
                            true);
            if (restored.sent()) {
                var order = board.order(level, r.buyer());
                if (order != null && order.quote().unitPrice() > r.unit()) board.cancel(order);
            } else if (restored.waitForCourier()) requests.put(r.buyer(), r);
            VillageSavedData.get(level).setDirty();
        }
    }

    CompoundTag save(Collection<LocalDeliveries.Order> queue) {
        var result = new CompoundTag();
        var parcels = new ListTag();
        for (var leg : legs.values()) parcels.add(leg.tag());
        result.put("Legs", parcels);
        var unpaid = new ListTag();
        for (var request : requests.values()) unpaid.add(request.tag());
        for (var order : queue) unpaid.add(Request.of(order).tag());
        result.put("Requests", unpaid);
        return result;
    }

    void load(CompoundTag t) {
        requests.clear();
        legs.clear();
        var saved = t.getList("Legs", 10);
        for (int i = 0; i < saved.size(); i++) {
            var n = saved.getCompound(i);
            if (!n.hasUUID("Buyer") || !n.hasUUID("Courier")) continue;
            var buyer = n.getUUID("Buyer");
            legs.put(
                    buyer,
                    new Leg(
                            buyer,
                            n.getUUID("Courier"),
                            BlockPos.of(n.getLong("From")),
                            BlockPos.of(n.getLong("To")),
                            n.getString("Product"),
                            n.getInt("Count"),
                            n.getInt("Price"),
                            n.getInt("Blocks"),
                            n.getLong("Collected"),
                            n.getLong("ETA"),
                            n.getBoolean("Remote")));
        }
        var pending = t.getList("Requests", 10);
        for (int i = 0; i < pending.size(); i++) {
            var n = pending.getCompound(i);
            if (!n.hasUUID("Buyer") || n.getInt("Count") < 1) continue;
            var buyer = n.getUUID("Buyer");
            if (!legs.containsKey(buyer))
                requests.put(
                        buyer,
                        new Request(
                                buyer,
                                n.getLong("To"),
                                n.getLong("From"),
                                n.getString("Product"),
                                n.getInt("Count"),
                                n.getInt("Unit"),
                                n.getInt("Priority"),
                                n.getLong("Until")));
        }
    }
}
