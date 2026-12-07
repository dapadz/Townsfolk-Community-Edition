package com.eli.townsfolk.village.logistics;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** A reservation belongs to its buyer. Only the carrier holds the actual goods after collection. */
public final class LocalDeliveries {
    private final Village village;
    private final Map<UUID, Order> queue = new LinkedHashMap<>();
    private static final int MAX_STOPS = 4;
    private static final int DEFAULT_RANGE = 48;
    private int range = DEFAULT_RANGE;
    private boolean legacyCarrier;
    private final Map<UUID, Long> waiting = new LinkedHashMap<>();
    private final SupplyRoutes routes;
    private final CourierSchedule schedule;

    public int range() {
        return range;
    }

    public boolean setRange(long value) {
        if (value < 1 || value > 256) return false;
        range = (int) value;
        for (var order : List.copyOf(queue.values())) if (order.blocks <= range) cancel(order);
        return true;
    }

    public static final double REACH = 2.5;

    public LocalDeliveries(Village village) {
        this.village = village;
        routes = new SupplyRoutes(village);
        schedule = new CourierSchedule(village);
    }

    public CompoundTag save() {
        var tag = schedule.save(queue.values());
        tag.putInt("Range", range);
        tag.putBoolean("Legacy", legacyCarrier);
        return tag;
    }

    public void load(CompoundTag tag) {
        for (var order : List.copyOf(queue.values())) cancel(order);
        waiting.clear();
        // Old settlements keep local shipments running until they recruit a courier.
        legacyCarrier = !tag.contains("Range") || tag.getBoolean("Legacy");
        if (tag.contains("Range")) setRange(tag.getInt("Range"));
        schedule.load(tag);
    }

    public void background(ServerLevel level) {
        waiting.values().removeIf(t -> t + 2400 < level.getGameTime());
        if (!queue.isEmpty()) prune(level);
        if (legacyCarrier
                && village.roster.values().stream()
                        .anyMatch(r -> Profession.COURIER.key().equals(r.profession))) {
            legacyCarrier = false;
            VillageSavedData.get(level).setDirty();
        }
        schedule.tick(level);
    }

    public record Order(
            UUID buyer,
            UUID carrier,
            BlockPos destination,
            VillageEconomy.Quote quote,
            long acceptBy,
            int blocks,
            int priority) {
        public int price() {
            return quote.unitPrice() * quote.quantity();
        }
    }

    /** Preserved with the entity, outside all trading, consumption and export inventories. */
    public record Parcel(
            UUID buyer,
            BlockPos destination,
            ItemStack goods,
            int price,
            long collected,
            @Nullable BlockPos source,
            int blocks,
            boolean returning) {
        public Parcel(
                UUID buyer, BlockPos destination, ItemStack goods, int price, long collected) {
            this(buyer, destination, goods, price, collected, null, 0, false);
        }

        public CompoundTag save(HolderLookup.Provider lookup) {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("Buyer", buyer);
            tag.putLong("Workplace", destination.asLong());
            tag.put("Goods", goods.save(lookup));
            tag.putInt("Price", price);
            tag.putLong("Collected", collected);
            if (source != null) tag.putLong("Origin", source.asLong());
            tag.putInt("Blocks", blocks);
            tag.putBoolean("Return", returning);
            return tag;
        }

        public static @Nullable Parcel load(HolderLookup.Provider lookup, CompoundTag tag) {
            if (!tag.hasUUID("Buyer") || !tag.contains("Workplace")) return null;
            ItemStack goods = ItemStack.parseOptional(lookup, tag.getCompound("Goods"));
            if (goods.isEmpty()) return null;
            return new Parcel(
                    tag.getUUID("Buyer"),
                    BlockPos.of(tag.getLong("Workplace")),
                    goods,
                    Math.max(0, tag.getInt("Price")),
                    tag.getLong("Collected"),
                    tag.contains("Origin") ? BlockPos.of(tag.getLong("Origin")) : null,
                    Math.clamp(tag.getInt("Blocks"), 0, 4096),
                    tag.getBoolean("Return"));
        }
    }

    public static int fee(int price) {
        return Math.max(1, (price + 9) / 10);
    }

    public static boolean fit(TownsfolkEntity carrier) {
        return carrier.isAlive()
                && !carrier.isRemoved()
                && (carrier.getProfession() == Profession.COURIER
                        || carrier.getProfession() == Profession.CARRIER)
                && !carrier.isSleeping()
                && !carrier.isIll()
                && !carrier.isJailed()
                && !carrier.isUnderArrest()
                && !carrier.services.returningCargo
                && !ResidentRoutine.criticalHunger(carrier);
    }

    public @Nullable Building stable(TownsfolkEntity carrier) {
        var job = village.farms.get(carrier.getUUID());
        Building site =
                job == null
                        ? village.workplaces(carrier.getProfession()).stream()
                                .filter(b -> LoadedChunks.contains(carrier.level(), b.framePos))
                                .min(
                                        Comparator.comparingDouble(
                                                b -> b.doorPos.distSqr(carrier.blockPosition())))
                                .orElse(null)
                        : village.buildings.get(job.building());
        return site != null
                        && carrier.getProfession().worksAt(site.type)
                        && LoadedChunks.contains(carrier.level(), site.framePos)
                ? site
                : null;
    }

    public @Nullable TownsfolkEntity resident(ServerLevel level, UUID id) {
        return level.getEntity(id) instanceof TownsfolkEntity f
                        && f.isAlive()
                        && f.getVillage() == village
                ? f
                : null;
    }

    private boolean available(TownsfolkEntity f) {
        return (f.getProfession() == Profession.COURIER || legacyCarrier || f.services.onDelivery)
                && fit(f)
                && !f.isNoAi()
                && f.getVillage() == village
                && ResidentRoutine.phase(f) == Schedule.Activity.WORK
                && stable(f) != null
                && f.services.cargo.isEmpty();
    }

    public record Plan(
            StorageAccess.@Nullable Source source,
            int blocks,
            boolean sent,
            boolean waitForCourier) {
        public boolean self() {
            return !sent && !waitForCourier;
        }
    }

    private static final Plan DIRECT = new Plan(null, 0, false, false);
    private static final Plan RETRY = new Plan(null, 0, false, true);

    public boolean offer(
            TownsfolkEntity buyer, Building site, Predicate<ItemStack> item, int count) {
        return offer(buyer, site, item, count, b -> true);
    }

    public boolean offer(
            TownsfolkEntity buyer,
            Building site,
            Predicate<ItemStack> item,
            int count,
            Predicate<Building> supplier) {
        return plan(buyer, site, item, count, supplier, false, true).sent();
    }

    /**
     * Pick the seller first. Filtering out neighbouring farms here could send a courier across the
     * village even though the mill can collect grain from next door.
     */
    public Plan plan(
            TownsfolkEntity buyer,
            Building site,
            Predicate<ItemStack> item,
            int count,
            Predicate<Building> supplier,
            boolean critical,
            boolean dispatch) {
        UUID id = buyer.getUUID();
        if (site == null
                || site.containers.isEmpty()
                || buyer.getProfession() == Profession.CARRIER
                || buyer.getProfession() == Profession.COURIER
                || ResidentRoutine.criticalHunger(buyer)
                || village.buildings.get(site.framePos.asLong()) != site
                || !buyer.getProfession().worksAt(site.type)) return DIRECT;
        var level = (ServerLevel) buyer.level();
        if (order(level, id) != null || inTransit(buyer)) return RETRY;
        if (legacyCarrier
                && village.residents().stream()
                        .anyMatch(f -> f.getProfession() == Profession.COURIER)) {
            legacyCarrier = false;
            VillageSavedData.get(level).setDirty();
        }
        var carriers =
                village.residents().stream()
                        .filter(this::available)
                        .filter(f -> f.getProfession() == Profession.COURIER || legacyCarrier)
                        .toList();
        boolean absentCourier =
                carriers.isEmpty()
                        && village.roster.values().stream()
                                .anyMatch(
                                        r ->
                                                (Profession.COURIER.key().equals(r.profession)
                                                                || legacyCarrier
                                                                        && Profession.CARRIER
                                                                                .key()
                                                                                .equals(
                                                                                        r.profession))
                                                        && !r.unavailable
                                                        && level.getEntity(r.id) == null);
        if (carriers.isEmpty() && !absentCourier && !site.type.isVenue() && !schedule.awaiting(id))
            return DIRECT;
        ((com.eli.townsfolk.entity.ai.nav.RoadPathNavigation) buyer.getNavigation())
                .clearSearchDeferred();
        var candidate = routes.nearest(buyer, site, item, supplier);
        if (candidate == null)
            return NavigationTargets.deferred(buyer) || schedule.awaiting(id) ? RETRY : DIRECT;
        int distance = candidate.blocks();
        var source = candidate.source();
        var walk = new Plan(source, distance, false, false);
        if (distance <= range
                || !dispatch && !schedule.awaiting(id)
                || carriers.isEmpty() && !absentCourier) {
            schedule.accepted(id);
            waiting.remove(id);
            return walk;
        }
        prune(level);
        long now = level.getGameTime();
        int priority = SupplyRoutes.priority(candidate.sample(), critical);
        var chosen =
                carriers.stream()
                        .filter(f -> load(f) < MAX_STOPS)
                        .filter(f -> load(f) == 0 || compatible(f, source.seller(), site))
                        .min(
                                Comparator.comparingDouble(
                                        f ->
                                                f.distanceToSqr(source.chest().getCenter())
                                                        + 256 * load(f)
                                                        - (compatible(f, source.seller(), site)
                                                                ? 4096
                                                                : 0)))
                        .orElse(null);
        if (chosen == null) {
            long since = waiting.computeIfAbsent(id, k -> now);
            int patience = critical ? 120 : 480;
            if (now - since < patience) {
                if (absentCourier)
                    schedule.defer(level, id, site, candidate, count, priority, since + patience);
                return new Plan(source, distance, false, true);
            }
            schedule.accepted(id);
            waiting.remove(id);
            return walk;
        }
        waiting.remove(id);
        var quote =
                village.economy.quote(
                        buyer,
                        source.chest(),
                        source.seller(),
                        s -> ItemStack.isSameItemSameComponents(s, candidate.sample()),
                        Math.min(16, count),
                        new net.minecraft.world.SimpleContainer(1));
        if (quote == null) return walk;
        int price = quote.unitPrice() * quote.quantity();
        if (price + fee(price) > village.economy.workFunds(buyer)
                || !canReceive(buyer, site, quote)) {
            village.economy.cancel(id, quote);
            return walk;
        }
        queue.put(
                id,
                new Order(
                        id, chosen.getUUID(), site.framePos, quote, now + 120, distance, priority));
        schedule.accepted(id);
        VillageSavedData.get(level).setDirty();
        return new Plan(source, distance, true, false);
    }

    private boolean compatible(TownsfolkEntity carrier, Building from, Building to) {
        for (var o : queue.values()) {
            if (!o.carrier.equals(carrier.getUUID())) continue;
            var pickup = o.quote.seller().framePos;
            if (pickup.equals(from.framePos)
                    || o.destination.equals(to.framePos)
                    || pickup.closerThan(from.framePos, 32)
                            && SupplyRoutes.sameDirection(
                                    pickup, o.destination, from.framePos, to.framePos)) return true;
        }
        for (var p : carrier.services.parcels) {
            if (p.destination.equals(to.framePos)
                    || p.destination.equals(from.framePos)
                    || p.source != null
                            && p.source.closerThan(from.framePos, 32)
                            && SupplyRoutes.sameDirection(
                                    p.source, p.destination, from.framePos, to.framePos))
                return true;
        }
        return false;
    }

    public java.util.Collection<CourierSchedule.Leg> manifest() {
        return schedule.manifest();
    }

    /** Count confirmed supply exactly once, including a paid parcel in a sleeping chunk. */
    public int committed(BlockPos destination, Predicate<ItemStack> item) {
        int total = 0;
        var present = new java.util.HashSet<UUID>();
        for (var order : queue.values())
            if (order.destination.equals(destination) && item.test(order.quote.product()))
                total += order.quote.quantity();
        for (var carrier : village.residents())
            for (var parcel : carrier.services.parcels) {
                if (parcel.returning || !parcel.destination.equals(destination)) continue;
                present.add(parcel.buyer);
                if (item.test(parcel.goods)) total += parcel.goods.getCount();
            }
        for (var leg : manifest())
            if (!present.contains(leg.buyer()) && leg.to().equals(destination)) {
                var key = net.minecraft.resources.ResourceLocation.tryParse(leg.item());
                if (key == null) continue;
                var product = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(key);
                if (product.isPresent() && item.test(new ItemStack(product.get())))
                    total += leg.count();
            }
        return total;
    }

    private boolean canReceive(TownsfolkEntity buyer, Building site, VillageEconomy.Quote quote) {
        var lot = quote.product().copyWithCount(quote.quantity());
        com.eli.townsfolk.component.ModComponents.unmark(lot);
        WorkSupplies.withCost(
                lot, (long) quote.unitPrice() * quote.quantity() * WorkSupplies.COST_SCALE);
        if (WorkSupplies.room(buyer.inventory, lot)) return true;
        for (var chest : Shops.chests((ServerLevel) buyer.level(), site))
            if (WorkSupplies.room(chest, lot)) return true;
        return false;
    }

    private int load(TownsfolkEntity carrier) {
        return carrier.services.parcels.size()
                + (int)
                        queue.values().stream()
                                .filter(o -> o.carrier.equals(carrier.getUUID()))
                                .count();
    }

    public void cancel(Order order) {
        if (queue.remove(order.buyer, order)) village.economy.cancel(order.buyer, order.quote);
    }

    public void removeResident(UUID id) {
        release(id);
        schedule.removeResident(id);
        waiting.remove(id);
    }

    public void release(UUID id) {
        for (var o : List.copyOf(queue.values()))
            if (o.carrier.equals(id) || o.buyer.equals(id)) cancel(o);
    }

    private boolean valid(ServerLevel level, Order order) {
        var buyer = resident(level, order.buyer);
        var carrier = resident(level, order.carrier);
        var site = village.buildings.get(order.destination.asLong());
        var assignment = village.farms.get(order.buyer);
        return buyer != null
                && carrier != null
                && available(carrier)
                && site != null
                && !site.containers.isEmpty()
                && buyer.getProfession().worksAt(site.type)
                && (assignment == null || assignment.building() == site.framePos.asLong())
                && !buyer.isJailed()
                && !ResidentRoutine.criticalHunger(buyer)
                && (carrier.services.onDelivery || level.getGameTime() <= order.acceptBy)
                && village.economy.active(level, buyer.getUUID(), order.quote)
                && village.buildings.get(order.quote.seller().framePos.asLong())
                        == order.quote.seller()
                && order.quote.seller().containers.contains(order.quote.chest())
                && LoadedChunks.contains(level, order.quote.chest());
    }

    private void invalidate(ServerLevel level, Order order) {
        // Chunk unloading must free the real reservation, while preserving the buyer's
        // request and price ceiling. Never turn a blocked path into a second reservation.
        if (level.getGameTime() < order.quote.expires()
                && (!LoadedChunks.contains(level, order.quote.chest())
                        || !LoadedChunks.contains(level, order.destination)
                        || resident(level, order.carrier) == null
                                && village.roster.containsKey(order.carrier)
                        || resident(level, order.buyer) == null
                                && village.roster.containsKey(order.buyer)))
            schedule.defer(level, order);
        cancel(order);
    }

    private void prune(ServerLevel level) {
        for (var o : List.copyOf(queue.values())) if (!valid(level, o)) invalidate(level, o);
    }

    /** The book is read-only. Expired and personal quotes must not inherit a route. */
    public @Nullable Order reservation(UUID buyer, VillageEconomy.Quote quote) {
        var order = queue.get(buyer);
        return order != null && order.quote == quote ? order : null;
    }

    public @Nullable Order order(ServerLevel level, UUID buyer) {
        var o = queue.get(buyer);
        if (o == null || valid(level, o)) return o;
        invalidate(level, o);
        return null;
    }

    public boolean hasWork(TownsfolkEntity carrier) {
        if (!carrier.services.parcels.isEmpty()) return true;
        if (queue.isEmpty()) return false;
        prune((ServerLevel) carrier.level());
        return queue.values().stream().anyMatch(o -> o.carrier.equals(carrier.getUUID()));
    }

    public @Nullable Order next(TownsfolkEntity carrier, int capacity) {
        prune((ServerLevel) carrier.level());
        return queue.values().stream()
                .filter(o -> o.carrier.equals(carrier.getUUID()) && o.quote.quantity() <= capacity)
                .min(
                        Comparator.comparingInt(Order::priority)
                                .reversed()
                                .thenComparingDouble(
                                        o -> carrier.distanceToSqr(o.quote.chest().getCenter())))
                .orElse(null);
    }

    public boolean collect(TownsfolkEntity carrier, Order order) {
        var level = (ServerLevel) carrier.level();
        if (!order.carrier.equals(carrier.getUUID())
                || queue.get(order.buyer) != order
                || !valid(level, order)
                || !NavigationTargets.atInteraction(carrier, order.quote.chest(), null, REACH))
            return false;
        TownsfolkEntity buyer = resident(level, order.buyer);
        if (!canReceive(buyer, village.buildings.get(order.destination.asLong()), order.quote)) {
            cancel(order);
            return false;
        }
        queue.remove(order.buyer, order);
        ItemStack goods = village.economy.collectForDelivery(buyer, order.quote);
        if (goods.isEmpty()) return false;
        var parcel =
                new Parcel(
                        order.buyer,
                        order.destination,
                        goods,
                        order.quote.unitPrice() * goods.getCount(),
                        level.getGameTime(),
                        order.quote.seller().framePos,
                        order.blocks,
                        false);
        carrier.services.parcels.add(parcel);
        schedule.pickedUp(level, carrier, parcel);
        buyer.services.deliveryCarrier = carrier.getUUID();
        buyer.services.deliveryUntil = Long.MAX_VALUE;
        buyer.services.deliveryFee = fee(order.quote.unitPrice() * goods.getCount());
        return true;
    }

    public boolean inTransit(TownsfolkEntity buyer) {
        var services = buyer.services;
        schedule.reconcile(buyer);
        if (services.deliveryCarrier == null) return false;
        var level = (ServerLevel) buyer.level();
        var carrier = resident(level, services.deliveryCarrier);
        if (carrier == null
                ? schedule.travelling(buyer.getUUID())
                        || services.deliveryUntil != Long.MAX_VALUE
                                && services.deliveryUntil >= level.getGameTime()
                : carrier.services.parcels.stream()
                        .anyMatch(p -> !p.returning && p.buyer.equals(buyer.getUUID())))
            return true;
        services.deliveryCarrier = null;
        services.deliveryFee = 0;
        services.deliveryUntil = 0;
        return false;
    }

    /**
     * A buyer can walk to a stranded carrier for an already paid parcel, without a second purchase
     * or fee.
     */
    public @Nullable TownsfolkEntity stalledCarrier(TownsfolkEntity buyer) {
        if (!inTransit(buyer)) return null;
        var level = (ServerLevel) buyer.level();
        var carrier = resident(level, buyer.services.deliveryCarrier);
        if (carrier == null || carrier.services.onDelivery || carrier.isPassenger()) return null;
        for (var p : carrier.services.parcels) {
            if (!p.returning
                    && p.buyer.equals(buyer.getUUID())
                    && level.getGameTime() - p.collected >= 200
                    && WorkSupplies.room(buyer.inventory, p.goods)) return carrier;
        }
        return null;
    }

    public boolean retrieve(TownsfolkEntity buyer, TownsfolkEntity carrier) {
        if (stalledCarrier(buyer) != carrier
                || buyer.distanceToSqr(carrier) > REACH * REACH
                || !buyer.hasLineOfSight(carrier)) return false;
        for (var p : List.copyOf(carrier.services.parcels)) {
            if (!p.returning
                    && p.buyer.equals(buyer.getUUID())
                    && WorkSupplies.room(buyer.inventory, p.goods)) {
                carrier.services.parcels.remove(p);
                schedule.finished((ServerLevel) carrier.level(), p);
                buyer.services.deliveryCarrier = null;
                Village.insert(buyer.inventory, p.goods);
                village.contentsChanged();
                return true;
            }
        }
        return false;
    }

    /**
     * Hand over in person at the destination, otherwise leave usable, unmarked supplies in its
     * chest.
     */
    public boolean deliver(TownsfolkEntity carrier, Parcel parcel, BlockPos at) {
        return deliver(carrier, parcel, at, false);
    }

    boolean deliver(TownsfolkEntity carrier, Parcel parcel, BlockPos at, boolean elapsed) {
        if (!carrier.services.parcels.contains(parcel) || carrier.getVillage() != village)
            return false;
        var level = (ServerLevel) carrier.level();
        var site = village.buildings.get(parcel.destination.asLong());
        var buyer = resident(level, parcel.buyer);
        if (!parcel.returning && buyer == null && village.roster.containsKey(parcel.buyer))
            return false;
        boolean handOver =
                !elapsed
                        && !parcel.returning
                        && buyer != null
                        && carrier.distanceToSqr(buyer) <= REACH * REACH
                        && carrier.hasLineOfSight(buyer)
                        && WorkSupplies.room(buyer.inventory, parcel.goods);
        var store =
                site != null
                                && site.containers.contains(at)
                                && (elapsed && schedule.arrived(carrier, parcel)
                                        || NavigationTargets.atInteraction(
                                                carrier, at, null, REACH))
                        ? StorageAccess.container(level, at)
                        : null;
        if (!handOver && (store == null || !WorkSupplies.room(store, parcel.goods))) return false;
        ItemStack goods = parcel.goods.copy();
        var dest = handOver ? buyer.inventory : store;
        var remainder = Village.insert(dest, goods);
        if (!remainder.isEmpty()) {
            // A restricted container may reject an item even when an empty slot is visible.
            parcel.goods.setCount(remainder.getCount());
            return false;
        }
        carrier.services.parcels.remove(parcel);
        schedule.finished(level, parcel);
        if (!parcel.returning && buyer != null) {
            if (carrier.getUUID().equals(buyer.services.deliveryCarrier))
                buyer.services.deliveryCarrier = null;
            village.economy.payCarrier(level, buyer, carrier, parcel.goods, fee(parcel.price));
            if (!elapsed && store != null && parcel.source != null && !site.shopBusy)
                returnEmpties(level, carrier, parcel, store, at);
        }
        village.contentsChanged();
        return true;
    }

    /**
     * Collect only emptied, marked, unreserved packaging for this supplier. Personal stacks, tools
     * and donated buckets must stay put. Never synthesise a return.
     */
    private void returnEmpties(
            ServerLevel level,
            TownsfolkEntity carrier,
            Parcel parcel,
            net.minecraft.world.Container store,
            BlockPos at) {
        var supplier = village.buildings.get(parcel.source.asLong());
        if (supplier == null || supplier.containers.isEmpty()) return;
        var vessel = DrinkProduction.emptyVessel(parcel.goods);
        if (vessel.isEmpty()
                || !(vessel.is(Items.BUCKET)
                        || vessel.is(Items.BOWL)
                        || DrinkProduction.vessel(vessel))) return;
        int space =
                (carrier.courierCartId() >= 0 ? 32 : 16)
                        - carrier.services.parcels.stream().mapToInt(p -> p.goods.getCount()).sum();
        if (space <= 0) return;
        for (int i = 0; i < store.getContainerSize(); i++) {
            var stack = store.getItem(i);
            if (!stack.is(vessel.getItem()) || !VillageEconomy.saleStock(stack)) continue;
            int amount =
                    Math.min(
                            space,
                            Math.min(
                                    stack.getCount(),
                                    village.economy.unreserved(level, at, stack)));
            if (amount <= 0) continue;
            var sample = stack.copyWithCount(amount);
            ModComponents.unmark(sample);
            if (Shops.chests(level, supplier).stream().noneMatch(c -> WorkSupplies.room(c, sample)))
                continue;
            var cargo = store.removeItem(i, amount);
            if (cargo.isEmpty()) return;
            store.setChanged();
            ModComponents.unmark(cargo);
            carrier.services.parcels.add(
                    new Parcel(
                            parcel.buyer,
                            parcel.source,
                            cargo,
                            0,
                            level.getGameTime(),
                            parcel.destination,
                            parcel.blocks,
                            true));
            return;
        }
    }

    public void dropped(TownsfolkEntity carrier, Parcel parcel) {
        var level = (ServerLevel) carrier.level();
        schedule.finished(level, parcel);
        var buyer = resident(level, parcel.buyer);
        if (!parcel.returning
                && buyer != null
                && carrier.getUUID().equals(buyer.services.deliveryCarrier))
            buyer.services.deliveryCarrier = null;
    }
}
