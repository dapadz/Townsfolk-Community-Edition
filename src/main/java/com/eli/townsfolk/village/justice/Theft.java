package com.eli.townsfolk.village.justice;

import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.book.BookAccounts;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** Physical theft. Only transferable funds may change hands, once and at the scene. */
public final class Theft {
    private Theft() {}

    public static boolean hasCoins(ServerLevel level, BlockPos pos) {
        var box = StorageAccess.container(level, pos);
        return box != null && WorkSupplies.count(box, Theft::publicCoin) > 0;
    }

    private static boolean publicCoin(ItemStack stack) {
        return stack.is(Items.EMERALD) && ModComponents.isMarked(stack);
    }

    private static boolean allowed(ServerLevel level, Village town, TownsfolkEntity thief) {
        return TownsfolkConfig.crimeEnabled()
                && thief.isAlive()
                && thief.isResident()
                && !thief.isChild()
                && thief.getVillage() == town
                && !thief.isWanted()
                && !thief.isJailed()
                && !thief.isUnderArrest()
                && !thief.isAwaitingJudgement()
                && !town.justice.busy(thief.getUUID())
                && town.crimeAllowedToday(Calendar.day(level));
    }

    public static boolean burgle(
            ServerLevel level, Village town, TownsfolkEntity thief, BlockPos chest) {
        if (!allowed(level, town, thief)
                || !town.publicVaults(level).contains(chest)
                || !NavigationTargets.atInteraction(thief, chest, null, 2.2)) return false;
        var box = StorageAccess.container(level, chest);
        if (box == null) return false;
        int coins = 0;
        for (int slot = 0; slot < box.getContainerSize() && coins < 6; slot++) {
            if (publicCoin(box.getItem(slot))) coins += box.removeItem(slot, 6 - coins).getCount();
        }
        if (coins == 0) return false;
        box.setChanged();
        town.contentsChanged();
        int value = coins * Economy.EMERALD;
        town.economy.book.post(level, BookAccounts.Flow.OUT, value);
        thief.credit(value);
        finish(level, town, thief, null, value, chest);
        return true;
    }

    public static int availableToSteal(Village town, TownsfolkEntity victim) {
        return Math.max(0, town.economy.tradingCash(victim) - VillageEconomy.FOOD_RESERVE);
    }

    public static boolean pickPocket(
            ServerLevel level, Village town, TownsfolkEntity thief, TownsfolkEntity victim) {
        if (!allowed(level, town, thief)
                || thief == victim
                || !victim.isAlive()
                || victim.isChild()
                || victim.isSleeping()
                || victim.isUnderArrest()
                || victim.isJailed()
                || victim.getVillage() != town
                || victim.getProfession() == Profession.GUARD
                || victim.getUUID().equals(thief.getSpouse())
                || thief.isRelatedTo(victim)
                || !thief.hasLineOfSight(victim)
                || thief.distanceToSqr(victim) > 2.2 * 2.2) return false;
        int value =
                victim.spend(
                        Math.min(
                                availableToSteal(town, victim),
                                Math.clamp(victim.getPurse() / 5, 25, 300)));
        if (value <= 0) return false;
        thief.credit(value);
        victim.addHappiness(-10);
        level.sendParticles(
                ParticleTypes.ANGRY_VILLAGER,
                victim.getX(),
                victim.getY() + 2,
                victim.getZ(),
                3,
                .3,
                .2,
                .3,
                0);
        finish(level, town, thief, victim, value, thief.blockPosition());
        return true;
    }

    private static void finish(
            ServerLevel level,
            Village town,
            TownsfolkEntity thief,
            @Nullable TownsfolkEntity victim,
            int value,
            BlockPos scene) {
        int witnesses = 0;
        boolean patrol = false;
        for (var peer :
                level.getEntitiesOfClass(
                        TownsfolkEntity.class, thief.getBoundingBox().inflate(14))) {
            if (peer == thief
                    || !peer.isAlive()
                    || peer.isSleeping()
                    || peer.getVillage() != town
                    || !peer.hasLineOfSight(thief)) continue;
            witnesses++;
            if (ResidentRoutine.guardOnDuty(peer)) patrol = true;
        }
        int skill = thief.getStat(Stat.AGILITY) + thief.getStat(Stat.LUCK);
        int chance = Math.clamp(10 + 12 * witnesses + (patrol ? 45 : 0) - skill, 5, 95);
        Crime crime = victim == null ? Crime.THEFT : Crime.PICKPOCKET;
        if (witnesses > 0 && thief.getRandom().nextInt(100) < chance) {
            if (victim != null) victim.addGrudge(thief.getUUID(), 25);
            town.justice.reportCrime(level, thief, crime, victim, value, scene);
        } else {
            town.justice.unidentified(level, thief, crime, victim, value, scene, witnesses, patrol);
        }
    }
}
