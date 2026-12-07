package com.eli.townsfolk.entity.ai.justice;

import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.justice.JailCells;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/** Keeps a serving prisoner within the assigned area of confinement. */
public final class JailGoal extends TownsfolkGoal {
    private Building jail;
    private JailCells.Cell cell;
    private BlockPos seat;
    private long nextSurvey, nextMove;

    public JailGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return folk.isUnderArrest() || folk.isJailed();
    }

    @Override
    public void start() {
        folk.getNavigation().stop();
        nextSurvey = nextMove = 0;
        folk.setWorkStatus(
                Text.t(
                        folk.isUnderArrest()
                                ? "text.townsfolk.jailgoal.under_arrest.a536f9"
                                : "text.townsfolk.jailgoal.serving_a_sentence.0d14eb"));
    }

    @Override
    public void tick() {
        folk.think(Thought.UNHAPPY, 100);
        if (folk.isUnderArrest() || village() == null) return;
        if (village().justice.publicSentence(folk.getUUID())) {
            folk.setWorkStatus(Text.t("village.justice.wait_public"));
            folk.getNavigation().stop();
            return;
        }
        long now = level().getGameTime();
        if (now >= nextSurvey) {
            nextSurvey = now + 100;
            var assigned = village().justice.reserve(level(), folk);
            jail = assigned == null ? null : assigned.jail();
            cell = assigned == null ? null : assigned.cell();
            folk.setWorkStatus(
                    Text.t(
                            cell == null
                                    ? "text.townsfolk.services.no_cell"
                                    : "text.townsfolk.jailgoal.serving_a_sentence.0d14eb"));
        }
        if (cell == null
                || (folk.services.escaping || cell.interior().contains(folk.blockPosition()))
                        && JailCells.escapeTick(folk, jail)) return;
        if (!cell.interior().contains(folk.blockPosition())) {
            // Previous saves placed convicted prisoners at the outer entrance.
            var interior = JailCells.standingPlace(level(), cell, folk);
            if (interior == null) return;
            if (folk.isSleeping()) folk.stopSleeping();
            SitGoal.standUp(folk);
            folk.getNavigation().stop();
            folk.teleportTo(interior.x, interior.y, interior.z);
            JailCells.gate(level(), cell.door(), false);
        }
        if (!isNighttime()) {
            if (folk.isSleeping()) folk.stopSleeping();
            if (seat != null
                    && cell.interior().contains(seat)
                    && NavigationTargets.atInteraction(folk, seat, jail, 1.5))
                SitGoal.settle(folk, seat, TownsfolkEntity.Action.SIT);
            if (now >= nextMove) idleInCell(now);
            return;
        }
        if (seat != null || folk.isPassenger()) {
            SitGoal.standUp(folk);
            seat = null;
        }
        if (folk.isSleeping() || !HomeBeds.isPresent(level(), cell.bed())) return;
        if (NavigationTargets.atInteraction(folk, cell.bed(), jail, HomeBeds.REACH)) {
            if (!HomeBeds.occupiedByAnother(level(), folk, cell.bed())) {
                folk.getNavigation().stop();
                folk.startSleeping(cell.bed());
            }
        } else if (now >= nextMove) {
            nextMove = now + 60;
            walkToInteraction(cell.bed(), jail, HomeBeds.REACH, .5);
        }
    }

    private void idleInCell(long now) {
        nextMove = now + 240 + folk.getRandom().nextInt(240);
        SitGoal.standUp(folk);
        seat = null;
        if (folk.getRandom().nextBoolean()) {
            for (var chair : SitGoal.freeChairs(folk, jail)) {
                if (!cell.interior().contains(chair)) continue;
                var route =
                        NavigationTargets.interactionPath(
                                folk, chair, jail, 1.5, cell.interior()::contains);
                if (withinCell(route)) {
                    seat = chair;
                    folk.setClaimedSeat(chair);
                    roadNavigation().followInteraction(route, .45);
                    return;
                }
            }
        }
        var floor =
                cell.interior().stream()
                        .filter(
                                p ->
                                        level().getBlockState(p).isAir()
                                                && !level().getBlockState(p.below())
                                                        .getCollisionShape(level(), p.below())
                                                        .isEmpty())
                        .toList();
        if (floor.isEmpty()) return;
        var route =
                roadNavigation()
                        .planInteraction(
                                java.util.Set.of(
                                        floor.get(folk.getRandom().nextInt(floor.size()))));
        if (withinCell(route)) roadNavigation().followInteraction(route, .4);
    }

    private boolean withinCell(net.minecraft.world.level.pathfinder.Path route) {
        if (route == null) return false;
        for (int i = 0; i < route.getNodeCount(); i++)
            if (!cell.interior().contains(route.getNode(i).asBlockPos())) return false;
        return true;
    }

    @Override
    public void stop() {
        if (folk.isSleeping()) folk.stopSleeping();
        folk.getNavigation().stop();
        folk.setWorkStatus(Component.empty());
        SitGoal.standUp(folk);
        jail = null;
        seat = null;
        cell = null;
    }
}
