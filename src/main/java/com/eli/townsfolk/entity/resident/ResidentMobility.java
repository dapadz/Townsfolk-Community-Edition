package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.SeatEntity;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.RiddenGoal;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Manages mounting, road speed and pedestrian movement in narrow passages. */
public final class ResidentMobility {

    private int jamTicks;
    private int yieldTicks;
    private double lastJamX;
    private double lastJamZ;
    private static final ResourceLocation PATH_BOOST = Townsfolk.id("path_boost");
    private boolean onPath;
    private transient @Nullable BlockPos lastMountPos;
    private transient int mountStillFor;
    private transient long mountCooldownUntil;

    public boolean mountOnCooldown(TownsfolkEntity folk) {
        return folk.level().getGameTime() < this.mountCooldownUntil;
    }

    public void pauseMounting(TownsfolkEntity folk, int count) {
        this.mountCooldownUntil =
                Math.max(this.mountCooldownUntil, folk.level().getGameTime() + count);
    }

    private boolean canUseMount(TownsfolkEntity folk) {
        return folk.getProfession() == Profession.GUARD
                || folk.getProfession() == Profession.CARRIER
                || folk.getProfession() == Profession.COURIER;
    }

    private void unjam(TownsfolkEntity folk) {
        if (((RoadPathNavigation) folk.getNavigation()).interactionDoor() != null) {
            this.jamTicks = 0;
            return;
        }
        if (this.yieldTicks > 0) {
            this.yieldTicks--;
        } else if (!folk.getNavigation().isDone() && !folk.isSleeping() && !folk.isPassenger()) {
            if (folk.tickCount % 5 == 0) {
                double offset =
                        Math.abs(folk.getX() - this.lastJamX)
                                + Math.abs(folk.getZ() - this.lastJamZ);
                this.lastJamX = folk.getX();
                this.lastJamZ = folk.getZ();
                if (offset > 0.08) {
                    this.jamTicks = 0;
                } else if (++this.jamTicks >= 8) {
                    this.jamTicks = 0;

                    for (TownsfolkEntity resident :
                            folk.level()
                                    .getEntitiesOfClass(
                                            TownsfolkEntity.class,
                                            folk.getBoundingBox().inflate(1.1, 1.0, 1.1),
                                            candidate ->
                                                    candidate != folk && candidate.isAlive())) {
                        if (folk.getUUID().compareTo(resident.getUUID()) > 0) {
                            this.yieldTicks = 20 + folk.getRandom().nextInt(15);
                            ((RoadPathNavigation) folk.getNavigation()).yieldToNeighbor();
                            return;
                        }
                    }
                }
            }
        } else {
            this.jamTicks = 0;
        }
    }

    public void updatePathBoost(TownsfolkEntity folk) {
        BlockState blockState = folk.level().getBlockState(folk.blockPosition().below());
        boolean onPath =
                blockState.is(TownsfolkTags.ROADS)
                        || folk.level().getBlockState(folk.blockPosition()).is(TownsfolkTags.ROADS);
        if (onPath != this.onPath) {
            this.onPath = onPath;
            AttributeInstance attribute = folk.getAttribute(Attributes.MOVEMENT_SPEED);
            if (attribute != null) {
                attribute.removeModifier(PATH_BOOST);
                if (onPath) {
                    attribute.addTransientModifier(
                            new AttributeModifier(PATH_BOOST, 0.45, Operation.ADD_MULTIPLIED_BASE));
                }
            }
        }
    }

    public boolean isOnPath() {
        return this.onPath;
    }

    /** Release obsolete seats, dismount stranded riders and yield at crowded doorways. */
    public void tick(TownsfolkEntity folk, long gameTime) {
        if (folk.getVehicle() instanceof SeatEntity seatEntity) {
            TownsfolkEntity.Action action = folk.getAction();
            if (folk.isSleeping()
                    || folk.getTarget() != null
                    || action != TownsfolkEntity.Action.SIT
                            && action != TownsfolkEntity.Action.DRINK
                            && action != TownsfolkEntity.Action.STUDY) {
                folk.stopRiding();
                seatEntity.discard();
                folk.setClaimedSeat(null);
            }
        } else if (folk.getMountId() != null && (!this.canUseMount(folk) || folk.isChild())) {
            folk.setMountId(null);
        }

        if (folk.getVehicle() instanceof AbstractHorse horse) {
            if (gameTime % 20L == 0L) {
                RiddenGoal.attach(horse);
            }

            boolean stranded = false;
            if (gameTime % 100L == 0L) {
                BlockPos lastMountPos = horse.blockPosition();
                boolean moving = !horse.getNavigation().isDone();
                if (!moving
                        || this.lastMountPos == null
                        || !(lastMountPos.distSqr(this.lastMountPos) < 4.0)) {
                    this.mountStillFor = 0;
                } else if (++this.mountStillFor >= 24) {
                    stranded = true;
                    this.mountStillFor = 0;
                    this.mountCooldownUntil = gameTime + 2400L;
                }

                this.lastMountPos = lastMountPos;
            }

            if (stranded
                    || folk.isSleeping()
                    || folk.getHunger() < 12
                    || !this.canUseMount(folk)
                    || folk.isChild()
                    || folk.isJailed()
                    || folk.isUnderArrest()) {
                horse.getNavigation().stop();
                folk.stopRiding();
                if (!this.canUseMount(folk) || folk.isChild()) {
                    folk.setMountId(null);
                }
            }
        }

        this.unjam(folk);
    }
}
