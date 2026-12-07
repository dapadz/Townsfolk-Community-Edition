package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * A quiet visit in free time. Public gatherings, existing appointments and the trip home take
 * priority.
 */
public final class RemembranceGoal extends TownsfolkGoal {
    private BlockPos grave, stand;
    private long next, until;
    private int pause;
    private boolean tended;

    public RemembranceGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean free() {
        return village() != null
                && phase().isSocial()
                && !folk.isPassenger()
                && !folk.isSleeping()
                && !folk.isHungry()
                && !folk.isChatting()
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isAttending()
                && !folk.isWorking()
                && !folk.services.onDelivery
                && folk.getTradingPlayer() == null
                && !ResidentRoutine.essentialDuty(folk)
                && !ResidentRoutine.goHome(folk)
                && Events.current(folk) == null
                && Celebrations.invitation(folk) == null;
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < next || village() == null) return false;
        next = now + 100 + Math.floorMod(folk.getId(), 41);
        grave = village().parish.remembrance(folk);
        if (grave == null || !free()) return false;
        stand = village().parish.visitorSpot(level(), grave, folk);
        return true;
    }

    @Override
    public void start() {
        startTrip();
        until = level().getGameTime() + 1100;
        pause = 0;
        tended = false;
        folk.setWorkStatus(Text.t("village.parish.visiting"));
    }

    @Override
    public boolean canContinueToUse() {
        return grave != null
                && pause < 75
                && level().getGameTime() < until
                && LoadedChunks.contains(level(), grave)
                && free();
    }

    @Override
    public void tick() {
        if (grave == null) return;
        if (!NavigationTargets.atInteraction(folk, grave, null, 3.8)) {
            if (!continueTrip(
                    () ->
                            !stand.equals(grave) && !isNear(stand, 1.3) && walkTo(stand, .57)
                                    || approachForTrip(grave, null, 2.8, .57))) grave = null;
            return;
        }
        nav().stop();
        lookAt(grave);
        if (++pause == 12) {
            tended = village().parish.tend(level(), grave, folk, false);
            if (!tended) {
                grave = null;
                return;
            }
            folk.setAction(TownsfolkEntity.Action.BLESS);
        }
    }

    @Override
    public void stop() {
        nav().stop();
        if (tended) folk.setAction(TownsfolkEntity.Action.IDLE);
        folk.setWorkStatus(Component.empty());
        grave = stand = null;
        next = level().getGameTime() + 300;
    }
}
