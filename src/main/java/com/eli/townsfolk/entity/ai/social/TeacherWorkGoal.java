package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** Coordinates teaching activity when the school is in session. */
public class TeacherWorkGoal extends AbstractWorkGoal {
    public TeacherWorkGoal(TownsfolkEntity resident) {
        super(resident, Profession.TEACHER);
    }

    @Override
    protected ItemStack heldTool() {
        return new ItemStack(Items.BOOK);
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        if (this.workplace == null) {
            return null;
        } else if (!this.workplace.workstations.isEmpty()) {
            BlockPos pos = this.workplace.workstations.get(0);
            return !this.isNear(pos, 2.5) ? pos : pos;
        } else {
            return this.workplace.insidePos();
        }
    }

    @Override
    protected double reach() {
        return 2.5;
    }

    @Override
    protected int duration() {
        return 200;
    }

    @Override
    protected int xpPerAction() {
        return 4;
    }

    @Override
    protected boolean needDeposit() {
        return this.folk.inventoryCount() >= 16;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.phase == AbstractWorkGoal.Phase.ACT && this.folk.tickCount % 25 == 0) {
            this.level()
                    .sendParticles(
                            ParticleTypes.ENCHANT,
                            this.folk.getX(),
                            this.folk.getY() + 2.0,
                            this.folk.getZ(),
                            3,
                            0.4,
                            0.3,
                            0.4,
                            0.2);
        }
    }

    @Override
    protected void performAction(BlockPos pos) {
        if (this.workplace != null) {
            var entitiesOfClass =
                    this.level()
                            .getEntitiesOfClass(
                                    TownsfolkEntity.class,
                                    this.workplace.aabb(),
                                    student ->
                                            !student.isSleeping()
                                                    && student.getVillage() == village()
                                                    && workplace.ownsPointsAt(
                                                            student.blockPosition())
                                                    && SocialiseGoal.together(folk, student, 14));
            if (!entitiesOfClass.isEmpty()) {
                this.playSound(SoundEvents.BOOK_PAGE_TURN, 0.8F, 1.0F);
                int amount =
                        20 + this.folk.getStat(Stat.INTELLIGENCE) * 3 + this.folk.getLevel() * 2;

                for (TownsfolkEntity resident : entitiesOfClass) {
                    if (resident.isChild()) {
                        if (resident.study(
                                6
                                        + this.folk.getStat(Stat.INTELLIGENCE) / 2
                                        + this.folk.getLevel() / 2)) {
                            this.level()
                                    .sendParticles(
                                            ParticleTypes.HAPPY_VILLAGER,
                                            resident.getX(),
                                            resident.getY() + 1.5,
                                            resident.getZ(),
                                            5,
                                            0.3,
                                            0.3,
                                            0.3,
                                            0.0);
                        }

                        resident.addXp(amount / 2);
                        resident.addHappiness(2);
                    } else {
                        resident.study(2);
                        resident.addXp(amount / 4);
                    }
                }

                this.folk.addXp(entitiesOfClass.size() * 5);
                this.folk.addHappiness(1);
            }
        }
    }
}
