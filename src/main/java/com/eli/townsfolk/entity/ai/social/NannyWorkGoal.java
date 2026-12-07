package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;

/** Supervises children during the caregiver's work period. */
public final class NannyWorkGoal extends TownsfolkGoal {
    private TownsfolkEntity child;
    private BlockPos destination;
    private int retry, ticks;
    private Building destinationRoom;
    private boolean together;
    private Schedule.Activity lastPhase;

    public NannyWorkGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private Building room(TownsfolkEntity pupil) {
        return phase() == Schedule.Activity.LEISURE
                ? village().homeOf(pupil.getUUID())
                : ProfessionBuildings.workplace(folk);
    }

    private BlockPos target(Building room, TownsfolkEntity pupil) {
        if (room == null) return null;
        return room.type == BuildingType.SCHOOL ? room.insidePos() : pupil.getHomeBed();
    }

    static boolean arrived(TownsfolkEntity pupil, Building room, BlockPos target) {
        if (room == null || target == null || !room.ownsPointsAt(pupil.blockPosition()))
            return false;
        if (room.type == BuildingType.SCHOOL)
            return pupil.blockPosition().closerThan(target, 2)
                    || pupil.activeGoal(AttendSchoolGoal.class)
                            && pupil.getAction() == TownsfolkEntity.Action.STUDY;
        return room.isApartment() || Math.abs(target.getY() - pupil.getY()) <= 1.5;
    }

    private boolean needsEscort(TownsfolkEntity pupil) {
        Building room = room(pupil);
        BlockPos at = target(room, pupil);
        return at != null && !arrived(pupil, room, at);
    }

    @Override
    public boolean canUse() {
        Schedule.Activity current = phase();
        if (current != lastPhase) {
            retry = 0;
            lastPhase = current;
        }
        if (--retry > 0) return false;
        retry = 40;
        if (village() == null
                || ResidentRoutine.dayOff(folk)
                || folk.isIll()
                || folk.isJailed()
                || folk.isUnderArrest()
                || folk.isSleeping()
                || phase() == Schedule.Activity.SLEEP) return false;
        child =
                village().residents().stream()
                        .filter(
                                c ->
                                        c.isAlive()
                                                && c.isChild()
                                                && !c.isIll()
                                                && !c.isJailed()
                                                && !c.isUnderArrest()
                                                && (c.services.escort == null
                                                        || c.services.escortUntil
                                                                < level().getGameTime())
                                                && !c.isSleeping()
                                                && needsEscort(c))
                        .min(Comparator.comparingDouble(folk::distanceToSqr))
                        .orElse(null);
        if (child == null) return false;
        destinationRoom = room(child);
        destination = target(destinationRoom, child);
        child.services.escortDestination = destination;
        child.services.escort = folk.getUUID();
        child.services.escortUntil = level().getGameTime() + 200;
        return true;
    }

    @Override
    public void start() {
        ticks = 0;
        together = false;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return child != null
                && child.isAlive()
                && child.isChild()
                && !child.isIll()
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !child.isSleeping()
                && !child.isJailed()
                && !child.isUnderArrest()
                && phase() != Schedule.Activity.SLEEP
                && !ResidentRoutine.dayOff(folk)
                && ticks < 1600
                && folk.getUUID().equals(child.services.escort);
    }

    @Override
    public void tick() {
        ticks++;
        child.services.escortUntil = level().getGameTime() + 200;
        destinationRoom = room(child);
        BlockPos updated = target(destinationRoom, child);
        if (updated == null) {
            ticks = 1600;
            return;
        }
        destination = updated;
        child.services.escortDestination = destination;
        folk.setWorkStatus(Text.t("text.townsfolk.services.escorting", child.getFullName()));
        if (arrived(child, destinationRoom, destination)) {
            ticks = 1600;
            return;
        }
        if (SocialiseGoal.together(folk, child, 4)) together = true;
        if (!together || folk.distanceToSqr(child) > 64) {
            if (ticks % 20 == 1) walkTo(child.blockPosition(), .7);
            return;
        }
        if (folk.distanceToSqr(child) > 25) {
            folk.getNavigation().stop();
            return;
        }
        if (ticks % 20 == 1 && (nav().isDone() || checkStuck(60))) walkTo(destination, .5);
    }

    @Override
    public void stop() {
        if (child != null && folk.getUUID().equals(child.services.escort)) {
            child.services.escort = null;
            child.services.escortUntil = 0;
            child.services.escortDestination = null;
        }
        child = null;
        destinationRoom = null;
        folk.getNavigation().stop();
        retry = 20;
        folk.setWorkStatus(net.minecraft.network.chat.Component.empty());
    }
}
