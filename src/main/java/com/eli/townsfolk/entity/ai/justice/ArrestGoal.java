package com.eli.townsfolk.entity.ai.justice;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.justice.JailCells;
import com.eli.townsfolk.village.justice.VillageJustice;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.goal.Goal.Flag;

/** One dispatch per accused. Judicial review and money transfers are owned by the village. */
public final class ArrestGoal extends TownsfolkGoal {
    private TownsfolkEntity suspect;
    private Village town;
    private VillageJustice.Placement placement;
    private boolean detained;
    private int retry, ticks;
    private BlockPos opened;

    public ArrestGoal(TownsfolkEntity officer) {
        super(officer);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (--retry > 0) return false;
        retry = 30;
        town = village();
        if (town == null
                || folk.getProfession() != Profession.GUARD
                || folk.isSleeping()
                || folk.getHunger() < 6) return false;
        suspect = town.justice.dispatch(level(), folk);
        return suspect != null;
    }

    @Override
    public void start() {
        ticks = 0;
        detained = false;
        placement = null;
        resetStuck();
        folk.setWorkStatus(Text.t("text.townsfolk.services.arresting", suspect.getFullName()));
        walkTo(suspect.blockPosition(), .95);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return ticks < 3000
                && town == village()
                && folk.getTarget() == null
                && suspect != null
                && suspect.isAlive()
                && suspect.isWanted()
                && !suspect.isJailed()
                && !folk.isSleeping()
                && !folk.isJailed()
                && !folk.isIll()
                && (!suspect.isUnderArrest() || folk.getUUID().equals(suspect.getArrestingGuard()));
    }

    @Override
    public void tick() {
        ticks++;
        if (ticks % 40 == 1 && !town.justice.claim(level(), folk, suspect)) {
            ticks = 3000;
            return;
        }
        if (!detained) {
            if (suspect.distanceToSqr(folk) > 6.25 || !folk.hasLineOfSight(suspect)) {
                if (ticks % 20 == 1) walkTo(suspect.blockPosition(), .95);
                if (checkStuck(180)) ticks = 3000;
                return;
            }
            detained = true;
            if (suspect.isSleeping()) suspect.stopSleeping();
            SitGoal.standUp(suspect);
            suspect.setArrestingGuard(folk.getUUID());
            suspect.getNavigation().stop();
            suspect.setTarget(null);
            folk.getNavigation().stop();
            town.justice.caught(level(), suspect);
        }
        if (town.justice.reviewing(suspect.getUUID())) {
            folk.setWorkStatus(Text.t("village.justice.wait_review"));
            lookAt(suspect.blockPosition());
            return;
        }
        if (!suspect.isWanted()) return;
        if (placement == null) {
            placement = town.justice.reserve(level(), suspect);
            if (placement == null) {
                town.justice.noCell(level(), suspect);
                folk.setWorkStatus(Text.t("text.townsfolk.services.no_cell"));
                ticks = 3000;
                return;
            }
            folk.setWorkStatus(Text.t("village.justice.escort", suspect.getFullName()));
            resetStuck();
        }
        Building jail = placement.jail();
        if (town.buildings.get(jail.framePos.asLong()) != jail
                || !LoadedChunks.contains(level(), placement.cell().bed())) {
            ticks = 3000;
            return;
        }
        if (jail.contains(folk.blockPosition()) || isNear(jail.insidePos(), 3)) {
            var cell = placement.cell();
            var position = JailCells.standingPlace(level(), cell, suspect);
            if (position != null
                    && JailCells.cells(level(), jail).contains(cell)
                    && town.justice.admit(level(), suspect)) {
                suspect.teleportTo(position.x, position.y, position.z);
                suspect.getNavigation().stop();
                JailCells.gate(level(), cell.door(), false);
                folk.addXp(20);
            }
            ticks = 3000;
            return;
        }
        if (isNear(jail.doorPos, 3)) {
            opened = jail.doorPos;
            JailCells.gate(level(), opened, true);
        }
        if (ticks % 20 == 0 || folk.getNavigation().isDone())
            walkTo(opened == null ? jail.outsidePos() : jail.insidePos(), .8);
        if (checkStuck(200)) ticks = 3000;
        if (ticks % 10 == 0 && suspect.distanceToSqr(folk) > 2)
            suspect.getNavigation().moveTo(folk, 1.05);
    }

    @Override
    public void stop() {
        if (opened != null) JailCells.gate(level(), opened, false);
        if (suspect != null && town != null) {
            town.justice.unclaim(folk, suspect);
            if (folk.getUUID().equals(suspect.getArrestingGuard())) suspect.setArrestingGuard(null);
            if (!suspect.isJailed() && !suspect.isUnderArrest()) JailCells.release(suspect);
        }
        folk.getNavigation().stop();
        folk.setWorkStatus(Component.empty());
        suspect = null;
        placement = null;
        opened = null;
        retry = 40;
    }
}
