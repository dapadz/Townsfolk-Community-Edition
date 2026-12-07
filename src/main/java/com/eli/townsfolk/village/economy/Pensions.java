package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.book.BookAccounts;
import com.eli.townsfolk.village.community.VillageEvent;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;

/**
 * Daily pension entitlements and treasury arrears. An unloaded payee retains their funded balance.
 */
public final class Pensions {
    private static final class Account {
        long through = -1, due, paid, pending;
        Profession trade;
    }

    private final Map<UUID, Account> accounts = new HashMap<>();

    public static int retirementAge(int lifespan) {
        return lifespan - Math.max(4, lifespan / 5);
    }

    public Profession formerTrade(UUID id) {
        Account account = accounts.get(id);
        return account == null ? Profession.UNEMPLOYED : account.trade;
    }

    public void remove(UUID id) {
        accounts.remove(id);
    }

    public int funded(UUID id, int limit, boolean withdraw) {
        var account = accounts.get(id);
        if (account == null) return 0;
        int available = Math.clamp(account.pending, 0, limit);
        if (withdraw) account.pending -= available;
        return available;
    }

    public long debt() {
        return accounts.values().stream().mapToLong(a -> a.due).sum();
    }

    public long forecast() {
        return (long) accounts.size() * TownsfolkConfig.dailyPension();
    }

    // Pay once for each elapsed village day, ignoring calendar rewinds and repeated scans.
    boolean accrue(UUID id, Profession trade, long day, int rate) {
        Account a =
                accounts.computeIfAbsent(
                        id,
                        key -> {
                            Account created = new Account();
                            created.trade = trade;
                            created.through = day - 1;
                            return created;
                        });
        if (day <= a.through) return false;
        a.due += (day - a.through) * rate;
        a.through = day;
        return true;
    }

    public void tick(ServerLevel level, Village village) {
        long today = Calendar.day(level);
        int age = retirementAge(TownsfolkConfig.lifespanDays());
        int rate = TownsfolkConfig.dailyPension();
        boolean changed = false;
        for (var f : village.residents()) {
            if (!f.isAlive() || !f.isResident() || f.isChild()) continue;
            Profession trade = f.getProfession();
            if (trade != Profession.PENSIONER
                    && TownsfolkConfig.oldAgeEnabled()
                    && f.getAgeDays() >= age) {
                f.setProfession(Profession.PENSIONER);
                village.hiring.cancel(f.getUUID(), level.getGameTime());
                village.noteResident(f);
                village.record(
                        today,
                        VillageEvent.Kind.NOTE,
                        Text.t(
                                "village.life.retirement",
                                f.getFullName(),
                                trade.displayName(f.isFemale())));
                changed |= accrue(f.getUUID(), trade, today, rate);
            }
            if (f.getProfession() == Profession.PENSIONER) f.showTrade(formerTrade(f.getUUID()));
        }
        // Keep processing pensions from the register even when the payee's chunk is unloaded.
        for (var r : village.roster.values()) {
            if (Profession.PENSIONER.key().equals(r.profession))
                changed |= accrue(r.id, Profession.UNEMPLOYED, today, rate);
        }
        if (!accounts.isEmpty()) {
            Map<UUID, Long> debts = new HashMap<>();
            accounts.forEach(
                    (id, a) -> {
                        if (a.due > 0) debts.put(id, a.due);
                    });
            if (!debts.isEmpty()) {
                int budget =
                        Math.clamp(
                                (long) village.wealth(level)
                                        - village.payroll.totalDebt()
                                        - village.payroll.reservedShifts(today)
                                        - village.economy.reservedPublic(level, null),
                                0,
                                Integer.MAX_VALUE);
                for (var entry : VillagePayroll.shares(debts, budget).entrySet()) {
                    int paid =
                            village.withdraw(
                                    level, entry.getValue(), BookAccounts.Flow.PENSION, true);
                    if (paid == 0) continue;
                    Account a = accounts.get(entry.getKey());
                    a.due -= paid;
                    a.paid += paid;
                    a.pending += paid;
                    changed = true;
                }
            }
            for (var entry : accounts.entrySet()) {
                Account a = entry.getValue();
                if (a.pending <= 0
                        || !(level.getEntity(entry.getKey()) instanceof TownsfolkEntity payee)
                        || !payee.isAlive()) continue;
                // This transfer is neither taxable trade income nor a second wage.
                int amount =
                        Math.clamp(
                                Math.min(a.pending, (long) Integer.MAX_VALUE - payee.getPurse()),
                                0,
                                Integer.MAX_VALUE);
                payee.credit(amount);
                a.pending -= amount;
                changed |= amount > 0;
            }
        }
        if (changed) VillageSavedData.get(level).setDirty();
    }

    public void describe(UUID id, JsonObject row) {
        var account = accounts.get(id);
        if (account == null) return;
        row.addProperty("pensionRate", TownsfolkConfig.dailyPension());
        row.addProperty("pensionDebt", account.due);
        row.addProperty("pensionPaid", account.paid);
        row.addProperty("pensionPending", account.pending);
        row.addProperty("formerTrade", account.trade.key());
    }

    public ListTag save() {
        var rows = new ListTag();
        accounts.forEach(
                (id, a) -> {
                    var row = new CompoundTag();
                    row.putUUID("Id", id);
                    row.putString("Trade", a.trade.key());
                    row.putLong("Through", a.through);
                    row.putLong("Due", a.due);
                    row.putLong("Paid", a.paid);
                    row.putLong("Pending", a.pending);
                    rows.add(row);
                });
        return rows;
    }

    public void load(ListTag rows) {
        accounts.clear();
        for (Tag entry : rows) {
            var row = (CompoundTag) entry;
            if (!row.hasUUID("Id")) continue;
            Account a = new Account();
            a.trade = Profession.byKey(row.getString("Trade"));
            a.through = row.getLong("Through");
            a.due = Math.max(0, row.getLong("Due"));
            a.paid = Math.max(0, row.getLong("Paid"));
            a.pending = Math.clamp(row.getLong("Pending"), 0L, a.paid);
            accounts.put(row.getUUID("Id"), a);
        }
    }
}
