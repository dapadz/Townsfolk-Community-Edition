package com.eli.townsfolk.entity.ai.nav;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.server.TickMonitor;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.security.StreetRoute;
import com.eli.townsfolk.village.security.VillageWatch;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Builds resident paths with road preferences. Patrol planning also checks the village's outdoor
 * movement rules.
 */
public class RoadPathNavigation extends GroundPathNavigation {
    static final int LOCAL_INTERACTION_RANGE = 48;
    private static final int MAX_INTERACTION_RANGE = 384;
    private static final int SEARCH_NODE_BUDGET = 32000;
    private static final int LOCAL_NODES = 1536, DISTRICT_NODES = 6144;
    private static final int ROAD_APPROACH_RADIUS = 4;
    private static final Map<Level, SearchBudget> BUDGETS =
            java.util.Collections.synchronizedMap(new WeakHashMap<>());
    private final SearchBudget budget;

    /**
     * Keep a deterministic node ceiling. The soft time limit applies between whole trips, so a walk
     * with multiple stair landings can finish once admitted.
     */
    static final class SearchBudget {
        private static final long SOFT_LIMIT_NANOS = 12_000_000L;
        long tick = Long.MIN_VALUE;
        long busyUntil;
        long elapsed;
        int used, expanded;

        boolean mayStart(long now) {
            if (tick != now) {
                tick = now;
                used = expanded = 0;
                elapsed = 0;
            }
            // Preserve short journeys at shift changes even after a VM pause.
            boolean allowed =
                    used + LOCAL_NODES <= SEARCH_NODE_BUDGET
                            && (expanded < 2048 || elapsed < SOFT_LIMIT_NANOS);
            if (!allowed) busyUntil = now + 10;
            return allowed;
        }

        void charge(int nodes, boolean district) {
            expanded += nodes;
            used += Math.max(district ? 384 : 192, nodes);
        }

        boolean mayStart(long now, long lastCostlySearch, int walker) {
            // Goal selectors are ticked in a stable order. During contention let later
            // walkers have a turn before one resident spends the whole budget again.
            return mayStart(now)
                    && (now >= busyUntil
                            || now == lastCostlySearch
                            || now >= lastCostlySearch + 8 + Math.floorMod(walker, 5));
        }
    }

    private final RoadNodeEvaluator interactionEvaluator = new RoadNodeEvaluator();
    private final PathFinder localPaths = new PathFinder(this.interactionEvaluator, LOCAL_NODES);
    private final PathFinder districtPaths =
            new PathFinder(this.interactionEvaluator, DISTRICT_NODES);
    private boolean searchDeferred;
    private long lastCostlySearch = Long.MIN_VALUE;
    private boolean followingInteraction;
    private Village planningPatrol, activePatrol;
    private Building previewSite, previewRoom;

    /** Only used on unspawned survey probes. The draft must not replace any live building. */
    public void preview(@Nullable Building site, @Nullable Building room) {
        this.previewSite = site;
        this.previewRoom = room;
    }

    private BlockPos lastRecovery;
    private long lastRecoveryAt;
    private BlockPos watchedStep, stalledStep;
    private long stepSince, avoidUntil;
    private Vec3 yieldSpot;
    private int yieldTicks;
    private Vec3 aisleExit;
    private long nextShoreSearch;

    public RoadPathNavigation(Mob mob, Level level) {
        super(mob, level);
        budget = BUDGETS.computeIfAbsent(level, ignored -> new SearchBudget());
    }

    private java.util.List<Building> privateRooms(BlockPos start, Set<BlockPos> targets) {
        Village village = mob instanceof TownsfolkEntity folk ? folk.getVillage() : null;
        if (village == null || village.apartments.isEmpty()) return java.util.List.of();
        return village.apartments.stream()
                .filter(unit -> !unit.contains(start) && targets.stream().noneMatch(unit::contains))
                .toList();
    }

    /**
     * Native goals (strolling and following) must respect the same private flats as work routes.
     */
    @Override
    protected @Nullable Path createPath(
            Set<BlockPos> targets, int padding, boolean above, int accuracy, float range) {
        long started = System.nanoTime();
        ((RoadNodeEvaluator) nodeEvaluator)
                .constraints(null, null, privateRooms(mob.blockPosition(), targets));
        try {
            return super.createPath(targets, padding, above, accuracy, range);
        } finally {
            if (level instanceof ServerLevel server) TickMonitor.add(server, "navigation", started);
        }
    }

    private boolean canPlanFrom(BlockPos pos) {
        if (!LoadedChunks.contains(this.level, pos)) return false;
        if (this.canUpdatePath()) return true;
        var stand = Passages.stand(this.level, pos, this.mob.getBbWidth(), this.mob.getBbHeight());
        return stand != null && Math.abs(stand.y - this.mob.getY()) < 0.25;
    }

    boolean maySearch() {
        searchDeferred = !budget.mayStart(level.getGameTime(), lastCostlySearch, mob.getId());
        return !searchDeferred;
    }

    /**
     * Scope the street restriction to this search. Other goals may probe a hospital or an armoury
     * while the guard is still following a patrol.
     */
    public @Nullable Path planPatrol(Village town, BlockPos point) {
        searchDeferred = false;
        if (!StreetRoute.walkable(level, town, point)) return null;
        planningPatrol = town;
        interactionEvaluator.patrol(town);
        try {
            Path route = planInteraction(Set.of(point));
            return VillageWatch.streetPath(level, town, feet(), route) ? route : null;
        } finally {
            interactionEvaluator.patrol(null);
            planningPatrol = null;
        }
    }

    private BlockPos feet() {
        return BlockPos.containing(mob.getX(), mob.getY() + .5, mob.getZ());
    }

    /** Recheck a path immediately before following it: a building may have just been marked. */
    public boolean followPatrol(Village town, Path route, double speed) {
        if (!VillageWatch.streetPath(level, town, feet(), route)
                || !followInteraction(route, speed)) return false;
        activePatrol = town;
        return true;
    }

    public @Nullable Path planInteraction(Set<BlockPos> approaches) {
        this.searchDeferred = false;
        if (approaches.isEmpty() || !maySearch()) return null;
        long started = System.nanoTime();
        int before = budget.expanded;
        try {
            return plan(approaches);
        } finally {
            if (budget.expanded - before >= 1024) lastCostlySearch = level.getGameTime();
            budget.elapsed += System.nanoTime() - started;
            if (level instanceof ServerLevel server) TickMonitor.add(server, "navigation", started);
        }
    }

    private @Nullable Path plan(Set<BlockPos> approaches) {
        BlockPos start =
                this.mob.onGround()
                        ? BlockPos.containing(
                                this.mob.getX(), this.mob.getY() + .5, this.mob.getZ())
                        : this.mob.blockPosition();
        if (!canPlanFrom(start)) {
            searchDeferred = true;
            return null;
        }
        if (planningPatrol == null
                && mob instanceof TownsfolkEntity folk
                && folk.getVillage() != null) {
            BlockPos closest =
                    approaches.stream()
                            .min(Comparator.comparingDouble(start::distSqr))
                            .orElseThrow();
            if (closest.distSqr(start) < MAX_INTERACTION_RANGE * MAX_INTERACTION_RANGE) {
                Path staged =
                        IndoorRoutes.plan(
                                this,
                                folk,
                                folk.getVillage(),
                                start,
                                approaches,
                                closest,
                                previewSite,
                                previewRoom);
                if (staged != null || searchDeferred) return staged;
            }
        }
        return segment(start, approaches, false, null);
    }

    @Nullable Path segment(
            BlockPos start, Set<BlockPos> approaches, boolean probe, @Nullable Building interior) {
        Set<BlockPos> reachableRange =
                approaches.stream()
                        .filter(
                                pos ->
                                        pos.distSqr(start)
                                                < MAX_INTERACTION_RANGE * MAX_INTERACTION_RANGE)
                        .collect(Collectors.toSet());
        if (reachableRange.isEmpty()) return null;
        BlockPos nearest =
                reachableRange.stream()
                        .min(Comparator.comparingDouble(start::distSqr))
                        .orElseThrow();
        double distance = Math.sqrt(start.distSqr(nearest));
        boolean floors = Math.abs(start.getY() - nearest.getY()) >= 3;
        boolean district = distance > LOCAL_INTERACTION_RANGE || floors || interior != null;
        int maxCost = district ? DISTRICT_NODES : LOCAL_NODES;
        if (!probe && !this.canPlanFrom(start)) {
            // A resident in mid-step needs to land before replanning.
            this.searchDeferred = true;
            return null;
        }
        if (budget.used + maxCost > SEARCH_NODE_BUDGET) {
            this.searchDeferred = true;
            return null;
        }

        int minX = start.getX(), minY = start.getY(), minZ = start.getZ();
        int maxX = minX, maxY = minY, maxZ = minZ;
        for (BlockPos approach : reachableRange) {
            minX = Math.min(minX, approach.getX());
            maxX = Math.max(maxX, approach.getX());
            minY = Math.min(minY, approach.getY());
            maxY = Math.max(maxY, approach.getY());
            minZ = Math.min(minZ, approach.getZ());
            maxZ = Math.max(maxZ, approach.getZ());
        }
        interactionEvaluator.constraints(
                probe ? start : null, interior, privateRooms(start, reachableRange));
        if (level.getGameTime() < avoidUntil) interactionEvaluator.avoid(stalledStep);
        int padding = floors || interior != null ? 48 : district || distance >= 12 ? 36 : 20;
        if (interior != null) {
            minX = interior.bounds.minX();
            minZ = interior.bounds.minZ();
            minY = interior.bounds.minY();
            maxX = interior.bounds.maxX();
            maxZ = interior.bounds.maxZ();
            maxY = interior.bounds.maxY();
            padding = 2;
        }
        var terrain =
                new PathNavigationRegion(
                        this.level,
                        new BlockPos(minX - padding, minY - 16, minZ - padding),
                        new BlockPos(maxX + padding, maxY + 16, maxZ + padding));
        this.interactionEvaluator.setCanPassDoors(this.nodeEvaluator.canPassDoors());
        this.interactionEvaluator.setCanOpenDoors(this.nodeEvaluator.canOpenDoors());
        this.interactionEvaluator.setCanFloat(this.nodeEvaluator.canFloat());
        this.interactionEvaluator.setCanWalkOverFences(this.nodeEvaluator.canWalkOverFences());
        float range = Math.max(interior != null || floors ? 320 : 72, (float) distance * 1.5F + 48);
        PathFinder finder = district ? this.districtPaths : this.localPaths;
        Path route = null;
        int expanded = 0;
        // Try a connected road first. Bound this pass and keep a full mixed-terrain
        // search available even if a bridge is missing or the roads end in different districts.
        float roadShare = district ? .25F : .625F;
        if (interior == null
                && distance > 2
                && budget.used + maxCost + maxCost * roadShare <= SEARCH_NODE_BUDGET) {
            var entry = roadAccess(terrain, start);
            var exit = entry == null ? null : roadAccess(terrain, nearest);
            if (exit != null
                    && distance > entry.radius() + exit.radius()
                    && (entry.site() == null || entry.site() != exit.site())) {
                this.interactionEvaluator.roadCorridor(entry, exit);
                // The street may wrap around a whole block even for two neighbouring venues.
                route =
                        finder.findPath(
                                terrain,
                                this.mob,
                                reachableRange,
                                Math.max(128, range),
                                0,
                                roadShare);
                expanded += this.interactionEvaluator.expandedNodes();
            }
        }
        if (route == null || !route.canReach()) {
            route = finder.findPath(terrain, this.mob, reachableRange, range, 0, 1);
            expanded += this.interactionEvaluator.expandedNodes();
        }
        // Bill actual work, with a floor for creating the region and computing approaches.
        // At a shift change fifty short walks must not consume fifty worst-case searches.
        budget.charge(expanded, district);
        if (route == null
                || !route.canReach()
                || route.getEndNode() == null
                || !reachableRange.contains(route.getEndNode().asBlockPos())) return null;
        for (int i = 0; i < route.getNodeCount(); i++) {
            if (!LoadedChunks.contains(this.level, route.getNode(i).asBlockPos())) return null;
        }
        return route;
    }

    /**
     * Use the same probe start and street preferences as the indoor planner, without disturbing the
     * buyer's current path. A busy tick must not look like a blocked road.
     */
    public @Nullable Path supplyRoute(BlockPos entrance, Set<BlockPos> targets) {
        searchDeferred = false;
        if (!maySearch()) return null;
        long started = System.nanoTime();
        int expanded = budget.expanded;
        try {
            return segment(entrance, targets, true, null);
        } finally {
            if (budget.expanded - expanded >= 1024) lastCostlySearch = level.getGameTime();
            budget.elapsed += System.nanoTime() - started;
            if (level instanceof ServerLevel server) TickMonitor.add(server, "navigation", started);
        }
    }

    private RoadNodeEvaluator.Access roadAccess(PathNavigationRegion terrain, BlockPos center) {
        if (mob instanceof TownsfolkEntity folk && folk.getVillage() != null) {
            Building room = folk.getVillage().buildingAt(center);
            if (room != null && room.structure().enclosed)
                return new RoadNodeEvaluator.Access(center, 0, room.structure());
        }
        if (RoadNodeEvaluator.isRoad(terrain, center))
            return new RoadNodeEvaluator.Access(center, 0, null);
        for (BlockPos point :
                BlockPos.betweenClosed(
                        center.offset(-ROAD_APPROACH_RADIUS, -1, -ROAD_APPROACH_RADIUS),
                        center.offset(ROAD_APPROACH_RADIUS, 1, ROAD_APPROACH_RADIUS))) {
            if (RoadNodeEvaluator.isRoad(terrain, point))
                return new RoadNodeEvaluator.Access(center, ROAD_APPROACH_RADIUS, null);
        }
        return null;
    }

    public boolean searchDeferred() {
        return this.searchDeferred;
    }

    public void clearSearchDeferred() {
        this.searchDeferred = false;
    }

    public boolean followInteraction(Path route, double speed) {
        if (!route.canReach()) {
            return false;
        }
        this.stop();
        this.timeoutCachedNode = Vec3i.ZERO;
        this.timeoutTimer = 0L;
        this.timeoutLimit = 0.0;
        this.lastTimeoutCheck = this.level.getGameTime();
        this.followingInteraction = this.moveTo(route, speed);
        return this.followingInteraction;
    }

    /**
     * Vanilla accumulates timeoutTimer on repeated ticks at a node, but carries it into the next
     * node. A long, uninterrupted walk can thus time out mid-stride.
     */
    @Override
    protected void doStuckDetection(Vec3 position) {
        if (!this.isDone() && !this.path.getNextNodePos().equals(this.timeoutCachedNode)) {
            this.timeoutTimer = 0;
        }
        super.doStuckDetection(position);
    }

    @Override
    public boolean shouldRecomputePath(BlockPos change) {
        if (!this.followingInteraction) return super.shouldRecomputePath(change);
        if (LoadedChunks.contains(level, change)
                && DoorBlock.isWoodenDoor(level.getBlockState(change))) return false;
        if (this.hasDelayedRecomputation || this.isDone()) return false;
        // Avoid replacing a long route every time another resident opens a door,
        // harvests or plants somewhere inside the vanilla recomputation radius.
        int next = this.path.getNextNodeIndex();
        for (int i = next; i < this.path.getNodeCount(); i++) {
            var node = this.path.getNode(i);
            if (Math.abs(node.x - change.getX()) <= 1
                    && Math.abs(node.y - change.getY()) <= 1
                    && Math.abs(node.z - change.getZ()) <= 1) return true;
        }
        return false;
    }

    /** Minecraft may finish the last node before the resident is in interaction range. */
    public boolean finishInteractionApproach() {
        if (!this.followingInteraction || this.path == null || !this.path.isDone()) {
            return false;
        }
        BlockPos target = this.path.getTarget();
        if (!LoadedChunks.contains(this.level, target)
                || activePatrol != null && !StreetRoute.step(level, activePatrol, feet(), target)) {
            return false;
        }
        var stand =
                Passages.stand(this.level, target, this.mob.getBbWidth(), this.mob.getBbHeight());
        if (stand == null) {
            return false;
        }
        double distanceSquared = this.mob.position().distanceToSqr(stand);
        if (distanceSquared <= 0.0025 || distanceSquared > 1.0) {
            return false;
        }
        this.mob.getMoveControl().setWantedPosition(stand.x, stand.y, stand.z, this.speedModifier);
        return true;
    }

    public boolean approachingDoor(BlockPos pos) {
        if (isDone()) return false;
        for (int i = path.getNextNodeIndex();
                i < Math.min(path.getNextNodeIndex() + 3, path.getNodeCount());
                i++) if (path.getNode(i).asBlockPos().equals(pos)) return true;
        return false;
    }

    public @Nullable BlockPos nearbyDoorOnPath() {
        return doorOnPath(true);
    }

    // An open door must not mask a second closed door. It is still a narrow passage for movement.
    private @Nullable BlockPos doorOnPath(boolean closedOnly) {
        if (this.path == null || this.path.isDone() || !this.canOpenDoors()) {
            return null;
        }
        int next = this.path.getNextNodeIndex();
        for (int i = closedOnly ? next : Math.max(0, next - 1);
                i < Math.min(this.path.getNodeCount(), next + 3);
                i++) {
            BlockPos position = this.path.getNode(i).asBlockPos();
            if (!position.closerToCenterThan(this.mob.position(), 2.3)
                    || !LoadedChunks.contains(this.level, position)) {
                continue;
            }
            var state = this.level.getBlockState(position);
            if (DoorBlock.isWoodenDoor(state) && (!closedOnly || !state.getValue(DoorBlock.OPEN))) {
                return state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER
                        ? position.below()
                        : position;
            }
        }
        return null;
    }

    public @Nullable BlockPos interactionDoor() {
        return this.followingInteraction ? doorOnPath(false) : null;
    }

    @Override
    public @Nullable BlockPos getTargetPos() {
        return this.followingInteraction && this.path != null
                ? this.path.getTarget()
                : super.getTargetPos();
    }

    @Override
    public boolean moveTo(@Nullable Path path, double speed) {
        this.activePatrol = null;
        this.followingInteraction = false;
        boolean started = super.moveTo(path, speed);
        if (started && this.mob instanceof com.eli.townsfolk.entity.TownsfolkEntity folk)
            folk.clearBlockedRouteStatus();
        return started;
    }

    @Override
    public void stop() {
        super.stop();
        this.activePatrol = null;
        this.watchedStep = null;
        this.yieldTicks = 0;
        this.yieldSpot = null;
        this.followingInteraction = false;
        this.hasDelayedRecomputation = false;
    }

    /**
     * Keep the original route when yielding. Never redirect a crowd several blocks sideways or
     * force the next walker off a narrow bridge.
     */
    public void yieldToNeighbor() {
        if (this.isDone() || !this.mob.onGround()) return;
        BlockPos here = BlockPos.containing(this.mob.getX(), this.mob.getY() + .5, this.mob.getZ());
        BlockPos next = this.path.getNextNodePos();
        Direction forward =
                Direction.getNearest(next.getX() - here.getX(), 0, next.getZ() - here.getZ());
        this.yieldTicks = 12;
        this.yieldSpot = this.mob.position();
        if (!forward.getAxis().isHorizontal()) return;
        boolean onRoad = RoadNodeEvaluator.isRoad(this.level, here);
        for (Direction side :
                new Direction[] {forward.getClockWise(), forward.getCounterClockWise()}) {
            BlockPos candidate = here.relative(side);
            if (activePatrol != null && !StreetRoute.step(level, activePatrol, here, candidate))
                continue;
            if (!LoadedChunks.contains(this.level, candidate)
                    || onRoad && !RoadNodeEvaluator.isRoad(this.level, candidate)) continue;
            Vec3 stand =
                    Passages.stand(
                            this.level, candidate, this.mob.getBbWidth(), this.mob.getBbHeight());
            if (stand == null || Math.abs(stand.y - this.mob.getY()) > .25) continue;
            var body = this.mob.getBoundingBox().move(stand.subtract(this.mob.position()));
            if (!this.level.noCollision(this.mob, body)
                    || !this.level.getEntities(this.mob, body).isEmpty()) continue;
            this.yieldSpot = stand;
            break;
        }
    }

    @Override
    public boolean canCutCorner(PathType type) {
        return !this.followingInteraction
                && type != PathType.WALKABLE_DOOR
                && super.canCutCorner(type)
                && (this.isDone()
                        || !RoadNodeEvaluator.isRoad(this.level, this.path.getNextNodePos())
                                && !narrow(path.getNextNodePos()));
    }

    private boolean narrow(BlockPos point) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos neighbor = point.relative(side);
            if (!LoadedChunks.contains(level, neighbor)) continue;
            var feet = level.getBlockState(neighbor);
            var below = level.getBlockState(neighbor.below());
            if (Passages.obstacle(feet)
                    || Passages.obstacle(below)
                    || !feet.getFluidState().isEmpty()
                    || !below.getFluidState().isEmpty()) return true;
        }
        return false;
    }

    @Override
    protected void followThePath() {
        // The vanilla tolerance can start a turn almost half a block early. Keep the
        // whole body on a narrow deck or in the aisle around furniture and vines.
        BlockPos next = path.getNextNodePos();
        double dx = Math.abs(mob.getX() - next.getX() - .5);
        double dz = Math.abs(mob.getZ() - next.getZ() - .5);
        if (dx <= .6 && dz <= .6 && (dx > .16 || dz > .16) && !mob.isInWater() && narrow(next)) {
            doStuckDetection(getTempMobPos());
            return;
        }
        super.followThePath();
    }

    @Override
    public void recomputePath() {
        if (!this.followingInteraction || this.path == null) {
            super.recomputePath();
            return;
        }
        long now = this.level.getGameTime();
        if (now - this.timeLastRecompute <= 20) {
            this.hasDelayedRecomputation = true;
            return;
        }
        Village patrol = activePatrol;
        Path updated =
                patrol == null
                        ? this.planInteraction(Set.of(this.path.getTarget()))
                        : this.planPatrol(patrol, this.path.getTarget());
        this.timeLastRecompute = now;
        this.hasDelayedRecomputation = false;
        // Door changes can request a recompute while the resident is taking a step.
        // Keep following the current path until it completes or becomes stuck.
        if (updated != null) {
            if (patrol == null) this.followInteraction(updated, this.speedModifier);
            else this.followPatrol(patrol, updated, this.speedModifier);
        }
    }

    /**
     * Vanilla may advance and steer during one tick. Check both the old and new node and cancel the
     * outstanding move command if a door, wall or newly surveyed building invalidates either.
     */
    private boolean stopUnsafePatrol() {
        if (activePatrol == null || isDone()) return false;
        BlockPos here = feet();
        if (StreetRoute.step(level, activePatrol, here, path.getNextNodePos())
                && (yieldTicks <= 0
                        || StreetRoute.step(
                                level,
                                activePatrol,
                                here,
                                BlockPos.containing(yieldSpot.x, yieldSpot.y + .5, yieldSpot.z))))
            return false;
        stop();
        mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0);
        return true;
    }

    @Override
    public void tick() {
        if (stopUnsafePatrol()) return;
        if (this.followingInteraction
                && !this.isDone()
                && !LoadedChunks.contains(this.level, this.path.getNextNode().asBlockPos())) {
            this.stop();
        }
        if (leaveObstacle()) return;
        if (isDone() && mob.isInWater()) seekShore();
        if (this.yieldTicks > 0 && !this.isDone()) {
            this.yieldTicks--;
            this.mob
                    .getMoveControl()
                    .setWantedPosition(
                            this.yieldSpot.x,
                            this.yieldSpot.y,
                            this.yieldSpot.z,
                            this.speedModifier);
            return;
        }
        // Preserve the destination only across an interruption *inside* navigation.
        // A stop requested by a goal (eating, sleeping, shift change) is intentional.
        Path walking = this.followingInteraction && !this.isDone() ? this.path : null;
        Village patrol = this.activePatrol;
        super.tick();
        if (walking != null
                && this.isDone()
                && !walking.getTarget().closerToCenterThan(this.mob.position(), 1.25)) {
            if (!walking.isDone()) markStall(walking.getNextNodePos());
            this.resume(walking.getTarget(), patrol);
        }
        if (!this.isDone()) {
            BlockPos position = this.path.getNextNodePos();
            if (stopUnsafePatrol()) return;
            // A new planting, shelf or counter may invalidate a cached route.
            // Preserve a step down from an obstacle in an old save.
            if (Passages.obstructed(level, position) && !Passages.obstructed(level, feet())) {
                rejoinAisle();
                return;
            }
            if (followingInteraction) {
                long now = level.getGameTime();
                if (!position.equals(watchedStep)) {
                    watchedStep = position;
                    stepSince = now;
                } else if (now - stepSince >= 45 && mob.onGround()) {
                    // Oscillation and jumping in place can fool distance-based stuck checks.
                    // Penalise only this step, so a single open doorway remains usable.
                    BlockPos destination = path.getTarget();
                    markStall(position);
                    stop();
                    resume(destination, patrol);
                    return;
                }
            }
            Vec3 stand =
                    Passages.stand(
                            this.level, position, this.mob.getBbWidth(), this.mob.getBbHeight());
            // A bridge or floor may disappear after the route was planned.
            if (stand == null
                    && mob.onGround()
                    && !mob.isInWater()
                    && (!level.getFluidState(position).isEmpty()
                            || !level.getFluidState(position.below()).isEmpty()
                            || followingInteraction
                                    && (Passages.unsafeSurface(level, position)
                                            || level.getBlockState(position).isAir()
                                                    && level.getBlockState(position.below())
                                                            .isAir()))) {
                rejoinAisle();
            } else if (stand != null && Math.abs(stand.y - position.getY()) < .61) {
                this.mob
                        .getMoveControl()
                        .setWantedPosition(stand.x, stand.y, stand.z, this.speedModifier);
            }
        }
    }

    /** A stranded resident may have no valid patrol or job destination on this bank. */
    private void seekShore() {
        long now = level.getGameTime();
        if (mob.isSleeping() || mob.isPassenger() || now < nextShoreSearch || !maySearch()) return;
        nextShoreSearch = now + 20;
        Set<BlockPos> banks = new LinkedHashSet<>();
        for (BlockPos pos : BlockPos.withinManhattan(mob.blockPosition(), 8, 1, 8)) {
            if (!LoadedChunks.contains(level, pos)
                    || !level.getFluidState(pos).isEmpty()
                    || level.getBlockState(pos.below())
                            .getCollisionShape(level, pos.below())
                            .isEmpty()
                    || Passages.unsafeSurface(level, pos)) continue;
            double y = Passages.floor(level, pos, mob.getBbWidth(), mob.getBbHeight());
            if (Math.abs(y - pos.getY()) <= .5) banks.add(pos.immutable());
            if (banks.size() >= 8) break;
        }
        if (banks.isEmpty()) return;
        Path shore = planInteraction(banks);
        if (shore != null) followInteraction(shore, 1);
    }

    private boolean leaveObstacle() {
        if (mob.isSleeping() || mob.isPassenger() || !mob.onGround()) {
            aisleExit = null;
            return false;
        }
        BlockPos feet = BlockPos.containing(mob.getX(), mob.getY() + .5, mob.getZ());
        if (aisleExit != null) {
            if (mob.position().distanceToSqr(aisleExit) < .04) {
                aisleExit = null;
                if (!isDone()) rejoinAisle();
                return false;
            }
            BlockPos exit = BlockPos.containing(aisleExit.x, aisleExit.y + .5, aisleExit.z);
            if (!LoadedChunks.contains(level, exit)
                    || !aisleExit.equals(
                            Passages.stand(level, exit, mob.getBbWidth(), mob.getBbHeight()))
                    || !VineyardRoutes.clear(mob, aisleExit)) aisleExit = null;
        }
        if (aisleExit == null) {
            if (!Passages.obstacle(level.getBlockState(feet))) return false;
            aisleExit = VineyardRoutes.exit(mob, feet);
            if (aisleExit == null) return false;
        }
        if (activePatrol != null
                && !StreetRoute.step(
                        level,
                        activePatrol,
                        feet,
                        BlockPos.containing(aisleExit.x, aisleExit.y + .5, aisleExit.z))) {
            aisleExit = null;
            return false;
        }
        // Also runs when the resident has no path, e.g. after a shove or shift change.
        mob.getMoveControl().setWantedPosition(aisleExit.x, aisleExit.y, aisleExit.z, .65);
        return true;
    }

    private void rejoinAisle() {
        BlockPos destination = followingInteraction ? path.getTarget() : null;
        Village patrol = activePatrol;
        stop();
        mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0);
        if (destination != null
                && LoadedChunks.contains(level, destination)
                && !Passages.obstructed(level, destination)) resume(destination, patrol);
    }

    private void markStall(BlockPos pos) {
        stalledStep = pos;
        avoidUntil = level.getGameTime() + 120;
    }

    boolean avoiding(BlockPos pos) {
        return level.getGameTime() < avoidUntil && pos.equals(stalledStep);
    }

    private void resume(BlockPos destination, @Nullable Village patrol) {
        if (!LoadedChunks.contains(this.level, destination)) return;
        long now = this.level.getGameTime();
        BlockPos here = this.mob.blockPosition();
        if (this.lastRecovery != null
                && now - this.lastRecoveryAt < 40
                && here.closerThan(this.lastRecovery, 2)) return;
        this.lastRecoveryAt = now;
        this.lastRecovery = here;
        Path replacement =
                patrol == null
                        ? this.planInteraction(Set.of(destination))
                        : this.planPatrol(patrol, destination);
        if (replacement == null) return;
        if (patrol == null) this.followInteraction(replacement, this.speedModifier);
        else this.followPatrol(patrol, replacement, this.speedModifier);
    }

    @Override
    protected PathFinder createPathFinder(int count) {
        this.nodeEvaluator = new RoadNodeEvaluator();
        this.nodeEvaluator.setCanPassDoors(true);
        return new PathFinder(this.nodeEvaluator, Math.max(count, 1024));
    }
}
