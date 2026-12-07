package com.eli.townsfolk.entity.ai.justice;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;

/** A community service shift consists of ten seconds of continuous work at the town square. */
public final class CommunityServiceGoal extends TownsfolkGoal {
    private static final int SHIFT_TICKS = 200;
    private BlockPos square;
    private int working;
    private long retryAt;

    public CommunityServiceGoal(TownsfolkEntity worker) {
        super(worker);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean available() {
        var town = village();
        return town != null
                && town.justice.serviceDue(folk)
                && !folk.isChild()
                && !folk.isHungry()
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isSleeping()
                && !folk.isChatting()
                && !folk.isAttending()
                && !ResidentRoutine.essentialDuty(folk)
                && Events.current(folk) == null
                && (phase() == Schedule.Activity.WORK
                        || phase() == Schedule.Activity.LEISURE && !ResidentRoutine.goHome(folk));
    }

    @Override
    public boolean canUse() {
        if (level().getGameTime() < retryAt) return false;
        retryAt = level().getGameTime() + 100;
        if (!available()) return false;
        square = village().square(level());
        return square != null && LoadedChunks.contains(level(), square);
    }

    @Override
    public void start() {
        working = 0;
        SitGoal.standUp(folk);
        startTrip();
        folk.setWorkStatus(Text.t("village.justice.sweep"));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return square != null
                && working < SHIFT_TICKS
                && LoadedChunks.contains(level(), square)
                && available();
    }

    @Override
    public void tick() {
        if (!NavigationTargets.atInteraction(folk, square, null, 2.8)) {
            working = 0;
            if (!continueTrip(() -> approachForTrip(square, null, 2.8, .68))) square = null;
            return;
        }
        nav().stop();
        lookAt(square);
        if (++working % 20 == 0) {
            swing();
            level().sendParticles(
                            ParticleTypes.CLOUD,
                            folk.getX(),
                            folk.getY() + .15,
                            folk.getZ(),
                            2,
                            .5,
                            .05,
                            .5,
                            .01);
        }
        if (working == SHIFT_TICKS) village().justice.completeShift(level(), folk, square);
    }

    @Override
    public void stop() {
        nav().stop();
        folk.setWorkStatus(Component.empty());
        square = null;
        retryAt = level().getGameTime() + 200;
    }
}
