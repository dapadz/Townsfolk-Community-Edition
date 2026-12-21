package com.eli.townsfolk.entity.ai.guard;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.entity.ai.OpenGateGoal;
import com.eli.townsfolk.entity.ai.RiddenGoal;
import com.eli.townsfolk.entity.ai.farming.PenFinder;
import com.eli.townsfolk.entity.ai.farming.PenPlacer;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.farming.Stock;
import com.eli.townsfolk.village.security.PatrolBeat;
import com.eli.townsfolk.village.security.StreetRoute;
import com.eli.townsfolk.village.security.VillageWatch;
import com.eli.townsfolk.village.security.WatchDeployment;
import com.eli.townsfolk.village.security.WatchOrders;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.WorkState;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * Follows standing orders on foot or horseback, recording the current plan for the debug overlay.
 */
public class GuardPatrolGoal extends AbstractWorkGoal {
    private final List<BlockPos> route = new ArrayList<>();
    private int routeIndex;
    private String mode = "auto";
    private int arrived;
    private final Map<Integer, List<BlockPos>> plan = new TreeMap<>();
    private int previewIndex;
    private long nextPreview;
    private WatchOrders orders = WatchOrders.DEFAULT;
    private ResidentRoutine.GuardShift shift;
    private @Nullable WatchDeployment deployment;
    private int activeIndex = -1;
    private @Nullable BlockPos destination;
    private @Nullable BlockPos skipped;
    private String reason = "";
    private boolean manual;
    private long refreshRouteAt;
    private long nextMountCheck;
    private long horseWaitUntil;
    private @Nullable BlockPos horseSpot;
    private long mountPauseUntil;
    private int mountTries;
    private double lastHorseDist = -1.0;
    private long penEscapeAt;
    private BlockPos penExit;
    private BlockPos openedPenGate;
    private int noHorseRoad;
    private @Nullable BlockPos lastRoadBlock;

    public GuardPatrolGoal(TownsfolkEntity resident) {
        super(resident, Profession.GUARD);
    }

    @Override
    protected boolean requiresWorkplace() {
        return false;
    }

    @Override
    protected ItemStack heldTool() {
        return this.folk.getItemBySlot(EquipmentSlot.MAINHAND);
    }

    @Override
    protected boolean handItemIsPermanent() {
        return true;
    }

    @Override
    public boolean canUse() {
        if (!ResidentRoutine.guardOnDuty(this.folk) || this.folk.getTarget() != null) return false;
        if (this.retry-- > 0) {
            return false;
        } else if (this.folk.isChild() || this.folk.isSleeping() || this.folk.getHunger() < 10) {
            return false;
        } else if (this.folk.isSworn() || this.folk.isWalkingHome()) {
            this.folk.setPost(null);
            this.retry = 100;
            return false;
        } else if (Events.excusedFromWork(this.folk)) {
            this.retry = 40;
            return false;
        } else if (this.village() == null) {
            this.retry = 200;
            return false;
        } else {
            this.finished = false;
            return true;
        }
    }

    @Override
    public boolean canContinueToUse() {
        return !this.finished
                && ResidentRoutine.guardOnDuty(this.folk)
                && !this.folk.isSleeping()
                && this.folk.getHunger() >= 6
                && this.folk.getVillage() != null
                && this.orders == this.folk.getVillage().watch.orders(this.folk.getUUID())
                && this.shift == ResidentRoutine.guardShift(this.folk)
                && Objects.equals(
                        deployment,
                        this.folk.getVillage().watch.assignment(level(), folk.getUUID()))
                && this.folk.getTarget() == null
                && (this.folk.tickCount % 20 != 0 || !Events.excusedFromWork(this.folk));
    }

    @Override
    protected boolean needDeposit() {
        return false;
    }

    @Override
    protected boolean depositWhenIdle() {
        return false;
    }

    @Override
    public void start() {
        super.start();
        Village village = requireVillage();
        var previousOrders = orders;
        var previousShift = shift;
        shift = ResidentRoutine.guardShift(folk);
        orders = village.watch.orders(folk.getUUID());
        if (!orders.ride()) {
            dismount();
            horseWaitUntil = 0;
        }
        activeIndex = -1;
        if (orders != previousOrders
                || !Objects.equals(deployment, village.watch.assignment(level(), folk.getUUID()))
                || shift != previousShift
                || folk.getPost() == null && mode.equals("post")
                || route.isEmpty()
                || level().getGameTime() >= refreshRouteAt
                || folk.consumeAssignmentChange()) buildRoute(village);
        trace(null);
    }

    /** Use the vehicle's feet on horseback and round lowered path blocks to their walking node. */
    private BlockPos feet() {
        var traveler = folk.getVehicle() instanceof AbstractHorse horse ? horse : folk;
        return BlockPos.containing(traveler.getX(), traveler.getY() + .5, traveler.getZ());
    }

    private void buildRoute(Village village) {
        List<BlockPos> previous = List.copyOf(route);
        route.clear();
        skipped = null;
        reason = "";
        deployment = village.watch.assignment(level(), folk.getUUID());
        folk.consumeAssignmentChange();
        boolean applies = orders.applies(shift);
        manual = applies && !orders.points().isEmpty();
        if (manual) {
            mode = "manual";
            folk.setPost(null);
            // Old saves can contain roofs or interior clicks. Keep the saved orders editable and
            // reconsider them after construction or chunk loading, without walking to unsafe
            // points.
            for (BlockPos point : orders.points()) {
                if (village.isInside(point) && StreetRoute.walkable(level(), village, point))
                    route.add(point);
                else skip(point, problem(point));
            }
        } else {
            BlockPos district = applies ? orders.district() : null;
            boolean relief = shift == ResidentRoutine.GuardShift.RELIEF;
            BlockPos post = null;
            if (district == null) {
                if (deployment == null) {
                    if (!relief)
                        post = claimPost(village, village.buildingsOf(BuildingType.GUARD_POST));
                } else if (deployment.duty() == WatchDeployment.Duty.POST) {
                    post = deployment.center();
                } else if (deployment.duty() == WatchDeployment.Duty.AREA) {
                    district = deployment.center();
                }
            }
            folk.setPost(post);
            PatrolBeat beat =
                    PatrolBeat.automatic(
                            level(), village, folk.getUUID(), feet(), post, district, relief);
            mode = beat.mode();
            route.addAll(beat.points());
        }
        refreshRouteAt = level().getGameTime() + (route.isEmpty() ? 100 : manual ? 600 : 2400);
        activeIndex = -1;
        if (!route.equals(previous)) {
            routeIndex = 0;
            arrived = 0;
        }
        plan.clear();
        previewIndex = 0;
        nextPreview = level().getGameTime() + Math.floorMod(folk.getId(), 10);
    }

    /**
     * Preview only validated street segments. Each request is independent of the live navigation.
     */
    private void updatePlan() {
        // Never join the neighbours of a rejected manual stop with an invented shortcut.
        var stops = manual ? orders.points() : route;
        if (stops.size() < 2) return;
        long now = level().getGameTime();
        if (now < nextPreview || !requireVillage().watch.reservePreview(folk.getUUID(), now))
            return;
        int index = previewIndex;
        int legs = stops.size() == 2 ? 1 : stops.size();
        previewIndex = (index + 1) % legs;
        nextPreview = now + (previewIndex == 0 ? 160 : 10);
        var leg =
                StreetRoute.between(
                        level(),
                        requireVillage(),
                        stops.get(index),
                        stops.get((index + 1) % stops.size()));
        if (leg.isEmpty()) plan.remove(index);
        else plan.put(index, leg);
        trace(destination);
    }

    private void trace(@Nullable BlockPos destination) {
        this.destination = destination;
        Village village = village();
        if (village != null)
            village.watch.trace(
                    folk.getUUID(),
                    new VillageWatch.Trace(
                            route,
                            activeIndex,
                            destination,
                            skipped,
                            reason,
                            mode,
                            arrived,
                            List.copyOf(plan.values())));
    }

    private String problem(BlockPos anchor) {
        if (!LoadedChunks.contains(level(), anchor)) return "unloaded";
        return StreetRoute.exposed(level(), requireVillage(), anchor) ? "blocked" : "indoors";
    }

    private void skip(BlockPos point, String why) {
        skipped = point.immutable();
        reason = why;
    }

    private void rejected(BlockPos point, String why) {
        skip(point, why);
        trace(null);
    }

    /**
     * Keep an existing post while it is available. Unloaded outposts cannot anchor a local beat.
     */
    private @Nullable BlockPos claimPost(Village village, List<Building> posts) {
        if (posts.isEmpty()) return null;
        var occupied = new java.util.HashSet<BlockPos>();
        for (var other : village.residents()) {
            if (other != folk
                    && other.getPost() != null
                    && other.isAlive()
                    && !other.isSworn()
                    && !other.isJailed()
                    && !other.isSleeping()
                    && !other.isIll()
                    && ResidentRoutine.guardOnDuty(other)) occupied.add(other.getPost());
        }
        BlockPos best = null;
        double distance = Double.POSITIVE_INFINITY;
        for (Building post : posts) {
            BlockPos point = post.doorPos;
            if (occupied.contains(point) || !LoadedChunks.contains(level(), point)) continue;
            if (point.equals(folk.getPost())) return point;
            double candidate = point.distSqr(feet());
            if (candidate < distance) {
                best = point;
                distance = candidate;
            }
        }
        return best;
    }

    private void tryMount(Village village) {
        if (!orders.ride()) return;
        long tickCount = this.folk.tickCount;
        if (tickCount >= this.mountPauseUntil) {
            if (this.folk.isPassenger()) {
                this.mountTries = 0;
            } else if (this.folk.getHunger() >= 14
                    && !this.folk.isSleeping()
                    && this.folk.getTarget() == null) {
                if (tickCount >= this.nextMountCheck) {
                    this.nextMountCheck = tickCount + 100L;
                    Building nearest =
                            village.nearest(BuildingType.STABLE, this.folk.blockPosition());
                    if (nearest == null) {
                        this.horseWaitUntil = 0L;
                    } else if (this.folk.lookup(this.folk.getMountId())
                                    instanceof AbstractHorse horse
                            && horse.isAlive()) {
                        this.horseSpot = horse.blockPosition();
                        double lastHorseDist = horse.distanceToSqr(this.folk);
                        if (horse.isSaddled() && lastHorseDist < 16.0 && !horse.isVehicle()) {
                            if (this.folk.mountOnCooldown()) {
                                this.nextMountCheck = tickCount + 200L;
                            } else {
                                RiddenGoal.attach(horse);
                                this.folk.startRiding(horse, true);
                                this.noHorseRoad = 0;
                                this.mountTries = 0;
                                this.horseWaitUntil = 0L;
                                this.lastHorseDist = -1.0;
                            }
                        } else if (!horse.isSaddled() && lastHorseDist < 16.0) {
                            if (!this.tackUp(village, nearest, horse)) {
                                this.mountPauseUntil = tickCount + 1200L;
                            }
                        } else {
                            if (this.lastHorseDist >= 0.0
                                    && lastHorseDist > this.lastHorseDist - 4.0) {
                                this.mountTries++;
                            } else {
                                this.mountTries = 0;
                            }

                            this.lastHorseDist = lastHorseDist;
                            if (this.mountTries > 6 && lastHorseDist > 100.0) {
                                BlockPos pos =
                                        PenPlacer.safeSpot(
                                                this.level(),
                                                this.folk.blockPosition(),
                                                horse,
                                                null);
                                if (pos != null && StreetRoute.walkable(level(), village, pos)) {
                                    horse.moveTo(
                                            pos.getX() + 0.5,
                                            pos.getY(),
                                            pos.getZ() + 0.5,
                                            horse.getYRot(),
                                            0.0F);
                                    this.mountTries = 0;
                                    this.lastHorseDist = -1.0;
                                }
                            }

                            if (this.mountTries > 20) {
                                this.horseSpot = null;
                                this.horseWaitUntil = 0L;
                                this.mountTries = 0;
                                this.lastHorseDist = -1.0;
                                this.mountPauseUntil = tickCount + 1200L;
                            } else {
                                this.horseWaitUntil = tickCount + 1200L;
                            }
                        }
                    } else {
                        this.folk.setMountId(null);
                        this.lastHorseDist = -1.0;
                        var entitiesOfClass =
                                this.level()
                                        .getEntitiesOfClass(
                                                AbstractHorse.class,
                                                this.penSearchBox(nearest, 6.0),
                                                horse2 ->
                                                        horse2.isAlive()
                                                                && !horse2.isBaby()
                                                                && !horse2.isVehicle()
                                                                && this.claimedBy(horse2) == null
                                                                && Stock.unowned(horse2)
                                                                && !horse2.hasCustomName()
                                                                && !horse2.isLeashed()
                                                                && TownsfolkTags.is(
                                                                        horse2,
                                                                        TownsfolkTags.MOUNTS));
                        if (entitiesOfClass.isEmpty()) {
                            this.horseWaitUntil = 0L;
                            this.mountTries = 0;
                            this.horseSpot = null;
                        } else {
                            AbstractHorse horse3 = entitiesOfClass.get(0);

                            for (AbstractHorse horse4 : entitiesOfClass) {
                                if (horse4.distanceToSqr(this.folk)
                                        < horse3.distanceToSqr(this.folk)) {
                                    horse3 = horse4;
                                }
                            }

                            this.horseSpot = horse3.blockPosition();
                            if (horse3.distanceToSqr(this.folk) >= 16.0) {
                                if (this.horseWaitUntil <= tickCount) {
                                    this.horseWaitUntil = tickCount + 1200L;
                                }

                                if (++this.mountTries > 12) {
                                    this.giveUpOnRiding();
                                }
                            } else if (!this.tackUp(village, nearest, horse3)) {
                                this.giveUpOnRiding();
                            } else {
                                this.folk.setMountId(horse3.getUUID());
                                RiddenGoal.attach(horse3);
                                this.folk.startRiding(horse3, true);
                                this.mountTries = 0;
                                this.horseWaitUntil = 0L;
                                this.horseSpot = null;
                            }
                        }
                    }
                }
            } else {
                this.horseWaitUntil = 0L;
            }
        }
    }

    private boolean tackUp(Village village, Building building, AbstractHorse horse) {
        if (!horse.isTamed()) {
            horse.setTamed(true);
        }

        if (!horse.isSaddled()) {
            ItemStack stack =
                    this.folk.takeFromInventory(currentStack -> currentStack.is(Items.SADDLE), 1);
            if (stack.isEmpty()) {
                stack =
                        village.takeFromBuilding(
                                this.level(), building, stack2 -> stack2.is(Items.SADDLE), 1);
            }

            if (stack.isEmpty()) {
                this.folk.setWorkStatus(
                        Text.t("text.townsfolk.guardpatrolgoal.no_saddle_in_stores.7222d0"));
                this.folk.think(Thought.NEEDS_SADDLE, 300);
                return false;
            }

            horse.equipSaddle(stack, SoundSource.NEUTRAL);
        }

        if (horse instanceof Horse horse2 && horse2.getBodyArmorItem().isEmpty()) {
            Predicate<ItemStack> matches =
                    stack3 ->
                            stack3.is(Items.IRON_HORSE_ARMOR)
                                    || stack3.is(Items.GOLDEN_HORSE_ARMOR)
                                    || stack3.is(Items.DIAMOND_HORSE_ARMOR);
            ItemStack stack4 = village.takeFromBuilding(this.level(), building, matches, 1);
            if (!stack4.isEmpty()) {
                horse2.setBodyArmorItem(stack4);
            }
        }

        return true;
    }

    private void giveUpOnRiding() {
        this.horseSpot = null;
        this.horseWaitUntil = 0L;
        this.mountTries = 0;
        this.mountPauseUntil = this.folk.tickCount + 2400;
        this.folk.setMountId(null);
    }

    @Override
    protected PathNavigation nav() {
        return this.folk.getVehicle() instanceof AbstractHorse horse
                ? horse.getNavigation()
                : super.nav();
    }

    @Override
    protected boolean walkTo(BlockPos pos, double distance) {
        if (!(this.folk.getVehicle() instanceof AbstractHorse horse)) {
            Village town = requireVillage();
            Path route = this.roadNavigation().planPatrol(town, pos);
            boolean walking =
                    route != null && this.roadNavigation().followPatrol(town, route, distance);
            if (!walking && !roadNavigation().searchDeferred()) rejected(pos, "path");
            return walking;
        } else {
            PathNavigation navigation = horse.getNavigation();
            if (navigation.isInProgress() && pos.equals(navigation.getTargetPos())) {
                return true;
            }

            Path path = navigation.createPath(pos, 1);
            if (!VillageWatch.streetPath(level(), requireVillage(), feet(), path)) {
                rejected(pos, "rider");
                dismount();
                folk.pauseMounting(1200);
                return walkTo(pos, distance);
            }

            return navigation.moveTo(path, distance * 3.2);
        }
    }

    @Override
    public void tick() {
        if (this.folk.tickCount % 1200 == 0) this.folk.addXp(1);
        updatePlan();
        if (this.folk.tickCount % 40 == 0) requireVillage().watch.visited(level(), feet());
        this.closePenGate(false);
        if (!this.folk.isPassenger() && this.walkOutOfPen(this.folk)) return;

        if (this.folk.getVehicle() instanceof AbstractHorse horse) {
            if (horse.getNavigation().isInProgress()
                    && !StreetRoute.step(
                            level(),
                            requireVillage(),
                            feet(),
                            horse.getNavigation().getPath().getNextNodePos())) {
                dismount();
                folk.pauseMounting(1200);
                startTrip();
            } else if (!horse.isAlive()
                    || this.folk.isSleeping()
                    || this.folk.getHunger() < 12
                    || this.phase == AbstractWorkGoal.Phase.DEPOSIT
                    || this.needDeposit()) {
                this.dismount();
            } else if (this.walkOutOfPen(horse)) {
                return;
            } else if (this.target != null
                    && this.phase == AbstractWorkGoal.Phase.WALK
                    && this.folk.tickCount % 10 == 0) {
                BlockPos lastRoadBlock = this.walkTarget(this.target);
                PathNavigation navigation = horse.getNavigation();
                if (!navigation.isDone() && lastRoadBlock.equals(navigation.getTargetPos())) {
                    this.noHorseRoad = 0;
                } else {
                    if (!lastRoadBlock.equals(this.lastRoadBlock)) {
                        this.lastRoadBlock = lastRoadBlock;
                        this.noHorseRoad = 0;
                    }

                    if (!this.walkTo(lastRoadBlock, 0.62)) {
                        this.noHorseRoad++;
                    } else {
                        this.noHorseRoad = 0;
                    }
                }

                if (this.noHorseRoad >= 4) {
                    this.noHorseRoad = 0;
                    this.dismount();
                    this.folk.pauseMounting(1200);
                    this.folk.setWorkStatus(
                            Text.t(
                                    "text.townsfolk.guardpatrolgoal.leading_the_horse_round.f1c6c4"));
                }
            }
        }

        Phase previous = this.phase;
        super.tick();
        if (this.phase == Phase.WALK
                && this.folk.workState != WorkState.SEARCH
                && this.nav().isInProgress()
                && (previous != Phase.WALK
                        || this.folk
                                .getWorkStatus()
                                .equals(net.minecraft.network.chat.Component.empty()))) {
            this.folk.setWorkStatus(
                    Text.t(
                            this.folk.tickCount < this.horseWaitUntil
                                    ? "text.townsfolk.guardpatrolgoal.going_to_the_stable_for_a_horse.72fc2b"
                                    : "village.work.guard_patrol"));
        } else if (this.phase == Phase.ACT && previous != Phase.ACT) {
            if (activeIndex >= 0 && route.get(activeIndex).equals(this.target)) {
                arrived++;
                if (this.target.equals(skipped)) {
                    skipped = null;
                    reason = "";
                }
                requireVillage().watch.visited(level(), feet());
                trace(this.target);
            }
            this.folk.setWorkStatus(Text.t("village.work.guard_watch"));
        }
    }

    private boolean walkOutOfPen(Mob traveler) {
        PathNavigation navigation = traveler.getNavigation();
        if (this.penExit != null
                && this.penExit.equals(navigation.getTargetPos())
                && navigation.isInProgress()) return true;
        if (this.folk.tickCount < this.penEscapeAt) return false;
        this.penExit = null;
        this.penEscapeAt = this.folk.tickCount + 40;
        Village village = this.village();
        Building pen = village == null ? null : this.penHolding(village, traveler.blockPosition());
        if (pen == null) return false;

        BlockPos outside = PenPlacer.safeSpot(this.level(), pen.outsidePos(), traveler, null);
        if (outside == null || PenFinder.encloses(this.level(), pen, outside))
            outside = this.outsideThePen(pen, traveler);
        if (outside == null) return false;

        BlockPos gate = pen.doorPos;
        if (OpenGateGoal.openIfClosed(this.folk, gate)) this.openedPenGate = gate;
        Path route =
                traveler == folk
                        ? roadNavigation().planPatrol(village, outside)
                        : navigation.createPath(outside, 0);
        if (route != null
                && VillageWatch.streetPath(level(), village, feet(), route)
                && (traveler == folk
                        ? roadNavigation().followPatrol(village, route, .68)
                        : navigation.moveTo(route, 1.05))) {
            this.penExit = route.getTarget();
            return true;
        }
        this.closePenGate(true);
        if (traveler != this.folk) {
            this.dismount();
            this.folk.pauseMounting(1200);
        }
        return false;
    }

    private void closePenGate(boolean leavingGoal) {
        BlockPos gate = this.openedPenGate;
        if (gate == null || !LoadedChunks.contains(this.level(), gate)) return;
        if (!leavingGoal
                && (this.penExit != null
                                && this.penExit.equals(this.nav().getTargetPos())
                                && this.nav().isInProgress()
                        || gate.closerToCenterThan(this.folk.position(), 2.5))) return;
        if (!OpenGateGoal.closeIfClear(this.folk, gate)) return;
        this.folk.setHeldGate(null);
        this.openedPenGate = null;
    }

    private AABB penSearchBox(Building building, double distance) {
        AABB bounds = building.aabb().inflate(distance);
        if (building.penBox != null) {
            bounds =
                    bounds.minmax(
                            new AABB(
                                    building.penBox.minX(),
                                    building.penBox.minY(),
                                    building.penBox.minZ(),
                                    building.penBox.maxX() + 1,
                                    building.penBox.maxY() + 1,
                                    building.penBox.maxZ() + 1));
        }

        return bounds;
    }

    private @Nullable Building penHolding(Village village, BlockPos pos) {
        for (BuildingType buildingType : BuildingType.values()) {
            if (!com.eli.townsfolk.village.farming.Husbandry.managed(buildingType)) continue;
            for (Building building : village.buildingsOf(buildingType)) {
                if (!(building.center().distSqr(pos) > 4096.0)
                        && PenFinder.encloses(this.level(), building, pos)) {
                    return building;
                }
            }
        }

        return null;
    }

    private @Nullable BlockPos outsideThePen(Building building, Mob mob) {
        BlockPos center = building.center();

        for (byte value = 4; value <= 16; value += 2) {
            for (Direction direction : Plane.HORIZONTAL) {
                BlockPos position = center.relative(direction, value);

                for (int index = 3; index >= -3; index--) {
                    BlockPos position2 = position.offset(0, index, 0);
                    if (this.level().isLoaded(position2)
                            && !PenFinder.encloses(this.level(), building, position2)) {
                        BlockPos pos = PenPlacer.safeSpot(this.level(), position2, mob, null);
                        if (pos != null && !PenFinder.encloses(this.level(), building, pos)) {
                            return pos;
                        }
                    }
                }
            }
        }

        return null;
    }

    private void dismount() {
        this.noHorseRoad = 0;
        this.lastRoadBlock = null;
        if (this.folk.getVehicle() instanceof AbstractHorse horse) {
            horse.getNavigation().stop();
            this.folk.stopRiding();
        }
    }

    @Override
    public void stop() {
        this.folk.setPost(null);
        if (village() != null) village().watch.trace(folk.getUUID(), null);
        this.penExit = null;
        this.closePenGate(true);
        if (this.folk.getTarget() == null || !this.folk.isPassenger()) {
            this.dismount();
        }

        super.stop();
    }

    private @Nullable TownsfolkEntity claimedBy(AbstractHorse horse) {
        Village village = this.village();
        if (village == null) {
            return null;
        }

        for (TownsfolkEntity resident : village.residents()) {
            if (resident != this.folk && horse.getUUID().equals(resident.getMountId())) {
                return resident;
            }
        }

        return null;
    }

    static boolean isGuardWeapon(ItemStack stack) {
        return GuardKit.isWeapon(stack);
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        Village village = this.requireVillage();
        this.tryMount(village);
        if (this.folk.tickCount < this.horseWaitUntil && !this.folk.isPassenger()) {
            Building stable = village.nearest(BuildingType.STABLE, feet());
            BlockPos origin =
                    horseSpot != null ? horseSpot : stable == null ? null : stable.outsidePos();
            BlockPos approach =
                    origin == null ? null : StreetRoute.nearest(level(), village, origin, 2);
            if (approach != null) {
                this.folk.setWorkStatus(
                        Text.t(
                                "text.townsfolk.guardpatrolgoal.going_to_the_stable_for_a_horse.72fc2b"));
                activeIndex = -1;
                trace(null);
                return approach;
            }
            giveUpOnRiding();
        }
        if (level().getGameTime() >= refreshRouteAt || folk.consumeAssignmentChange())
            buildRoute(village);
        for (int i = 0; i < route.size(); i++) {
            activeIndex = routeIndex;
            if (activeIndex == 0) arrived = 0;
            BlockPos point = route.get(routeIndex);
            routeIndex = (routeIndex + 1) % route.size();
            if (isBlacklisted(point)) {
                skip(point, "path");
                continue;
            }
            if (!StreetRoute.walkable(level(), village, point)) {
                skip(point, problem(point));
                refreshRouteAt = Math.min(refreshRouteAt, level().getGameTime() + 100);
                continue;
            }
            if (!manual && route.size() > 1 && withinReach(point)) continue;
            trace(point);
            return point;
        }
        // Never invent an indoor fallback, particularly for an old route containing only roofs.
        activeIndex = -1;
        trace(null);
        if (StreetRoute.walkable(level(), village, feet())) return feet();
        BlockPos exit = StreetRoute.nearest(level(), village, feet(), 5);
        return exit != null && !isBlacklisted(exit) ? exit : null;
    }

    @Override
    protected boolean withinReach(BlockPos point) {
        return super.withinReach(point) && StreetRoute.walkable(level(), requireVillage(), feet());
    }

    @Override
    protected double reach() {
        return this.folk.isPassenger() || this.folk.tickCount < this.horseWaitUntil ? 3.0 : 1.4;
    }

    @Override
    protected int duration() {
        return orders.applies(shift) ? orders.seconds() * 20 : 60;
    }

    /** The waiting time in standing orders is measured in wall-clock seconds at 20 TPS. */
    @Override
    protected int scaled(int ticks) {
        return ticks;
    }

    @Override
    protected int xpPerAction() {
        return 2;
    }

    @Override
    protected void performAction(BlockPos pos) {
        int amount = 6 + this.folk.getStat(Stat.VITALITY) / 3;

        for (TownsfolkEntity resident :
                this.level()
                        .getEntitiesOfClass(
                                TownsfolkEntity.class,
                                this.folk.getBoundingBox().inflate(amount),
                                currentResident ->
                                        currentResident != this.folk
                                                && currentResident.isAlive())) {
            if (this.folk.getRandom().nextFloat() < 0.3F) {
                resident.addHappiness(1);
            }
        }
    }
}
