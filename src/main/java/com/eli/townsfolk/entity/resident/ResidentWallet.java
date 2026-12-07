package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import net.minecraft.nbt.CompoundTag;

/** Balances personal earnings, family contributions, alms and outstanding delivery fees. */
public final class ResidentWallet {

    private long brokeSince = -1L;
    private long lastAlmsDay = Long.MIN_VALUE;
    private int purse;
    private int earnedToday;

    public int getPurse() {
        return this.purse;
    }

    public void clearPurse() {
        this.purse = 0;
    }

    public int getEarnedToday() {
        return this.earnedToday;
    }

    public void clearEarnedToday() {
        this.earnedToday = 0;
    }

    /** Share family income before reporting the full wage to payroll. */
    public void earn(TownsfolkEntity folk, int amount) {
        if (amount > 0) {
            Village v = folk.getVillage();
            int shared = v == null ? 0 : v.families.contribute(folk.getUUID(), amount);
            this.purse += amount - shared;
            this.earnedToday += amount;
            if (v != null) {
                var loan = v.resourceLoans.get(folk.getUUID());
                if (loan != null && loan.balance > 0) loan.received(amount - shared);
                v.payroll.received(folk, amount);
            }
        }
    }

    public void credit(int amount) {
        if (amount > 0) {
            this.purse += amount;
        }
    }

    public boolean receivedAlmsToday(TownsfolkEntity folk) {
        return this.lastAlmsDay == Calendar.day(folk.level());
    }

    public boolean needsAlms(TownsfolkEntity folk) {
        return this.purse <= 0
                && this.brokeSince >= 0L
                && folk.isResident()
                && !folk.isChild()
                && (folk.isHungry()
                        || folk.level().getGameTime() - this.brokeSince
                                >= TownsfolkEntity.DESTITUTE_AFTER)
                && this.lastAlmsDay != Calendar.day(folk.level());
    }

    public void receiveAlms(TownsfolkEntity folk, int count) {
        folk.credit(count);
        this.lastAlmsDay = Calendar.day(folk.level());
        this.brokeSince = -1L;
        folk.addHappiness(8);
        folk.clearThought(Thought.BROKE);
    }

    public void trackPoverty(TownsfolkEntity folk) {
        if (this.purse <= 0) {
            if (this.brokeSince < 0L) {
                this.brokeSince = folk.level().getGameTime();
            }
        } else {
            this.brokeSince = -1L;
        }
    }

    public boolean canAfford(TownsfolkEntity folk, int count) {
        return count >= 0 && folk.spendable() >= count;
    }

    /** An outstanding delivery fee remains reserved until the delivery expires. */
    public int spendable(TownsfolkEntity folk) {
        int reserved =
                folk.services.deliveryCarrier != null
                                && folk.services.deliveryUntil >= folk.level().getGameTime()
                        ? folk.services.deliveryFee
                        : 0;
        return Math.max(0, this.purse - reserved);
    }

    public int spend(TownsfolkEntity folk, int amount) {
        if (amount <= 0) {
            return 0;
        }

        int count = Math.min(folk.spendable(), amount);
        if (count <= 0) {
            return 0;
        }

        this.purse -= count;
        return count;
    }

    public boolean inDebt() {
        return this.purse < 0;
    }

    /** Write the original flat keys so older worlds retain their data. */
    public void save(CompoundTag tag) {
        tag.putLong("BrokeSince", this.brokeSince);
        tag.putLong("LastAlms", this.lastAlmsDay);
        tag.putInt("Purse", this.purse);
        tag.putInt("EarnedToday", this.earnedToday);
    }

    public void load(CompoundTag tag) {
        this.brokeSince = tag.contains("BrokeSince") ? tag.getLong("BrokeSince") : -1L;
        this.lastAlmsDay = tag.contains("LastAlms") ? tag.getLong("LastAlms") : Long.MIN_VALUE;
        this.purse = tag.getInt("Purse");
        this.earnedToday = tag.getInt("EarnedToday");
    }

    /** Visitors drop only whole emeralds. Leave fractional currency untouched. */
    public int withdrawEmeralds() {
        int count = Math.max(0, purse) / 100;
        purse -= count * 100;
        return count;
    }
}
