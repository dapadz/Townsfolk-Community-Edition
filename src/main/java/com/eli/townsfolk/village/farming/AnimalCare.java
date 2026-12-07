package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.LivestockMarket;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.world.LoadedChunks;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.BabyEntitySpawnEvent;
import org.jspecify.annotations.Nullable;

/**
 * Farm &amp; Charm compatibility. The real containers, block states and animal tracker own their
 * respective stocks.
 */
@EventBusSubscriber(modid = "townsfolk")
public final class AnimalCare {
    private static final ResourceLocation FEEDER =
            ResourceLocation.parse("farm_and_charm:feeding_trough");
    private static final ResourceLocation DRINKER =
            ResourceLocation.parse("farm_and_charm:water_trough");
    private static final ResourceLocation COOP =
            ResourceLocation.parse("farm_and_charm:chicken_coop");
    private static final String FED = "townsfolk_fed_day";
    private static final double REACH = 2.8;
    private static final Predicate<ItemStack> WATER = stack -> stack.is(Items.WATER_BUCKET);
    private static final Predicate<ItemStack> BUCKET = stack -> stack.is(Items.BUCKET);

    private record Check(long tick, boolean enclosed) {}

    private static final Map<Building, Check> CHECKS = new WeakHashMap<>();

    private AnimalCare() {}

    public record Status(
            int feeders, int feed, int drinkers, int water, int coops, int birds, int eggs) {}

    public static boolean available() {
        return ModList.get().isLoaded("farm_and_charm");
    }

    public static boolean automatic(Building farm) {
        return !farm.animalTypePending
                && available()
                && (Husbandry.livestock(farm.type) || farm.type == BuildingType.STABLE);
    }

    private static boolean is(BlockState state, ResourceLocation id) {
        return id.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    public static boolean station(BlockState state) {
        return available()
                && (is(state, FEEDER)
                        || is(state, DRINKER)
                        || is(state, COOP)
                        || PenWater.source(state));
    }

    public static boolean enclosed(ServerLevel level, Building farm) {
        boolean valid = !farm.animalTypePending && AnimalEnclosure.check(level, farm);
        CHECKS.put(farm, new Check(level.getGameTime(), valid));
        return valid;
    }

    /**
     * Reuse one floor scan when evaluating all candidates in a herd. Births recheck the pen
     * directly.
     */
    public static boolean enclosedForWork(ServerLevel level, Building farm) {
        if (farm.animalTypePending) return false;
        var result = CHECKS.get(farm);
        return result != null && result.tick() == level.getGameTime()
                ? result.enclosed()
                : enclosed(level, farm);
    }

    public static boolean equipped(ServerLevel level, Building farm) {
        if (farm.animalTypePending) return false;
        if (!automatic(farm)) return true;
        boolean food = false, water = false;
        for (BlockPos pos : farm.workstations) {
            if (!LoadedChunks.contains(level, pos) || !farm.ownsPointsAt(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (is(state, FEEDER) && level.getBlockEntity(pos) instanceof Container) food = true;
            if (is(state, DRINKER) && waterLevel(state) >= 0) water = true;
            if (food && water) return true;
        }
        return false;
    }

    static int waterLevel(BlockState state) {
        return state.getBlock().getStateDefinition().getProperty("level")
                        instanceof IntegerProperty level
                ? state.getValue(level)
                : -1;
    }

    public static Status status(ServerLevel level, Building farm) {
        int feeders = 0, feed = 0, drinkers = 0, water = 0, coops = 0, birds = 0, eggs = 0;
        for (BlockPos pos : farm.workstations) {
            if (!LoadedChunks.contains(level, pos) || !farm.ownsPointsAt(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (is(state, FEEDER) && level.getBlockEntity(pos) instanceof Container store) {
                feeders++;
                feed += store.getItem(0).getCount();
            } else if (is(state, DRINKER)) {
                drinkers++;
                water += Math.max(0, waterLevel(state));
            } else if (is(state, COOP) && level.getBlockEntity(pos) != null) {
                var data = level.getBlockEntity(pos).saveWithoutMetadata(level.registryAccess());
                coops++;
                birds += data.getList("Chickens", Tag.TAG_COMPOUND).size();
                // The hopper-facing slot reports a single egg even when there are more.
                eggs += data.getInt("EggCount");
            }
        }
        return new Status(feeders, feed, drinkers, water, coops, birds, eggs);
    }

    public static int housedBirds(ServerLevel level, Building farm) {
        return birds(level, farm, false, null);
    }

    public static int housedAdults(ServerLevel level, Building farm) {
        return birds(level, farm, true, null);
    }

    public static Set<UUID> housedIds(ServerLevel level, Building farm) {
        Set<UUID> captured = new HashSet<>();
        birds(level, farm, false, captured);
        return captured;
    }

    private static int birds(
            ServerLevel level, Building farm, boolean adultsOnly, @Nullable Set<UUID> captured) {
        if (farm.type != BuildingType.CHICKEN_COOP || !available()) return 0;
        int count = 0;
        for (BlockPos pos : farm.workstations) {
            if (!LoadedChunks.contains(level, pos)
                    || !farm.ownsPointsAt(pos)
                    || !is(level.getBlockState(pos), COOP)) continue;
            var coop = level.getBlockEntity(pos);
            if (coop == null) continue;
            var stored =
                    coop.saveWithoutMetadata(level.registryAccess())
                            .getList("Chickens", Tag.TAG_COMPOUND);
            for (int i = 0; i < stored.size(); i++) {
                var data = stored.getCompound(i);
                if (!adultsOnly || data.getInt("Age") >= 0) count++;
                if (captured != null && data.hasUUID("CapturedUUID"))
                    captured.add(data.getUUID("CapturedUUID"));
            }
        }
        return count;
    }

    // The dependency is optional. Reading its public mixin avoids serialising every animal on every
    // scan.
    private record Tracker(Method get, Method level, Method counter, Method feed, Method lastFed) {
        static Tracker find() {
            if (!available()) return null;
            try {
                var get = Animal.class.getMethod("farm_and_charm$getSaturationTracker");
                var type = get.getReturnType();
                return new Tracker(
                        get,
                        type.getMethod("level"),
                        type.getMethod("foodCounter"),
                        type.getMethod("feedDirectly", Animal.class, int.class),
                        type.getMethod("getLastFedTick"));
            } catch (ReflectiveOperationException missing) {
                return null;
            }
        }
    }

    private static final class OptionalTracker {
        static final Tracker API = Tracker.find();
    }

    private static boolean saturated(Animal animal, long since) {
        Tracker api = OptionalTracker.API;
        if (api != null) {
            try {
                Object tracker = api.get.invoke(animal);
                return (since == Long.MIN_VALUE || (long) api.lastFed.invoke(tracker) >= since)
                        && ((int) api.level.invoke(tracker) > 0
                                || (int) api.counter.invoke(tracker) > 0);
            } catch (ReflectiveOperationException ignored) {
                // Older versions may expose only the saved saturation data.
            }
        }
        var state = animal.saveWithoutId(new CompoundTag()).getCompound("FarmAndCharmSaturation");
        return state.getLong("SaturationLastFed") >= since
                && (state.getInt("SaturationLevel") > 0 || state.getInt("SaturationCounter") > 0);
    }

    public static boolean fed(ServerLevel level, Animal animal) {
        return fed(level, animal, true);
    }

    public static boolean fed(ServerLevel level, Animal animal, boolean remember) {
        var data = animal.getPersistentData();
        long day = Calendar.day(level);
        if (data.contains(FED) && data.getLong(FED) == day) return true;
        if (!available()) return false;
        // Farm & Charm gives every animal a tracker but only ticks decay on these four species.
        // For all others an old full tracker cannot permanently replace daily rations.
        var type = animal.getType();
        boolean decays =
                type == EntityType.COW
                        || type == EntityType.PIG
                        || type == EntityType.SHEEP
                        || type == EntityType.CHICKEN;
        long since =
                decays || animal.isInLove()
                        ? Long.MIN_VALUE
                        : level.getGameTime() - VillageClock.get(level).progress();
        if (!saturated(animal, since)) return false;
        if (remember) data.putLong(FED, day);
        return true;
    }

    /** Called only after a worker has actually spent a ration by hand. */
    public static void markFed(ServerLevel level, Animal animal) {
        if (fed(level, animal)) return;
        animal.getPersistentData().putLong(FED, Calendar.day(level));
        Tracker api = OptionalTracker.API;
        if (api != null) {
            try {
                api.feed.invoke(api.get.invoke(animal), animal, 5);
            } catch (ReflectiveOperationException ignored) {
                // The daily marker remains authoritative for hand-fed animals.
            }
        }
    }

    public static boolean ready(ServerLevel level, Building farm, Animal animal) {
        if (farm.animalTypePending || !fed(level, animal)) return false;
        if (!automatic(farm)) return true;
        for (BlockPos pos : farm.workstations) {
            if (!LoadedChunks.contains(level, pos) || !farm.ownsPointsAt(pos)) continue;
            var state = level.getBlockState(pos);
            if (is(state, DRINKER) && waterLevel(state) > 0) return true;
        }
        return false;
    }

    /**
     * Farm &amp; Charm itself enters love mode on eating. The final birth check also covers
     * simultaneous pairs.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBirth(BabyEntitySpawnEvent event) {
        if (event.getChild() != null
                && event.getParentA() instanceof Animal first
                && event.getParentB() instanceof Animal second
                && first.level() instanceof ServerLevel level
                && !Husbandry.allowBirth(level, first, second, event.getChild()))
            event.setCanceled(true);
    }

    private static final class Pairing {
        int ready, hungry, courting;
    }

    private static int demand(
            ServerLevel level, Building farm, List<Animal> herd, int remainingBirths) {
        int needed = 0;
        var groups = new HashMap<EntityType<?>, Pairing>();
        for (var animal : herd) {
            if (!animal.isAlive() || animal.isBaby() || !farm.ownsPointsAt(animal.blockPosition()))
                continue;
            boolean hungry = !fed(level, animal);
            if (hungry) needed++;
            if (!farm.breedAnimals
                    || remainingBirths == 0
                    || animal.getAge() != 0
                    || !Husbandry.safe(animal)) continue;
            if (animal instanceof AbstractHorse horse
                    && (!horse.isTamed()
                            || horse.getType() == EntityType.MULE
                            || horse.getHealth() < horse.getMaxHealth())) continue;
            var group = groups.computeIfAbsent(animal.getType(), ignored -> new Pairing());
            if (animal.isInLove()) group.courting++;
            else if (hungry) group.hungry++;
            else group.ready++;
        }
        // A trough meal itself starts courtship. Count only unmatched parents, as pending pairs
        // have already reserved their space. A lone adult must never trigger repeated extra meals.
        for (var group : groups.values()) {
            int included = group.hungry + group.courting % 2;
            int pairs = Math.min(remainingBirths, (group.ready + included) / 2);
            needed += Math.max(0, 2 * pairs - included);
            remainingBirths -= pairs;
        }
        return needed;
    }

    private static boolean has(TownsfolkEntity worker, Predicate<ItemStack> test) {
        return worker.inventoryHas(test) || WorkSupplies.count(worker.services.supplies, test) > 0;
    }

    private static boolean obtain(
            TownsfolkEntity worker, Building farm, Predicate<ItemStack> test) {
        return has(worker, test)
                || WorkSupplies.obtain(worker, farm, new WorkSupplies.Input(test, 1));
    }

    private static ItemStack take(TownsfolkEntity worker, Predicate<ItemStack> test, int amount) {
        var stack = WorkSupplies.take(worker.services.supplies, test, amount);
        return stack.isEmpty() ? worker.takeFromInventory(test, amount) : stack;
    }

    private static void returnBucket(TownsfolkEntity worker, ItemStack bucket) {
        if (WorkSupplies.room(worker.services.supplies, bucket)) WorkSupplies.keep(worker, bucket);
        else {
            var rest = worker.addToInventory(bucket);
            if (!rest.isEmpty()) worker.spawnAtLocation(rest);
        }
    }

    private static Predicate<ItemStack> ration(Building farm, List<Animal> herd, Container store) {
        boolean llamas =
                farm.type == BuildingType.STABLE
                        && herd.stream().anyMatch(a -> a.getType() == EntityType.LLAMA);
        return stack ->
                Husbandry.acceptsFood(farm.type, stack)
                        && store.canPlaceItem(0, stack)
                        && (!llamas
                                || stack.is(ModItems.MIXED_FEED.get())
                                || stack.is(ItemTags.LLAMA_FOOD));
    }

    public static boolean carriesWater(TownsfolkEntity worker) {
        return has(worker, WATER);
    }

    public static boolean dry(ServerLevel level, Building farm) {
        if (!automatic(farm)) return false;
        boolean found = false;
        for (var p : farm.workstations) {
            if (!LoadedChunks.contains(level, p) || !farm.ownsPointsAt(p)) continue;
            var state = level.getBlockState(p);
            if (!is(state, DRINKER)) continue;
            if (waterLevel(state) > 0) return false;
            found = true;
        }
        return found;
    }

    public static net.minecraft.network.chat.Component activity(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (is(state, DRINKER)) return Text.t("village.herd.pouring");
        if (PenWater.source(state)) return Text.t("village.herd.draw");
        return Text.t("village.animals.tend");
    }

    public static @Nullable BlockPos findMaintenance(
            TownsfolkEntity worker, Building farm, List<Animal> herd, int remainingBirths) {
        if (!automatic(farm) || !(worker.level() instanceof ServerLevel level)) return null;
        int needed = demand(level, farm, herd, remainingBirths);
        List<BlockPos> feeders = new ArrayList<>();
        BlockPos water = null, eggs = null;
        PenWater supply = PenWater.of(farm);
        long now = level.getGameTime();
        boolean dry = false, stocked = false;
        int lowest = 3;
        for (BlockPos pos : farm.workstations) {
            if (!LoadedChunks.contains(level, pos) || !farm.ownsPointsAt(pos)) continue;
            var state = level.getBlockState(pos);
            if (is(state, FEEDER) && level.getBlockEntity(pos) instanceof Container store) {
                needed -= store.getItem(0).getCount();
                if (store.getItem(0).getCount() < store.getMaxStackSize()) feeders.add(pos);
            } else if (is(state, DRINKER)) {
                int units = waterLevel(state);
                if (units == 0) dry = true;
                if (units > 0) stocked = true;
                if (units >= 0 && units < lowest && !supply.skip(pos, now)) {
                    water = pos;
                    lowest = units;
                }
            } else if (farm.type == BuildingType.CHICKEN_COOP
                    && is(state, COOP)
                    && level.getBlockEntity(pos) instanceof Container coop
                    && !coop.isEmpty()) eggs = pos;
        }
        if (!dry || stocked) supply.progress();
        // A missing feed order must not stall refills at a single level.
        if (water != null
                && (lowest == 0 || needed <= 0 || has(worker, WATER) || now >= supply.topUpAt)) {
            if (has(worker, WATER)) {
                supply.progress();
                return water;
            }
            BlockPos source = supply.find(level, farm, worker);
            if (source != null && has(worker, BUCKET)
                    || lowest == 0
                            && obtain(worker, farm, source == null ? WATER : WATER.or(BUCKET))) {
                supply.progress();
                return has(worker, WATER) ? water : source;
            }
        }
        if (dry && !stocked) {
            var village = worker.getVillage();
            if (village != null
                    && (village.deliveries.inTransit(worker)
                            || village.deliveries.order(level, worker.getUUID()) != null)) {
                supply.progress();
                worker.setWorkStatus(Text.t("village.delivery.wait"));
            } else if (supply.unavailable(now)) worker.setWorkStatus(Text.t("village.care.water"));
            else worker.setWorkStatus(Text.t("village.animals.tend"));
        }
        if (needed > 0 && !feeders.isEmpty()) {
            feeders.sort(Comparator.comparingDouble(p -> p.distSqr(worker.blockPosition())));
            for (BlockPos pos : feeders) {
                var store = (Container) level.getBlockEntity(pos);
                if (store == null) continue;
                var compatible = ration(farm, herd, store);
                if (has(worker, compatible)) return pos;
                int amount =
                        Math.min(needed, store.getMaxStackSize() - store.getItem(0).getCount());
                if (amount > 0
                        && (WorkSupplies.obtain(
                                        worker, farm, new WorkSupplies.Input(compatible, amount))
                                || has(worker, compatible))) return pos;
            }
            worker.setWorkStatus(Text.t("village.care.feed"));
        }
        if (eggs != null && WorkSupplies.outputRoom(worker, farm, new ItemStack(Items.EGG)))
            return eggs;
        return null;
    }

    public static boolean unreachable(ServerLevel level, Building farm, BlockPos pos) {
        if (!LoadedChunks.contains(level, pos)) return false;
        var state = level.getBlockState(pos);
        if (!is(state, DRINKER) && !PenWater.source(state)) return false;
        PenWater.of(farm).avoid(pos, level.getGameTime());
        return true;
    }

    /** Recheck the target after walking. No items are removed during route planning. */
    public static boolean maintain(TownsfolkEntity worker, Building farm, BlockPos target) {
        if (!(worker.level() instanceof ServerLevel level)
                || !automatic(farm)
                || !LoadedChunks.contains(level, target)
                || !NavigationTargets.atInteraction(worker, target, null, REACH)) return false;
        var state = level.getBlockState(target);
        if (PenWater.source(state)) {
            var bucket = take(worker, BUCKET, 1);
            return !bucket.isEmpty() && fill(level, farm, worker, target, bucket);
        }
        if (!farm.ownsPointsAt(target) || !farm.workstations.contains(target)) return false;
        if (is(state, COOP)
                && farm.type == BuildingType.CHICKEN_COOP
                && level.getBlockEntity(target) instanceof Container coop) {
            if (!WorkSupplies.outputRoom(worker, farm, new ItemStack(Items.EGG))) return false;
            ItemStack eggs = coop.removeItem(0, 1);
            if (eggs.isEmpty()) return false;
            WorkSupplies.product(worker, farm, eggs);
            level.sendBlockUpdated(target, state, state, 3);
            return true;
        }
        if (is(state, DRINKER)) return pour(worker, level, farm, target, state);
        if (!is(state, FEEDER) || !(level.getBlockEntity(target) instanceof Container store))
            return false;
        var herd = Husbandry.herd(level, farm);
        int births =
                Math.max(
                        0,
                        LivestockMarket.target(farm)
                                - Husbandry.count(level, farm, herd)
                                - Husbandry.pending(herd));
        int needed = demand(level, farm, herd, births) - status(level, farm).feed();
        int room = Math.min(needed, store.getMaxStackSize() - store.getItem(0).getCount());
        if (room <= 0) return false;
        var old = store.getItem(0);
        var food = take(worker, ration(farm, herd, store), room);
        if (food.isEmpty()) return false;
        store.setItem(0, new ItemStack(food.getItem(), old.getCount() + food.getCount()));
        store.setChanged();
        var village = worker.getVillage();
        if (village != null) village.economy.useForWork(worker, food);
        return true;
    }

    private static boolean fill(
            ServerLevel level,
            Building farm,
            TownsfolkEntity worker,
            BlockPos source,
            ItemStack bucket) {
        var full =
                WorkSupplies.withCost(new ItemStack(Items.WATER_BUCKET), WorkSupplies.cost(bucket));
        if (!WorkSupplies.room(worker.services.supplies, full)
                && !WorkSupplies.room(worker.inventory, full)) {
            returnBucket(worker, bucket);
            return false;
        }
        var supply = PenWater.of(farm);
        boolean filled = supply.draw(level, farm, worker, source, bucket);
        if (!filled)
            supply.retryDraw(
                    source, level.getGameTime(), PenWater.well(level.getBlockState(source)));
        returnBucket(worker, filled ? full : bucket);
        return filled;
    }

    /**
     * A missed shift may refill one empty trough. Revalidate every real input before consuming a
     * bucket.
     */
    public static boolean refillOffline(
            ServerLevel level, Building farm, TownsfolkEntity worker, List<Container> stores) {
        if (!automatic(farm)
                || worker.level() != level
                || !BuildingScanner.contentsLoaded(level, farm)) return false;
        for (BlockPos pos : farm.workstations) {
            if (!farm.ownsPointsAt(pos) || !LoadedChunks.contains(level, pos)) continue;
            var state = level.getBlockState(pos);
            if (!is(state, DRINKER)
                    || waterLevel(state) != 0
                    || PenWater.of(farm).skip(pos, level.getGameTime())) continue;
            if (!has(worker, WATER) && !storedBucket(worker, stores, WATER)) {
                var source = PenWater.of(farm).find(level, farm, worker);
                if (source == null || !has(worker, BUCKET) && !storedBucket(worker, stores, BUCKET))
                    return false;
                var bucket = take(worker, BUCKET, 1);
                if (bucket.isEmpty() || !fill(level, farm, worker, source, bucket)) return false;
            }
            return pour(worker, level, farm, pos, state);
        }
        return false;
    }

    private static boolean storedBucket(
            TownsfolkEntity worker, List<Container> stores, Predicate<ItemStack> item) {
        for (var store : stores) {
            var stack =
                    WorkSupplies.take(
                            store,
                            s ->
                                    item.test(s)
                                            && !ModComponents.isMarked(s)
                                            && WorkSupplies.room(
                                                    worker.services.supplies, s.copyWithCount(1)),
                            1);
            if (!stack.isEmpty()) {
                WorkSupplies.keep(worker, stack);
                return true;
            }
        }
        return false;
    }

    private static boolean pour(
            TownsfolkEntity worker,
            ServerLevel level,
            Building farm,
            BlockPos target,
            BlockState state) {
        if (!(state.getBlock().getStateDefinition().getProperty("level")
                        instanceof IntegerProperty units)
                || waterLevel(state) >= 3
                || !state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return false;
        var water = take(worker, WATER, 1);
        if (water.isEmpty()) return false;
        // A bucket raises the level of every connected, equally oriented trough by one in Farm &
        // Charm.
        Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        boolean poured =
                level.setBlockAndUpdate(target, state.setValue(units, waterLevel(state) + 1));
        if (poured) {
            PenWater.of(farm).progress();
            PenWater.of(farm).topUpAt = level.getGameTime() + 50;
            for (Direction side : List.of(facing.getClockWise(), facing.getCounterClockWise())) {
                for (BlockPos p = target.relative(side);
                        farm.ownsPointsAt(p) && LoadedChunks.contains(level, p);
                        p = p.relative(side)) {
                    var neighbor = level.getBlockState(p);
                    if (!neighbor.is(state.getBlock())
                            || neighbor.getValue(BlockStateProperties.HORIZONTAL_FACING) != facing)
                        break;
                    if (waterLevel(neighbor) < 3)
                        level.setBlockAndUpdate(
                                p, neighbor.setValue(units, waterLevel(neighbor) + 1));
                }
            }
        }
        returnBucket(
                worker,
                poured
                        ? WorkSupplies.withCost(
                                new ItemStack(Items.BUCKET), WorkSupplies.cost(water))
                        : water);
        return poured;
    }
}
