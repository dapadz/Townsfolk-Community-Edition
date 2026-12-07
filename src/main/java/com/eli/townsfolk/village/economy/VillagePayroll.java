package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.DutyGoal;
import com.eli.townsfolk.entity.ai.farming.HusbandryWorkGoal;
import com.eli.townsfolk.entity.ai.guard.GuardPatrolGoal;
import com.eli.townsfolk.entity.ai.guard.GuardPracticeGoal;
import com.eli.townsfolk.entity.ai.health.NurseWorkGoal;
import com.eli.townsfolk.entity.ai.justice.ArrestGoal;
import com.eli.townsfolk.entity.ai.justice.InvestigateGoal;
import com.eli.townsfolk.entity.ai.justice.JailerWorkGoal;
import com.eli.townsfolk.entity.ai.justice.JudgeWorkGoal;
import com.eli.townsfolk.entity.ai.social.DancerWorkGoal;
import com.eli.townsfolk.entity.ai.social.NannyWorkGoal;
import com.eli.townsfolk.entity.ai.venue.BardWorkGoal;
import com.eli.townsfolk.entity.ai.work.FirefighterWorkGoal;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.book.BookAccounts;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.security.VillageWatch;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;

/** Persisted earned liabilities. No currency is created when the treasury is empty. */
public final class VillagePayroll {
    public static final class Account {
        public long earned, paid, debt, pending, lastTick = -1, day = -1;
        public int ticks, remainder, reserved;
    }

    private final Village village;
    private long settledAt = Long.MIN_VALUE;
    private boolean paying;

    public void received(TownsfolkEntity f, int amount) {
        if (amount <= 0) return;
        village.economy.closeWeek((ServerLevel) f.level());
        village.economy.received(f, amount, paying);
        if (!paying) {
            Account account = account(f.getUUID());
            account.earned += amount;
            account.paid += amount;
        }
    }

    /**
     * A bonus has already been paid from a service receipt. It is taxable pay, never unpaid debt.
     */
    void bonus(TownsfolkEntity employee, int amount) {
        var account = account(employee.getUUID());
        account.earned += amount;
        account.paid += amount;
        paying = true;
        try {
            employee.earn(amount);
        } finally {
            paying = false;
        }
    }

    public void remove(UUID id) {
        accounts.remove(id);
    }

    private final Map<UUID, Account> accounts = new LinkedHashMap<>();

    public VillagePayroll(Village village) {
        this.village = village;
    }

    public Account account(UUID id) {
        return accounts.computeIfAbsent(id, k -> new Account());
    }

    public static boolean service(Profession p) {
        return switch (p) {
            case CHURCH_ATTENDANT, GROUNDSKEEPER -> true;
            case BATH_ATTENDANT, GROOM -> true;
            case JUDGE,
                    GUARD_COOK,
                    MAYOR,
                    TRADER,
                    GUARD,
                    TEACHER,
                    NURSE,
                    PHYSICIAN,
                    APOTHECARY,
                    JAILER,
                    FIREFIGHTER,
                    NANNY ->
                    true;
            default -> false;
        };
    }

    public static String source(Profession p) {
        return p == Profession.PENSIONER
                ? "pension"
                : p == Profession.COURIER
                        ? "trade"
                        : service(p)
                                ? "service"
                                : p == Profession.CARRIER || p == Profession.EXPLORER
                                        ? "expedition"
                                        : p.keepsShop() ? "trade" : "production";
    }

    public static int rate(Profession p) {
        return !service(p) ? 0 : TownsfolkConfig.serviceRate(p);
    }

    public int dailyForecast() {
        return village.roster.values().stream()
                .mapToInt(person -> rate(Profession.byKey(person.profession)))
                .sum();
    }

    public static boolean equipped(TownsfolkEntity f, Building b) {
        if (b == null) return false;
        ServerLevel level = (ServerLevel) f.level();
        if (!BuildingScanner.contentsLoaded(level, b)) return false;
        return switch (f.getProfession()) {
            case PHYSICIAN -> ProfessionBuildings.equipped(level, b);
            case NURSE ->
                    ProfessionBuildings.equipped(level, b)
                            && (WorkSupplies.count(
                                                    f.services.supplies,
                                                    s -> TownsfolkEntity.remedyValue(s) >= 18)
                                            > 0
                                    || Shops.chests(level, b).stream()
                                            .anyMatch(
                                                    c ->
                                                            WorkSupplies.count(
                                                                            c,
                                                                            s ->
                                                                                    TownsfolkEntity
                                                                                                    .remedyValue(
                                                                                                            s)
                                                                                            >= 18)
                                                                    > 0));
            case FIREFIGHTER ->
                    b.enclosed
                            && (WorkSupplies.count(
                                                    f.services.supplies,
                                                    s -> s.is(Items.WATER_BUCKET))
                                            > 0
                                    || Shops.chests(level, b).stream()
                                            .anyMatch(
                                                    c ->
                                                            WorkSupplies.count(
                                                                            c,
                                                                            s ->
                                                                                    s.is(
                                                                                            Items
                                                                                                    .WATER_BUCKET))
                                                                    > 0));
            case GUARD, JAILER -> !f.getMainHandItem().isEmpty() || f.hasTool();
            case TEACHER, SCHOLAR -> b.enclosed && !b.workstations.isEmpty();
            case BARD, PRIEST, TAMER -> f.hasTool();
            default ->
                    (!b.type.enclosed || b.enclosed)
                            && (!ProfessionBuildings.hasSupplies(b.type)
                                    || ProfessionBuildings.equipped(level, b));
        };
    }

    public void tick(TownsfolkEntity folk) {
        long now = folk.level().getGameTime();
        Account pending = accounts.get(folk.getUUID());
        if (pending != null && pending.pending > 0) {
            int amount = (int) Math.min(Integer.MAX_VALUE, pending.pending);
            pending.pending -= amount;
            paying = true;
            try {
                folk.earn(amount);
            } finally {
                paying = false;
            }
            VillageSavedData.get((ServerLevel) folk.level()).setDirty();
        }
        if (!service(folk.getProfession())) {
            if (now % 200 == 0 && settledAt != now) {
                settledAt = now;
                if (totalDebt() > 0) settle((ServerLevel) folk.level());
            }
            return;
        }
        Account a = account(folk.getUUID());
        if (now <= a.lastTick) return;
        a.lastTick = now;
        long day = Calendar.day(folk.level());
        if (day > a.day) {
            a.day = day;
            a.ticks = 0;
            a.remainder = 0;
            a.reserved = 0;
        }
        if (day >= a.day
                && service(folk.getProfession())
                && !folk.isChild()
                && !folk.isIll()
                && !folk.isSleeping()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !Events.excusedFromWork(folk)
                && ResidentRoutine.phase(folk) == Schedule.Activity.WORK) {
            var assignment = village.farms.get(folk.getUUID());
            Building b =
                    assignment == null
                            ? ProfessionBuildings.workplace(folk)
                            : village.buildings.get(assignment.building());
            boolean duty = folk.activeGoal(DutyGoal.class) && folk.getWorkState() == WorkState.DUTY;
            boolean defending =
                    folk.getProfession() == Profession.GUARD
                            && !folk.isSworn()
                            && (folk.activeGoal(GuardPracticeGoal.class)
                                    || folk.getTarget() != null
                                            && VillageWatch.threat(folk.getTarget()));
            boolean action =
                    defending
                            || folk.isWorking()
                            || folk.activeGoal(NurseWorkGoal.class)
                            || folk.activeGoal(FirefighterWorkGoal.class)
                            || folk.activeGoal(JudgeWorkGoal.class)
                            || folk.activeGoal(ArrestGoal.class)
                            || folk.activeGoal(InvestigateGoal.class)
                            || folk.activeGoal(JailerWorkGoal.class)
                            || folk.activeGoal(NannyWorkGoal.class)
                            || folk.activeGoal(GuardPatrolGoal.class)
                            || folk.activeGoal(BardWorkGoal.class)
                            || folk.activeGoal(DancerWorkGoal.class)
                            || folk.activeGoal(HusbandryWorkGoal.class);
            int shift = ResidentRoutine.paidShiftTicks(folk, village);
            boolean present =
                    b != null
                            && (b.contains(folk.blockPosition())
                                    || action
                                            && village.isInside(folk.blockPosition())
                                            && (defending
                                                    || !folk.getNavigation().isDone()
                                                    || folk.isWorking()
                                                    || folk.activeGoal(GuardPatrolGoal.class)
                                                    || folk.activeGoal(ArrestGoal.class)
                                                    || folk.activeGoal(InvestigateGoal.class)
                                                    || folk.activeGoal(JudgeWorkGoal.class)));
            if (present
                    && (duty || action)
                    && equipped(folk, b)
                    && folk.getWorkState() != WorkState.BLOCKED
                    && a.ticks < shift) {
                ServerLevel level = (ServerLevel) folk.level();
                int rate = rate(folk.getProfession());
                if (a.ticks == 0 && rate > 0) {
                    if (village.economy.publicCash(level) >= rate) a.reserved = rate;
                    else
                        folk.setWorkStatus(
                                com.eli.townsfolk.text.Text.t("village.economy.unfunded_shift"));
                }
                if (a.reserved > 0) {
                    accrue(a, rate, shift, 20);
                }
            }
        }
        if (now % 200 == 0 && settledAt != now) {
            settledAt = now;
            settle((ServerLevel) folk.level());
        }
        VillageSavedData.get((ServerLevel) folk.level()).setDirty();
    }

    /** Charge only the part of this shift that has not already been handled by the entity. */
    public void absentDuty(ServerLevel level, UUID id, Profession role, long day, int shift) {
        int rate = rate(role);
        if (rate <= 0) return;
        Account a = account(id);
        long now = level.getGameTime();
        if (a.day > day || a.lastTick >= now) return;
        if (a.day != day) {
            a.day = day;
            a.ticks = a.remainder = a.reserved = 0;
        }
        int elapsed = (int) Math.min(100L, now - a.lastTick);
        a.lastTick = now;
        if (a.ticks == 0 && a.reserved == 0 && village.economy.publicCash(level) >= rate)
            a.reserved = rate;
        if (a.reserved <= 0 || a.ticks >= shift) return;
        accrue(a, rate, shift, elapsed);
        VillageSavedData.get(level).setDirty();
    }

    private static void accrue(Account a, int rate, int shift, int elapsed) {
        int ticks = Math.min(elapsed, shift - a.ticks);
        a.ticks += ticks;
        a.remainder += rate * ticks;
        int wage = Math.min(a.reserved, a.remainder / shift);
        a.remainder %= shift;
        a.reserved -= wage;
        a.earned += wage;
        a.debt += wage;
    }

    public int invoice(TownsfolkEntity folk, int amount) {
        if (amount <= 0) return 0;
        Account a = account(folk.getUUID());
        a.earned += amount;
        a.debt += amount;
        VillageSavedData.get((ServerLevel) folk.level()).setDirty();
        long before = a.paid;
        settle((ServerLevel) folk.level());
        return (int) Math.min(amount, a.paid - before);
    }

    public static Map<UUID, Integer> shares(Map<UUID, Long> debts, int budget) {
        Map<UUID, Integer> result = new LinkedHashMap<>();
        long total = debts.values().stream().mapToLong(Long::longValue).sum();
        if (total <= 0 || budget <= 0) return result;
        int available = (int) Math.min(total, budget), used = 0;
        var ids = debts.keySet().stream().sorted().toList();
        for (UUID id : ids) {
            int n = (int) Math.min(debts.get(id), ((double) debts.get(id) * available) / total);
            result.put(id, n);
            used += n;
        }
        for (UUID id : ids) {
            if (used >= available) break;
            if (result.get(id) < debts.get(id)) {
                result.put(id, result.get(id) + 1);
                used++;
            }
        }
        return result;
    }

    public void settle(ServerLevel level) {
        VillageSavedData.get(level).setDirty();
        Map<UUID, Long> debts = new LinkedHashMap<>();
        accounts.forEach(
                (id, a) -> {
                    if (a.debt > 0) debts.put(id, a.debt);
                });
        int available =
                Math.max(0, village.wealth(level) - village.economy.reservedPublic(level, null));
        Map<UUID, Integer> shares = shares(debts, available);
        for (var e : shares.entrySet())
            if (e.getValue() > 0) {
                int paid = village.withdraw(level, e.getValue(), BookAccounts.Flow.WAGES, true);
                Account a = account(e.getKey());
                a.debt -= paid;
                a.paid += paid;
                village.economy.services.wage(level, e.getKey(), paid);
                if (level.getEntity(e.getKey()) instanceof TownsfolkEntity folk) {
                    paying = true;
                    try {
                        folk.earn(paid);
                    } finally {
                        paying = false;
                    }
                } else
                    a.pending +=
                            paid; // Reserve the absent resident's share; do not redistribute it to
                // loaded neighbors.
            }
    }

    public long reservedShifts(long day) {
        return accounts.values().stream()
                .filter(account -> account.day == day)
                .mapToLong(account -> account.reserved)
                .sum();
    }

    public long totalDebt() {
        return accounts.values().stream().mapToLong(a -> a.debt).sum();
    }

    public ListTag save() {
        ListTag out = new ListTag();
        accounts.forEach(
                (id, a) -> {
                    CompoundTag t = new CompoundTag();
                    t.putUUID("id", id);
                    t.putLong("earned", a.earned);
                    t.putLong("paid", a.paid);
                    t.putLong("debt", a.debt);
                    t.putLong("pending", a.pending);
                    t.putLong("lastTick", a.lastTick);
                    t.putLong("day", a.day);
                    t.putInt("ticks", a.ticks);
                    t.putInt("remainder", a.remainder);
                    t.putInt("Reserved", a.reserved);
                    out.add(t);
                });
        return out;
    }

    public void load(ListTag list) {
        accounts.clear();
        for (Tag raw : list) {
            CompoundTag t = (CompoundTag) raw;
            if (!t.hasUUID("id")) continue;
            Account a = account(t.getUUID("id"));
            a.earned = t.getLong("earned");
            a.paid = t.getLong("paid");
            a.debt = Math.max(0, t.getLong("debt"));
            a.pending = Math.max(0, t.getLong("pending"));
            a.lastTick = t.getLong("lastTick");
            a.day = t.getLong("day");
            a.ticks = t.getInt("ticks");
            a.remainder = t.getInt("remainder");
            a.reserved = Math.max(0, t.getInt("Reserved"));
        }
    }
}
