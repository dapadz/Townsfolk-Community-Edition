package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.economy.Market;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Spaces out sales and greetings at a market stall without equipping merchandise. */
final class MarketStallService {
    private int serveGap;
    private @Nullable UUID lastServed;

    void tick(
            ServerLevel level,
            TownsfolkEntity folk,
            @Nullable Village village,
            @Nullable BlockPos stall,
            @Nullable BlockPos facing,
            int ticks) {

        // Merchandise stays in its real inventory. Never equip a copy as loot.
        if (stall == null || !Market.stocked(level, stall)) return;
        if (ticks % 20 == 0 && village != null && stall.closerToCenterThan(folk.position(), 3))
            village.economy.services.stall(level, stall, folk);
        if (ticks % 200 == 40) {
            level.sendParticles(
                    ParticleTypes.HAPPY_VILLAGER,
                    folk.getX(),
                    folk.getY() + 1.7,
                    folk.getZ(),
                    2,
                    0.3,
                    0.2,
                    0.3,
                    0.0);
            folk.addHappiness(1);
        }

        if (--serveGap > 0) return;
        serveGap = 70 + folk.getRandom().nextInt(80);
        if (facing == null) return;

        var customers =
                level.getEntitiesOfClass(
                        TownsfolkEntity.class,
                        new AABB(facing).inflate(2.5, 2.0, 2.5),
                        resident ->
                                resident != folk
                                        && resident.isAlive()
                                        && !resident.isSleeping()
                                        && !resident.isPassenger());
        if (customers.isEmpty()) return;
        TownsfolkEntity customer = customers.get(folk.getRandom().nextInt(customers.size()));
        if (customer.getUUID().equals(lastServed)) {
            lastServed = null;
            return;
        }
        lastServed = customer.getUUID();
        BlockPos at = customer.blockPosition();
        folk.getLookControl().setLookAt(at.getX() + .5, at.getY() + .5, at.getZ() + .5);
        folk.swing(InteractionHand.MAIN_HAND);
        customer.addHappiness(3);
        folk.addHappiness(2);
        folk.addXp(2);
        level.sendParticles(
                ParticleTypes.HAPPY_VILLAGER,
                customer.getX(),
                customer.getY() + 1.6,
                customer.getZ(),
                4,
                .3,
                .3,
                .3,
                0);
        level.playSound(
                (Player) null,
                folk.blockPosition(),
                SoundEvents.VILLAGER_TRADE,
                SoundSource.NEUTRAL,
                .5F,
                .9F + folk.getRandom().nextFloat() * .3F);
    }

    void reset() {
        serveGap = 0;
        lastServed = null;
    }
}
