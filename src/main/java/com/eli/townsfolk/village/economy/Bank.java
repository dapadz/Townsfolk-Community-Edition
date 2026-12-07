package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.BankAccounts.Branch;
import com.eli.townsfolk.village.economy.ResourceLoan.Kind;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.hospitality.InnBookings;
import com.eli.townsfolk.village.hospitality.VenueInterior;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Comparator;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import org.jspecify.annotations.Nullable;

/**
 * Coordinates teller visits and loan eligibility. Account balances use hundredths of an emerald.
 */
public final class Bank {
    private Bank() {}

    public record Desk(Building bank, BlockPos lectern, @Nullable Path route) {}

    private record Visit(@Nullable Kind purpose, int amount) {}

    private record Stock(Container chest, int slot, ItemStack goods, int unit) {}

    public enum Result {
        NONE,
        CASH,
        GOODS
    }

    private static boolean eligible(TownsfolkEntity folk) {
        return folk.isAlive()
                && folk.getProfession().isResidentRole()
                && !folk.isChild()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isSleeping()
                && !Hospital.urgent(folk);
    }

    private static boolean owes(Village village, TownsfolkEntity folk) {
        var loan = village.resourceLoans.get(folk.getUUID());
        return loan != null && loan.balance > 0;
    }

    private static @Nullable TownsfolkEntity cashier(Village village, Building bank) {
        for (TownsfolkEntity banker : village.residents()) {
            if (banker.getProfession() == Profession.BANKER
                    && banker.isAlive()
                    && !Hospital.onLeave(banker)
                    && !banker.isSleeping()
                    && !banker.isJailed()
                    && !banker.isUnderArrest()
                    && bank.contains(banker.blockPosition())
                    && ProfessionBuildings.workplace(banker) == bank) return banker;
        }
        return null;
    }

    private static @Nullable Desk find(
            TownsfolkEntity folk, Set<BlockPos> excluded, double reach, Predicate<Building> offer) {
        Village village = folk.getVillage();
        if (village == null || !eligible(folk)) return null;
        ServerLevel level = (ServerLevel) folk.level();
        for (Building bank :
                village.buildingsOf(BuildingType.BANK).stream()
                        .sorted(
                                Comparator.comparingDouble(
                                        b -> b.framePos.distSqr(folk.blockPosition())))
                        .toList()) {
            if (!ProfessionBuildings.equipped(level, bank)) continue;
            var banker = cashier(village, bank);
            if (banker == null || banker == folk) continue;
            BlockPos point =
                    ProfessionBuildings.station(level, bank, state -> state.is(Blocks.LECTERN));
            if (point == null || excluded.contains(point) || !offer.test(bank)) continue;
            if (NavigationTargets.atInteraction(folk, point, bank, reach))
                return new Desk(bank, point, null);
            Path route = NavigationTargets.interactionPath(folk, point, bank, reach);
            if (route != null) return new Desk(bank, point, route);
            if (NavigationTargets.deferred(folk)) return null;
        }
        return null;
    }

    private static @Nullable TownsfolkEntity atDesk(TownsfolkEntity folk, Desk desk, double reach) {
        Village village = folk.getVillage();
        ServerLevel level = (ServerLevel) folk.level();
        Building bank = desk.bank();
        if (village == null
                || !eligible(folk)
                || village.buildings.get(bank.framePos.asLong()) != bank
                || !bank.workstations.contains(desk.lectern())
                || !LoadedChunks.contains(level, desk.lectern())
                || !level.getBlockState(desk.lectern()).is(Blocks.LECTERN)
                || !ProfessionBuildings.equipped(level, bank)
                || !NavigationTargets.atInteraction(folk, desk.lectern(), bank, reach)) return null;
        var banker = cashier(village, bank);
        return banker == folk ? null : banker;
    }

    private static void dirty(ServerLevel level, Village village) {
        village.contentsChanged();
        VillageSavedData.get(level).setDirty();
    }

    /**
     * Positive amounts are the shortfall at a real seller. Negative amounts are voluntary savings.
     */
    private static @Nullable Visit visit(TownsfolkEntity folk, Village village, boolean medical) {
        int free = village.economy.tradingCash(folk);
        if (medical) {
            int need = Hospital.medicalCost(folk) - free;
            return need > 0 ? new Visit(Kind.CARE, need) : null;
        }
        if (Hospital.onLeave(folk)) return null;
        int rent = rent(folk, village);
        if (rent > free) return new Visit(Kind.ROOM, rent - free);
        int reserve = VillageEconomy.FOOD_RESERVE + rent;
        int saved = village.bankAccounts.savings(folk.getUUID());
        if (saved > 0 && free < reserve)
            return new Visit(null, Math.min(saved, reserve + 200 - free));
        var debt = village.resourceLoans.get(folk.getUUID());
        if (saved > 0 && debt != null && debt.balance > 0) {
            int shortfall = debt.balance - Math.max(0, free - reserve);
            long day = Calendar.day(folk.level());
            if (shortfall > 0
                    && day > debt.issuedDay
                    && day != debt.pauseDay
                    && (saved >= shortfall || day >= debt.dueDay))
                return new Visit(null, Math.min(saved, shortfall));
        }
        if (free > reserve + 800 && !owes(village, folk))
            return new Visit(null, -(free - reserve) / 2);
        return null;
    }

    /**
     * Cheapest usable bed tonight, factoring in paid nights, relatives, family funds and parish
     * aid.
     */
    private static int rent(TownsfolkEntity folk, Village village) {
        if (!InnBookings.canLodge(village, folk)) return 0;
        var id = folk.getUUID();
        var level = (ServerLevel) folk.level();
        int lowest = Integer.MAX_VALUE;
        for (var inn : village.buildings.values()) {
            if (!inn.enclosed || !InnBookings.available(inn) || inn.beds.isEmpty()) continue;
            var interior = VenueInterior.floor(level, inn);
            for (var bed : inn.beds) {
                if (village.bedOwners.containsKey(bed.asLong())
                        || village.cellOwners.containsKey(bed)
                        || village.medicalBeds.containsKey(bed)
                        || !interior.contains(bed)
                        || village.guestBeds.containsKey(bed)
                                && !id.equals(village.guestBeds.get(bed))
                        || !HomeBeds.isPresent(level, bed)
                        || HomeBeds.occupiedByAnother(level, folk, bed)
                        || InnBookings.innOf(village, bed) != inn
                        || !village.rentals.admits(folk, inn, bed)) continue;
                int personal =
                        Math.max(
                                0,
                                village.rentals.quote(level, folk, inn, bed)
                                        - village.families.balance(id));
                if (personal > folk.spendable() && village.rentals.canAfford(level, folk, inn, bed))
                    return 0;
                lowest = Math.min(lowest, personal);
            }
        }
        return lowest == Integer.MAX_VALUE ? 0 : lowest;
    }

    public static @Nullable Desk visitDesk(TownsfolkEntity folk, boolean medical, double reach) {
        Village village = folk.getVillage();
        if (village == null || !village.has(BuildingType.BANK) || !eligible(folk)) return null;
        Visit visit = visit(folk, village, medical);
        if (visit == null) return null;
        return find(
                folk,
                Set.of(),
                reach,
                bank -> visit.amount <= 0 || available(folk, village, bank) >= visit.amount);
    }

    public static boolean visitCounter(
            TownsfolkEntity folk, boolean medical, Desk desk, double reach) {
        var banker = atDesk(folk, desk, reach);
        Village village = folk.getVillage();
        if (banker == null || village == null) return false;
        Visit visit = visit(folk, village, medical);
        if (visit == null) return false;
        if (visit.amount > 0)
            return finance(folk, village, banker, desk.bank(), visit.purpose, visit.amount);
        if (village.bankAccounts.deposit(folk, -visit.amount) == 0) return false;
        dirty((ServerLevel) folk.level(), village);
        return true;
    }

    private static int available(TownsfolkEntity folk, Village village, Building bank) {
        Branch b = village.bankAccounts.branch(bank.framePos.asLong());
        int savings = village.bankAccounts.savings(folk.getUUID());
        int credit =
                owes(village, folk)
                        ? 0
                        : Math.min(b.limit * 100, b.reserve((ServerLevel) folk.level(), bank));
        return Math.clamp((long) savings + credit, 0, Integer.MAX_VALUE);
    }

    private static int foodBudget(TownsfolkEntity folk, Village village, Building bank) {
        Branch branch = village.bankAccounts.branch(bank.framePos.asLong());
        int target = Math.min(ResourceLoan.CASH_EMERALDS, branch.limit) * 100;
        return available(folk, village, bank) >= target
                ? target
                : village.bankAccounts.savings(folk.getUUID());
    }

    public static @Nullable Desk desk(
            TownsfolkEntity borrower, Set<BlockPos> excluded, double reach) {
        Village village = borrower.getVillage();
        if (village == null || !borrower.isHungry()) return null;
        return find(
                borrower,
                excluded,
                reach,
                bank ->
                        StorageAccess.needsFoodCredit(
                                borrower, village, foodBudget(borrower, village, bank)));
    }

    public static boolean lendCash(TownsfolkEntity borrower, Desk desk, double reach) {
        Village village = borrower.getVillage();
        var banker = atDesk(borrower, desk, reach);
        if (village == null || banker == null) return false;
        int budget = foodBudget(borrower, village, desk.bank());
        if (!StorageAccess.needsFoodCredit(borrower, village, budget)) return false;
        int saved = Math.min(village.bankAccounts.savings(borrower.getUUID()), budget);
        if (saved > 0 && StorageAccess.needsFoodCredit(borrower, village, saved)) budget = saved;
        return finance(borrower, village, banker, desk.bank(), Kind.FOOD, budget);
    }

    /** Savings are used first. Never debit a customer for a purchase still beyond their means. */
    private static boolean finance(
            TownsfolkEntity folk,
            Village village,
            TownsfolkEntity banker,
            Building bank,
            @Nullable Kind kind,
            int amount) {
        var level = (ServerLevel) folk.level();
        if (amount <= 0
                || amount > available(folk, village, bank)
                || amount > Integer.MAX_VALUE - folk.getPurse()) return false;
        int saved = Math.min(amount, village.bankAccounts.savings(folk.getUUID()));
        int principal = amount - saved;
        Branch branch = village.bankAccounts.branch(bank.framePos.asLong());
        if (principal > 0 && (kind == null || !draw(level, bank, branch, principal))) return false;
        village.bankAccounts.withdraw(folk, saved);
        if (principal > 0) {
            ResourceLoan loan =
                    new ResourceLoan(
                            folk.getUUID(), "minecraft:emerald", principal, 1, Calendar.day(level));
            loan.kind = kind;
            folk.credit(principal);
            issue(village, banker, bank, loan);
            village.record(
                    loan.issuedDay,
                    VillageEvent.Kind.NOTE,
                    Text.t(
                            "village.bank.issued",
                            folk.getFullName(),
                            Text.t(
                                    "village.bank."
                                            + kind.name().toLowerCase(java.util.Locale.ROOT)),
                            Economy.format(loan.balance),
                            loan.dueDay + 1));
        }
        dirty(level, village);
        return true;
    }

    private static void issue(
            Village village, TownsfolkEntity banker, Building bank, ResourceLoan loan) {
        Branch branch = village.bankAccounts.branch(bank.framePos.asLong());
        branch.issued += loan.balance;
        loan.sign(banker.getUUID(), bank.framePos.asLong(), branch.term, branch.commission);
        village.resourceLoans.put(loan.borrower, loan);
    }

    /** Physical coins and their exact fractional change form a single operating reserve. */
    private static boolean draw(ServerLevel level, Building bank, Branch branch, int amount) {
        if (branch.reserve(level, bank) < amount) return false;
        for (Container chest : Shops.chests(level, bank)) {
            for (int i = 0; i < chest.getContainerSize() && branch.change < amount; i++) {
                if (!chest.getItem(i).is(Items.EMERALD)) continue;
                branch.change +=
                        chest.removeItem(i, Math.ceilDiv(amount - branch.change, 100)).getCount()
                                * 100;
                chest.setChanged();
            }
        }
        if (branch.change < amount) return false;
        branch.change -= amount;
        return true;
    }

    private static void returnPrincipal(ServerLevel level, Building bank, Branch branch, int paid) {
        branch.change += paid;
        int coins = Math.min(64, branch.change / 100);
        if (coins == 0) return;
        var rest = Shops.putBack(level, bank, new ItemStack(Items.EMERALD, coins));
        branch.change -= (coins - rest.getCount()) * 100;
    }

    /** Production credit is tied to an actual supply request and an offer a worker can buy. */
    private static int workCost(
            TownsfolkEntity folk, Village village, Predicate<ItemStack> matches, int count) {
        ServerLevel level = (ServerLevel) folk.level();
        int best = Integer.MAX_VALUE;
        for (var source : StorageAccess.purchaseSources(folk, village, false)) {
            Container stock = StorageAccess.container(level, source.chest());
            if (source.seller() == null || stock == null) continue;
            for (int slot = 0; slot < stock.getContainerSize(); slot++) {
                ItemStack stack = stock.getItem(slot);
                if (!VillageEconomy.saleStock(stack)
                        || !matches.test(stack)
                        || stack.is(Items.EMERALD)) continue;
                int available =
                        village.economy.tradeAmount(
                                level,
                                source.seller(),
                                source.chest(),
                                stack,
                                folk.getProfession());
                if (available < 1 || !WorkSupplies.room(folk.inventory, stack.copyWithCount(1)))
                    continue;
                int price = VillageEconomy.price(stack, 1, available);
                if (price <= village.economy.workFunds(folk)) return 0;
                best = Math.min(best, price * Math.min(count, available));
            }
        }
        if (best == Integer.MAX_VALUE) best = village.economy.importCost(level, matches, count);
        return Math.max(0, best - village.economy.tradingCash(folk));
    }

    private static @Nullable Stock stock(
            TownsfolkEntity folk, Building bank, Predicate<ItemStack> matches, int count) {
        Village village = folk.getVillage();
        if (village == null) return null;
        int limit = village.bankAccounts.branch(bank.framePos.asLong()).limit * 100;
        for (Container chest : Shops.chests((ServerLevel) folk.level(), bank)) {
            for (int slot = 0; slot < chest.getContainerSize(); slot++) {
                ItemStack stock = chest.getItem(slot);
                if (stock.isEmpty() || stock.is(Items.EMERALD) || !matches.test(stock)) continue;
                int unit = Economy.costPrice(stock, 1, stock.getCount());
                int amount = Math.min(Math.min(count, stock.getCount()), limit / unit);
                if (amount > 0) return new Stock(chest, slot, stock.copyWithCount(amount), unit);
            }
        }
        return null;
    }

    private static boolean worker(TownsfolkEntity folk, int count) {
        var village = folk.getVillage();
        return village != null
                && count > 0
                && eligible(folk)
                && folk.getProfession().isWorker()
                && !Hospital.onLeave(folk)
                && !WorkSupplies.publicStock(folk)
                && !village.deliveries.inTransit(folk)
                && village.deliveries.order((ServerLevel) folk.level(), folk.getUUID()) == null;
    }

    public static @Nullable Desk workDesk(
            TownsfolkEntity folk, Predicate<ItemStack> matches, int count, double reach) {
        var village = folk.getVillage();
        if (village == null || !village.has(BuildingType.BANK) || !worker(folk, count)) return null;
        int need =
                TavernAccount.workplace(village, folk) == null
                        ? workCost(folk, village, matches, count)
                        : 0;
        return find(
                folk,
                Set.of(),
                reach,
                bank ->
                        need > 0 && available(folk, village, bank) >= need
                                || !owes(village, folk)
                                        && stock(folk, bank, matches, count) != null);
    }

    public static Result supply(
            TownsfolkEntity folk,
            Predicate<ItemStack> matches,
            int count,
            Desk desk,
            double reach) {
        var village = folk.getVillage();
        var banker = atDesk(folk, desk, reach);
        if (village == null || banker == null || !worker(folk, count)) return Result.NONE;
        int need =
                TavernAccount.workplace(village, folk) == null
                        ? workCost(folk, village, matches, count)
                        : 0;
        if (need > 0
                && village.bankAccounts.savings(folk.getUUID()) >= need
                && finance(folk, village, banker, desk.bank(), Kind.WORK, need)) return Result.CASH;
        if (grant(folk, village, banker, desk.bank(), matches, count, false)) return Result.GOODS;
        return need > 0 && finance(folk, village, banker, desk.bank(), Kind.WORK, need)
                ? Result.CASH
                : Result.NONE;
    }

    /** Immediate handover is only valid for a customer already standing at the lectern. */
    public static boolean lend(TownsfolkEntity borrower, Predicate<ItemStack> test, int count) {
        Village village = borrower.getVillage();
        if (village == null || !worker(borrower, count) || owes(village, borrower)) return false;
        for (Building bank : village.buildingsOf(BuildingType.BANK)) {
            var point =
                    ProfessionBuildings.station(
                            (ServerLevel) borrower.level(),
                            bank,
                            state -> state.is(Blocks.LECTERN));
            if (point == null) continue;
            var banker = atDesk(borrower, new Desk(bank, point, null), 2.5);
            if (banker != null && grant(borrower, village, banker, bank, test, count, true))
                return true;
        }
        return false;
    }

    private static boolean grant(
            TownsfolkEntity folk,
            Village village,
            TownsfolkEntity banker,
            Building bank,
            Predicate<ItemStack> matches,
            int count,
            boolean supplies) {
        if (owes(village, folk)) return false;
        var offer = stock(folk, bank, matches, count);
        if (offer == null) return false;
        var level = (ServerLevel) folk.level();
        var goods = offer.goods();
        var destination =
                supplies && !WorkGoals.toolFor(folk.getProfession()).matches(goods)
                        ? folk.services.supplies
                        : folk.inventory;
        if (!WorkSupplies.room(destination, goods)) return false;
        int total = goods.getCount() * offer.unit();
        int personal =
                Math.max(0, village.economy.tradingCash(folk) - protectedCash(village, folk));
        if (personal + (long) village.bankAccounts.savings(folk.getUUID()) >= total) {
            // A worker who can pay for bank stock need not take on a material debt.
            village.bankAccounts.withdraw(folk, total - personal);
            int paid = folk.spend(total);
            returnPrincipal(level, bank, village.bankAccounts.branch(bank.framePos.asLong()), paid);
            village.economy.workingExpense(folk, paid);
        } else {
            var loan =
                    new ResourceLoan(
                            folk.getUUID(),
                            BuiltInRegistries.ITEM.getKey(goods.getItem()).toString(),
                            goods.getCount(),
                            offer.unit(),
                            Calendar.day(level));
            issue(village, banker, bank, loan);
            village.record(
                    loan.issuedDay,
                    VillageEvent.Kind.NOTE,
                    Text.t(
                            "text.townsfolk.services.loan_issued",
                            folk.getFullName(),
                            goods.getCount(),
                            goods.getHoverName()));
        }
        var granted = offer.chest().removeItem(offer.slot(), goods.getCount());
        offer.chest().setChanged();
        Village.insert(destination, granted);
        dirty(level, village);
        return true;
    }

    private static int protectedCash(Village village, TownsfolkEntity borrower) {
        return VillageEconomy.FOOD_RESERVE
                + rent(borrower, village)
                + Hospital.medicalCost(borrower);
    }

    /** A day of hardship extends the actual due date, even while the bank is closed. */
    public static void review(ServerLevel level, Village village) {
        if (village.resourceLoans.isEmpty()) return;
        long day = Calendar.day(level);
        for (var borrower : village.residents()) {
            var loan = village.resourceLoans.get(borrower.getUUID());
            if (loan == null || loan.balance <= 0) continue;
            if (loan.postpone(
                    day,
                    Hospital.onLeave(borrower),
                    borrower.getProfession() == Profession.UNEMPLOYED))
                VillageSavedData.get(level).setDirty();
        }
    }

    static boolean hardship(TownsfolkEntity borrower, ResourceLoan loan, long day) {
        return loan.pauseDay == day || Hospital.onLeave(borrower) || borrower.isJailed();
    }

    public static boolean canRefer(
            Village village, TownsfolkEntity borrower, ResourceLoan loan, long day) {
        if (!loan.delinquent(day)
                || hardship(borrower, loan, day)
                || borrower.isUnderArrest()
                || borrower.isWanted()
                || borrower.getProfession() == Profession.UNEMPLOYED) return false;
        return (long) village.economy.tradingCash(borrower)
                        + village.bankAccounts.savings(borrower.getUUID())
                > protectedCash(village, borrower);
    }

    public static boolean requiresDetention(
            ServerLevel level, Village village, TownsfolkEntity borrower, ResourceLoan loan) {
        long today = Calendar.day(level);
        return loan.requiresDetention(today) && !hardship(borrower, loan, today);
    }

    public static void collect(ServerLevel level, Village village, Building bank) {
        var banker = cashier(village, bank);
        if (banker == null || !ProfessionBuildings.equipped(level, bank)) return;
        long day = Calendar.day(level);
        for (TownsfolkEntity borrower : village.residents()) {
            ResourceLoan loan = village.resourceLoans.get(borrower.getUUID());
            if (loan == null
                    || loan.balance <= 0
                    || day <= loan.issuedDay
                    || loan.lastPaymentDay == day
                    || !borrower.isAlive()) continue;
            if (loan.lender != null && loan.bank != bank.framePos.asLong()) continue;
            if (loan.lender == null) { // Legacy material debts had no owning branch.
                loan.lender = banker.getUUID();
                loan.bank = bank.framePos.asLong();
                VillageSavedData.get(level).setDirty();
            }
            if (loan.postpone(
                    day,
                    Hospital.onLeave(borrower),
                    borrower.getProfession() == Profession.UNEMPLOYED))
                VillageSavedData.get(level).setDirty();
            if (hardship(borrower, loan, day)) continue;
            int before = loan.balance;
            if (!loan.isCash()) returnGoods(level, bank, borrower, loan);
            int free =
                    Math.max(
                            0,
                            village.economy.tradingCash(borrower)
                                    - protectedCash(village, borrower));
            int payment = installment(loan, day, free);
            if (payment > 0) {
                int oldFee = loan.fee;
                int paid = loan.payMoney(borrower.spend(payment));
                int fee = oldFee - loan.fee;
                Branch branch = village.bankAccounts.branch(loan.bank);
                returnPrincipal(level, bank, branch, paid - fee);
                if (fee > 0) {
                    branch.profit(day, fee);
                    banker.earn(fee);
                    if (loan.kind == Kind.MATERIAL || loan.kind == Kind.WORK)
                        village.economy.workingExpense(borrower, fee);
                }
            }
            if (loan.balance < before) {
                loan.lastPaymentDay = day;
                loan.judged = false;
                if (loan.balance == 0)
                    village.record(
                            day,
                            VillageEvent.Kind.NOTE,
                            Text.t("text.townsfolk.services.loan_paid", borrower.getFullName()));
                dirty(level, village);
            } else if (!loan.judged && canRefer(village, borrower, loan, day)) {
                village.justice.reviewDebt(level, borrower, loan);
            }
        }
    }

    static int installment(ResourceLoan loan, long day, int free) {
        if (free >= loan.balance) return loan.balance;
        if (day < loan.dueDay) free = Math.min(free, loan.earnings());
        long days = Math.max(1, loan.dueDay - day + 1);
        return Math.min(Math.max(0, free), (int) Math.ceilDiv(loan.balance, days));
    }

    private static void returnGoods(
            ServerLevel level, Building bank, TownsfolkEntity borrower, ResourceLoan loan) {
        var key = ResourceLocation.tryParse(loan.item);
        if (key == null) return;
        var item = BuiltInRegistries.ITEM.get(key);
        int quantity = loan.payableItems(WorkSupplies.count(borrower.inventory, s -> s.is(item)));
        while (quantity > 0
                && Shops.hasRoom(
                        level,
                        bank,
                        new ItemStack(item, Math.min(quantity, item.getDefaultMaxStackSize())))) {
            ItemStack returned = WorkSupplies.take(borrower.inventory, s -> s.is(item), quantity);
            if (returned.isEmpty()) break;
            int n = returned.getCount();
            ItemStack rest = Shops.putBack(level, bank, returned);
            loan.payMoney((n - rest.getCount()) * loan.unitPrice);
            if (!rest.isEmpty()) {
                Village.insert(borrower.inventory, rest);
                break;
            }
            quantity -= n;
        }
    }
}
