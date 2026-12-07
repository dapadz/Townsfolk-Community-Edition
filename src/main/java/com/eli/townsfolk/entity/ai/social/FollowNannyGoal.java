package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import java.util.EnumSet;

/** Keeps a child near the assigned caregiver during supervised time. */
public final class FollowNannyGoal extends TownsfolkGoal {
    private TownsfolkEntity nanny;

    public FollowNannyGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (!folk.isChild()
                || folk.isIll()
                || folk.isJailed()
                || folk.isUnderArrest()
                || folk.services.escort == null
                || folk.services.escortUntil < level().getGameTime()) return false;
        var entity = level().getEntity(folk.services.escort);
        nanny =
                entity instanceof TownsfolkEntity f
                                && f.getProfession() == Profession.NANNY
                                && f.isAlive()
                                && !f.isIll()
                        ? f
                        : null;
        return nanny != null;
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void start() {
        if (folk.isSleeping()) folk.stopSleeping();
        SitGoal.standUp(folk);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        var destination = folk.services.escortDestination;
        // Complete the last few steps into school/home instead of stopping behind the adult at the
        // door.
        if (destination != null
                && nanny.blockPosition().closerThan(destination, 3)
                && folk.distanceToSqr(nanny) < 64) {
            var room =
                    village() == null
                            ? null
                            : destination.equals(folk.getHomeBed())
                                    ? village().homeOf(folk.getUUID())
                                    : com.eli.townsfolk.village.building.ProfessionBuildings
                                            .workplace(nanny);
            if (NannyWorkGoal.arrived(folk, room, destination)) nav().stop();
            else if (nav().isDone() || folk.tickCount % 20 == 0) walkTo(destination, .65);
            return;
        }
        if (SocialiseGoal.together(folk, nanny, 2.4)) nav().stop();
        else if (nav().isDone() || folk.tickCount % 10 == 0) walkTo(nanny.blockPosition(), .65);
    }

    @Override
    public void stop() {
        nanny = null;
        folk.getNavigation().stop();
    }
}
