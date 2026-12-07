package com.eli.townsfolk.entity.ai.guard;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import org.jspecify.annotations.Nullable;

/** Breaks off combat at low health and holds the guard out of combat until recovery. */
public final class GuardRetreatGoal extends TownsfolkGoal {
    private static final float BREAK_OFF = 0.40F;
    private static final float FIT_AGAIN = 0.80F;
    private @Nullable BlockPos haven;
    private int ticks;

    public GuardRetreatGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (shouldEat() || !needsRetreat()) return false;
        if (this.folk.getHealth() > this.folk.getMaxHealth() * BREAK_OFF) {
            return false;
        }

        if (this.folk.isSleeping() || this.folk.isJailed() || this.folk.isUnderArrest()) {
            return false;
        }

        if (this.folk.isSworn()) {
            return false;
        }

        this.haven = this.findHaven();
        return this.haven != null;
    }

    @Override
    public boolean canContinueToUse() {
        return this.haven != null
                && this.ticks < 3600
                && this.folk.getHealth() < this.folk.getMaxHealth() * FIT_AGAIN
                && village() != null
                && !this.folk.isSleeping()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !shouldEat();
    }

    private boolean needsRetreat() {
        if (folk.getTarget() != null) return true;
        if (this.folk.getLastHurtByMob() != null
                && this.folk.tickCount - this.folk.getLastHurtByMobTimestamp() < 80) return true;
        Village village = this.village();
        return village != null
                && !village.has(BuildingType.HOSPITAL)
                && this.folk.getHomeBed() == null;
    }

    private boolean shouldEat() {
        return com.eli.townsfolk.village.work.ResidentRoutine.criticalHunger(this.folk)
                && (this.folk.getLastHurtByMob() == null
                        || this.folk.tickCount - this.folk.getLastHurtByMobTimestamp() >= 80);
    }

    private @Nullable BlockPos findHaven() {
        Village village = this.village();
        if (village == null) {
            return null;
        }

        for (BuildingType buildingType :
                new BuildingType[] {
                    BuildingType.HOSPITAL,
                    BuildingType.BARRACKS,
                    BuildingType.TOWN_HALL,
                    BuildingType.CHURCH
                }) {
            Building nearest = village.nearest(buildingType, this.folk.blockPosition());
            if (nearest != null && LoadedChunks.contains(level(), nearest.insidePos())) {
                return nearest.insidePos();
            }
        }

        return village.center();
    }

    @Override
    public void start() {
        this.ticks = 0;
        this.resetStuck();
        this.folk.setTarget(null);
        this.folk.stopUsingItem();
        if (this.folk.isPassenger()) {
            this.folk.stopRiding();
        }

        this.folk.setWorkStatus(
                Text.t("text.townsfolk.guardretreatgoal.wounded_falling_back.c91ea9"));
        this.walkTo(this.haven, 1.25);
    }

    @Override
    public void tick() {
        this.ticks++;
        if (this.folk.getTarget() != null) {
            this.folk.setTarget(null);
        }

        if (this.haven != null) {
            if (this.ticks % 100 == 0
                    && this.folk.tickCount - this.folk.getLastHurtByMobTimestamp() >= 80) {
                this.folk.heal(1.0F);
            }

            if (this.isNear(this.haven, 2.5)) {
                this.folk.getNavigation().stop();
                if (this.ticks % 40 == 0) {
                    this.folk.heal(1.0F);
                    this.level()
                            .sendParticles(
                                    ParticleTypes.HAPPY_VILLAGER,
                                    this.folk.getX(),
                                    this.folk.getY() + 1.8,
                                    this.folk.getZ(),
                                    2,
                                    0.3,
                                    0.2,
                                    0.3,
                                    0.0);
                }
            } else {
                if (this.ticks % 10 == 0
                        && (this.folk.getNavigation().isDone() || this.checkStuck(80))) {
                    this.walkTo(this.haven, 1.25);
                    this.resetStuck();
                }
            }
        }
    }

    @Override
    public void stop() {
        this.folk.getNavigation().stop();
        this.folk.setWorkStatus(Component.empty());
        this.haven = null;
    }
}
