package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.block.SchoolDeskBlock;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Directs pupils to school during lessons. */
public final class AttendSchoolGoal extends TownsfolkGoal {
    private Building school;
    private BlockPos seat;
    private @Nullable BlockPos chair;
    private @Nullable BlockPos atDesk;
    private int learnTimer;
    private int retry;

    public AttendSchoolGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        if (this.isDaytime()
                && this.folk.isChild()
                && !this.folk.isSleeping()
                && !this.folk.isHungry()) {
            if (this.phase() == Schedule.Activity.BREAK) {
                return false;
            } else {
                Village village = this.village();
                if (village == null) {
                    return false;
                } else {
                    this.school = village.nearest(BuildingType.SCHOOL, this.folk.blockPosition());
                    if (this.school == null) {
                        this.retry = 400;
                        return false;
                    } else {
                        this.retry = 40;
                        return true;
                    }
                }
            }
        } else {
            return false;
        }
    }

    private BlockPos pickSeat() {
        this.chair = SitGoal.freeChair(this.folk, this.school);
        if (this.chair != null) {
            return this.chair;
        } else {
            BlockPos atDesk = this.freeDesk();
            if (atDesk != null) {
                this.atDesk = atDesk;
                BlockPos position =
                        atDesk.relative(
                                this.state(atDesk).hasProperty(HorizontalDirectionalBlock.FACING)
                                        ? this.state(atDesk)
                                                .getValue(HorizontalDirectionalBlock.FACING)
                                        : Direction.NORTH);
                return this.state(position).getCollisionShape(this.level(), position).isEmpty()
                        ? position
                        : atDesk.above();
            } else {
                this.atDesk = null;
                if (!this.school.workstations.isEmpty()) {
                    BlockPos pos =
                            this.school.workstations.get(
                                    this.folk.getRandom().nextInt(this.school.workstations.size()));
                    return pos.offset(
                            this.folk.getRandom().nextInt(3) - 1,
                            0,
                            this.folk.getRandom().nextInt(3) - 1);
                } else {
                    return this.school
                            .insidePos()
                            .offset(
                                    this.folk.getRandom().nextInt(3) - 1,
                                    0,
                                    this.folk.getRandom().nextInt(3) - 1);
                }
            }
        }
    }

    private @Nullable BlockPos freeDesk() {
        if (this.school.seats.isEmpty()) {
            return null;
        }

        int roll = this.folk.getRandom().nextInt(this.school.seats.size());

        for (int index = 0; index < this.school.seats.size(); index++) {
            BlockPos pos = this.school.seats.get((roll + index) % this.school.seats.size());
            if (this.state(pos).getBlock() instanceof SchoolDeskBlock
                    && this.level()
                            .getEntitiesOfClass(
                                    TownsfolkEntity.class,
                                    new AABB(pos).inflate(1.1),
                                    resident ->
                                            resident != this.folk
                                                    && resident.isAlive()
                                                    && resident.isChild())
                            .isEmpty()) {
                return pos;
            }
        }

        return null;
    }

    @Override
    public boolean canContinueToUse() {
        return this.isDaytime()
                && this.school != null
                && !this.folk.isHungry()
                && this.phase() != Schedule.Activity.BREAK;
    }

    @Override
    public void start() {
        this.seat = this.pickSeat();
        this.resetStuck();
        this.walkTo(this.seat, 0.7);
    }

    @Override
    public void tick() {
        boolean enabled =
                this.chair != null
                        && SitGoal.tryTakeSeat(this.folk, this.chair, TownsfolkEntity.Action.STUDY);
        if (enabled
                || this.chair == null
                        && this.school.ownsPointsAt(folk.blockPosition())
                        && isNear(seat, 2.2)) {
            if (!enabled) {
                this.folk.getNavigation().stop();
            }

            boolean enabled2 =
                    enabled
                            || this.atDesk != null
                                    && this.folk.blockPosition().closerThan(this.atDesk, 1.9);
            if (enabled2) {
                this.folk.setAction(TownsfolkEntity.Action.STUDY);
                this.lookAt(this.atDesk != null ? this.atDesk : this.folk.blockPosition());
            }

            this.learnTimer++;
            if (this.learnTimer % 400 == 0) {
                Village village = this.village();
                boolean enabled3 =
                        village != null
                                && village.residents().stream()
                                        .anyMatch(
                                                teacher ->
                                                        teacher.getProfession()
                                                                        == Profession.TEACHER
                                                                && teacher.activeGoal(
                                                                        TeacherWorkGoal.class)
                                                                && school.ownsPointsAt(
                                                                        teacher.blockPosition())
                                                                && SocialiseGoal.together(
                                                                        folk, teacher, 14));
                this.folk.study((enabled3 ? 14 : 5) + (enabled2 ? 7 : 0));
                this.folk.addXp(enabled3 ? 12 : 4);
                this.level()
                        .sendParticles(
                                ParticleTypes.ENCHANT,
                                this.folk.getX(),
                                this.folk.getY() + 1.0,
                                this.folk.getZ(),
                                6,
                                0.3,
                                0.4,
                                0.3,
                                0.1);
            }

            if (this.learnTimer % 600 == 0) {
                this.seat = this.pickSeat();
                this.walkTo(this.seat, 0.5);
            }
        } else {
            if (this.folk.getNavigation().isDone() || this.checkStuck(100)) {
                if (!this.walkTo(this.seat, 0.7) || this.stuckTicks > 300) {
                    if (this.chair != null) {
                        this.chair = null;
                        BlockPos atDesk = this.freeDesk();
                        this.atDesk = atDesk;
                        this.seat = atDesk != null ? atDesk.above() : this.school.insidePos();
                        this.resetStuck();
                        this.walkTo(this.seat, 0.7);
                        return;
                    }

                    this.school = null;
                    this.retry = 200;
                }

                this.resetStuck();
            }
        }
    }

    @Override
    public void stop() {
        SitGoal.standUp(this.folk);
        this.school = null;
        this.seat = null;
        this.chair = null;
        this.atDesk = null;
        this.retry = 100;
    }
}
