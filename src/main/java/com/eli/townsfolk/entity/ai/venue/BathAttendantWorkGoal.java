package com.eli.townsfolk.entity.ai.venue;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.entity.ai.social.LeisureVisitGoal;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;

/** The attendant tends the baths during the working day and serves evening bathers. */
public final class BathAttendantWorkGoal extends AbstractWorkGoal {
    public BathAttendantWorkGoal(TownsfolkEntity folk) {
        super(folk, Profession.BATH_ATTENDANT);
    }

    @Override
    public boolean canUse() {
        if (ResidentRoutine.dayOff(folk)) return false;
        if (!isEvening()) return super.canUse();
        if (retry-- > 0
                || folk.isHungry()
                || folk.isIll()
                || folk.isSleeping()
                || folk.isChatting()) return false;
        workplace = ProfessionBuildings.workplace(folk);
        finished = false;
        return workplace != null;
    }

    @Override
    public boolean canContinueToUse() {
        return workplace != null
                && !finished
                && !ResidentRoutine.dayOff(folk)
                && (phase() == Schedule.Activity.WORK || isEvening())
                && !folk.isHungry()
                && !folk.isIll()
                && !folk.isSleeping()
                && village() != null
                && village().buildings.get(workplace.framePos.asLong()) == workplace;
    }

    @Override
    protected BlockPos findTarget() {
        return ProfessionBuildings.bathWater(level(), workplace);
    }

    @Override
    protected int duration() {
        return 100;
    }

    @Override
    protected void performAction(BlockPos water) {
        if (!workplace.ownsPointsAt(folk.blockPosition())
                || ProfessionBuildings.bathWater(level(), workplace) == null) return;
        level().sendParticles(
                        ParticleTypes.CLOUD,
                        water.getX() + .5,
                        water.getY() + 1,
                        water.getZ() + .5,
                        3,
                        .3,
                        .2,
                        .3,
                        .01);
        for (TownsfolkEntity guest :
                level().getEntitiesOfClass(
                                TownsfolkEntity.class,
                                workplace.aabb(),
                                person ->
                                        person != folk
                                                && workplace.ownsPointsAt(person.blockPosition())
                                                && person.activeGoal(LeisureVisitGoal.class))) {
            guest.addHappiness(2);
        }
    }
}
