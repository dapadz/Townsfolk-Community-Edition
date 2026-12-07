package com.eli.townsfolk.entity.ai.justice;

import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.justice.Theft;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import org.jspecify.annotations.Nullable;

/**
 * Rolls intent once per village day. A successful roll can wait for an actual opportunity until
 * bedtime. Only a real transfer or injury opens a case.
 */
public final class CrimeGoal extends TownsfolkGoal {
    private static final String INTENT_DAY = "townsfolk:crime_intent_day";
    private static final String WAIT_FOR_DUSK = "townsfolk:crime_wait_for_dusk";
    private static final int THINK_TICKS = 100;
    private static final double REACH = 2.2;
    private Crime intent = Crime.NONE;
    private @Nullable BlockPos chest;
    private @Nullable TownsfolkEntity mark;
    private long retryAt;
    private int patience;

    public CrimeGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean eligible() {
        if (folk.isChild()
                || !folk.isResident()
                || folk.isSleeping()
                || folk.isIll()
                || folk.isJailed()
                || folk.isUnderArrest()
                || folk.isWanted()
                || folk.isAwaitingJudgement()
                || folk.isSworn()
                || folk.isAttending()
                || folk.isWorking()
                || folk.getTradingPlayer() != null
                || ResidentRoutine.criticalHunger(folk)
                || !TownsfolkConfig.crimeEnabled()) return false;
        return switch (folk.getProfession()) {
            case GUARD, MAYOR, TRADER, PRIEST, JUDGE, JAILER -> false;
            default -> true;
        };
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < retryAt) return false;
        retryAt = now + THINK_TICKS + Math.floorMod(folk.getId(), 31);
        Village village = village();
        if (village == null
                || !eligible()
                || !phase().isSocial()
                || folk.isChatting()
                || ResidentRoutine.essentialDuty(folk)
                || village.justice.busy(folk.getUUID())) return false;
        long day = Calendar.day(level());
        if (!village.crimeAllowedToday(day)) return false;
        var data = folk.getPersistentData();
        if (folk.getLastCrimeDay() != day) {
            folk.setLastCrimeDay(day);
            data.remove(INTENT_DAY);
            data.remove(WAIT_FOR_DUSK);
            if (folk.getRandom().nextFloat() >= dailyRisk(folk)) return false;
            data.putLong(INTENT_DAY, day);
            // A busy lunch crowd should not consume every opportunity before the stores close.
            if (folk.getRandom().nextInt(4) == 0 && nearbyVault(village) != null)
                data.putBoolean(WAIT_FOR_DUSK, true);
        }
        if (!data.contains(INTENT_DAY) || data.getLong(INTENT_DAY) != day) return false;
        boolean evening =
                phase() == Schedule.Activity.LEISURE
                        && Math.floorMod(level().getDayTime(), 24000L) >= village.workEnd;
        if (!evening && data.getBoolean(WAIT_FOR_DUSK)) return false;
        return chooseAssault() || evening && chooseChest(village) || choosePocket(village);
    }

    /** Daily probability, including a small opportunistic risk in a prosperous city. */
    public static float dailyRisk(TownsfolkEntity resident) {
        float pressure = .008F;
        if (resident.getPurse() < 0) pressure += .055F;
        else if (resident.spendable() < VillageEconomy.FOOD_RESERVE) pressure += .025F;
        if (resident.isHungry()) pressure += .035F;
        if (resident.getHappiness() < 35) pressure += .03F;
        if (resident.getProfession() == Profession.UNEMPLOYED) pressure += .015F;
        pressure += Math.min(7, resident.getHardshipDays()) * .012F;
        float temperament =
                switch (resident.getPersonality()) {
                    case DEVOUT, DILIGENT, GENEROUS -> .25F;
                    case GRUMPY, IDLE -> 1.4F;
                    case THRIFTY, BOLD -> 1.15F;
                    default -> 1F;
                };
        return Math.min(
                .22F,
                pressure * temperament * (1 + Math.min(1F, resident.getConvictions() * .15F)));
    }

    private @Nullable BlockPos nearbyVault(Village village) {
        return village.publicVaults(level()).stream()
                .filter(
                        pos ->
                                pos.closerThan(folk.blockPosition(), 64)
                                        && Theft.hasCoins(level(), pos))
                .min(Comparator.comparingDouble(pos -> pos.distSqr(folk.blockPosition())))
                .orElse(null);
    }

    private boolean chooseChest(Village village) {
        chest = nearbyVault(village);
        if (chest == null) return false;
        intent = Crime.THEFT;
        return true;
    }

    private boolean suitable(TownsfolkEntity peer) {
        return peer != folk
                && peer.isAlive()
                && !peer.isChild()
                && peer.getVillage() == village()
                && !peer.isJailed()
                && !peer.isUnderArrest()
                && !peer.isSleeping()
                && !peer.getUUID().equals(folk.getSpouse())
                && !folk.isRelatedTo(peer)
                && folk.hasLineOfSight(peer);
    }

    private boolean choosePocket(Village village) {
        var candidates =
                level().getEntitiesOfClass(
                                TownsfolkEntity.class,
                                folk.getBoundingBox().inflate(14, 3, 14),
                                peer ->
                                        peer.getProfession() != Profession.GUARD
                                                && suitable(peer)
                                                && Theft.availableToSteal(village, peer) > 0);
        if (candidates.isEmpty()) return false;
        mark = candidates.get(folk.getRandom().nextInt(candidates.size()));
        intent = Crime.PICKPOCKET;
        return true;
    }

    private boolean chooseAssault() {
        if (folk.getHappiness() > 25 || folk.getRandom().nextFloat() > .06F) return false;
        mark =
                level()
                        .getEntitiesOfClass(
                                TownsfolkEntity.class,
                                folk.getBoundingBox().inflate(16, 3, 16),
                                peer -> suitable(peer) && folk.grudge(peer.getUUID()) > 70)
                        .stream()
                        .max(Comparator.comparingInt(peer -> folk.grudge(peer.getUUID())))
                        .orElse(null);
        if (mark == null) return false;
        intent = Crime.ASSAULT;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return patience > 0
                && eligible()
                && village() != null
                && phase().isSocial()
                && folk.getLastCrimeDay() == Calendar.day(level())
                && (intent == Crime.THEFT
                        ? chest != null && LoadedChunks.contains(level(), chest)
                        : mark != null && mark.isAlive());
    }

    @Override
    public void start() {
        startTrip();
        patience = intent == Crime.THEFT ? 600 : 400;
        folk.think(Thought.UNHAPPY, 200);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (patience-- <= 0 || !eligible()) return;
        Village village = village();
        if (village == null
                || village.justice.busy(folk.getUUID())
                || !village.crimeAllowedToday(Calendar.day(level()))) {
            patience = 0;
            return;
        }
        if (chest != null) {
            if (!NavigationTargets.atInteraction(folk, chest, null, REACH)) {
                if (!continueTrip(() -> approachForTrip(chest, null, REACH, .65))) patience = 0;
                return;
            }
            nav().stop();
            lookAt(chest);
            if (Theft.burgle(level(), village, folk, chest)) {
                consumeIntent();
                playSound(SoundEvents.CHEST_CLOSE, .5F, .9F);
            }
        } else if (mark != null) {
            if (!suitable(mark)) {
                patience = 0;
                return;
            }
            if (folk.distanceToSqr(mark) > REACH * REACH) {
                if (patience % 20 == 19 || nav().isDone()) walkTo(mark.blockPosition(), .76);
                return;
            }
            nav().stop();
            lookAt(mark.blockPosition());
            if (intent == Crime.PICKPOCKET && Theft.pickPocket(level(), village, folk, mark))
                consumeIntent();
            else if (intent == Crime.ASSAULT) assault(village, mark);
        }
        patience = 0;
    }

    private void consumeIntent() {
        var data = folk.getPersistentData();
        data.remove(INTENT_DAY);
        data.remove(WAIT_FOR_DUSK);
    }

    private void assault(Village village, TownsfolkEntity victim) {
        float damage = 5F + folk.getStat(Stat.STRENGTH) * .6F;
        if (!victim.hurt(level().damageSources().mobAttack(folk), damage)) return;
        consumeIntent();
        folk.swing(InteractionHand.MAIN_HAND);
        if (victim.getProfession() == Profession.GUARD) victim.setTarget(folk);
        victim.addGrudge(folk.getUUID(), 60);
        level().sendParticles(
                        ParticleTypes.ANGRY_VILLAGER,
                        folk.getX(),
                        folk.getY() + 2,
                        folk.getZ(),
                        5,
                        .3,
                        .2,
                        .3,
                        0);
        village.justice.reportCrime(
                level(),
                folk,
                victim.isAlive() ? Crime.ASSAULT : Crime.MURDER,
                victim,
                0,
                victim.blockPosition());
    }

    @Override
    public void stop() {
        nav().stop();
        intent = Crime.NONE;
        chest = null;
        mark = null;
        patience = 0;
        retryAt = level().getGameTime() + 4 * THINK_TICKS;
    }
}
