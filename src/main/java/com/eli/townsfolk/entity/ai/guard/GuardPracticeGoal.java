package com.eli.townsfolk.entity.ai.guard;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * One short drill per shift day in the barracks yard. Practice uses an armour stand or target block
 * without damaging player decorations or firing through a crowded yard.
 */
public final class GuardPracticeGoal extends TownsfolkGoal {
    private static final String LAST_DRILL = "townsfolk:last_drill";
    private BlockPos target;
    private ArmorStand dummy;
    private boolean range;
    private int ticks, progress;
    private long retryAt;

    public GuardPracticeGoal(TownsfolkEntity guard) {
        super(guard);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean available() {
        return village() != null
                && folk.getTarget() == null
                && !folk.isPassenger()
                && !folk.isSleeping()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isSworn()
                && !folk.isHungry()
                && ResidentRoutine.guardOnDuty(folk)
                && village().watch.orders(folk.getUUID()).train()
                && village().watch.currentAlarm(level(), folk.blockPosition()) == null;
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < retryAt) return false;
        retryAt = now + 800 + Math.floorMod(folk.getId(), 200);
        if (!available() || !GuardKit.isWeapon(folk.getMainHandItem())) return false;
        var data = folk.getPersistentData();
        if (data.contains(LAST_DRILL) && data.getLong(LAST_DRILL) == Calendar.day(level()))
            return false;
        Building site = village().nearest(BuildingType.BARRACKS, folk.blockPosition());
        if (site == null || !site.doorPos.closerThan(folk.blockPosition(), 40)) return false;
        BlockPos at = site.outsidePos();
        range = GuardKit.bow(folk.getMainHandItem());
        if (range) {
            for (var point : BlockPos.betweenClosed(at.offset(-8, -2, -8), at.offset(8, 3, 8))) {
                if (LoadedChunks.contains(level(), point)
                        && level().getBlockState(point).is(Blocks.TARGET)) {
                    target = point.immutable();
                    return true;
                }
            }
        } else {
            for (var stand :
                    level().getEntitiesOfClass(ArmorStand.class, new AABB(at).inflate(8, 3, 8))) {
                if (!stand.isAlive() || stand.isInvisible() || stand.isMarker()) continue;
                dummy = stand;
                target = stand.blockPosition();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        return target != null
                && ticks < 600
                && available()
                && LoadedChunks.contains(level(), target)
                && (range
                        ? level().getBlockState(target).is(Blocks.TARGET)
                        : dummy != null && dummy.isAlive() && dummy.blockPosition().equals(target));
    }

    @Override
    public void start() {
        ticks = progress = 0;
        startTrip();
        folk.setWorkStatus(Text.t(range ? "village.watch.range" : "village.watch.drill"));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (target == null) return;
        ++ticks;
        double reach = range ? 8 : 2.5;
        if (!isNear(target, reach)
                || !com.eli.townsfolk.entity.ai.nav.NavigationTargets.canInteract(folk, target)) {
            if (!continueTrip(() -> approachForTrip(target, null, reach, .7))) target = null;
            return;
        }
        folk.getNavigation().stop();
        lookAt(target);
        if (ticks % 20 == 1) {
            swing();
            level().sendParticles(
                            ParticleTypes.CRIT,
                            target.getX() + .5,
                            target.getY() + .7,
                            target.getZ() + .5,
                            5,
                            .18,
                            .2,
                            .18,
                            .01);
        }
        if (ticks % 10 == 0) {
            var captain = village().captain();
            boolean assisted =
                    captain != null
                            && !captain.id.equals(folk.getUUID())
                            && level().getEntity(captain.id) instanceof TownsfolkEntity mentor
                            && mentor.isAlive()
                            && !mentor.isSleeping()
                            && mentor.distanceToSqr(folk) <= 144
                            && ResidentRoutine.guardOnDuty(mentor);
            progress += assisted ? 20 : 10;
            if (progress >= 160) {
                folk.getPersistentData().putLong(LAST_DRILL, Calendar.day(level()));
                folk.addXp(12);
                target = null;
            }
        }
    }

    @Override
    public void stop() {
        folk.getNavigation().stop();
        folk.setWorkStatus(Component.empty());
        target = null;
        dummy = null;
    }
}
