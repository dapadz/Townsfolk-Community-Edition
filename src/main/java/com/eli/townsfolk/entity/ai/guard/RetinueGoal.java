package com.eli.townsfolk.entity.ai.guard;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.RiddenGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import org.jspecify.annotations.Nullable;

/** Keeps a sworn guard near the player being escorted. */
public final class RetinueGoal extends TownsfolkGoal {
    private static final double AT_HAND = 3.0;
    private static final double TRAILING = 10.0;
    private static final double LOST = 24.0;
    private static final long HOME_PATIENCE = 4800L;
    private @Nullable Player liege;
    private int repath;
    private @Nullable BlockPos home;
    private int trailing;

    public RetinueGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.folk.isSleeping() || this.folk.isJailed() || this.folk.isUnderArrest()) {
            return false;
        }

        if (this.folk.isSworn()) {
            if (this.charterLapsed()) {
                this.folk.dismiss();
                return false;
            }

            if (this.folk.isIll()) {
                if (this.folk.isPassenger()) {
                    this.folk.stopRiding();
                }

                return false;
            } else {
                this.liege = this.lord();
                return this.liege == null
                        ? false
                        : this.folk.getTarget() == null || !this.folk.getTarget().isAlive();
            }
        } else if (this.folk.isWalkingHome()) {
            this.home = this.homePos();
            if (this.home == null) {
                this.folk.arrivedHome();
                return false;
            } else if (this.folk.blockPosition().closerThan(this.home, 12.0)) {
                this.folk.arrivedHome();
                return false;
            } else {
                this.liege = null;
                return true;
            }
        } else {
            return false;
        }
    }

    @Override
    public boolean canContinueToUse() {
        if (this.folk.isSleeping() || this.folk.isJailed()) {
            return false;
        }

        if (this.folk.isSworn()) {
            if (this.folk.getTarget() != null && this.folk.getTarget().isAlive()) {
                return false;
            } else if (this.folk.isIll()) {
                return false;
            } else if (this.charterLapsed()) {
                this.folk.dismiss();
                return false;
            } else {
                return this.liege != null
                        && this.liege.isAlive()
                        && this.folk.isSwornTo(this.liege.getUUID());
            }
        } else if (!this.folk.isWalkingHome()) {
            return false;
        } else if (this.home == null) {
            return false;
        } else if (this.folk.blockPosition().closerThan(this.home, 12.0)) {
            this.folk.arrivedHome();
            return false;
        } else if (this.level().getGameTime() - this.folk.walkingHomeSince() > 4800L) {
            this.marchHome();
            return false;
        } else {
            return true;
        }
    }

    @Override
    public void start() {
        this.repath = 0;
        this.folk.setWorkStatus(
                this.folk.isSworn()
                        ? Text.t("text.townsfolk.retinuegoal.sworn_to_your_service.4cb31c")
                        : Text.t("text.townsfolk.retinuegoal.making_their_way_home.d99019"));
    }

    @Override
    public void stop() {
        this.folk.getNavigation().stop();
        this.liege = null;
        this.home = null;
        this.folk.setWorkStatus(Component.empty());
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return false;
    }

    private boolean charterLapsed() {
        UUID swornTo = this.folk.getSwornTo();
        if (swornTo == null) {
            return true;
        }

        Village village = this.village();
        return village == null
                ? false
                : !village.isOwner(swornTo) || this.folk.getSwornEra() != village.charterEra;
    }

    @Override
    public void tick() {
        if (this.liege != null) {
            this.folk.getLookControl().setLookAt(this.liege, 10.0F, this.folk.getMaxHeadYRot());
            double distanceSquared = this.liege.distanceToSqr(this.folk);
            if (distanceSquared <= 9.0) {
                this.folk.getNavigation().stop();
                this.repath = 0;
            } else {
                this.follow(this.liege.blockPosition(), distanceSquared, 1.05);
            }
        } else if (this.home != null) {
            double distanceSquared2 = this.folk.blockPosition().distSqr(this.home);
            if (distanceSquared2 < 576.0) {
                this.follow(this.home, distanceSquared2, 0.9);
            } else {
                if (--this.repath <= 0) {
                    this.repath = 20;
                    double offset = this.home.getX() + 0.5 - this.folk.getX();
                    double offset2 = this.home.getZ() + 0.5 - this.folk.getZ();
                    double distance = Math.sqrt(offset * offset + offset2 * offset2);
                    if (distance > 1.0) {
                        this.folk
                                .getNavigation()
                                .moveTo(
                                        this.folk.getX() + offset / distance * 12.0,
                                        this.folk.getY(),
                                        this.folk.getZ() + offset2 / distance * 12.0,
                                        0.95);
                    }
                }
            }
        }
    }

    private void follow(BlockPos pos, double distance, double distance2) {
        if (--this.repath <= 0) {
            this.repath = 10;
            double distance3 = distance > 100.0 ? distance2 * 1.25 : distance2;
            if (this.folk.getVehicle() instanceof AbstractHorse horse) {
                RiddenGoal.attach(horse);
                horse.getNavigation()
                        .moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, distance3 * 2.2);
                if (!(distance < 576.0) && horse.getNavigation().isDone()) {
                    if (++this.trailing >= 6) {
                        this.trailing = 0;
                        this.teleportNear(pos, horse);
                    }
                } else {
                    this.trailing = 0;
                }
            } else {
                Path createPath = this.folk.getNavigation().createPath(pos, 1);
                if (createPath != null && createPath.canReach()) {
                    this.trailing = 0;
                    this.folk.getNavigation().moveTo(createPath, distance3);
                } else if (distance < 576.0) {
                    this.trailing = 0;
                    this.folk
                            .getNavigation()
                            .moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, distance3);
                } else if (++this.trailing < 6) {
                    this.folk
                            .getNavigation()
                            .moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, distance3);
                } else {
                    this.trailing = 0;
                    this.teleportNear(pos, null);
                }
            }
        }
    }

    private void teleportNear(BlockPos pos, @Nullable AbstractHorse horse) {
        if (this.level() instanceof ServerLevel level) {
            for (int index = 0; index < 16; index++) {
                int amount = this.folk.getRandom().nextInt(7) - 3;
                int amount2 = this.folk.getRandom().nextInt(7) - 3;
                int amount3 = this.folk.getRandom().nextInt(5) - 2;
                BlockPos position = pos.offset(amount, amount3, amount2);
                if (level.isLoaded(position)
                        && level.isLoaded(position.above())
                        && this.folk
                                .level()
                                .noCollision(
                                        this.folk,
                                        this.folk
                                                .getBoundingBox()
                                                .move(
                                                        position.getX() + 0.5 - this.folk.getX(),
                                                        position.getY() - this.folk.getY(),
                                                        position.getZ()
                                                                + 0.5
                                                                - this.folk.getZ()))) {
                    BlockPos position2 = position.below();
                    if (level.getBlockState(position2).isFaceSturdy(level, position2, Direction.UP)
                            && safe(level, position)
                            && safe(level, position.above())
                            && safe(level, position2)) {
                        this.folk.getNavigation().stop();
                        if (horse != null) {
                            horse.getNavigation().stop();
                            horse.moveTo(
                                    position.getX() + 0.5,
                                    position.getY(),
                                    position.getZ() + 0.5,
                                    horse.getYRot(),
                                    0.0F);
                        } else {
                            this.folk.moveTo(
                                    position.getX() + 0.5,
                                    position.getY(),
                                    position.getZ() + 0.5,
                                    this.folk.getYRot(),
                                    this.folk.getXRot());
                        }

                        return;
                    }
                }
            }
        }
    }

    private static boolean safe(ServerLevel level, BlockPos pos) {
        BlockState blockState = level.getBlockState(pos);
        if (!blockState.getFluidState().isEmpty()) {
            return false;
        } else if (blockState.getBlock() instanceof BaseFireBlock) {
            return false;
        } else if (blockState.is(Blocks.POWDER_SNOW)) {
            return false;
        } else if (blockState.is(Blocks.CACTUS)) {
            return false;
        } else if (blockState.is(Blocks.MAGMA_BLOCK)) {
            return false;
        } else if (blockState.is(Blocks.SWEET_BERRY_BUSH)) {
            return false;
        } else {
            return !blockState.is(Blocks.CAMPFIRE) && !blockState.is(Blocks.SOUL_CAMPFIRE)
                    ? !blockState.is(Blocks.WITHER_ROSE)
                    : false;
        }
    }

    private @Nullable Player lord() {
        UUID swornTo = this.folk.getSwornTo();
        if (swornTo == null) {
            return null;
        }

        Player playerByUUID = this.level().getPlayerByUUID(swornTo);
        return playerByUUID != null && playerByUUID.isAlive() && !playerByUUID.isSpectator()
                ? playerByUUID
                : null;
    }

    private void marchHome() {
        BlockPos pos = this.home != null ? this.home : this.homePos();
        this.folk.arrivedHome();
        if (pos != null) {
            this.folk.getNavigation().stop();
            if (this.folk.isPassenger()) {
                this.folk.stopRiding();
            }

            this.folk.moveTo(
                    pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, this.folk.getYRot(), 0.0F);
            this.folk.setWorkStatus(Component.empty());
        }
    }

    private @Nullable BlockPos homePos() {
        Village village = this.village();
        if (village == null) {
            return null;
        }

        Building nearest = village.nearest(BuildingType.BARRACKS, this.folk.blockPosition());
        return nearest != null ? nearest.outsidePos() : village.center();
    }
}
