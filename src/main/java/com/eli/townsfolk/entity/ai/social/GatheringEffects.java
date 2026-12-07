package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.community.Events;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/** Applies ceremony rewards, visible reactions and the priest’s blessing to nearby participants. */
final class GatheringEffects {
    private GatheringEffects() {}

    static void cheer(ServerLevel level, TownsfolkEntity folk, Events.Kind kind) {
        if (kind == Events.Kind.JUDGEMENT) return;
        switch (kind) {
            case BIRTHDAY:
                folk.addHappiness(3);
                level.sendParticles(
                        ParticleTypes.NOTE,
                        folk.getX(),
                        folk.getY() + 2.0,
                        folk.getZ(),
                        1,
                        0.3,
                        0.2,
                        0.3,
                        0.5);
                break;
            case MARKET:
            default:
                folk.addHappiness(2);
                level.sendParticles(
                        ParticleTypes.HAPPY_VILLAGER,
                        folk.getX(),
                        folk.getY() + 1.6,
                        folk.getZ(),
                        2,
                        0.3,
                        0.3,
                        0.3,
                        0.0);
                break;
            case FUNERAL:
                folk.addHappiness(1);
                level.sendParticles(
                        ParticleTypes.MYCELIUM,
                        folk.getX(),
                        folk.getY() + 1.6,
                        folk.getZ(),
                        3,
                        0.3,
                        0.2,
                        0.3,
                        0.0);
                break;
            case WEDDING:
                folk.addHappiness(3);
                level.sendParticles(
                        folk.inWeddingDress() ? ParticleTypes.HEART : ParticleTypes.HAPPY_VILLAGER,
                        folk.getX(),
                        folk.getY() + 1.6,
                        folk.getZ(),
                        3,
                        0.3,
                        0.3,
                        0.3,
                        0.0);
        }
    }

    static void preach(ServerLevel level, TownsfolkEntity folk, @Nullable Building room) {
        if (room != null) {
            var congregation =
                    level.getEntitiesOfClass(
                            TownsfolkEntity.class,
                            room.aabb(),
                            resident ->
                                    room.ownsPointsAt(resident.blockPosition())
                                            && !resident.isSleeping()
                                            && SocialiseGoal.together(folk, resident, 20));
            int amount = 2 + folk.getStat(Stat.CHARISMA) / 5;

            for (TownsfolkEntity attendee : congregation) {
                attendee.addHappiness(amount);
                if (attendee.getHealth() < attendee.getMaxHealth()) {
                    attendee.heal(1.0F);
                }
            }

            level.sendParticles(
                    ParticleTypes.END_ROD,
                    folk.getX(),
                    folk.getY() + 2.1,
                    folk.getZ(),
                    8,
                    0.4,
                    0.2,
                    0.4,
                    0.01);
            level.playSound(
                    (Player) null,
                    folk.blockPosition(),
                    SoundEvents.AMETHYST_BLOCK_CHIME,
                    SoundSource.NEUTRAL,
                    0.6F,
                    0.9F + folk.getRandom().nextFloat() * 0.3F);
            folk.addXp(Math.min(30, congregation.size() * 2));
        }
    }
}
