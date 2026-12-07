package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

/** Keeps the current dance, musical performance or conversation local to one gathering. */
final class FestivalActivities {
    private Fun fun = Fun.WANDER;
    private int funTimer;
    private @Nullable BlockPos funSpot;
    private @Nullable TownsfolkEntity partner;
    private int note = 7;
    private boolean propInHand;
    private int walkTries;
    private static final int[] SCALE = new int[] {0, 2, 4, 7, 9, 12, 14, 16, 19, 21, 24};

    private enum Fun {
        WANDER,
        DANCE,
        MINGLE,
        CHEER,
        RUN,
        PERFORM;
    }

    private void choose(ServerLevel level, TownsfolkEntity folk, BlockPos spot) {
        this.partner = null;
        this.funSpot = null;
        this.walkTries = 0;
        RandomSource random = folk.getRandom();
        Profession profession = folk.getProfession();
        if (profession == Profession.BARD) {
            this.fun = Fun.PERFORM;
            this.funTimer = 400;
            holdProp(folk, new ItemStack(ModItems.FLUTE.get()));
            this.funSpot = groundNear(level, folk, spot, 2);
        } else {
            float roll = random.nextFloat();
            if (folk.isChild()) {
                this.fun = roll < 0.55F ? Fun.RUN : (roll < 0.85F ? Fun.DANCE : Fun.CHEER);
            } else {
                boolean musicNearby =
                        !level.getEntitiesOfClass(
                                        TownsfolkEntity.class,
                                        folk.getBoundingBox().inflate(14.0),
                                        resident ->
                                                resident.getProfession() == Profession.BARD
                                                        && resident.isAlive())
                                .isEmpty();
                float danceChance = musicNearby ? 0.4F : 0.2F;
                this.fun =
                        roll < danceChance
                                ? Fun.DANCE
                                : (roll < danceChance + 0.3F
                                        ? Fun.MINGLE
                                        : (roll < danceChance + 0.45F ? Fun.CHEER : Fun.WANDER));
            }

            this.funTimer = 80 + random.nextInt(100);
            if (this.fun == Fun.MINGLE) {
                this.partner = someoneNearby(level, folk);
                if (this.partner == null) {
                    this.fun = Fun.WANDER;
                }
            }

            if (this.fun == Fun.WANDER || this.fun == Fun.RUN) {
                this.funSpot = groundNear(level, folk, spot, 6);
                if (this.funSpot == null) {
                    this.fun = Fun.CHEER;
                }
            }
        }
    }

    static @Nullable BlockPos groundNear(
            ServerLevel level, TownsfolkEntity folk, BlockPos pos, int count) {
        RandomSource random = folk.getRandom();

        for (int index = 0; index < 8; index++) {
            int x = pos.getX() + random.nextInt(count * 2 + 1) - count;
            int z = pos.getZ() + random.nextInt(count * 2 + 1) - count;

            for (int dy = 2; dy >= -5; dy--) {
                BlockPos position = new BlockPos(x, pos.getY() + dy, z);
                if (!level.isLoaded(position)) {
                    break;
                }

                if (level.getBlockState(position).getCollisionShape(level, position).isEmpty()
                        && level.getBlockState(position.above())
                                .getCollisionShape(level, position.above())
                                .isEmpty()
                        && level.getBlockState(position).getFluidState().isEmpty()
                        && level.getBlockState(position.below())
                                .isFaceSturdy(level, position.below(), Direction.UP)) {
                    return position.immutable();
                }
            }
        }

        return null;
    }

    private void approach(
            GatherForEventGoal gathering, TownsfolkEntity folk, BlockPos pos, double distance) {
        if (folk.getNavigation().isDone()) {
            if (++this.walkTries > 3 || !gathering.walkDuringFestival(pos, distance)) {
                this.funTimer = 0;
            }
        }
    }

    private static @Nullable TownsfolkEntity someoneNearby(
            ServerLevel level, TownsfolkEntity folk) {
        var neighbors =
                level.getEntitiesOfClass(
                        TownsfolkEntity.class,
                        folk.getBoundingBox().inflate(10.0, 3.0, 10.0),
                        resident ->
                                resident != folk
                                        && resident.isAlive()
                                        && !resident.isSleeping()
                                        && !resident.isPassenger());
        return neighbors.isEmpty()
                ? null
                : neighbors.get(folk.getRandom().nextInt(neighbors.size()));
    }

    private void holdProp(TownsfolkEntity folk, ItemStack stack) {
        if (folk.getProfession() != Profession.GUARD) {
            folk.setItemInHand(InteractionHand.MAIN_HAND, stack);
            this.propInHand = true;
        }
    }

    void tick(
            GatherForEventGoal gathering,
            ServerLevel level,
            TownsfolkEntity folk,
            BlockPos spot,
            int ticks) {
        if (--this.funTimer <= 0) {
            choose(level, folk, spot);
        }

        switch (this.fun) {
            case WANDER:
            case RUN:
                if (this.funSpot == null) {
                    this.funTimer = 0;
                    return;
                }

                if (folk.position().distanceToSqr(Vec3.atCenterOf(this.funSpot)) <= 1.8 * 1.8) {
                    folk.getNavigation().stop();
                    if (this.fun == Fun.RUN) {
                        this.funSpot =
                                spot.offset(
                                        folk.getRandom().nextInt(13) - 6,
                                        0,
                                        folk.getRandom().nextInt(13) - 6);
                    } else if (ticks % 40 == 0) {
                        TownsfolkEntity resident = someoneNearby(level, folk);
                        if (resident != null) {
                            folk.getLookControl().setLookAt(resident);
                        }
                    }

                    if (this.fun == Fun.RUN) {
                        this.walkTries = 0;
                    }
                } else {
                    approach(gathering, folk, this.funSpot, this.fun == Fun.RUN ? 0.8 : 0.5);
                }
                break;
            case DANCE:
                folk.getNavigation().stop();
                float danceYaw = folk.getYRot() + (ticks % 80 < 40 ? 14.0F : -14.0F);
                folk.setYRot(danceYaw);
                folk.yBodyRot = danceYaw;
                folk.yHeadRot = danceYaw;
                if (ticks % 14 == 0 && folk.onGround()) {
                    folk.getJumpControl().jump();
                }

                if (ticks % 16 == 0) {
                    level.sendParticles(
                            ParticleTypes.NOTE,
                            folk.getX(),
                            folk.getY() + 2.1,
                            folk.getZ(),
                            0,
                            folk.getRandom().nextInt(25) / 24.0,
                            0.0,
                            0.0,
                            1.0);
                }

                if (ticks % 10 == 0) {
                    folk.swing(InteractionHand.MAIN_HAND);
                }
                break;
            case MINGLE:
                if (this.partner == null
                        || !this.partner.isAlive()
                        || this.partner.distanceToSqr(folk) > 196.0) {
                    this.funTimer = 0;
                    return;
                }

                if (!SocialiseGoal.together(folk, partner, 2.2) || partner.isSleeping()) {
                    if (ticks % 20 == 0) {
                        folk.getNavigation().moveTo(this.partner, 0.55);
                    }

                    return;
                }

                folk.getNavigation().stop();
                folk.getLookControl().setLookAt(this.partner);
                this.partner.getLookControl().setLookAt(folk);
                if (ticks % 30 == 0) {
                    boolean closeFriends =
                            folk.getUUID().equals(this.partner.getSpouse())
                                    || folk.friendship(this.partner.getUUID()) >= 60;
                    level.sendParticles(
                            closeFriends ? ParticleTypes.HEART : ParticleTypes.HAPPY_VILLAGER,
                            (folk.getX() + this.partner.getX()) / 2.0,
                            folk.getY() + 2.2,
                            (folk.getZ() + this.partner.getZ()) / 2.0,
                            2,
                            0.3,
                            0.2,
                            0.3,
                            0.0);
                    folk.addFriendship(this.partner.getUUID(), 1);
                    this.partner.addFriendship(folk.getUUID(), 1);
                    if (folk.getRandom().nextBoolean()) {
                        folk.swing(InteractionHand.MAIN_HAND);
                    } else {
                        this.partner.swing(InteractionHand.MAIN_HAND);
                    }
                }
                break;
            case CHEER:
                folk.getNavigation().stop();
                if (ticks % 10 == 0) {
                    folk.swing(InteractionHand.MAIN_HAND);
                    confetti(level, folk, folk.getX(), folk.getY() + 2.2, folk.getZ(), 6);
                }
                break;
            case PERFORM:
                perform(gathering, level, folk, ticks);
        }
    }

    private static void confetti(
            ServerLevel level, TownsfolkEntity folk, double x, double y, double z, int count) {
        RandomSource random = folk.getRandom();

        for (int index = 0; index < count; index++) {
            Vector3f color =
                    new Vector3f(
                            0.3F + random.nextFloat() * 0.7F,
                            0.3F + random.nextFloat() * 0.7F,
                            0.3F + random.nextFloat() * 0.7F);
            level.sendParticles(
                    new DustParticleOptions(color, 1.0F), x, y, z, 1, 0.5, 0.3, 0.5, 0.0);
        }
    }

    private void perform(
            GatherForEventGoal gathering, ServerLevel level, TownsfolkEntity folk, int ticks) {
        if (this.funSpot != null
                && folk.position().distanceToSqr(Vec3.atCenterOf(this.funSpot)) > 1.5 * 1.5) {
            if (this.walkTries <= 3) {
                approach(gathering, folk, this.funSpot, 0.5);
                if (this.funTimer > 0) {
                    return;
                }
            }

            this.funSpot = null;
            this.funTimer = 400;
        }

        folk.getNavigation().stop();
        if (ticks % 40 == 0) {
            TownsfolkEntity resident = someoneNearby(level, folk);
            if (resident != null) {
                folk.getLookControl().setLookAt(resident);
            }
        }

        RandomSource random = folk.getRandom();
        if (ticks % 5 == 0 && !(random.nextFloat() < 0.25F)) {
            this.note = Math.max(0, Math.min(SCALE.length - 1, this.note + random.nextInt(5) - 2));
            int count = SCALE[this.note];
            float pitch = (float) Math.pow(2.0, (count - 12) / 12.0);
            var reference =
                    random.nextFloat() < 0.75F
                            ? SoundEvents.NOTE_BLOCK_FLUTE
                            : SoundEvents.NOTE_BLOCK_HARP;
            level.playSound(
                    (Player) null,
                    folk.blockPosition(),
                    reference.value(),
                    SoundSource.RECORDS,
                    1.4F,
                    pitch);
            level.sendParticles(
                    ParticleTypes.NOTE,
                    folk.getX(),
                    folk.getY() + 2.2,
                    folk.getZ(),
                    0,
                    count / 24.0,
                    0.0,
                    0.0,
                    1.0);
            if (ticks % 20 == 0) {
                folk.swing(InteractionHand.MAIN_HAND);
            }

            if (ticks % 200 == 0) {
                for (TownsfolkEntity audienceMember :
                        level.getEntitiesOfClass(
                                TownsfolkEntity.class,
                                folk.getBoundingBox().inflate(12.0),
                                listener -> listener != folk && listener.isAlive())) {
                    audienceMember.addHappiness(2);
                }

                folk.addXp(4);
            }
        }
    }

    /** Return the regular tool only if this performance equipped a prop. */
    void stop(TownsfolkEntity folk) {
        if (this.propInHand) {
            folk.setItemInHand(
                    InteractionHand.MAIN_HAND, folk.hasTool() ? folk.getTool() : ItemStack.EMPTY);
            this.propInHand = false;
        }
        this.partner = null;
        this.funSpot = null;
        this.funTimer = 0;
    }
}
