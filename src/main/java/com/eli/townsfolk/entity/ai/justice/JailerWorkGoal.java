package com.eli.townsfolk.entity.ai.justice;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.Bank;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.justice.JailCells;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Debt arrests and recapture share custody, but never extend an existing sentence. */
public final class JailerWorkGoal extends TownsfolkGoal {
    private Building jail;
    private TownsfolkEntity suspect;
    private JailCells.Cell cell;
    private boolean escorting;
    private ItemStack previousHand = ItemStack.EMPTY;
    private int retry, ticks;

    public JailerWorkGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (--retry > 0) return false;
        retry = 60;
        if (village() == null
                || folk.isIll()
                || folk.isJailed()
                || folk.isUnderArrest()
                || folk.getHunger() < 8) return false;
        boolean onWatch = folk.getProfession() == Profession.GUARD;
        if (!onWatch && ResidentRoutine.coveredLeave(folk)) return false;
        if (onWatch
                && (!ResidentRoutine.guardOnDuty(folk)
                        || folk.isSworn()
                        || folk.getTarget() != null)) return false;
        // A guard's normal workplace is the barracks. Only a prison can allocate a cell.
        jail =
                onWatch
                        ? village().nearest(BuildingType.JAIL, folk.blockPosition())
                        : ProfessionBuildings.workplace(folk);
        if (jail == null) return false;
        suspect = null;
        for (TownsfolkEntity candidate : village().residents()) {
            if (candidate == folk
                    || !candidate.isAlive()
                    || candidate.isUnderArrest()
                    || candidate.isWanted()
                    || candidate.isAwaitingJudgement() && !candidate.isJailed()
                    || village().justice.publicSentence(candidate.getUUID())) continue;
            ResourceLoan loan = village().resourceLoans.get(candidate.getUUID());
            boolean fugitive =
                    candidate.isJailed()
                            && (candidate.services.escaping
                                    || candidate.services.cellBed == null
                                    || jail.beds.contains(candidate.services.cellBed)
                                            && !jail.contains(candidate.blockPosition()));
            boolean debtor =
                    !candidate.isJailed()
                            && loan != null
                            && Bank.requiresDetention(level(), village(), candidate, loan);
            if ((!fugitive && !debtor) || !village().justice.claim(level(), folk, candidate))
                continue;
            var placement = village().justice.reserve(level(), candidate);
            if (placement == null) {
                village().justice.unclaim(folk, candidate);
                folk.setWorkStatus(Text.t("text.townsfolk.services.no_cell"));
                continue;
            }
            suspect = candidate;
            jail = placement.jail();
            cell = placement.cell();
            break;
        }
        if (suspect == null)
            return folk.getProfession() == Profession.JAILER && phase() == Schedule.Activity.WORK;
        if (folk.getProfession() == Profession.JAILER) {
            boolean ready = WorkSupplies.obtain(folk, jail, WorkSupplies.Input.of(Items.BOW, 1));
            ready &= WorkSupplies.obtain(folk, jail, WorkSupplies.Input.of(Items.ARROW, 1));
            if (!ready) {
                village().justice.unclaim(folk, suspect);
                if (!suspect.isJailed()) JailCells.release(suspect);
                return false;
            }
        }
        return true;
    }

    @Override
    public void start() {
        previousHand = folk.getMainHandItem().copy();
        ticks = 0;
        escorting = false;
        if (folk.isSleeping()) folk.stopSleeping();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return village() != null
                && ticks < 1800
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && (folk.getProfession() != Profession.GUARD || folk.getTarget() == null)
                && (suspect == null
                        ? phase() == Schedule.Activity.WORK && ticks < 300
                        : suspect.isAlive()
                                && (suspect.getArrestingGuard() == null
                                        || folk.getUUID().equals(suspect.getArrestingGuard())));
    }

    @Override
    public void tick() {
        ticks++;
        if (suspect == null) {
            folk.setWorkStatus(Text.t("text.townsfolk.services.patrol"));
            // Iron jail doors are not opened by vanilla OpenDoorGoal. Admit the patrolling jailer
            // explicitly.
            if (!jail.contains(folk.blockPosition())
                    && folk.blockPosition().closerThan(jail.doorPos, 4))
                JailCells.gate(level(), jail.doorPos, true);
            else if (jail.contains(folk.blockPosition())
                    && !folk.getBoundingBox()
                            .intersects(
                                    new net.minecraft.world.phys.AABB(jail.doorPos).inflate(.25))
                    && village().residents().stream()
                            .noneMatch(
                                    f ->
                                            f.isUnderArrest()
                                                    && f.blockPosition()
                                                            .closerThan(jail.doorPos, 4)))
                JailCells.gate(level(), jail.doorPos, false);
            if (ticks % 40 == 1) {
                for (JailCells.Cell c : JailCells.cells(level(), jail)) {
                    boolean guardNear =
                            village().residents().stream()
                                    .anyMatch(
                                            f ->
                                                    !f.isJailed()
                                                            && f.blockPosition()
                                                                    .closerThan(c.door(), 2.5));
                    if (!guardNear) JailCells.gate(level(), c.door(), false);
                }
                walkTo(jail.insidePos(), .6);
            }
            return;
        }
        if (ticks % 40 == 1 && !village().justice.claim(level(), folk, suspect)) {
            ticks = 1800;
            return;
        }
        if (!escorting) {
            folk.setWorkStatus(Text.t("text.townsfolk.services.arresting", suspect.getFullName()));
            double distance = folk.distanceToSqr(suspect);
            if (distance <= 64
                    && suspect.services.escaping
                    && folk.getProfession() == Profession.JAILER
                    && ticks % 40 == 0
                    && folk.hasLineOfSight(suspect)) {
                ItemStack arrow =
                        WorkSupplies.take(folk.services.supplies, s -> s.is(Items.ARROW), 1);
                if (!arrow.isEmpty()) {
                    folk.setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND, 0);
                    folk.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
                    var projectile =
                            new net.minecraft.world.entity.projectile.Arrow(
                                    level(), folk, arrow, new ItemStack(Items.BOW));
                    projectile
                            .getPersistentData()
                            .putUUID("TownsfolkCustodyTarget", suspect.getUUID());
                    projectile.pickup =
                            net.minecraft.world.entity.projectile.AbstractArrow.Pickup.DISALLOWED;
                    double dx = suspect.getX() - projectile.getX(),
                            dz = suspect.getZ() - projectile.getZ();
                    double dy =
                            suspect.getY()
                                    + suspect.getBbHeight() * .5
                                    - projectile.getY()
                                    + Math.sqrt(dx * dx + dz * dz) * .12;
                    projectile.shoot(dx, dy, dz, 1.6F, 0);
                    level().addFreshEntity(projectile);
                    playSound(net.minecraft.sounds.SoundEvents.ARROW_SHOOT, .6F, 1.0F);
                }
            }
            if (distance < 9) {
                suspect.setArrestingGuard(folk.getUUID());
                suspect.services.escaping = false;
                if (suspect.isSleeping()) suspect.stopSleeping();
                SitGoal.standUp(suspect);
                escorting = true;
                JailCells.gate(level(), jail.doorPos, true);
                JailCells.gate(level(), cell.door(), true);
            } else if (ticks % 20 == 1) walkTo(suspect.blockPosition(), 1.05);
        } else {
            if (!LoadedChunks.contains(level(), cell.bed())
                    || !(state(cell.bed()).getBlock()
                            instanceof net.minecraft.world.level.block.BedBlock)) {
                ticks = 1800;
                return;
            }
            JailCells.gate(level(), jail.doorPos, true);
            JailCells.gate(level(), cell.door(), true);
            if (ticks % 10 == 0) {
                var interior = JailCells.standingPlace(level(), cell, suspect);
                if (interior == null) {
                    ticks = 1800;
                    return;
                }
                var path =
                        roadNavigation()
                                .planInteraction(java.util.Set.of(BlockPos.containing(interior)));
                if (path != null) roadNavigation().followInteraction(path, .7);
                suspect.getNavigation().moveTo(folk, .9);
                if (suspect.distanceToSqr(folk) > 100)
                    suspect.teleportTo(folk.getX(), folk.getY(), folk.getZ());
            }
            if (cell.interior().contains(suspect.blockPosition())) {
                if (!suspect.isJailed()) {
                    ResourceLoan loan = village().resourceLoans.get(suspect.getUUID());
                    if (loan != null) village().justice.detainDebtor(level(), suspect, loan);
                }
                suspect.setArrestingGuard(null);
                suspect.getNavigation().stop();
                JailCells.gate(level(), cell.door(), false);
                // Leave the cell before closing the outer entrance.
                BlockPos outsideCell =
                        cell.door()
                                .relative(
                                        state(cell.door())
                                                .getValue(
                                                        net.minecraft.world.level.block.DoorBlock
                                                                .FACING));
                if (cell.interior().contains(outsideCell))
                    outsideCell =
                            cell.door()
                                    .relative(
                                            state(cell.door())
                                                    .getValue(
                                                            net.minecraft.world.level.block
                                                                    .DoorBlock.FACING)
                                                    .getOpposite());
                if (state(outsideCell).getCollisionShape(level(), outsideCell).isEmpty())
                    folk.teleportTo(
                            outsideCell.getX() + .5, outsideCell.getY(), outsideCell.getZ() + .5);
                ticks = 1800;
            }
        }
    }

    @Override
    public void stop() {
        if (suspect != null && village() != null) village().justice.unclaim(folk, suspect);
        if (suspect != null && folk.getUUID().equals(suspect.getArrestingGuard()))
            suspect.setArrestingGuard(null);
        if (suspect != null && !suspect.isJailed() && !suspect.isUnderArrest())
            JailCells.release(suspect);
        folk.getNavigation().stop();
        folk.setItemInHand(InteractionHand.MAIN_HAND, previousHand);
        suspect = null;
        cell = null;
        retry = 60;
    }
}
