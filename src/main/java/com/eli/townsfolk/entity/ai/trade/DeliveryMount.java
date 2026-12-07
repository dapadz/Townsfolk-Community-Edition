package com.eli.townsfolk.entity.ai.trade;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.OpenGateGoal;
import com.eli.townsfolk.entity.ai.RiddenGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.entity.ai.nav.RoadNodeEvaluator;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.Stock;
import com.eli.townsfolk.village.logistics.CarrierCart;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Temporary use of stable stock. The delivery inventory always stays with the carrier. */
public final class DeliveryMount {
    private static final String TRIP = "townsfolk_local_delivery_mount";
    private static final Predicate<ItemStack> SADDLE = stack -> stack.is(Items.SADDLE);
    private static final Predicate<ItemStack> DONATED =
            stack -> SADDLE.test(stack) && !ModComponents.isMarked(stack);
    private final TownsfolkEntity folk;
    private final Set<BlockPos> gates = new LinkedHashSet<>();
    private Building stable;
    private AbstractHorse horse;
    private Entity cart;
    private BlockPos origin, saddleChest, destination, parking;
    private boolean borrowed, hitched, mounted, parked, returning;
    private int deadline, replanAt, attempts, lastProgress;
    private Vec3 lastPosition;

    public DeliveryMount(TownsfolkEntity folk) {
        this.folk = folk;
    }

    private ServerLevel level() {
        return (ServerLevel) folk.level();
    }

    private boolean canRide() {
        return folk.isAlive()
                && (folk.getProfession() == Profession.CARRIER
                        || folk.getProfession() == Profession.COURIER)
                && !folk.isChild()
                && !folk.isIll()
                && !folk.isSleeping()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.mountOnCooldown()
                && folk.getHunger() >= 12;
    }

    private boolean available(AbstractHorse h) {
        return h.isAlive()
                && h.level() == folk.level()
                && !h.isBaby()
                && !h.isPassenger()
                && !h.isLeashed()
                && !h.hasCustomName()
                && !h.isInLove()
                && !h.getTags().contains(VillageManager.CARAVAN_STOCK_TAG)
                && !h.getTags().contains("townsfolk_caravan")
                && TownsfolkTags.is(h, TownsfolkTags.MOUNTS)
                && (Stock.unowned(h) || folk.getUUID().equals(h.getOwnerUUID()))
                && (!h.isVehicle() || h.getFirstPassenger() == folk);
    }

    // A horse already drawing another mod cart is busy even if nobody is in its saddle.
    private boolean pullingAnother(AbstractHorse h) {
        return !level().getEntities(
                        h,
                        h.getBoundingBox().inflate(8),
                        e -> {
                            var id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
                            if (e == cart
                                    || !id.getNamespace().equals("farm_and_charm")
                                    || !id.getPath().endsWith("cart")) return false;
                            CompoundTag tag = e.saveWithoutId(new CompoundTag());
                            return tag.hasUUID("PullingUUID")
                                    && h.getUUID().equals(tag.getUUID("PullingUUID"));
                        })
                .isEmpty();
    }

    public boolean start(Building stable) {
        if (horse != null && this.stable == stable) return true; // Recovered with a paid parcel.
        stop();
        var village = folk.getVillage();
        if (stable == null
                || !folk.getProfession().worksAt(stable.type)
                || stable.animalTypePending
                || village == null
                || village.buildings.get(stable.framePos.asLong()) != stable
                || !canRide()
                || folk.isPassenger()) return false;
        this.stable = stable;
        boolean carryingSaddle =
                folk.inventoryHas(SADDLE) || WorkSupplies.count(folk.services.supplies, SADDLE) > 0;
        if (!carryingSaddle) {
            saddleChest =
                    StorageAccess.positions(level(), stable.containers).stream()
                            .filter(
                                    p -> {
                                        var chest = StorageAccess.container(level(), p);
                                        return chest != null
                                                && WorkSupplies.count(chest, DONATED) > 0;
                                    })
                            .min(Comparator.comparingDouble(p -> p.distSqr(folk.blockPosition())))
                            .orElse(null);
        }
        // Keep a permanent expedition horse's owner and assignment. Otherwise borrow only
        // a registered member of this stable; a player's nearby horse never joins the pool.
        var candidates = new LinkedHashSet<AbstractHorse>();
        if (folk.lookup(folk.getMountId()) instanceof AbstractHorse own
                && folk.getUUID().equals(own.getOwnerUUID())) candidates.add(own);
        // A yard is a dedicated parking area, not another registered breeding pen.
        if (stable.type == BuildingType.COURIER_YARD) {
            for (var mount :
                    level().getEntitiesOfClass(
                                    AbstractHorse.class,
                                    stable.aabb(),
                                    h ->
                                            stable.ownsPointsAt(h.blockPosition())
                                                    && Stock.unowned(h)
                                                    && !Husbandry.registered(h))) {
                if (folk.getMountId() == null || mount.getUUID().equals(folk.getMountId()))
                    candidates.add(mount);
            }
        } else
            for (var animal : Husbandry.herd(level(), stable)) {
                if (animal instanceof AbstractHorse mount
                        && (folk.getMountId() == null || mount.getUUID().equals(folk.getMountId())))
                    candidates.add(mount);
            }
        var priority =
                Comparator.comparing(AbstractHorse::isSaddled)
                        .reversed()
                        .thenComparingDouble(folk::distanceToSqr);
        for (var h : candidates.stream().sorted(priority).toList()) {
            if (!available(h)
                    || !stable.ownsPointsAt(h.blockPosition())
                    || pullingAnother(h)
                    || !h.isSaddled() && !carryingSaddle && saddleChest == null
                    || village.residents().stream()
                            .anyMatch(f -> f != folk && h.getUUID().equals(f.getMountId())))
                continue;
            var wagon = CarrierCart.find(level(), stable, h);
            if (horse == null || wagon != null) {
                horse = h;
                cart = wagon;
                if (cart != null) break;
            }
        }
        if (horse == null) return false;
        origin = horse.blockPosition();
        if (horse.isSaddled()) saddleChest = null;
        borrowed = folk.getMountId() == null;
        folk.setMountId(horse.getUUID());
        var reservation = new CompoundTag();
        reservation.putUUID("Horse", horse.getUUID());
        reservation.putLong("Stable", stable.framePos.asLong());
        reservation.putLong("Origin", origin.asLong());
        reservation.putBoolean("Borrowed", borrowed);
        folk.getPersistentData().put(TRIP, reservation);
        return true;
    }

    /**
     * Vanilla restores passengers but GoalSelector starts afresh. Only this goal's reservation
     * permits touching a horse or hitch, never an expedition or player's cart.
     */
    void recoverInterrupted(Building expected) {
        var data = folk.getPersistentData();
        if (horse != null || !data.contains(TRIP, Tag.TAG_COMPOUND)) return;
        var saved = data.getCompound(TRIP);
        if (!saved.hasUUID("Horse")
                || !(folk.lookup(saved.getUUID("Horse")) instanceof AbstractHorse found)) {
            if (saved.getBoolean("Borrowed")
                    && saved.hasUUID("Horse")
                    && saved.getUUID("Horse").equals(folk.getMountId())) folk.setMountId(null);
            data.remove(TRIP);
            return;
        }
        horse = found;
        mounted = folk.getVehicle() == horse;
        borrowed = saved.getBoolean("Borrowed");
        origin = BlockPos.of(saved.getLong("Origin"));
        stable =
                folk.getVillage() == null
                        ? null
                        : folk.getVillage().buildings.get(saved.getLong("Stable"));
        if (saved.hasUUID("Cart")) {
            cart = folk.lookup(saved.getUUID("Cart"));
            hitched = cart != null;
        }
        if (expected == null
                || stable != expected
                || !stable.ownsPointsAt(origin)
                || !available(horse)
                || !canRide()
                || !horse.isSaddled()
                || !horse.getUUID().equals(folk.getMountId())
                || borrowed
                        && stable.type == BuildingType.STABLE
                        && !stable.herd.contains(horse.getUUID())
                || hitched && !hasCart()
                || pullingAnother(horse)) {
            stop();
        } else if (mounted) {
            RiddenGoal.attach(horse);
        }
    }

    /** Capacity is unlocked by a real hitch, never by a cart spotted at departure. */
    public int cartId() {
        return hitched && cart != null && cart.isAlive() ? cart.getId() : -1;
    }

    public boolean hasCart() {
        if (!hitched
                || !cart.isAlive()
                || cart.level() != horse.level()
                || cart.isVehicle()
                || cart.isPassenger()
                || cart.hasCustomName()
                || cart.distanceToSqr(horse) > 49) return false;
        var tag = cart.saveWithoutId(new CompoundTag());
        return tag.hasUUID("PullingUUID")
                && horse.getUUID().equals(tag.getUUID("PullingUUID"))
                && tag.getInt("OpenTicks") == 0
                && tag.getList("Items", Tag.TAG_COMPOUND).isEmpty();
    }

    /**
     * True owns movement this tick. False hands the last stretch to the caller until the target
     * changes.
     */
    public boolean rideTo(BlockPos target) {
        if (horse == null) return false;
        var village = folk.getVillage();
        if (target == null
                || village == null
                || village.buildings.get(stable.framePos.asLong()) != stable
                || !canRide()
                || !available(horse)
                || !horse.getUUID().equals(folk.getMountId())
                || folk.isPassenger() != mounted
                || mounted && (folk.getVehicle() != horse || !horse.isSaddled())
                || !LoadedChunks.contains(level(), target)
                || hitched && folk.tickCount % 10 == 0 && !hasCart()) return abort();
        closeGates(false);
        if (!target.equals(destination)) {
            destination = target.immutable();
            returning = target.equals(stable.center());
            Building place = village.pointBuilding(target);
            if (place == null) place = village.buildingAt(target);
            parking = returning ? origin : parkingAt(place, destination);
            parked = false;
            deadline = folk.tickCount + 1200;
            resetProgress();
            if (mounted) horse.getNavigation().stop();
            else if (!returning && target.closerToCenterThan(folk.position(), 6)) return park();
        }
        if (parked) return false;
        if (arrived()) return park();
        if (folk.tickCount >= deadline || folk.tickCount - lastProgress > 70) return abort();
        if (lastPosition.distanceToSqr(folk.position()) > 1) {
            lastPosition = folk.position();
            lastProgress = folk.tickCount;
        }
        if (!mounted) {
            if (saddleChest != null) {
                if (!NavigationTargets.atInteraction(folk, saddleChest, null, 2.8))
                    return approach(saddleChest);
                var chest = StorageAccess.container(level(), saddleChest);
                if (chest == null
                        || !WorkSupplies.room(folk.services.supplies, new ItemStack(Items.SADDLE)))
                    return abort();
                var saddle = WorkSupplies.take(chest, DONATED, 1);
                if (saddle.isEmpty()) return abort();
                WorkSupplies.keep(folk, saddle);
                saddleChest = null;
                resetProgress();
            }
            if (folk.distanceToSqr(horse) > 6.25 || !folk.hasLineOfSight(horse))
                return approach(horse.blockPosition());
            if (pullingAnother(horse) || hitched && !hasCart()) return abort();
            if (!horse.isSaddled()) {
                var saddle = WorkSupplies.take(folk.services.supplies, SADDLE, 1);
                if (saddle.isEmpty()) saddle = folk.takeFromInventory(SADDLE, 1);
                if (saddle.isEmpty()) return abort();
                horse.setTamed(true);
                horse.equipSaddle(saddle, SoundSource.NEUTRAL);
            }
            folk.getNavigation().stop();
            if (!folk.startRiding(horse, true)) return abort();
            mounted = true;
            horse.getNavigation().stop();
            RiddenGoal.attach(horse);
            if (cart != null && !hitched) {
                if (!stable.ownsPointsAt(cart.blockPosition())
                        || !CarrierCart.hitch(cart, horse, true)) return abort();
                hitched = true;
                folk.getPersistentData().getCompound(TRIP).putUUID("Cart", cart.getUUID());
            }
            resetProgress();
        }
        var navigation = horse.getNavigation();
        if (navigation.isDone() && folk.tickCount >= replanAt) {
            if (++attempts > 4) return abort();
            replanAt = folk.tickCount + 10;
            Path path = ridingPath(parking, returning ? 0 : 2);
            if (path == null || !navigation.moveTo(path, 1.05)) return abort();
            if (borrowed && !returning) village.economy.services.ride(level(), stable, folk);
        }
        openGates(navigation.getPath());
        return true;
    }

    private BlockPos parkingAt(Building place, BlockPos target) {
        if (place == null) return target;
        return place.entrances().stream()
                .map(e -> e.pos().relative(e.facing(), 3))
                .filter(chunkPosition -> LoadedChunks.contains(level(), chunkPosition))
                .min(Comparator.comparingDouble(p -> p.distSqr(horse.blockPosition())))
                .orElse(target);
    }

    private boolean arrived() {
        if (returning)
            return stable.ownsPointsAt(horse.blockPosition())
                    && origin.closerToCenterThan(horse.position(), 1.7);
        return parking.closerToCenterThan(horse.position(), 3.5)
                || destination.closerToCenterThan(horse.position(), 4);
    }

    private void resetProgress() {
        lastPosition = folk.position();
        lastProgress = folk.tickCount;
        replanAt = attempts = 0;
    }

    private boolean approach(BlockPos target) {
        if (folk.tickCount < replanAt) return true;
        RoadPathNavigation navigation = (RoadPathNavigation) folk.getNavigation();
        if (navigation.getTargetPos() != null
                && target.closerThan(navigation.getTargetPos(), 3)
                && (navigation.isInProgress() || navigation.finishInteractionApproach()))
            return true;
        Path walk = NavigationTargets.interactionPath(folk, target, null, 2.35);
        if (walk == null && navigation.searchDeferred()) {
            replanAt = folk.tickCount + 4;
            return true;
        }
        replanAt = folk.tickCount + 24;
        if (walk == null || !navigation.followInteraction(walk, .82)) return abort();
        return true;
    }

    // A horse's normal follow range rarely spans a village. Bound one non-loading
    // search per leg, using the animal's width and the rider's extra headroom.
    private Path ridingPath(BlockPos end, int reach) {
        BlockPos start = horse.blockPosition();
        if (!LoadedChunks.contains(level(), end) || start.distSqr(end) > 192 * 192) return null;
        BlockPos low =
                new BlockPos(
                        Math.min(start.getX(), end.getX()),
                        Math.min(start.getY(), end.getY()),
                        Math.min(start.getZ(), end.getZ()));
        BlockPos high =
                new BlockPos(
                        Math.max(start.getX(), end.getX()),
                        Math.max(start.getY(), end.getY()),
                        Math.max(start.getZ(), end.getZ()));
        var terrain =
                new PathNavigationRegion(
                        level(), low.offset(-16, -12, -16), high.offset(16, 12, 16));
        var route =
                new PathFinder(new MountedNodes(), 3072)
                        .findPath(terrain, horse, Set.of(end), 240, reach, 1);
        return route != null && route.canReach() ? route : null;
    }

    private static final class MountedNodes extends WalkNodeEvaluator {
        @Override
        public void prepare(PathNavigationRegion region, Mob mob) {
            super.prepare(region, mob);
            entityHeight = 3;
        }

        @Override
        public PathType getPathTypeOfMob(PathfindingContext context, int x, int y, int z, Mob mob) {
            // A trough or bale against a fence must not turn its collision top into a route out.
            for (int dx = 0; dx < entityWidth; dx++)
                for (int dz = 0; dz < entityDepth; dz++) {
                    var below = context.getBlockState(new BlockPos(x + dx, y - 1, z + dz));
                    if (below.is(BlockTags.FENCES)
                            || below.is(BlockTags.WALLS)
                            || below.getBlock() instanceof FenceGateBlock) return PathType.FENCE;
                }
            return super.getPathTypeOfMob(context, x, y, z, mob);
        }

        @Override
        public PathType getPathType(PathfindingContext context, int x, int y, int z) {
            var state = context.getBlockState(new BlockPos(x, y, z));
            if (Passages.canOpenGate(state)) return PathType.WALKABLE_DOOR;
            return super.getPathType(context, x, y, z);
        }

        @Override
        public int getNeighbors(Node[] nodes, Node from) {
            int count = super.getNeighbors(nodes, from), accepted = 0;
            for (int i = 0; i < count; i++) {
                Node next = nodes[i];
                if (next.y < from.y - 1
                        || next.type == PathType.WATER
                        || next.type == PathType.TRAPDOOR
                        || next.type == PathType.DANGER_TRAPDOOR
                        || next.type == PathType.FENCE) continue;
                if (next.type == PathType.WALKABLE
                        && !RoadNodeEvaluator.isRoad(currentContext.level(), next.asBlockPos()))
                    next.costMalus = Math.max(next.costMalus, RoadNodeEvaluator.OFF_ROAD);
                nodes[accepted++] = next;
            }
            return accepted;
        }
    }

    private void openGates(Path path) {
        if (path == null || path.isDone()) return;
        for (int i = path.getNextNodeIndex();
                i < Math.min(path.getNextNodeIndex() + 3, path.getNodeCount());
                i++) {
            BlockPos node = path.getNodePos(i);
            if (!node.closerToCenterThan(horse.position(), 3.5)) continue;
            for (BlockPos p : BlockPos.betweenClosed(node, node.offset(1, 0, 1))) {
                BlockPos gate = p.immutable();
                if (OpenGateGoal.openIfClosed(folk, gate)) gates.add(gate);
            }
        }
    }

    private void closeGates(boolean stopping) {
        if (gates.isEmpty()) return;
        gates.removeIf(
                p ->
                        (stopping || !p.closerToCenterThan(horse.position(), hitched ? 5 : 3.5))
                                && (!hitched || !cart.getBoundingBox().intersects(new AABB(p)))
                                && OpenGateGoal.closeIfClear(folk, p));
        folk.setHeldGate(gates.isEmpty() ? null : gates.iterator().next());
        if (stopping) gates.clear();
    }

    private boolean park() {
        if (mounted) {
            horse.getNavigation().stop();
            folk.stopRiding();
            mounted = false;
        }
        parked = true;
        return false;
    }

    private boolean abort() {
        stop();
        return false;
    }

    public void stop() {
        if (horse != null) {
            folk.getPersistentData().remove(TRIP);
            if (mounted && folk.getVehicle() == horse) park();
            if (hitched) CarrierCart.hitch(cart, horse, false);
            closeGates(true);
            if (borrowed && horse.getUUID().equals(folk.getMountId())) folk.setMountId(null);
            if (stable != null
                    && Profession.COURIER.worksAt(stable.type)
                    && available(horse)
                    && !horse.isVehicle()
                    && !stable.ownsPointsAt(horse.blockPosition())
                    && !pullingAnother(horse)
                    && LoadedChunks.contains(level(), origin)) {
                var path = horse.getNavigation().createPath(origin, 1, 64);
                if (path != null && path.canReach()) horse.getNavigation().moveTo(path, 1);
            }
        }
        horse = null;
        cart = null;
        stable = null;
        destination = saddleChest = null;
        borrowed = hitched = mounted = parked = false;
    }
}
