package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.justice.JailCells;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/** Owns warrants, custody, sentences and the personal history used when assessing crime risk. */
public final class ResidentJustice {

    private Crime wantedFor = Crime.NONE;
    private @Nullable UUID victim;
    private int stolenValue;
    private int convictions;
    private long jailUntil = -1L;
    private boolean awaitingJudgement;
    private @Nullable UUID arrestingGuard;
    private final Map<UUID, Integer> grudges = new HashMap<>();
    private long lastCrimeDay = Long.MIN_VALUE;
    private int hardshipDays;

    public Crime getWantedFor() {
        return this.wantedFor;
    }

    public boolean isWanted() {
        return this.wantedFor != Crime.NONE;
    }

    public void setWanted(
            TownsfolkEntity folk, Crime wantedFor, @Nullable UUID victim, int stolenValue) {
        this.wantedFor = wantedFor;
        this.victim = victim;
        this.stolenValue = stolenValue;
        folk.refreshRecord();
    }

    public void clearWanted(TownsfolkEntity folk) {
        this.wantedFor = Crime.NONE;
        this.victim = null;
        this.stolenValue = 0;
        this.arrestingGuard = null;
        folk.refreshRecord();
    }

    public @Nullable UUID getVictim() {
        return this.victim;
    }

    public int getStolenValue() {
        return this.stolenValue;
    }

    public int getConvictions() {
        return this.convictions;
    }

    public void addConviction(TownsfolkEntity folk) {
        this.convictions++;
        folk.refreshRecord();
    }

    public long getJailUntil() {
        return this.jailUntil;
    }

    public boolean isJailed() {
        return this.jailUntil >= 0L;
    }

    public void jail(TownsfolkEntity folk, long jailUntil) {
        this.jailUntil = jailUntil;
        folk.refreshRecord();
    }

    public void release(TownsfolkEntity folk) {
        this.jailUntil = -1L;
        folk.services.escaping = false;
        if (folk.level() instanceof ServerLevel serverLevel)
            JailCells.gate(serverLevel, folk.services.cellDoor, true);
        JailCells.release(folk);
        this.awaitingJudgement = false;
        folk.refreshRecord();
    }

    public boolean isAwaitingJudgement() {
        return this.awaitingJudgement;
    }

    public void setAwaitingJudgement(TownsfolkEntity folk, boolean awaitingJudgement) {
        this.awaitingJudgement = awaitingJudgement;
        folk.refreshRecord();
    }

    public @Nullable UUID getArrestingGuard() {
        return this.arrestingGuard;
    }

    public void setArrestingGuard(@Nullable UUID arrestingGuard) {
        this.arrestingGuard = arrestingGuard;
    }

    public boolean isUnderArrest() {
        return this.arrestingGuard != null;
    }

    public int grudge(UUID id) {
        return this.grudges.getOrDefault(id, 0);
    }

    public void addGrudge(TownsfolkEntity folk, UUID id, int count) {
        int quantity = Math.max(0, Math.min(100, folk.grudge(id) + count));
        if (quantity <= 0) {
            this.grudges.remove(id);
        } else if (this.grudges.size() < 16 || this.grudges.containsKey(id)) {
            this.grudges.put(id, quantity);
        }
    }

    public long getLastCrimeDay() {
        return this.lastCrimeDay;
    }

    public void setLastCrimeDay(long lastCrimeDay) {
        this.lastCrimeDay = lastCrimeDay;
    }

    public int getHardshipDays() {
        return this.hardshipDays;
    }

    public void noteHardship(boolean struggling) {
        this.hardshipDays =
                struggling
                        ? Math.min(20, this.hardshipDays + 1)
                        : Math.max(0, this.hardshipDays - 1);
    }

    /** Write the original flat keys so older worlds retain their data. */
    public void save(CompoundTag tag) {
        tag.putString("WantedFor", this.wantedFor.key());
        tag.putInt("Stolen", this.stolenValue);
        tag.putInt("Convictions", this.convictions);
        tag.putLong("JailUntil", this.jailUntil);
        tag.putBoolean("AwaitingJudgement", this.awaitingJudgement);
        tag.putLong("LastCrimeDay", this.lastCrimeDay);
        tag.putInt("HardshipDays", this.hardshipDays);
        if (this.victim != null) {
            tag.putUUID("Victim", this.victim);
        }

        if (!this.grudges.isEmpty()) {
            ListTag rows = new ListTag();

            for (var entry : this.grudges.entrySet()) {
                CompoundTag currentTag = new CompoundTag();
                currentTag.putUUID("Who", entry.getKey());
                currentTag.putInt("Value", entry.getValue());
                rows.add(currentTag);
            }

            tag.put("Grudges", rows);
        }
    }

    public void load(CompoundTag tag) {
        this.wantedFor = Crime.byKey(tag.getString("WantedFor"));
        this.stolenValue = tag.getInt("Stolen");
        this.convictions = tag.getInt("Convictions");
        this.jailUntil = tag.contains("JailUntil") ? tag.getLong("JailUntil") : -1L;
        this.awaitingJudgement = tag.getBoolean("AwaitingJudgement");
        this.lastCrimeDay =
                tag.contains("LastCrimeDay") ? tag.getLong("LastCrimeDay") : Long.MIN_VALUE;
        this.hardshipDays = tag.getInt("HardshipDays");
        this.victim = tag.hasUUID("Victim") ? tag.getUUID("Victim") : null;
        this.grudges.clear();
        if (tag.contains("Grudges")) {
            ListTag list = tag.getList("Grudges", 10);

            for (int index = 0; index < list.size(); index++) {
                CompoundTag compound = list.getCompound(index);
                if (compound.hasUUID("Who")) {
                    this.grudges.put(compound.getUUID("Who"), compound.getInt("Value"));
                }
            }
        }
    }

    /** Serialized status shown to the player. */
    public String summary(long day) {
        int remaining = jailUntil < 0L ? -1 : (int) Math.max(0L, jailUntil - day);
        return Text.row(
                        convictions,
                        wantedFor == Crime.NONE ? Component.empty() : wantedFor.displayName,
                        remaining,
                        awaitingJudgement ? 1 : 0)
                .toString();
    }
}
