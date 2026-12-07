package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.TownsfolkEntity;
import java.util.EnumSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;

/** Keeps a horse from pursuing its own movement goals while a Townsfolk rider controls it. */
public class RiddenGoal extends Goal {
    private final AbstractHorse horse;

    private RiddenGoal(AbstractHorse horse) {
        this.horse = horse;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public static void attach(AbstractHorse horse) {
        for (WrappedGoal wrappedGoal : horse.goalSelector.getAvailableGoals()) {
            if (wrappedGoal.getGoal() instanceof RiddenGoal) {
                return;
            }
        }

        horse.goalSelector.addGoal(0, new RiddenGoal(horse));
    }

    private boolean carryingTownsfolk() {
        for (Entity entity : this.horse.getPassengers()) {
            if (entity instanceof TownsfolkEntity resident && resident.isAlive()) {
                return true;
            }
        }

        return false;
    }

    @Override
    public boolean canUse() {
        return this.carryingTownsfolk();
    }

    @Override
    public boolean canContinueToUse() {
        return this.carryingTownsfolk();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return false;
    }

    @Override
    public void stop() {
        this.horse.getNavigation().stop();
    }
}
