package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.Townsfolk;
import java.util.ArrayList;
import java.util.EnumSet;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.ai.goal.SitWhenOrderedToGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;

/** Keeps a resting companion in place until the sit order is lifted. */
public final class PetSitGoal extends Goal {
    private final TamableAnimal mob;

    public PetSitGoal(TamableAnimal mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.JUMP, Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (!this.mob.isTame()) {
            return false;
        } else if (this.mob.isInWaterOrBubble()) {
            return false;
        } else {
            return !this.mob.onGround() ? false : this.mob.isOrderedToSit();
        }
    }

    @Override
    public boolean canContinueToUse() {
        return this.mob.isOrderedToSit();
    }

    @Override
    public void start() {
        this.mob.getNavigation().stop();
        this.mob.setInSittingPose(true);
    }

    @Override
    public void stop() {
        this.mob.setInSittingPose(false);
    }

    public static void attach(TamableAnimal tamableAnimal) {
        boolean enabled = false;

        for (WrappedGoal wrappedGoal :
                new ArrayList<>(tamableAnimal.goalSelector.getAvailableGoals())) {
            if (wrappedGoal.getGoal() instanceof PetSitGoal) {
                enabled = true;
            } else if (wrappedGoal.getGoal() instanceof SitWhenOrderedToGoal
                    && wrappedGoal.isRunning()) {
                try {
                    wrappedGoal.stop();
                } catch (Exception exception) {
                    Townsfolk.LOGGER.warn("Error stopping sit goal: {}", exception.toString());
                }
            }
        }

        tamableAnimal.goalSelector.removeAllGoals(goal -> goal instanceof SitWhenOrderedToGoal);
        if (!enabled) {
            tamableAnimal.goalSelector.addGoal(2, new PetSitGoal(tamableAnimal));
        }
    }
}
