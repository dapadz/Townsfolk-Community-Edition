package com.eli.townsfolk.village.economy;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** One signed contract. The building owns the claim, lender records who issued it. */
public final class ResourceLoan {
    public enum Kind {
        FOOD,
        ROOM,
        CARE,
        WORK,
        MATERIAL
    }

    public static final int CASH_EMERALDS = 3;
    public Kind kind = Kind.MATERIAL;
    public final UUID borrower;
    public final String item;
    public final int unitPrice;
    public final long issuedDay;
    public long dueDay;
    public int balance;
    public boolean sentenced;
    public boolean judged;
    public UUID lender;
    public int fee;
    public long bank;
    public long lastPaymentDay = -1;
    public long pauseDay = Long.MIN_VALUE;
    private int unemploymentDays;
    private int earnings;

    public void received(int netIncome) {
        if (netIncome > 0) earnings = (int) Math.min(balance, (long) earnings + netIncome);
    }

    int earnings() {
        return earnings;
    }

    public ResourceLoan(UUID borrower, String item, int count, int unitPrice, long issuedDay) {
        this.borrower = borrower;
        this.item = item;
        this.unitPrice = Math.max(1, unitPrice);
        this.balance = Math.multiplyExact(Math.max(0, count), this.unitPrice);
        this.issuedDay = issuedDay;
        this.dueDay = issuedDay + 7;
    }

    public static ResourceLoan cash(UUID borrower, UUID banker, long bank, long day) {
        ResourceLoan loan =
                new ResourceLoan(borrower, "minecraft:emerald", CASH_EMERALDS, 100, day);
        loan.kind = Kind.FOOD;
        loan.priceService(banker, bank);
        return loan;
    }

    public boolean isCash() {
        return kind != Kind.MATERIAL;
    }

    public boolean overdue(long day) {
        return balance > 0 && day >= dueDay && day != pauseDay && !sentenced;
    }

    public boolean delinquent(long day) {
        return overdue(day)
                && day >= dueDay + 3
                && (lastPaymentDay < 0 || day >= lastPaymentDay + 3);
    }

    public boolean requiresDetention(long day) {
        return judged && overdue(day);
    }

    /** Extend at most once per observed day, including after reload. */
    public boolean postpone(long day, boolean sick, boolean unemployed) {
        if (day <= issuedDay
                || balance <= 0
                || day <= pauseDay
                || (!sick && (!unemployed || unemploymentDays >= 3))) return false;
        if (!sick) unemploymentDays++;
        judged = false;
        pauseDay = day;
        dueDay++;
        return true;
    }

    public int payMoney(int amount) {
        int paid = Math.min(balance, Math.max(0, amount));
        balance -= paid;
        earnings = Math.max(0, earnings - paid);
        fee = Math.min(fee, balance);
        return paid;
    }

    public int payableItems(int available) {
        return isCash() ? 0 : Math.min(Math.max(0, available), (balance - fee) / unitPrice);
    }

    public void priceService(UUID resident, long building) {
        sign(resident, building, 7, 5);
    }

    void sign(UUID resident, long building, int term, int commission) {
        lender = resident;
        bank = building;
        dueDay = issuedDay + term;
        fee = commission == 0 ? 0 : Math.max(1, balance * commission / 100);
        balance += fee;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Borrower", borrower);
        tag.putString("Item", item);
        tag.putInt("UnitPrice", unitPrice);
        tag.putInt("Balance", balance);
        tag.putLong("Issued", issuedDay);
        tag.putBoolean("Sentenced", sentenced);
        tag.putLong("LastPayment", lastPaymentDay);
        if (lender != null) tag.putUUID("Lender", lender);
        tag.putLong("Bank", bank);
        tag.putInt("Fee", fee);
        if (isCash()) tag.putBoolean("Cash", true);
        tag.putString("Purpose", kind.name());
        tag.putLong("Due", dueDay);
        tag.putLong("Pause", pauseDay);
        tag.putInt("JoblessDays", unemploymentDays);
        tag.putInt("Earnings", earnings);
        tag.putBoolean("Judged", judged);
        return tag;
    }

    public static ResourceLoan load(CompoundTag tag) {
        if (!tag.hasUUID("Borrower")
                || tag.getString("Item").isEmpty()
                || tag.getInt("UnitPrice") < 1) return null;
        ResourceLoan loan =
                new ResourceLoan(
                        tag.getUUID("Borrower"),
                        tag.getString("Item"),
                        0,
                        tag.getInt("UnitPrice"),
                        tag.getLong("Issued"));
        loan.balance = Math.max(0, tag.getInt("Balance"));
        loan.sentenced = tag.getBoolean("Sentenced");
        if (tag.hasUUID("Lender")) loan.lender = tag.getUUID("Lender");
        loan.bank = tag.getLong("Bank");
        loan.kind = tag.getBoolean("Cash") ? Kind.FOOD : Kind.MATERIAL;
        for (Kind kind : Kind.values())
            if (kind.name().equals(tag.getString("Purpose"))) loan.kind = kind;
        loan.fee = Math.clamp(tag.getInt("Fee"), 0, loan.balance);
        loan.lastPaymentDay = tag.contains("LastPayment") ? tag.getLong("LastPayment") : -1;
        if (tag.contains("Due")) loan.dueDay = tag.getLong("Due");
        if (tag.contains("Pause")) loan.pauseDay = tag.getLong("Pause");
        loan.unemploymentDays = Math.clamp(tag.getInt("JoblessDays"), 0, 3);
        loan.judged = tag.getBoolean("Judged");
        loan.earnings = Math.clamp(tag.getInt("Earnings"), 0, loan.balance);
        return loan;
    }
}
