package com.eli.townsfolk.entity.ai.trade;

import com.eli.townsfolk.entity.TownsfolkEntity;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Coordinates movement with the pack animal used on a trip. */
public final class PackAnimalGoal extends Goal {
    private final AbstractHorse beast;
    private final UUID leaderId;
    private int repath;

    public PackAnimalGoal(AbstractHorse beast, UUID leaderId) {
        this.beast = beast;
        this.leaderId = leaderId;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    private @Nullable TownsfolkEntity leader() {
        if (!(this.beast.level() instanceof ServerLevel level)) {
            return null;
        } else {
            return level.getEntity(this.leaderId) instanceof TownsfolkEntity resident
                            && resident.isAlive()
                    ? resident
                    : null;
        }
    }

    @Override
    public boolean canUse() {
        if (!this.beast.isVehicle() && !this.beast.isLeashed()) {
            TownsfolkEntity resident = this.leader();
            return resident != null
                    && !resident.isSleeping()
                    && this.beast.distanceToSqr(resident) > 25.0;
        } else {
            return false;
        }
    }

    @Override
    public boolean canContinueToUse() {
        TownsfolkEntity resident = this.leader();
        return resident != null
                && !resident.isSleeping()
                && !this.beast.isVehicle()
                && this.beast.distanceToSqr(resident) > 9.0;
    }

    @Override
    public void start() {
        this.repath = 0;
    }

    @Override
    public void tick() {
        TownsfolkEntity resident = this.leader();
        if (resident != null) {
            this.beast.getLookControl().setLookAt(resident);
            double distanceSquared = this.beast.distanceToSqr(resident);
            if (!(distanceSquared > 1600.0)) {
                if (--this.repath <= 0) {
                    this.repath = 20;
                    float factor = distanceSquared > 144.0 ? 1.4F : 1.0F;
                    if (this.beast
                            .getBrain()
                            .checkMemory(MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED)) {
                        this.beast
                                .getBrain()
                                .setMemory(
                                        MemoryModuleType.WALK_TARGET,
                                        new WalkTarget(
                                                new EntityTracker(resident, false), factor, 3));
                    } else {
                        this.beast.getNavigation().moveTo(resident, factor);
                    }
                }
            } else {
                for (int index = 0; index < 12; index++) {
                    double offset = resident.getX() + this.beast.getRandom().nextInt(7) - 3.0;
                    double offset2 = resident.getZ() + this.beast.getRandom().nextInt(7) - 3.0;

                    for (int index2 = 1; index2 >= -2; index2--) {
                        double offset3 = Math.floor(resident.getY()) + index2;
                        AABB move =
                                this.beast
                                        .getBoundingBox()
                                        .move(
                                                offset - this.beast.getX(),
                                                offset3 - this.beast.getY(),
                                                offset2 - this.beast.getZ());
                        if (this.beast.level().noCollision(this.beast, move)) {
                            BlockPos position = BlockPos.containing(offset, offset3 - 1.0, offset2);
                            if (!this.beast
                                    .level()
                                    .getBlockState(position)
                                    .getCollisionShape(this.beast.level(), position)
                                    .isEmpty()) {
                                this.beast.moveTo(
                                        offset,
                                        offset3,
                                        offset2,
                                        this.beast.getYRot(),
                                        this.beast.getXRot());
                                this.beast.getNavigation().stop();
                                return;
                            }
                        }
                    }
                }
            }
        }
    }

    @Override
    public void stop() {
        this.beast.getNavigation().stop();
        if (this.beast
                .getBrain()
                .checkMemory(MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED)) {
            this.beast.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        }
    }

    public static void attach(AbstractHorse horse, UUID id) {
        for (WrappedGoal wrappedGoal : new ArrayList<>(horse.goalSelector.getAvailableGoals())) {
            if (wrappedGoal.getGoal() instanceof PackAnimalGoal packAnimalGoal) {
                if (packAnimalGoal.leaderId.equals(id)) {
                    return;
                }

                if (wrappedGoal.isRunning()) {
                    wrappedGoal.stop();
                }

                horse.goalSelector.removeGoal(packAnimalGoal);
            }
        }

        horse.goalSelector.addGoal(2, new PackAnimalGoal(horse, id));
    }

    public static void detach(AbstractHorse horse) {
        for (WrappedGoal wrappedGoal : new ArrayList<>(horse.goalSelector.getAvailableGoals())) {
            if (wrappedGoal.getGoal() instanceof PackAnimalGoal packAnimalGoal) {
                if (wrappedGoal.isRunning()) {
                    wrappedGoal.stop();
                }

                horse.goalSelector.removeGoal(packAnimalGoal);
            }
        }
    }
}
