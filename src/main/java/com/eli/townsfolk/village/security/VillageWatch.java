package com.eli.townsfolk.village.security;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.guard.GuardKit;
import com.eli.townsfolk.entity.ai.guard.GuardRetreatGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.world.LoadedChunks;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.pathfinder.Path;
import org.jspecify.annotations.Nullable;

/**
 * Coordinates the town watch on the server. Standing orders and recent coverage survive restarts.
 * Alarm targets and path traces refer to loaded entities only.
 */
public final class VillageWatch {
    private static final int ALARM_TICKS = 240, BELL_COOLDOWN = 200, HISTORY = 24000;
    private static final int CELL_LIMIT = 1024;
    private final Village town;
    public final PatrolRoutes routes = new PatrolRoutes();
    private final Map<UUID, WatchOrders> orders = new HashMap<>();
    private final Map<UUID, Trace> traces = new HashMap<>();
    private final Map<UUID, Long> alerts = new LinkedHashMap<>();
    private final Map<Long, Long> covered = new LinkedHashMap<>(), danger = new LinkedHashMap<>();
    private boolean distributed;
    private Map<UUID, WatchDeployment> deployment = Map.of();
    private long plannedDay = Long.MIN_VALUE, plannedAt = Long.MIN_VALUE;
    private long nextBell;
    private long lastPreview = Long.MIN_VALUE;
    private final Map<UUID, Long> previewUntil = new HashMap<>();

    /**
     * A visible plan is leased for two refresh intervals. Ordinary gameplay does no preview
     * searches.
     */
    public void requestPreview(UUID officer, long now) {
        previewUntil.values().removeIf(t -> t < now);
        if (traces.containsKey(officer)) previewUntil.put(officer, now + 45);
    }

    /** Spread route previews over successive server ticks, including at a change of shift. */
    public boolean reservePreview(UUID officer, long now) {
        if (lastPreview == now || previewUntil.getOrDefault(officer, Long.MIN_VALUE) < now)
            return false;
        lastPreview = now;
        return true;
    }

    public VillageWatch(Village town) {
        this.town = town;
    }

    public void distribute(boolean enabled) {
        distributed = enabled;
        plannedAt = Long.MIN_VALUE;
    }

    private Map<UUID, WatchDeployment> plan(ServerLevel level) {
        long now = level.getGameTime(), day = Calendar.day(level);
        if (plannedDay != day
                || plannedAt == Long.MIN_VALUE
                || now < plannedAt
                || now - plannedAt >= 20) {
            deployment = WatchDeployment.plan(level, town, day);
            plannedDay = day;
            plannedAt = now;
        }
        return deployment;
    }

    public @Nullable WatchDeployment assignment(ServerLevel level, UUID guard) {
        return distributed ? plan(level).get(guard) : null;
    }

    /** Planned anchors are distinct from the final street destination and actual path. */
    public record Trace(
            List<BlockPos> anchors,
            int index,
            @Nullable BlockPos destination,
            @Nullable BlockPos skipped,
            String reason,
            String mode,
            int arrived,
            List<List<BlockPos>> plan) {
        public Trace {
            anchors = List.copyOf(anchors);
            plan = plan.stream().map(List::copyOf).toList();
        }

        /** Never renumber saved waypoints just because one is currently unsafe. */
        public List<BlockPos> displayPoints(WatchOrders order) {
            return mode.equals("manual") && !order.points().isEmpty() ? order.points() : anchors;
        }

        public int displayIndex(WatchOrders order) {
            if (index < 0 || index >= anchors.size()) return -1;
            return displayPoints(order).indexOf(anchors.get(index));
        }

        public int blockedMask(WatchOrders order) {
            var points = displayPoints(order);
            int mask = 0;
            for (int i = 0; i < Math.min(points.size(), WatchOrders.LIMIT); i++) {
                var point = points.get(i);
                if (!anchors.contains(point) || point.equals(skipped)) mask |= 1 << i;
            }
            return mask;
        }

        public Trace(
                List<BlockPos> anchors,
                int index,
                @Nullable BlockPos destination,
                @Nullable BlockPos skipped,
                String reason) {
            this(anchors, index, destination, skipped, reason, "auto", 0, List.of());
        }
    }

    public void trace(UUID id, @Nullable Trace trace) {
        if (trace == null) traces.remove(id);
        else traces.put(id, trace);
    }

    public @Nullable Trace trace(UUID id) {
        return traces.get(id);
    }

    public void remove(UUID id) {
        plannedAt = Long.MIN_VALUE;
        orders.remove(id);
        traces.remove(id);
        previewUntil.remove(id);
        routes.detach(id);
        town.defense.releaseHandler(id);
    }

    public WatchOrders orders(UUID id) {
        return orders.getOrDefault(id, WatchOrders.DEFAULT);
    }

    public boolean handler(UUID id) {
        return orders(id).role() == WatchOrders.Role.HANDLER;
    }

    /** Only the ledger's authenticated, in-town governance handler may call this method. */
    public boolean edit(ServerLevel level, UUID guard, String action, long value) {
        ResidentRecord record = town.roster.get(guard);
        if (record == null || !Profession.GUARD.key().equals(record.profession)) return false;
        BlockPos point = null;
        if (action.equals("watch_add") || action.equals("watch_focus")) {
            point = street(level, BlockPos.of(value));
            if (point == null) return false;
        }
        WatchOrders next = orders(guard).edit(action, value, point);
        if (next == null) return false;
        orders.put(guard, next);
        plannedAt = Long.MIN_VALUE;
        traces.remove(guard);
        if (action.equals("watch_add")
                || action.equals("watch_focus")
                || action.equals("watch_remove")
                || action.equals("watch_clear")) routes.detach(guard);
        return true;
    }

    /** Apply a complete edited route without disturbing equipment or the wait at each stop. */
    public boolean replaceRoute(
            ServerLevel level, UUID guard, List<BlockPos> points, WatchOrders.Shift shift) {
        ResidentRecord record = town.roster.get(guard);
        if (record == null
                || !Profession.GUARD.key().equals(record.profession)
                || points.size() > WatchOrders.LIMIT
                || shift == null) return false;
        var accepted = new java.util.ArrayList<BlockPos>(points.size());
        for (BlockPos point : points) {
            if (point == null
                    || !town.isInside(point)
                    || !StreetRoute.walkable(level, town, point)
                    || accepted.contains(point)) return false;
            accepted.add(point.immutable());
        }
        WatchOrders previous = orders(guard);
        WatchOrders next =
                new WatchOrders(
                        previous.role(),
                        shift,
                        previous.seconds(),
                        previous.ride(),
                        previous.train(),
                        null,
                        accepted);
        if (!previous.equals(next)) {
            orders.put(guard, next);
            plannedAt = Long.MIN_VALUE;
            traces.remove(guard);
        }
        return true;
    }

    /** Resolve map height within a loaded column. Never load a remote chunk for an edit. */
    public @Nullable BlockPos street(ServerLevel level, BlockPos clicked) {
        return StreetRoute.column(level, town, clicked);
    }

    private static boolean covers(BoundingBox area, BlockPos point) {
        return point.getY() + 1 >= area.minY()
                && point.getX() >= area.minX()
                && point.getX() <= area.maxX()
                && point.getZ() >= area.minZ()
                && point.getZ() <= area.maxZ();
    }

    /**
     * Protect the column above each actual room, including ceilings and roofs higher than the
     * surveyed interior. The open gap in an L-shaped complex remains available to pedestrians.
     */
    static boolean privateColumn(Building site, BlockPos point) {
        if (!(site.type.enclosed || site.enclosed) || !covers(site.bounds, point)) return false;
        if (!site.manual()) return true;
        for (BoundingBox area : site.areas()) if (covers(area, point)) return true;
        return false;
    }

    public static boolean isOutdoor(Village town, BlockPos point) {
        for (Building site : town.buildingsAt(point)) if (privateColumn(site, point)) return false;
        return true;
    }

    /** An officer may leave the original building, but may not climb it or enter another one. */
    public static boolean streetStep(Village town, BlockPos start, BlockPos next) {
        for (Building site : town.buildingsAt(next)) {
            if (privateColumn(site, next)
                    && (!privateColumn(site, start) || next.getY() > start.getY())) return false;
        }
        return true;
    }

    /** Apply identical street constraints to paths returned by vanilla mount navigation. */
    public static boolean streetPath(
            Level level, Village town, BlockPos start, @Nullable Path path) {
        if (path == null || !path.canReach() || path.isDone()) return false;
        BlockPos previous = start;
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            BlockPos next = path.getNode(i).asBlockPos();
            if (!StreetRoute.step(level, town, previous, next)) return false;
            previous = next;
        }
        return StreetRoute.walkable(level, town, previous);
    }

    public static boolean threat(LivingEntity enemy) {
        return enemy instanceof Mob
                && enemy.isAlive()
                && !(enemy instanceof TownsfolkEntity)
                && (TownsfolkTags.is(enemy, TownsfolkTags.GUARD_TARGETS)
                        || enemy instanceof Raider);
    }

    public static boolean canEngage(TownsfolkEntity guard, LivingEntity hostile) {
        if (!threat(hostile)
                || !guard.withinBeat(hostile)
                || guard.isSleeping()
                || guard.isJailed()
                || guard.isUnderArrest()
                || guard.activeGoal(GuardRetreatGoal.class)) return false;
        return !(hostile instanceof Creeper) || GuardKit.canShoot(guard);
    }

    /** Multiple witnesses extend one alarm without duplicating reports or ringing every tick. */
    public void alarm(TownsfolkEntity witness, LivingEntity hostile) {
        if (!(witness.level() instanceof ServerLevel level)
                || hostile.level() != level
                || !threat(hostile)
                || witness.getVillage() != town
                || !town.isInside(witness.blockPosition())
                || !town.isInside(hostile.blockPosition())) return;
        long now = level.getGameTime();
        alerts.values().removeIf(until -> until <= now);
        Long previous = alerts.put(hostile.getUUID(), now + ALARM_TICKS);
        if (previous != null) return;
        if (alerts.size() > 32) alerts.remove(alerts.keySet().iterator().next());
        remember(danger, hostile.blockPosition(), now);
        town.defense.alarm(level, hostile);
        if (now >= nextBell) {
            nextBell = now + BELL_COOLDOWN;
            var post = town.nearest(BuildingType.GUARD_POST, witness.blockPosition());
            BlockPos at = post == null ? town.townHallFrame : post.doorPos;
            if (!LoadedChunks.contains(level, at) || !at.closerThan(witness.blockPosition(), 40))
                at = witness.blockPosition();
            level.playSound(null, at, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 2F, .85F);
        }
        VillageSavedData.get(level).setDirty();
    }

    public @Nullable LivingEntity currentAlarm(ServerLevel level, BlockPos from) {
        return currentAlarm(level, from, true);
    }

    public @Nullable LivingEntity currentAlarm(
            ServerLevel level, BlockPos from, boolean allowCreeper) {
        long now = level.getGameTime();
        LivingEntity best = null;
        double distance = 48 * 48;
        for (var entry : alerts.entrySet()) {
            if (entry.getValue() <= now
                    || !(level.getEntity(entry.getKey()) instanceof LivingEntity enemy)
                    || !threat(enemy)
                    || !allowCreeper && enemy instanceof Creeper
                    || !town.isInside(enemy.blockPosition())) continue;
            double candidate = enemy.blockPosition().distSqr(from);
            if (candidate < distance) {
                best = enemy;
                distance = candidate;
            }
        }
        return best;
    }

    /** Limit a response to two officers so a single sighting does not empty every post. */
    public void coordinate(TownsfolkEntity guard, ServerLevel level) {
        if (guard.isNoAi()
                || guard.isSleeping()
                || guard.isJailed()
                || guard.isUnderArrest()
                || guard.isSworn()
                || guard.isWalkingHome()
                || guard.activeGoal(GuardRetreatGoal.class)) return;
        if (guard.getTarget() != null) {
            if (threat(guard.getTarget())) alarm(guard, guard.getTarget());
            return;
        }
        if (!ResidentRoutine.guardOnDuty(guard) || alerts.isEmpty()) return;
        LivingEntity enemy = currentAlarm(level, guard.blockPosition(), GuardKit.canShoot(guard));
        if (enemy == null || !canEngage(guard, enemy)) return;
        int responding = 0;
        for (var other : town.residents()) {
            if (other.getProfession() == Profession.GUARD
                    && other.getTarget() == enemy
                    && ++responding >= 2) return;
        }
        guard.setTarget(enemy);
    }

    /**
     * A cell is eight street blocks across. Sample real footsteps rather than intended
     * destinations.
     */
    public void visited(ServerLevel level, BlockPos point) {
        if (StreetRoute.walkable(level, town, point)) remember(covered, point, level.getGameTime());
    }

    static long cell(BlockPos point) {
        return BlockPos.asLong((point.getX() & ~7) + 4, 0, (point.getZ() & ~7) + 4);
    }

    /** Prioritise recent trouble and streets missed by the preceding watches. */
    int priority(BlockPos point, long now) {
        long key = cell(point);
        Long risk = danger.get(key), last = covered.get(key);
        return (risk != null && fresh(now, risk) ? 5 : 0)
                + (last == null || !fresh(now, last) ? 4 : now - last > 1200 ? 2 : 0);
    }

    /** Avoid assigning two automatic beats to the same small street when others are available. */
    boolean claimed(UUID guard, BlockPos point) {
        for (var entry : traces.entrySet()) {
            if (entry.getKey().equals(guard)) continue;
            for (BlockPos stop : entry.getValue().anchors())
                if (stop.closerThan(point, 6)) return true;
        }
        return false;
    }

    private static void remember(Map<Long, Long> cells, BlockPos point, long now) {
        long cell = cell(point);
        cells.remove(cell);
        cells.put(cell, now);
        if (cells.size() > CELL_LIMIT) cells.remove(cells.keySet().iterator().next());
    }

    private static boolean fresh(long now, long then) {
        return then <= now && now - then <= HISTORY;
    }

    public void describe(ServerLevel level, JsonObject out) {
        long now = level.getGameTime();
        JsonArray cells = new JsonArray();
        for (var entry : covered.entrySet()) {
            if (!fresh(now, entry.getValue())) continue;
            BlockPos cell = BlockPos.of(entry.getKey());
            cells.add(Text.row(cell.getX(), cell.getZ(), 0));
        }
        for (var entry : danger.entrySet()) {
            if (!fresh(now, entry.getValue())) continue;
            BlockPos cell = BlockPos.of(entry.getKey());
            cells.add(Text.row(cell.getX(), cell.getZ(), 1));
        }
        for (var entry : alerts.entrySet()) {
            if (entry.getValue() > now
                    && level.getEntity(entry.getKey()) instanceof LivingEntity hostile
                    && threat(hostile))
                cells.add(Text.row(hostile.getBlockX(), hostile.getBlockZ(), 2));
        }
        out.add("security", cells);
        routes.describe(out);
        out.addProperty("watchDistributed", distributed);
        var shifts = new JsonArray();
        plan(level)
                .forEach(
                        (id, duty) -> {
                            var row = duty.describe(id);
                            var trace = traces.get(id);
                            // The standing manual route is already on the resident's record.
                            if (distributed
                                    && trace != null
                                    && !trace.mode().equals("manual")
                                    && duty.duty() != WatchDeployment.Duty.MANUAL) {
                                var stops = new JsonArray();
                                for (var point : trace.anchors())
                                    stops.add(Text.row(point.getX(), point.getY(), point.getZ()));
                                row.add("watchPoints", stops);
                                row.addProperty("watchPoint", trace.index() + 1);
                                row.addProperty("watchBlocked", trace.blockedMask(orders(id)));
                            }
                            shifts.add(row);
                        });
        out.add("watchDeployment", shifts);
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        var list = new ListTag();
        orders.forEach(
                (id, order) -> {
                    var data = order.save();
                    data.putUUID("guard", id);
                    list.add(data);
                });
        tag.putBoolean("distributed", distributed);
        tag.put("orders", list);
        tag.put("routes", routes.save());
        tag.putLongArray("coverage", pack(covered));
        tag.putLongArray("risk", pack(danger));
        return tag;
    }

    private static long[] pack(Map<Long, Long> cells) {
        long[] packed = new long[cells.size() * 2];
        int i = 0;
        for (var entry : cells.entrySet()) {
            packed[i++] = entry.getKey();
            packed[i++] = entry.getValue();
        }
        return packed;
    }

    private static void restore(long[] packed, Map<Long, Long> cells) {
        cells.clear();
        for (int i = 0; i + 1 < packed.length && cells.size() < CELL_LIMIT; i += 2)
            cells.put(packed[i], packed[i + 1]);
    }

    public void load(CompoundTag tag) {
        traces.clear();
        previewUntil.clear();
        orders.clear();
        distribute(tag.getBoolean("distributed"));
        routes.load(tag.getCompound("routes"));
        for (Tag raw : tag.getList("orders", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) raw;
            if (entry.hasUUID("guard")) orders.put(entry.getUUID("guard"), WatchOrders.load(entry));
        }
        restore(tag.getLongArray("coverage"), covered);
        restore(tag.getLongArray("risk"), danger);
    }
}
