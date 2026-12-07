package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import org.jspecify.annotations.Nullable;

/** Coordinates the chase and role changes in a children's game of tag. */
public final class PlayTagGoal extends TownsfolkGoal {
    private static final double RANGE = 16.0;
    private @Nullable TownsfolkEntity quarry;
    private boolean it;
    private int play;
    private int retry;
    private int repath;

    public PlayTagGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        if (this.folk.isChild() && !this.folk.isSleeping() && !this.folk.isHungry()) {
            if (this.phase() != Schedule.Activity.BREAK) {
                return false;
            }

            Village village = this.village();
            if (village == null) {
                return false;
            }

            var residents = this.playmates();
            if (residents.isEmpty()) {
                this.retry = 400;
                return false;
            }

            TownsfolkEntity resident = this.folk.isTagIt() ? this.folk : null;

            for (TownsfolkEntity currentResident : residents) {
                if (currentResident.isTagIt()) {
                    resident = currentResident;
                }
            }

            if (resident == null) {
                TownsfolkEntity folk = this.folk;

                for (TownsfolkEntity resident2 : residents) {
                    if (resident2.getUUID().compareTo(folk.getUUID()) < 0) {
                        folk = resident2;
                    }
                }

                folk.setTagIt(true);
                resident = folk;
            }

            this.it = resident == this.folk;
            this.quarry =
                    this.it
                            ? residents.get(this.folk.getRandom().nextInt(residents.size()))
                            : resident;
            this.play = 500 + this.folk.getRandom().nextInt(400);
            return true;
        } else {
            return false;
        }
    }

    private List<TownsfolkEntity> playmates() {
        return this.level()
                .getEntitiesOfClass(
                        TownsfolkEntity.class,
                        this.folk.getBoundingBox().inflate(16.0, 6.0, 16.0),
                        resident ->
                                resident != this.folk
                                        && resident.isAlive()
                                        && resident.isChild()
                                        && !resident.isSleeping()
                                        && resident.getProfession() == Profession.CHILD);
    }

    @Override
    public boolean canContinueToUse() {
        return this.play > 0
                && this.quarry != null
                && this.quarry.isAlive()
                && this.phase() == Schedule.Activity.BREAK
                && !this.folk.isSleeping()
                && this.quarry.distanceToSqr(this.folk) < 1024.0;
    }

    @Override
    public void start() {
        this.resetStuck();
        this.repath = 0;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        this.play--;
        if (this.quarry != null) {
            if (this.it != this.folk.isTagIt()) {
                this.it = this.folk.isTagIt();
                this.repath = 0;
            }

            this.folk.getLookControl().setLookAt(this.quarry, 30.0F, 30.0F);
            if (this.it) {
                if (this.quarry.distanceToSqr(this.folk) < 2.0) {
                    this.tag();
                    return;
                }

                if (--this.repath <= 0) {
                    this.repath = 20;
                    this.folk.getNavigation().moveTo(this.quarry, 1.25);
                }
            } else {
                double distanceSquared = this.quarry.distanceToSqr(this.folk);
                if (distanceSquared < 64.0 && --this.repath <= 0) {
                    this.repath = 25;
                    double offset = this.folk.getX() - this.quarry.getX();
                    double offset2 = this.folk.getZ() - this.quarry.getZ();
                    double distance = Math.max(0.1, Math.sqrt(offset * offset + offset2 * offset2));
                    this.folk
                            .getNavigation()
                            .moveTo(
                                    this.folk.getX() + offset / distance * 8.0,
                                    this.folk.getY(),
                                    this.folk.getZ() + offset2 / distance * 8.0,
                                    1.2);
                }
            }

            if (this.play % 60 == 0) {
                this.folk.addHappiness(1);
                this.level()
                        .sendParticles(
                                ParticleTypes.HAPPY_VILLAGER,
                                this.folk.getX(),
                                this.folk.getY() + 1.4,
                                this.folk.getZ(),
                                1,
                                0.3,
                                0.2,
                                0.3,
                                0.0);
            }
        }
    }

    private void tag() {
        if (this.quarry != null) {
            this.playSound(SoundEvents.PLAYER_ATTACK_NODAMAGE, 0.6F, 1.6F);
            this.folk.swing(InteractionHand.MAIN_HAND);
            this.folk.addHappiness(3);
            this.quarry.addHappiness(3);
            this.folk.addFriendship(this.quarry.getUUID(), 2);
            this.quarry.addFriendship(this.folk.getUUID(), 2);
            this.level()
                    .sendParticles(
                            ParticleTypes.HAPPY_VILLAGER,
                            this.quarry.getX(),
                            this.quarry.getY() + 1.4,
                            this.quarry.getZ(),
                            4,
                            0.3,
                            0.3,
                            0.3,
                            0.0);
            this.folk.setTagIt(false);
            this.quarry.setTagIt(true);
            this.it = false;
            TownsfolkEntity quarry = this.quarry;
            this.quarry = quarry;
            this.repath = 0;
        }
    }

    @Override
    public void stop() {
        this.folk.getNavigation().stop();
        this.quarry = null;
        this.it = false;
        this.folk.setTagIt(false);
        this.retry = 200 + this.folk.getRandom().nextInt(200);
    }
}
