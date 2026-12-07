package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;

/** Personal accounts are redeemable at any village branch. They never finance loans. */
public final class BankAccounts {
    private final Village village;
    private final Map<UUID, Integer> deposits = new LinkedHashMap<>();
    private final Map<Long, Branch> branches = new LinkedHashMap<>();
    private final ArrayDeque<Estate> estates = new ArrayDeque<>();

    private record Estate(long day, String name, int amount, String heir, int heirs) {}

    public BankAccounts(Village village) {
        this.village = village;
    }

    static final class Branch {
        int limit = 10, term = 7, commission = 5;
        int change;
        long issued;
        final Map<Long, Integer> fees = new LinkedHashMap<>();

        void profit(long day, int amount) {
            fees.keySet().removeIf(d -> d <= day - 7);
            if (amount > 0) fees.merge(day, amount, Integer::sum);
        }

        int week(long day) {
            return fees.entrySet().stream()
                    .filter(e -> e.getKey() > day - 7 && e.getKey() <= day)
                    .mapToInt(Map.Entry::getValue)
                    .sum();
        }

        int reserve(ServerLevel level, Building bank) {
            long coins =
                    Shops.chests(level, bank).stream()
                            .mapToLong(store -> store.countItem(Items.EMERALD))
                            .sum();
            return Math.clamp(coins * 100 + change, 0, Integer.MAX_VALUE);
        }
    }

    Branch branch(long address) {
        return branches.computeIfAbsent(address, key -> new Branch());
    }

    public boolean configure(long address, String setting, long value) {
        Building bank = village.buildings.get(address);
        if (bank == null || bank.type != BuildingType.BANK) return false;
        switch (setting) {
            case "bank_limit" -> {
                if (value < 1 || value > 32) return false;
                branch(address).limit = (int) value;
            }
            case "bank_term" -> {
                if (value < 1 || value > 28) return false;
                branch(address).term = (int) value;
            }
            case "bank_fee" -> {
                if (value < 0 || value > 20) return false;
                branch(address).commission = (int) value;
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    public int savings(UUID id) {
        return deposits.getOrDefault(id, 0);
    }

    public int deposit(TownsfolkEntity owner, int amount) {
        UUID id = owner.getUUID();
        int received =
                owner.spend(
                        Math.min(
                                Math.min(Integer.MAX_VALUE - savings(id), amount),
                                village.economy.tradingCash(owner)));
        if (received > 0) deposits.merge(id, received, Integer::sum);
        return received;
    }

    int withdraw(TownsfolkEntity owner, int amount) {
        UUID id = owner.getUUID();
        int paid = Math.min(Math.min(Integer.MAX_VALUE - owner.getPurse(), amount), savings(id));
        if (paid <= 0) return 0;
        if (paid == savings(id)) deposits.remove(id);
        else deposits.put(id, savings(id) - paid);
        owner.credit(paid);
        return paid;
    }

    public int estate(long day, TownsfolkEntity deceased, List<UUID> heirs, int cash) {
        UUID id = deceased.getUUID();
        int total = cash + savings(id);
        deposits.remove(id);
        village.resourceLoans.remove(id);
        if (total > 0) {
            estates.addFirst(
                    new Estate(
                            day,
                            deceased.getFullName(),
                            total,
                            heirs.size() == 1 ? name(heirs.getFirst()) : "",
                            heirs.size()));
            if (estates.size() > 16) estates.removeLast();
        }
        return total;
    }

    private String name(UUID id) {
        var person = village.historyFamily.person(id);
        return person == null ? id.toString().substring(0, 8) : person.name;
    }

    public void describe(ServerLevel level, Building bank, JsonObject out) {
        long today = Calendar.day(level);
        long address = bank.framePos.asLong();
        Branch branch = branch(address);
        out.addProperty("bankLimit", branch.limit);
        out.addProperty("bankTerm", branch.term);
        out.addProperty("bankFee", branch.commission);
        out.addProperty("bankIssued", branch.issued);
        out.addProperty("bankWeek", branch.week(today));
        if (BuildingScanner.contentsLoaded(level, bank))
            out.addProperty("bankReserve", branch.reserve(level, bank));
        out.addProperty(
                "bankSaved", deposits.values().stream().mapToLong(Integer::longValue).sum());
        JsonArray savers = new JsonArray(), debts = new JsonArray(), transfers = new JsonArray();
        deposits.forEach(
                (id, amount) -> {
                    var row = new JsonObject();
                    row.addProperty("name", name(id));
                    row.addProperty("amount", amount);
                    savers.add(row);
                });
        int late = 0;
        for (ResourceLoan loan : village.resourceLoans.values()) {
            if (loan.balance <= 0 || loan.bank != address) continue;
            var row = new JsonObject();
            row.addProperty("name", name(loan.borrower));
            row.addProperty("amount", loan.balance);
            row.addProperty("due", loan.dueDay);
            row.addProperty("purpose", loan.kind.name().toLowerCase(java.util.Locale.ROOT));
            row.addProperty("paused", loan.pauseDay == today);
            row.addProperty("late", loan.overdue(today));
            if (loan.overdue(today)) late++;
            debts.add(row);
        }
        for (Estate entry : estates) {
            var row = new JsonObject();
            row.addProperty("day", entry.day);
            row.addProperty("name", entry.name);
            row.addProperty("amount", entry.amount);
            row.addProperty("heir", entry.heir);
            row.addProperty("count", entry.heirs);
            transfers.add(row);
        }
        out.addProperty("bankLate", late);
        out.addProperty("bankAccounts", savers.size());
        out.addProperty("bankActive", debts.size());
        out.add("bankSavers", savers);
        out.add("bankDebts", debts);
        out.add("bankTransfers", transfers);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        ListTag accounts = new ListTag(), offices = new ListTag(), transfers = new ListTag();
        deposits.forEach(
                (id, amount) -> {
                    CompoundTag row = new CompoundTag();
                    row.putUUID("Id", id);
                    row.putInt("Amount", amount);
                    accounts.add(row);
                });
        branches.forEach(
                (address, branch) -> {
                    CompoundTag row = new CompoundTag();
                    row.putLong("Address", address);
                    row.putInt("Limit", branch.limit);
                    row.putInt("Term", branch.term);
                    row.putInt("Fee", branch.commission);
                    row.putInt("Change", branch.change);
                    row.putLong("Issued", branch.issued);
                    ListTag profits = new ListTag();
                    branch.fees.forEach(
                            (day, amount) -> {
                                CompoundTag fee = new CompoundTag();
                                fee.putLong("Day", day);
                                fee.putInt("Amount", amount);
                                profits.add(fee);
                            });
                    row.put("Profits", profits);
                    offices.add(row);
                });
        for (Estate entry : estates) {
            CompoundTag row = new CompoundTag();
            row.putLong("Day", entry.day);
            row.putString("Name", entry.name);
            row.putInt("Amount", entry.amount);
            row.putString("Heir", entry.heir);
            row.putInt("Count", entry.heirs);
            transfers.add(row);
        }
        tag.put("Accounts", accounts);
        tag.put("Branches", offices);
        tag.put("Estates", transfers);
        return tag;
    }

    public void load(CompoundTag tag) {
        deposits.clear();
        branches.clear();
        estates.clear();
        for (var raw : tag.getList("Accounts", 10)) {
            CompoundTag row = (CompoundTag) raw;
            if (row.hasUUID("Id") && row.getInt("Amount") > 0)
                deposits.put(row.getUUID("Id"), row.getInt("Amount"));
        }
        for (var raw : tag.getList("Branches", 10)) {
            CompoundTag row = (CompoundTag) raw;
            Branch b = branch(row.getLong("Address"));
            b.limit = Math.clamp(row.getInt("Limit"), 1, 32);
            b.term = Math.clamp(row.getInt("Term"), 1, 28);
            b.commission = Math.clamp(row.getInt("Fee"), 0, 20);
            b.change = Math.max(0, row.getInt("Change"));
            b.issued = Math.max(0, row.getLong("Issued"));
            for (var rawFee : row.getList("Profits", 10)) {
                CompoundTag fee = (CompoundTag) rawFee;
                b.fees.put(fee.getLong("Day"), fee.getInt("Amount"));
            }
        }
        for (var raw : tag.getList("Estates", 10)) {
            CompoundTag row = (CompoundTag) raw;
            estates.addLast(
                    new Estate(
                            row.getLong("Day"),
                            row.getString("Name"),
                            row.getInt("Amount"),
                            row.getString("Heir"),
                            row.getInt("Count")));
            if (estates.size() == 16) break;
        }
    }
}
