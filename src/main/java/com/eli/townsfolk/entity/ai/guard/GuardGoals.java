package com.eli.townsfolk.entity.ai.guard;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.security.VillageWatch;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Creeper;

/** Installs combat rules for the town watch whenever a resident changes jobs or loads. */
public final class GuardGoals {
    private GuardGoals() {}

    /**
     * Retreat can interrupt any attack. The weapon goals share a priority because each checks its
     * own range and equipment before claiming movement. Only the ranged selector may choose a
     * creeper. Retaliation must never recruit friendly defenders.
     */
    public static void registerCombat(
            TownsfolkEntity guard, GoalSelector actions, GoalSelector targets) {
        actions.addGoal(1, new GuardBowGoal(guard));
        actions.addGoal(1, new MountedAttackGoal(guard));
        actions.addGoal(1, new GuardMeleeGoal(guard));
        actions.addGoal(4, new GuardPracticeGoal(guard));
        actions.addGoal(2, new RetinueGoal(guard));
        targets.addGoal(
                1,
                new HurtByTargetGoal(
                        guard, TownsfolkEntity.class, Wolf.class, IronGolem.class, Creeper.class));
        targets.addGoal(
                2,
                new NearestAttackableTargetGoal<>(
                        guard,
                        Mob.class,
                        5,
                        true,
                        false,
                        enemy -> VillageWatch.canEngage(guard, enemy)));
        actions.addGoal(0, new GuardRetreatGoal(guard));
    }
}
