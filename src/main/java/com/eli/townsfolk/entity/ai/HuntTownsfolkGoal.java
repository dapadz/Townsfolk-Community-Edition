package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.TownsfolkEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Zombie;

/** Adds resident targeting to eligible hostile mobs. */
public class HuntTownsfolkGoal extends NearestAttackableTargetGoal<TownsfolkEntity> {
    public HuntTownsfolkGoal(Mob mob) {
        super(
                mob,
                TownsfolkEntity.class,
                10,
                true,
                false,
                target -> mob instanceof Zombie || !((TownsfolkEntity) target).isSleeping());
    }

    public static void attach(Mob mob) {
        for (WrappedGoal wrappedGoal : mob.targetSelector.getAvailableGoals()) {
            if (wrappedGoal.getGoal() instanceof HuntTownsfolkGoal) {
                return;
            }
        }

        mob.targetSelector.addGoal(3, new HuntTownsfolkGoal(mob));
    }
}
