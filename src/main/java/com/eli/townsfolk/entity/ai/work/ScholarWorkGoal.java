package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.village.Village;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** Coordinates the scholar's work at an assigned site. */
public class ScholarWorkGoal extends AbstractWorkGoal {
    public ScholarWorkGoal(TownsfolkEntity resident) {
        super(resident, Profession.SCHOLAR);
        this.depositThreshold = 8;
    }

    @Override
    protected ItemStack heldTool() {
        return new ItemStack(Items.BOOK);
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        if (this.workplace == null) {
            return null;
        } else {
            return this.workplace.workstations.isEmpty()
                    ? this.workplace.insidePos()
                    : this.workplace.workstations.get(
                            this.folk.getRandom().nextInt(this.workplace.workstations.size()));
        }
    }

    @Override
    protected double reach() {
        return 2.5;
    }

    @Override
    protected int duration() {
        return 160;
    }

    @Override
    protected int xpPerAction() {
        return 9;
    }

    @Override
    protected void performAction(BlockPos pos) {
        Village village = this.requireVillage();
        this.playSound(SoundEvents.BOOK_PAGE_TURN, 0.7F, 1.0F);
        this.level()
                .sendParticles(
                        ParticleTypes.ENCHANT,
                        pos.getX() + 0.5,
                        pos.getY() + 1.2,
                        pos.getZ() + 0.5,
                        8,
                        0.3,
                        0.3,
                        0.3,
                        0.3);
        ItemStack stack =
                this.folk.buyFromStorage(
                        village, currentStack -> currentStack.is(Items.SUGAR_CANE), 3, false);
        if (!stack.isEmpty()) {
            this.collect(
                    new ItemStack(Items.PAPER, stack.getCount() + this.bonus(Stat.INTELLIGENCE)));
        } else {
            ItemStack stack2 =
                    this.folk.buyFromStorage(village, stack3 -> stack3.is(Items.PAPER), 3, false);
            ItemStack stack4 =
                    stack2.getCount() >= 3
                            ? this.folk.buyFromStorage(
                                    village, stack5 -> stack5.is(Items.LEATHER), 1, false)
                            : ItemStack.EMPTY;
            if (!stack4.isEmpty()) {
                this.collect(new ItemStack(Items.BOOK, 1 + this.bonus(Stat.INTELLIGENCE)));
            } else {
                if (!stack2.isEmpty()) {
                    this.collect(stack2);
                }

                return;
            }
        }

        float factor =
                this.folk.getRandom().nextFloat()
                        - this.folk.getStat(Stat.LUCK) * 0.004F
                        - this.folk.getLevel() * 0.003F;
        if (factor < 0.04F) {
            this.collect(new ItemStack(Items.ENCHANTED_BOOK));
            this.playSound(SoundEvents.PLAYER_LEVELUP, 0.6F, 1.4F);
        } else if (factor < 0.1F) {
            this.collect(
                    new ItemStack(Items.EXPERIENCE_BOTTLE, 1 + this.folk.getRandom().nextInt(2)));
        }

        this.folk.addHappiness(1);
    }
}
