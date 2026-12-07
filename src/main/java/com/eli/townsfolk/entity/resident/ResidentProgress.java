package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.community.VillageEvent;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/** Tracks childhood, apprenticeships, skills and advancement for the lifetime of a resident. */
public final class ResidentProgress {

    private final int[] stats = new int[Stat.values().length];
    private int xp;
    private int level = 1;
    private int kills;
    private @Nullable UUID masterId;
    private @Nullable Profession apprenticeTrade;
    private int apprenticeTicks;
    private long growthClock = -1L;
    private int growth;
    private int studyProgress;

    public int getBaseStat(Stat stat) {
        return this.stats[stat.ordinal()];
    }

    public int getStat(TownsfolkEntity folk, Stat stat) {
        return Math.min(28, this.stats[stat.ordinal()] + folk.blessBonus());
    }

    public void setStat(Stat stat, int count) {
        this.stats[stat.ordinal()] = Stat.clamp(count);
    }

    public int getLevel() {
        return this.level;
    }

    public int getKills() {
        return this.kills;
    }

    public void noteKill(TownsfolkEntity folk, float factor) {
        this.kills++;
        folk.addXp(6 + Math.min(18, Math.round(factor / 4.0F)));
        folk.applyStatsToAttributes();
    }

    public float veterancy(TownsfolkEntity folk) {
        return folk.getProfession() != Profession.GUARD
                ? 1.0F
                : 1.0F + Math.min(0.3F, this.level * 0.02F) + Math.min(0.15F, this.kills * 0.0015F);
    }

    public int getXp() {
        return this.xp;
    }

    public int getGrowth() {
        return this.growth;
    }

    public @Nullable UUID getMasterId() {
        return this.masterId;
    }

    public @Nullable Profession getApprenticeTrade() {
        return this.apprenticeTrade;
    }

    public int getApprenticeTicks() {
        return this.apprenticeTicks;
    }

    public boolean isTimeServed(TownsfolkEntity folk) {
        return this.apprenticeTrade != null
                && this.apprenticeTicks >= TownsfolkEntity.APPRENTICESHIP;
    }

    public void apprenticeTo(UUID masterId, Profession apprenticeTrade) {
        if (apprenticeTrade != this.apprenticeTrade) {
            this.apprenticeTicks = 0;
        }

        this.masterId = masterId;
        this.apprenticeTrade = apprenticeTrade;
    }

    public void learnTrade(int count) {
        if (this.apprenticeTrade != null) {
            this.apprenticeTicks = Math.min(7200, this.apprenticeTicks + Math.max(1, count));
        }
    }

    public void forgetApprenticeship() {
        this.masterId = null;
        this.apprenticeTrade = null;
        this.apprenticeTicks = 0;
    }

    public boolean hasRoomFor(TownsfolkEntity folk, Profession profession) {
        Village town = folk.getVillage();
        if (town == null || profession.workplace == null) return false;
        int workplaces = town.workplaces(profession).size();
        return workplaces > 0 && town.countProfession(profession) <= workplaces;
    }

    public float workSpeed(TownsfolkEntity folk) {
        return (0.7F + folk.getStat(Stat.AGILITY) * 0.03F + this.level * 0.01F)
                * folk.getPersonality().workSpeed;
    }

    public float bonusChance(TownsfolkEntity folk, Stat stat) {
        return Math.min(0.75F, folk.getStat(stat) * 0.03F + this.level * 0.01F);
    }

    /** Grant skill gains for every crossed level, including multi-level awards. */
    public void addXp(TownsfolkEntity folk, int amount) {
        if (amount > 0) {
            Profession profession = folk.getProfession();
            int stat = folk.getStat(Stat.INTELLIGENCE);
            float factor;
            if (this.level < stat) {
                factor = Math.min(4.0F, 1.0F + (stat - this.level) * 0.25F);
            } else {
                factor = Math.max(0.08F, 1.0F / (1.0F + (this.level - stat) * 0.6F));
            }

            this.xp = this.xp + Math.max(1, Math.round(amount * factor));
            int level = this.level;

            while (level < 20 && this.xp >= TownsfolkEntity.xpForLevel(level)) {
                level++;
            }

            if (level > this.level) {
                int levelsGained = level - this.level;
                this.level = level;
                RandomSource random = folk.getRandom();

                for (int index = 0; index < levelsGained; index++) {
                    Stat specialty =
                            random.nextFloat() < 0.6F ? profession.primary : profession.secondary;
                    if (specialty == Stat.INTELLIGENCE) {
                        specialty =
                                profession.primary == Stat.INTELLIGENCE
                                        ? profession.secondary
                                        : profession.primary;
                    }

                    if (specialty != Stat.INTELLIGENCE) {
                        folk.setStat(specialty, folk.getBaseStat(specialty) + 1);
                    }

                    if (random.nextFloat() < 0.25F) {
                        Stat bonus = Stat.values()[random.nextInt(Stat.values().length)];
                        if (bonus != Stat.INTELLIGENCE) {
                            folk.setStat(bonus, folk.getBaseStat(bonus) + 1);
                        }
                    }
                }

                folk.applyStatsToAttributes();
                if (folk.level() instanceof ServerLevel worldLevel) {
                    worldLevel.sendParticles(
                            ParticleTypes.HAPPY_VILLAGER,
                            folk.getX(),
                            folk.getY() + 1.2,
                            folk.getZ(),
                            12,
                            0.4,
                            0.5,
                            0.4,
                            0.02);
                    worldLevel.playSound(
                            (Player) null,
                            folk.blockPosition(),
                            SoundEvents.PLAYER_LEVELUP,
                            SoundSource.NEUTRAL,
                            0.6F,
                            1.2F);
                }

                folk.addHappiness(5);
            }
        }
    }

    public boolean study(TownsfolkEntity folk, int count) {
        int baseStat = folk.getBaseStat(Stat.INTELLIGENCE);
        if (baseStat >= 20) {
            return false;
        }

        this.studyProgress += count;
        int amount = 60 + baseStat * 30;
        if (this.studyProgress >= amount) {
            this.studyProgress -= amount;
            folk.setStat(Stat.INTELLIGENCE, baseStat + 1);
            folk.applyStatsToAttributes();
            if (folk.level() instanceof ServerLevel level) {
                level.sendParticles(
                        ParticleTypes.ENCHANT,
                        folk.getX(),
                        folk.getY() + 1.8,
                        folk.getZ(),
                        14,
                        0.4,
                        0.5,
                        0.4,
                        0.4);
                level.playSound(
                        (Player) null,
                        folk.blockPosition(),
                        SoundEvents.PLAYER_LEVELUP,
                        SoundSource.NEUTRAL,
                        0.4F,
                        1.6F);
            }

            folk.addHappiness(3);
            return true;
        } else {
            return false;
        }
    }

    public int getStudyProgress() {
        return this.studyProgress;
    }

    public int studyCost(TownsfolkEntity folk) {
        return 60 + folk.getBaseStat(Stat.INTELLIGENCE) * 30;
    }

    private void growUp(TownsfolkEntity folk) {
        folk.setChild(false);
        this.growth = 0;
        Profession profession = folk.isTimeServed() ? this.apprenticeTrade : null;
        if (profession != null && !folk.hasRoomFor(profession)) {
            profession = null;
        }

        if (profession != null) {
            folk.setProfession(profession);
            folk.setStat(
                    profession.primary, Math.min(20, folk.getBaseStat(profession.primary) + 2));
            folk.setStat(
                    profession.secondary, Math.min(20, folk.getBaseStat(profession.secondary) + 1));
            if (folk.level() instanceof ServerLevel level) {
                Village village = folk.getVillage();
                if (village != null) {
                    village.record(
                            Calendar.day(folk.level()),
                            VillageEvent.Kind.NOTE,
                            Text.t(
                                    "text.townsfolk.townsfolkentity.s_came_of_age_and_took_up_the_s_s_trade.c2dc0a",
                                    folk.getFullName(),
                                    profession.displayName));
                }
            }
        } else {
            folk.setProfession(Profession.UNEMPLOYED);
        }

        folk.forgetApprenticeship();
        folk.applyStatsToAttributes();
        folk.setHealth(folk.getMaxHealth());
        if (folk.level() instanceof ServerLevel worldLevel) {
            worldLevel.sendParticles(
                    ParticleTypes.HAPPY_VILLAGER,
                    folk.getX(),
                    folk.getY() + 1.0,
                    folk.getZ(),
                    10,
                    0.4,
                    0.5,
                    0.4,
                    0.02);
        }
    }

    public void newborn(TownsfolkEntity folk) {
        this.growth = 0;
        if (folk.level() instanceof ServerLevel serverLevel) {
            var birthClock = VillageClock.get(serverLevel);
            growthClock = birthClock.day() * 24000L + birthClock.progress();
        }
    }

    /** Use calendar time so sleep and unloaded chunks advance childhood consistently. */
    public void advanceGrowth(TownsfolkEntity folk) {
        if (folk.isChild() && folk.level() instanceof ServerLevel server) {
            // The village clock advances across sleep and unloaded chunks, but not /time set.
            var calendar = VillageClock.get(server);
            long now = calendar.day() * 24000L + calendar.progress();
            if (growthClock >= 0 && now > growthClock)
                growth =
                        Math.clamp(
                                growth + (now - growthClock), 0, TownsfolkEntity.CHILD_GROW_TICKS);
            growthClock = now;
            if (growth >= TownsfolkEntity.CHILD_GROW_TICKS) this.growUp(folk);
        }
    }

    /** Write the original flat keys so older worlds retain their data. */
    public void save(TownsfolkEntity folk, CompoundTag tag) {
        tag.putIntArray("Stats", this.stats.clone());
        tag.putInt("Xp", this.xp);
        tag.putInt("Level", this.level);
        tag.putInt("Kills", this.kills);
        if (this.masterId != null) {
            tag.putUUID("Master", this.masterId);
        }

        if (this.apprenticeTrade != null) {
            tag.putString("Learning", this.apprenticeTrade.key());
        }

        tag.putInt("Apprenticed", this.apprenticeTicks);
        tag.putInt("Growth", this.growth);
        if (folk.isChild()) tag.putLong("GrowthClock", growthClock);
        tag.putInt("Study", this.studyProgress);
    }

    public void load(CompoundTag tag) {
        int[] stats = tag.getIntArray("Stats");
        if (stats.length == this.stats.length) {
            System.arraycopy(stats, 0, this.stats, 0, this.stats.length);
        }

        this.xp = tag.getInt("Xp");
        this.kills = tag.getInt("Kills");
        this.masterId = tag.hasUUID("Master") ? tag.getUUID("Master") : null;
        this.apprenticeTrade =
                tag.contains("Learning") ? Profession.byKey(tag.getString("Learning")) : null;
        if (this.apprenticeTrade == Profession.UNEMPLOYED) {
            this.apprenticeTrade = null;
        }

        this.apprenticeTicks = tag.getInt("Apprenticed");
        this.growthClock = tag.contains("GrowthClock") ? tag.getLong("GrowthClock") : -1L;
        this.level = Math.max(1, tag.getInt("Level"));
        this.growth = tag.getInt("Growth");
        this.studyProgress = tag.getInt("Study");
    }
}
