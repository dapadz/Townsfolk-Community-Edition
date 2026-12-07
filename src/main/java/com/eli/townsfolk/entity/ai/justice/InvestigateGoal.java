package com.eli.townsfolk.entity.ai.justice;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.justice.VillageJustice;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import net.minecraft.network.chat.Component;

/**
 * An officer must reach and inspect an unsolved theft scene before the court can identify anyone.
 */
public final class InvestigateGoal extends TownsfolkGoal {
    private VillageJustice court;
    private VillageJustice.Scene scene;
    private long retryAt, deadline;
    private int inspecting;

    public InvestigateGoal(TownsfolkEntity guard) {
        super(guard);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean free() {
        return village() != null
                && ResidentRoutine.guardOnDuty(folk)
                && !folk.isSleeping()
                && !folk.isIll()
                && !folk.isUnderArrest()
                && !folk.isJailed()
                && !folk.isSworn()
                && folk.getTarget() == null
                && !folk.isHungry()
                && !folk.isPassenger();
    }

    @Override
    public boolean canUse() {
        if (level().getGameTime() < retryAt) return false;
        retryAt = level().getGameTime() + 80;
        if (!free()) return false;
        court = village().justice;
        scene = court.investigate(level(), folk);
        return scene != null;
    }

    @Override
    public void start() {
        startTrip();
        inspecting = 0;
        deadline = level().getGameTime() + 950;
        folk.setWorkStatus(Text.t("village.justice.search"));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return scene != null
                && free()
                && village().justice == court
                && level().getGameTime() < deadline
                && LoadedChunks.contains(level(), scene.at())
                && inspecting < 100;
    }

    @Override
    public void tick() {
        if (!NavigationTargets.atInteraction(folk, scene.at(), null, 2.8)) {
            inspecting = 0;
            if (!continueTrip(() -> approachForTrip(scene.at(), null, 2.8, .82))) deadline = 0;
            return;
        }
        nav().stop();
        lookAt(scene.at());
        if (++inspecting % 20 == 0) swing();
        if (inspecting == 100 && court.search(level(), scene, folk)) folk.addXp(12);
    }

    @Override
    public void stop() {
        if (court != null && scene != null) court.abandon(scene, folk);
        scene = null;
        court = null;
        nav().stop();
        folk.setWorkStatus(Component.empty());
        retryAt = level().getGameTime() + 160;
    }
}
