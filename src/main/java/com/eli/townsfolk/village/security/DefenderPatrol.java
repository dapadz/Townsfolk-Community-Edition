package com.eli.townsfolk.village.security;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Creeper;
import org.jspecify.annotations.Nullable;

/**
 * Drives a defender back to its post between fights. Real combat still uses the mob's combat goals.
 */
final class DefenderPatrol extends Goal {
    private final Mob mob;
    private Village town;
    private BlockPos destination;
    private long nextBark;
    private long validUntil;
    private long repath;
    private int radius;

    private DefenderPatrol(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    private static DefenderPatrol attach(Mob mob) {
        for (var entry : mob.goalSelector.getAvailableGoals()) {
            if (entry.getGoal() instanceof DefenderPatrol patrol) return patrol;
        }
        var patrol = new DefenderPatrol(mob);
        mob.goalSelector.addGoal(2, patrol);
        return patrol;
    }

    static boolean permitted(LivingEntity target) {
        return !(target instanceof Creeper) && VillageWatch.threat(target);
    }

    static void direct(
            ServerLevel level,
            Village town,
            Mob mob,
            @Nullable TownsfolkEntity handler,
            @Nullable Building site) {
        DefenderPatrol patrol = attach(mob);
        patrol.town = town;
        long now = level.getGameTime();
        patrol.validUntil = now + 50;
        boolean onWatch = town.defense.canFight(mob);
        var target = onWatch ? town.watch.currentAlarm(level, mob.blockPosition(), false) : null;
        if (handler != null && handler.getTarget() != null && permitted(handler.getTarget()))
            target = handler.getTarget();
        if (mob instanceof Wolf dog) {
            site = town.nearest(BuildingType.BARRACKS, dog.blockPosition());
            if (handler != null && target == null && now >= patrol.nextBark) {
                target =
                        level
                                .getEntitiesOfClass(
                                        Mob.class,
                                        dog.getBoundingBox().inflate(13, 5, 13),
                                        other ->
                                                other.isAlive()
                                                        && permitted(other)
                                                        && handler.withinBeat(other)
                                                        && dog.hasLineOfSight(other))
                                .stream()
                                .min(Comparator.comparingDouble(other -> dog.distanceToSqr(other)))
                                .orElse(null);
                if (target != null) {
                    dog.playSound(SoundEvents.WOLF_AMBIENT, 1, 1.15f);
                    town.watch.alarm(handler, target);
                }
                patrol.nextBark = now + (target == null ? 40 : 120);
            }
            boolean rest =
                    handler == null
                            && site != null
                            && dog.blockPosition().closerThan(site.outsidePos(), 4);
            dog.setOrderedToSit(rest);
            if (dog.isInSittingPose() != rest) dog.setInSittingPose(rest);
        } else if (mob.getHealth() < mob.getMaxHealth()
                && target == null
                && mob.getTarget() == null) {
            var forge = town.nearest(BuildingType.FORGE, mob.blockPosition());
            if (forge != null) site = forge;
        }

        patrol.destination =
                handler != null
                        ? handler.blockPosition()
                        : site == null ? town.center() : site.outsidePos();
        patrol.radius = handler != null || mob instanceof Wolf ? 3 : 6;
        if (mob.getTarget() != null
                && (!onWatch
                        || !permitted(mob.getTarget())
                        || !mob.blockPosition().closerThan(patrol.destination, 36)))
            mob.setTarget(null);
        if (onWatch
                && target != null
                && permitted(target)
                && mob.distanceToSqr(target) < 32 * 32
                && target.blockPosition().closerThan(patrol.destination, 32)) mob.setTarget(target);
    }

    @Override
    public boolean canUse() {
        return mob.getTarget() == null
                && destination != null
                && mob.level().getGameTime() < validUntil
                && !mob.isInWater()
                && !mob.isLeashed();
    }

    @Override
    public void tick() {
        if (mob.blockPosition().closerThan(destination, radius)) {
            mob.getNavigation().stop();
            return;
        }
        BlockPos feet = BlockPos.containing(mob.getX(), mob.getY() + .5, mob.getZ());
        var active = mob.getNavigation().getPath();
        if (active != null
                && !active.isDone()
                && !StreetRoute.step(mob.level(), town, feet, active.getNextNodePos())) {
            mob.getNavigation().stop();
            mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0);
        }
        long now = mob.level().getGameTime();
        if (now < repath || !LoadedChunks.contains(mob.level(), destination)) return;
        repath = now + 20;
        var path = mob.getNavigation().createPath(destination, 2);
        if (path == null) return;
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            var point = path.getNode(i).asBlockPos();
            if (!StreetRoute.step(mob.level(), town, feet, point)) {
                path.truncateNodes(i);
                break;
            }
            feet = point;
        }
        if (!path.isDone()) mob.getNavigation().moveTo(path, mob instanceof Wolf ? 1.28 : .95);
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
    }
}
