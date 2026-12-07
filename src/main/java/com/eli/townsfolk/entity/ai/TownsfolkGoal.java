package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Base for resident goals that need server level access, village membership, schedule checks or
 * navigation.
 */
public abstract class TownsfolkGoal extends Goal {
    protected final TownsfolkEntity folk;
    protected int stuckTicks;
    private Vec3 lastPosition;
    private long progressAt;
    private BlockPos requestedTarget;
    private Path requestedPath;
    private int repathAfter;
    private BlockPos lastReplanFrom;
    private int samePlaceRetries;
    private long tryRouteAt;
    private boolean routeStarted;
    private BlockPos previousApproach;

    public boolean isReplanning() {
        return this.tryRouteAt > 0;
    }

    protected TownsfolkGoal(TownsfolkEntity folk) {
        this.folk = folk;
    }

    protected ServerLevel level() {
        return (ServerLevel) this.folk.level();
    }

    protected @Nullable Village village() {
        return this.folk.getVillage();
    }

    protected Schedule.Activity phase() {
        return ResidentRoutine.phase(this.folk);
    }

    protected boolean canUseContainer(BlockPos target) {
        return LoadedChunks.contains(this.level(), target)
                && NavigationTargets.canInteract(this.folk, target);
    }

    protected boolean isDaytime() {
        Schedule.Activity phase = this.phase();
        return phase == Schedule.Activity.WORK
                || phase == Schedule.Activity.BREAK
                || phase == Schedule.Activity.MORNING;
    }

    protected boolean isEvening() {
        return this.phase() == Schedule.Activity.LEISURE;
    }

    protected boolean isNighttime() {
        return this.phase() == Schedule.Activity.SLEEP;
    }

    protected boolean walkTo(BlockPos target, double speed) {
        if (target == null) return false;
        RoadPathNavigation navigation = this.roadNavigation();
        if (target.equals(this.requestedTarget)
                && navigation.getPath() == this.requestedPath
                && navigation.isInProgress()
                && this.folk.tickCount < this.repathAfter) {
            return true;
        }
        Village village = this.village();
        Building owner = village == null ? null : village.pointBuilding(target);
        Path path;
        if (owner != null) {
            path =
                    NavigationTargets.interactionPath(
                            this.folk,
                            target,
                            owner.containers.contains(target) ? null : owner,
                            2.2);
        } else {
            Building building = this.targetBuilding(target);
            path =
                    building != null
                                    && building.enclosed
                                    && !building.contains(this.folk.blockPosition())
                            ? NavigationTargets.buildingPath(this.folk, building)
                            : NavigationTargets.path(this.folk, target);
        }
        if (path == null || !navigation.followInteraction(path, speed)) return false;
        this.requestedTarget = target.immutable();
        this.requestedPath = path;
        this.repathAfter = this.folk.tickCount + 40 + Math.floorMod(this.folk.getId(), 10);
        return true;
    }

    protected RoadPathNavigation roadNavigation() {
        return (RoadPathNavigation) this.folk.getNavigation();
    }

    protected PathNavigation nav() {
        return this.folk.getNavigation();
    }

    /** Keep a work assignment across a lost path. A cancelled goal never retries by itself. */
    protected void startTrip() {
        this.lastReplanFrom = this.folk.blockPosition();
        this.samePlaceRetries = 0;
        this.tryRouteAt = 0;
        this.routeStarted = false;
        this.previousApproach = null;
        this.resetStuck();
    }

    /** Returns false only if a fresh assignment has no route or repeated recovery failed. */
    protected boolean continueTrip(BooleanSupplier plan) {
        long now = this.level().getGameTime();
        if (now < this.tryRouteAt) return true;
        if (this.routeStarted && this.tryRouteAt == 0) {
            boolean moving =
                    this.nav().isInProgress() || this.roadNavigation().finishInteractionApproach();
            if (moving && !this.checkStuck(80)) return true;
        }
        BlockPos here = this.folk.blockPosition();
        if (this.lastReplanFrom == null || !this.lastReplanFrom.closerThan(here, 2)) {
            this.lastReplanFrom = here;
            this.samePlaceRetries = 0;
        }
        if (this.samePlaceRetries >= 4) return false;
        if (this.nav().isInProgress()) this.nav().stop();
        this.roadNavigation().clearSearchDeferred();
        boolean started = plan.getAsBoolean();
        if (!started && NavigationTargets.deferred(this.folk)) {
            // No search was attempted this tick. Count neither a failed route nor a retry.
            this.tryRouteAt = now + 2 + Math.floorMod(this.folk.getId(), 4);
        } else {
            if (this.routeStarted) this.samePlaceRetries++;
            if (started) {
                this.routeStarted = true;
                this.tryRouteAt = 0;
                this.previousApproach = this.nav().getTargetPos();
                this.resetStuck();
                if (this.folk.workState == WorkState.SEARCH
                        || this.folk.getWorkStatus().equals(Text.t("village.work.rerouting")))
                    this.folk.setWorkStatus(Component.empty());
                this.folk.workState = WorkState.TRAVEL;
                return true;
            }
            if (!this.routeStarted || this.samePlaceRetries >= 4) return false;
            this.tryRouteAt = now + 8 + Math.floorMod(this.folk.getId(), 5);
        }
        this.folk.setWorkStatus(Text.t("village.work.rerouting"));
        return true;
    }

    /** If a worker stalls repeatedly at the same spot, try a different side of the block. */
    protected boolean approachForTrip(
            BlockPos target, @Nullable Building building, double reach, double speed) {
        if (this.samePlaceRetries > 0 && this.previousApproach != null) {
            Path alternate =
                    NavigationTargets.interactionPath(
                            this.folk,
                            target,
                            building,
                            reach,
                            point -> !point.equals(this.previousApproach));
            if (alternate != null) return this.roadNavigation().followInteraction(alternate, speed);
            if (NavigationTargets.deferred(this.folk)) return false;
        }
        return this.walkToInteraction(target, building, reach, speed);
    }

    protected boolean walkInto(Building building, double speed) {
        Path route = NavigationTargets.buildingPath(this.folk, building);
        return route != null && this.roadNavigation().followInteraction(route, speed);
    }

    protected boolean walkToInteraction(
            BlockPos target, @Nullable Building building, double reach, double speed) {
        Path route = NavigationTargets.interactionPath(this.folk, target, building, reach);
        return route != null && this.roadNavigation().followInteraction(route, speed);
    }

    protected Building targetBuilding(BlockPos target) {
        Village v = this.village();
        if (v == null) return null;
        // A container or bed identifies its owner more precisely than overlapping footprints.
        Building exact = v.pointBuilding(target);
        if (exact != null) return exact;
        var assignment = v.farms.get(this.folk.getUUID());
        Building assigned = assignment == null ? null : v.buildings.get(assignment.building());
        return assigned != null && assigned.contains(target) ? assigned : v.buildingAt(target);
    }

    protected boolean isNear(BlockPos pos, double distance) {
        return this.folk.position().distanceToSqr(Vec3.atCenterOf(pos)) <= distance * distance;
    }

    protected boolean isNearFlat(BlockPos pos, double distance) {
        double offset = this.folk.getX() - (pos.getX() + 0.5);
        double offset2 = this.folk.getZ() - (pos.getZ() + 0.5);
        return offset * offset + offset2 * offset2 <= distance * distance
                && Math.abs(this.folk.getY() - pos.getY()) <= 3.0;
    }

    protected void lookAt(BlockPos pos) {
        this.folk.getLookControl().setLookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    protected void swing() {
        this.folk.swing(InteractionHand.MAIN_HAND);
    }

    protected void playSound(SoundEvent event, float factor, float factor2) {
        this.level()
                .playSound(
                        (Player) null,
                        this.folk.blockPosition(),
                        event,
                        SoundSource.NEUTRAL,
                        factor,
                        factor2);
    }

    protected BlockState state(BlockPos pos) {
        return this.folk.level().getBlockState(pos);
    }

    protected boolean checkStuck(int ticks) {
        long now = this.folk.level().getGameTime();
        Vec3 current = this.folk.position();
        // Repeated jumps into a wall change Y but never advance the trip.
        if (this.lastPosition == null
                || current.subtract(this.lastPosition).horizontalDistanceSqr() > .16) {
            this.lastPosition = current;
            this.progressAt = now;
        }
        this.stuckTicks = (int) Math.max(0, now - this.progressAt);
        return this.stuckTicks > ticks;
    }

    protected void resetStuck() {
        this.stuckTicks = 0;
        this.lastPosition = this.folk.position();
        this.progressAt = this.folk.level().getGameTime();
    }

    protected int scaled(int count) {
        return Math.max(5, Math.round(count / this.folk.workSpeed()));
    }
}
