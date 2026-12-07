package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/** Keeps a resident available while interacting with a player. */
public final class AttendPlayerGoal extends TownsfolkGoal {
    private static final double GREET_RANGE = 7.0;
    private static final int GREET_TICKS = 60;
    private static final int GREET_GAP = 900;
    private @Nullable Player who;
    private int hold;
    private int check;
    private long lastGreeted = -4611686018427387904L;
    private boolean greeting;

    public AttendPlayerGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (--this.check > 0) {
            return false;
        }

        this.check = 10;
        if (!this.folk.isSleeping()
                && !this.folk.isJailed()
                && !this.folk.isUnderArrest()
                && !this.folk.isIll()) {
            Player who = this.attendingPlayer();
            if (who != null) {
                this.who = who;
                this.greeting = false;
                this.hold = 0;
                return true;
            }

            long lastGreeted = this.level().getGameTime();
            if (lastGreeted - this.lastGreeted < 900L) {
                return false;
            }

            if (this.level().getNearestPlayer(this.folk, 7.0) instanceof ServerPlayer who2) {
                if (!who2.isSpectator() && !who2.isCrouching()) {
                    if (this.folk.regard(who2.getUUID()) < 35) {
                        return false;
                    }

                    if (this.folk.resents(who2.getUUID())) {
                        return false;
                    }

                    this.who = who2;
                    this.greeting = true;
                    this.hold = 60;
                    this.lastGreeted = lastGreeted;
                    return true;
                } else {
                    return false;
                }
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    private @Nullable Player attendingPlayer() {
        if (this.folk.getTradingPlayer() != null) {
            return this.folk.getTradingPlayer();
        }

        if (!this.folk.isAttending()) {
            return null;
        }

        UUID attendingPlayer = this.folk.getAttendingPlayer();
        if (attendingPlayer == null) {
            return null;
        }

        Player playerByUUID = this.level().getPlayerByUUID(attendingPlayer);
        if (playerByUUID != null && !(playerByUUID.distanceToSqr(this.folk) > 196.0)) {
            return playerByUUID;
        }

        this.folk.stopAttending();
        return null;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.who == null || !this.who.isAlive()) {
            return false;
        } else if (this.folk.isSleeping() || this.folk.isJailed() || this.folk.isUnderArrest()) {
            return false;
        } else {
            return !this.greeting
                    ? this.attendingPlayer() != null
                    : this.hold > 0 && this.folk.distanceToSqr(this.who) < 324.0;
        }
    }

    @Override
    public void start() {
        this.folk.getNavigation().stop();
        if (this.greeting) {
            this.folk.swing(InteractionHand.MAIN_HAND);
            int count = this.who == null ? 0 : this.folk.regard(this.who.getUUID());
            boolean enabled = count >= 70;
            if (this.level() instanceof ServerLevel level) {
                level.sendParticles(
                        enabled ? ParticleTypes.HEART : ParticleTypes.HAPPY_VILLAGER,
                        this.folk.getX(),
                        this.folk.getY() + 2.1,
                        this.folk.getZ(),
                        enabled ? 3 : 1,
                        0.25,
                        0.1,
                        0.25,
                        0.0);
            }

            this.playSound(
                    SoundEvents.VILLAGER_YES,
                    0.5F,
                    1.0F + this.folk.getRandom().nextFloat() * 0.3F);
            this.folk.setWorkStatus(Text.t("text.townsfolk.attendplayergoal.saying_hello.f56a1c"));
        }
    }

    @Override
    public void tick() {
        if (this.who != null) {
            this.folk.getNavigation().stop();
            this.folk.getLookControl().setLookAt(this.who, 30.0F, 30.0F);
            if (this.greeting) {
                this.hold--;
                if (this.hold == 30) {
                    this.folk.swing(InteractionHand.MAIN_HAND);
                }
            }
        }
    }

    @Override
    public void stop() {
        this.folk.getNavigation().stop();
        if (this.greeting) {
            this.folk.setWorkStatus(Component.empty());
        }

        this.who = null;
        this.greeting = false;
        this.hold = 0;
        if (this.check < 20) {
            this.check = 20;
        }
    }
}
