package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.work.OddJobs;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import net.minecraft.network.chat.Component;

/** Finds short tasks for a resident with time available between commitments. */
public final class OddJobGoal extends TownsfolkGoal {
    private OddJobs.Task task;
    private long retryAt;
    private int ticks, working;

    public OddJobGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean free() {
        return village() != null
                && phase() == Schedule.Activity.WORK
                && !folk.isHungry()
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isSleeping()
                && !folk.isChatting();
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < retryAt || !free()) return false;
        retryAt = now + 240 + folk.getRandom().nextInt(100);
        task = OddJobs.find(level(), folk);
        return task != null && village().farms.claim(task.site().framePos, folk.getUUID(), now);
    }

    @Override
    public void start() {
        ticks = working = 0;
        startTrip();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return task != null
                && ticks < 900
                && free()
                && !task.site().helpedToday(level())
                && village().buildings.get(task.site().framePos.asLong()) == task.site();
    }

    @Override
    public void tick() {
        ++ticks;
        if (!village().farms.claim(task.site().framePos, folk.getUUID(), level().getGameTime())) {
            ticks = 900;
            return;
        }
        folk.setWorkStatus(Text.t(task.label()));
        var pos = task.pos();
        if (!NavigationTargets.atInteraction(folk, pos, null, OddJobs.REACH)) {
            if (!continueTrip(() -> approachForTrip(pos, null, OddJobs.REACH, .63))) ticks = 900;
            return;
        }
        roadNavigation().stop();
        lookAt(pos);
        if (++working % 15 == 0) swing();
        if (working >= 75) {
            OddJobs.finish(level(), folk, task);
            ticks = 900;
        }
    }

    @Override
    public void stop() {
        roadNavigation().stop();
        if (village() != null) village().farms.release(folk.getUUID());
        if (task != null && folk.getWorkStatus().equals(Text.t(task.label())))
            folk.setWorkStatus(Component.empty());
        task = null;
        retryAt = level().getGameTime() + 300;
    }
}
