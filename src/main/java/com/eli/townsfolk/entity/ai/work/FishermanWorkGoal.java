package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.text.Text;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** Selects a fishing position and manages the wait for a catch. */
public class FishermanWorkGoal extends AbstractWorkGoal {
    private BlockPos standSpot;

    public FishermanWorkGoal(TownsfolkEntity resident) {
        super(resident, Profession.FISHERMAN);
        this.depositThreshold = 12;
    }

    @Override
    protected ToolKind requiredTool() {
        return ToolKind.ROD;
    }

    @Override
    protected Component idleReason() {
        return Text.t("text.townsfolk.fishermanworkgoal.no_open_water_at_the_dock.01f88d");
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        if (this.workplace != null && !this.workplace.workstations.isEmpty()) {
            var workstations = this.workplace.workstations;
            RandomSource random = this.folk.getRandom();

            for (int index = 0; index < 40; index++) {
                BlockPos pos = workstations.get(random.nextInt(workstations.size()));
                if (!this.isBlacklisted(pos)) {
                    for (Direction direction : Plane.HORIZONTAL) {
                        BlockPos position = pos.relative(direction);

                        for (int index2 = 0; index2 <= 1; index2++) {
                            BlockPos position2 = position.above(index2);
                            if (this.state(position2)
                                            .getCollisionShape(this.level(), position2)
                                            .isEmpty()
                                    && this.state(position2).getFluidState().isEmpty()
                                    && this.state(position2.above())
                                            .getCollisionShape(this.level(), position2.above())
                                            .isEmpty()
                                    && this.state(position2.above()).getFluidState().isEmpty()
                                    && this.state(position2.below())
                                            .isFaceSturdy(
                                                    this.level(),
                                                    position2.below(),
                                                    net.minecraft.core.Direction.UP)
                                    && this.state(position2.below()).getFluidState().isEmpty()) {
                                this.standSpot = position2.immutable();
                                return this.standSpot;
                            }
                        }
                    }
                }
            }

            return null;
        } else {
            return null;
        }
    }

    @Override
    protected double reach() {
        return 1.2;
    }

    @Override
    protected int duration() {
        return 140;
    }

    @Override
    protected int xpPerAction() {
        return 7;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.phase == AbstractWorkGoal.Phase.ACT
                && this.folk.tickCount % 20 == 0
                && this.workplace != null) {
            BlockPos pos = this.nearestWater();
            if (pos != null) {
                this.level()
                        .sendParticles(
                                ParticleTypes.SPLASH,
                                pos.getX() + 0.5,
                                pos.getY() + 1.0,
                                pos.getZ() + 0.5,
                                4,
                                0.3,
                                0.05,
                                0.3,
                                0.0);
                this.lookAt(pos);
            }
        }
    }

    private @Nullable BlockPos nearestWater() {
        BlockPos pos = null;
        double distance = 64.0;

        for (BlockPos position : this.workplace.workstations) {
            double distanceSquared = position.distSqr(this.folk.blockPosition());
            if (distanceSquared < distance) {
                distance = distanceSquared;
                pos = position;
            }
        }

        return pos;
    }

    @Override
    protected void performAction(BlockPos pos) {
        RandomSource random = this.folk.getRandom();
        this.playSound(SoundEvents.FISHING_BOBBER_SPLASH, 0.8F, 1.0F);
        int stat = this.folk.getStat(Stat.LUCK);
        float factor = random.nextFloat() - Math.min(0.03F, stat * 0.006F);
        ArrayList<ItemStack> list = new ArrayList<>();
        if (factor < 0.008F) {
            list.add(new ItemStack(Items.NAUTILUS_SHELL));
        } else if (factor < 0.016F) {
            list.add(new ItemStack(Items.NAME_TAG));
        } else if (factor < 0.026F) {
            list.add(new ItemStack(Items.SADDLE));
        } else if (factor < 0.06F) {
            list.add(new ItemStack(Items.PRISMARINE_SHARD, 2 + random.nextInt(3)));
        } else if (factor < 0.14F) {
            list.add(new ItemStack(Items.PUFFERFISH));
        } else if (factor < 0.3F) {
            list.add(new ItemStack(Items.TROPICAL_FISH));
        } else if (factor < 0.62F) {
            list.add(new ItemStack(Items.COD, 1 + this.bonus(Stat.LUCK)));
        } else if (factor < 0.9F) {
            list.add(new ItemStack(Items.SALMON, 1 + this.bonus(Stat.LUCK)));
        } else if (factor < 0.95F) {
            list.add(new ItemStack(Items.KELP, 1 + random.nextInt(3)));
        } else {
            list.add(new ItemStack(Items.STRING, 1 + random.nextInt(2)));
        }

        this.collect(list);
        if (random.nextFloat() < 0.5F) {
            this.blacklist(pos);
        }
    }
}
