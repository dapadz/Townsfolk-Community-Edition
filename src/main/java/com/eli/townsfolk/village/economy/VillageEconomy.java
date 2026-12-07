package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.book.BookAccounts;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.CivicPolicy.Setting;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** Accounts and settlement for sales of actual stock. All amounts are hundredths of an emerald. */
public final class VillageEconomy {
    public enum Purpose {
        WORK,
        PERSONAL,
        MEAL,
        PUBLIC,
        EXPORT,
        IMPORT,
        DELIVERY
    }

    public static final int FOOD_RESERVE = 120;
    private static final int JOURNAL_LIMIT = 48;

    private record Hold(int amount, long expires) {}

    private final Map<UUID, Hold> publicHolds = new HashMap<>();
    private final VillageOrders reservations;
    private final WorkshopTrade workshops;
    private final MealPurchases meals;
    private final ImportOffice imports;
    private final Set<UUID> starterRecipients = new HashSet<>();
    private int starterFund = 2400;
    private final Village village;
    public final CivicPolicy policy = new CivicPolicy();
    public final MunicipalServices services;
    final ExportOffice exports;
    public final BookAccounts book = new BookAccounts();
    private final Map<UUID, Account> accounts = new HashMap<>();
    private final Deque<Sale> sales = new ArrayDeque<>();
    private long fiscalWeek = Long.MIN_VALUE;
    private int taxesCollected;

    public static final class Account {
        public long sales, wages, supplies, taxDue, taxPaid;
        private long periodRevenue, periodWages, deductibleCosts;
        private long lastTaxResponse = Long.MIN_VALUE;

        /** Business costs can be carried forward but never offset wages. */
        long assessedTax(int rate) {
            long salesMargin =
                    Math.max(0, periodRevenue * WorkSupplies.COST_SCALE - deductibleCosts);
            return (periodWages * WorkSupplies.COST_SCALE + salesMargin)
                    * rate
                    / (100L * WorkSupplies.COST_SCALE);
        }
    }

    public record Sale(
            long day,
            String buyer,
            String seller,
            String item,
            int count,
            int amount,
            Purpose purpose) {}

    public record Quote(
            BlockPos chest,
            Building seller,
            ItemStack product,
            int quantity,
            int unitPrice,
            long expires,
            Purpose purpose) {}

    public VillageEconomy(Village village) {
        this.village = village;
        services = new MunicipalServices(village);
        exports = new ExportOffice(village, this);
        imports = new ImportOffice(village, this);
        workshops = new WorkshopTrade(village, this);
        reservations = new VillageOrders(village, this);
        meals = new MealPurchases(village, this, reservations, imports);
    }

    public Account account(UUID id) {
        return accounts.computeIfAbsent(id, key -> new Account());
    }

    public Iterable<Sale> recentSales() {
        return sales;
    }

    public int taxesCollected() {
        return taxesCollected;
    }

    public void received(TownsfolkEntity resident, int amount, boolean wages) {
        received(resident.getUUID(), amount, wages);
    }

    public void received(UUID id, int amount, boolean wages) {
        Account account = account(id);
        if (wages) {
            account.wages += amount;
            account.periodWages += amount;
        } else {
            account.sales += amount;
            account.periodRevenue += amount;
        }
    }

    public void workingExpense(TownsfolkEntity resident, int amount) {
        Account account = account(resident.getUUID());
        account.supplies += amount;
        account.deductibleCosts += (long) amount * WorkSupplies.COST_SCALE;
    }

    ItemStack purchaseBasis(ItemStack product, int amount) {
        return WorkSupplies.withCost(product, (long) amount * WorkSupplies.COST_SCALE);
    }

    public void useForWork(TownsfolkEntity owner, ItemStack stack) {
        long cost = WorkSupplies.cost(stack);
        if (cost <= 0) return;
        account(owner.getUUID()).deductibleCosts += cost;
        WorkSupplies.withCost(stack, 0);
        if (owner.level() instanceof ServerLevel level) VillageSavedData.get(level).setDirty();
    }

    ItemStack acquired(TownsfolkEntity buyer, ItemStack product, int amount) {
        account(buyer.getUUID()).supplies += amount;
        return purchaseBasis(product, amount);
    }

    private void payVendors(List<TownsfolkEntity> keepers, ItemStack goods, int amount) {
        if (keepers.isEmpty()) return;
        var seller = keepers.getFirst();
        var venue = TavernAccount.workplace(village, seller);
        if (venue != null && seller.level() instanceof ServerLevel level) {
            var owner = venue.tavern.owner(level, village, venue);
            if (owner != null) {
                venue.tavern.merchandise(level, village, owner, goods.copy(), amount);
                return;
            }
        }
        long cost = WorkSupplies.cost(goods);
        for (int i = 0; i < keepers.size(); i++) {
            account(keepers.get(i).getUUID()).deductibleCosts +=
                    cost / keepers.size() + (i < cost % keepers.size() ? 1 : 0);
        }
        Shops.distribute(keepers, amount);
    }

    public void playerPurchase(
            ServerLevel level, TownsfolkEntity seller, String buyer, ItemStack goods, int amount) {
        closeWeek(level);
        payVendors(List.of(seller), goods, amount);
        record(level, buyer, seller.getFolkName(), goods, amount, Purpose.PERSONAL);
    }

    public void parishPurchase(
            ServerLevel level, List<TownsfolkEntity> keepers, ItemStack goods, int amount) {
        closeWeek(level);
        payVendors(keepers, goods, amount);
        record(level, village.name, keepers.getFirst().getFolkName(), goods, amount, Purpose.MEAL);
    }

    public void remove(UUID id) {
        accounts.remove(id);
        publicHolds.remove(id);
        reservations.remove(id);
    }

    public static int taxPercent(int setting) {
        return setting <= 0 ? 0 : 5 + 5 * Math.min(setting, 5);
    }

    public void closeWeek(ServerLevel level) {
        long week = Math.floorDiv(Calendar.day(level), 7);
        if (week <= fiscalWeek) return;
        if (fiscalWeek != Long.MIN_VALUE) {
            int rate = taxPercent(village.taxRate);
            for (Account account : accounts.values()) {
                long revenue = account.periodRevenue * WorkSupplies.COST_SCALE;
                long costs = Math.min(account.deductibleCosts, revenue);
                account.taxDue += account.assessedTax(rate);
                account.deductibleCosts -= costs;
                account.periodWages = 0;
                account.periodRevenue = 0;
            }
        }
        fiscalWeek = week;
        VillageSavedData.get(level).setDirty();
    }

    public void collectTaxes(ServerLevel level) {
        book.observe(level);
        closeWeek(level);
        for (TownsfolkEntity resident : village.residents()) {
            Account account = accounts.get(resident.getUUID());
            if (resident.isChild() || account == null || account.taxDue <= 0) continue;
            // A courier fee or a confirmed purchase is not available for collection.
            int available = Math.max(0, tradingCash(resident) - FOOD_RESERVE);
            int payment = resident.spend((int) Math.min(account.taxDue, available));
            if (payment <= 0) continue;
            if (account.lastTaxResponse < fiscalWeek) {
                int rate = taxPercent(village.taxRate);
                if (rate > 20) resident.addHappiness(-(rate - 20) / 5);
                account.lastTaxResponse = fiscalWeek;
            }
            account.taxDue -= payment;
            account.taxPaid += payment;
            taxesCollected += payment;
            village.earn(level, payment, BookAccounts.Flow.TAX);
            VillageSavedData.get(level).setDirty();
        }
    }

    public static int cash(TownsfolkEntity resident) {
        return Math.max(0, resident.getPurse());
    }

    public static int price(ItemStack stack, int quantity, int stock) {
        int base = Economy.worth(stack);
        if (stack.isDamageableItem()) {
            base =
                    Math.max(
                            1,
                            base
                                    * (stack.getMaxDamage() - stack.getDamageValue())
                                    / stack.getMaxDamage());
        }
        int percent =
                stock <= 4 ? 125 : stock <= 12 ? 110 : stock <= 32 ? 100 : stock <= 64 ? 90 : 75;
        return Math.max(1, (base * percent + 50) / 100) * quantity;
    }

    public static boolean saleStock(ItemStack stack) {
        return !stack.isEmpty()
                && !stack.is(Items.EMERALD)
                && ModComponents.isMarked(stack)
                && !HouseholdStorage.forRestock(stack);
    }

    public static boolean meal(ItemStack stack) {
        return TradeTables.isEdible(stack)
                && !TradeTables.isRawCookable(stack)
                && !stack.is(Items.POISONOUS_POTATO)
                && !stack.is(Items.ROTTEN_FLESH)
                && !stack.is(Items.SPIDER_EYE);
    }

    public int reservedPublic(ServerLevel level, @Nullable UUID except) {
        publicHolds.values().removeIf(hold -> hold.expires() <= level.getGameTime());
        long orders =
                publicHolds.entrySet().stream()
                        .filter(entry -> !entry.getKey().equals(except))
                        .mapToLong(entry -> entry.getValue().amount())
                        .sum();
        return Math.clamp(orders + village.defense.reserved(), 0, Integer.MAX_VALUE);
    }

    public int publicCash(ServerLevel level) {
        return publicCash(level, null);
    }

    public int publicCash(ServerLevel level, @Nullable UUID except) {
        return (int)
                Math.max(
                        0,
                        village.wealth(level)
                                - village.payroll.totalDebt()
                                - village.pensions.debt()
                                - village.payroll.reservedShifts(Calendar.day(level))
                                - reservedPublic(level, except));
    }

    /**
     * Ring-fence future wages and pensions from optional orders. Today's commitments are held
     * separately.
     */
    public long safetyReserve() {
        return (village.payroll.dailyForecast() + village.pensions.forecast())
                * policy.get(Setting.RESERVE);
    }

    public int discretionaryCash(ServerLevel level) {
        return Math.clamp(publicCash(level) - safetyReserve(), 0, Integer.MAX_VALUE);
    }

    public BudgetForecast forecast(ServerLevel level) {
        return book.forecast(
                VillageClock.get(level),
                publicCash(level),
                village.payroll.dailyForecast() + village.pensions.forecast());
    }

    /**
     * Publish estimates separately from booked transactions so they cannot inflate this week's
     * receipts.
     */
    public void describeBudget(ServerLevel level, com.google.gson.JsonObject out) {
        var estimate = forecast(level);
        out.addProperty("weeklyNet", estimate.weeklyNet());
        out.addProperty("monthlyNet", estimate.monthlyNet());
        out.addProperty("runwayDays", estimate.runwayDays());
        out.addProperty("observedDays", estimate.observedDays());
        out.addProperty("defenseReserved", village.defense.reserved());
        out.addProperty("safetyReserve", safetyReserve());
        out.addProperty("discretionaryCash", discretionaryCash(level));
        int rate = taxPercent(village.taxRate);
        long today = Calendar.day(level);
        out.addProperty("taxInDays", 7 - Math.floorMod(today, 7));
        out.addProperty(
                "taxAccrued", accounts.values().stream().mapToLong(a -> a.assessedTax(rate)).sum());
        out.addProperty("taxArrears", accounts.values().stream().mapToLong(a -> a.taxDue).sum());
        var settings = new com.google.gson.JsonObject();
        for (Setting setting : Setting.values())
            settings.addProperty(setting.key(), policy.get(setting));
        out.add("tariffs", settings);
        services.describe(today, out);
        exports.describe(today, out);
    }

    /**
     * Settle only a complete handover from a living vendor after the order releases its own hold.
     */
    public boolean payDefense(ServerLevel level, TownsfolkEntity vendor, int amount) {
        if (amount <= 0
                || !vendor.isAlive()
                || vendor.level() != level
                || vendor.getVillage() != village
                || amount > discretionaryCash(level)
                || vendor.getPurse() > Integer.MAX_VALUE - amount) return false;
        if (village.withdraw(level, amount, BookAccounts.Flow.DEFENSE, false) != amount)
            return false;
        vendor.earn(amount);
        VillageSavedData.get(level).setDirty();
        return true;
    }

    public boolean holdPublic(ServerLevel level, UUID recipient, int amount, long expires) {
        if (amount <= 0 || amount > publicCash(level, recipient)) return false;
        publicHolds.put(recipient, new Hold(amount, expires));
        VillageSavedData.get(level).setDirty();
        return true;
    }

    public void releasePublic(UUID recipient) {
        publicHolds.remove(recipient);
    }

    public boolean payPublicDelivery(
            ServerLevel level, TownsfolkEntity seller, ItemStack goods, int amount) {
        Hold hold = publicHolds.get(seller.getUUID());
        if (hold == null
                || hold.expires() <= level.getGameTime()
                || hold.amount() < amount
                || publicCash(level, seller.getUUID()) < amount) return false;
        int paid = village.withdraw(level, amount, BookAccounts.Flow.ORDER, false);
        if (paid != amount) return false;
        if (seller.services.publicDestination != null)
            services.supplies(level, seller.services.publicDestination, paid);
        releasePublic(seller.getUUID());
        closeWeek(level);
        payVendors(List.of(seller), goods, paid);
        record(level, village.name, seller.getFolkName(), goods, paid, Purpose.PUBLIC);
        return true;
    }

    public int unreserved(ServerLevel level, BlockPos chest, ItemStack stack) {
        return reservations.unreserved(level, chest, stack);
    }

    /**
     * Quoted goods and planting stock are separate. A farmer may still draw planting stock locally.
     */
    public int forSale(ServerLevel level, Building seller, BlockPos chest, ItemStack stack) {
        if (village.defense.heldForAssembly(seller, stack)) return 0;
        int free = unreserved(level, chest, stack);
        if (free == 0 || seller == null || seller.type != BuildingType.FARM) return free;
        AgriculturalFields.planning(level, village, seller);
        int reserve = AgriculturalFields.reserve(seller, stack);
        if (reserve == 0) return free;
        int marked = Shops.count(level, seller, s -> s.is(stack.getItem()) && saleStock(s));
        return Math.min(
                free, Math.max(0, marked - reserved(level, seller, stack.getItem()) - reserve));
    }

    public int reserved(ServerLevel level, Building seller, Item item) {
        return reservations.reserved(level, seller, item);
    }

    /** Return a snapshot of live orders after discarding expired reservations. */
    public Map<UUID, Quote> orders(ServerLevel level) {
        return reservations.orders(level);
    }

    public int tradeAmount(
            ServerLevel level, Building seller, BlockPos chest, ItemStack stack, Profession buyer) {
        int amount = forSale(level, seller, chest, stack);
        if ((buyer == Profession.CARRIER || buyer == Profession.MERCHANT)
                && AgriculturalDemand.agricultural(stack))
            return Math.max(0, amount - AgriculturalDemand.exportFloor(village, stack));
        return amount;
    }

    public int tradingCash(TownsfolkEntity payer) {
        int committed = reservations.committed(payer);
        return Math.max(0, payer.spendable() - committed);
    }

    /** A venue's register backs work purchases only, never its keeper's private spending. */
    public int workFunds(TownsfolkEntity buyer) {
        var venue = TavernAccount.workplace(village, buyer);
        return venue == null ? buyer.spendable() : venue.tavern.available(buyer);
    }

    int workBudget(TownsfolkEntity buyer) {
        var venue = TavernAccount.workplace(village, buyer);
        if (venue == null) return tradingCash(buyer);
        int committed = reservations.committed(buyer);
        return Math.max(0, venue.tavern.available(buyer) - committed);
    }

    int payForWork(TownsfolkEntity buyer, int amount) {
        var venue = TavernAccount.workplace(village, buyer);
        return venue == null ? buyer.spend(amount) : venue.tavern.purchase(buyer, amount);
    }

    boolean canBuyAnimal(TownsfolkEntity buyer, int price) {
        return buyer.getVillage() == village && price > 0 && tradingCash(buyer) >= price;
    }

    /** Synchronous handover. Neither a blocked delivery nor a cancelled kill can pay a seller. */
    boolean animalTrade(
            TownsfolkEntity buyer,
            TownsfolkEntity seller,
            net.minecraft.world.entity.EntityType<?> type,
            int price,
            java.util.function.BooleanSupplier delivery) {
        if (!(buyer.level() instanceof ServerLevel level)
                || !buyer.isAlive()
                || !seller.isAlive()
                || buyer == seller
                || seller.level() != level
                || !canBuyAnimal(buyer, price)) return false;
        var icon = net.minecraft.world.item.SpawnEggItem.byId(type);
        if (icon == null) return false;
        int paid = buyer.spend(price);
        if (paid != price || !delivery.getAsBoolean()) {
            buyer.credit(paid);
            return false;
        }
        closeWeek(level);
        workingExpense(buyer, paid);
        seller.earn(paid);
        // The egg is only an icon in the journal. No item is minted or consumed.
        record(
                level,
                buyer.getFolkName(),
                seller.getFolkName(),
                new ItemStack(icon),
                paid,
                Purpose.WORK);
        return true;
    }

    /** Reserve workshop supplies while the buyer or a carrier travels to the seller. */
    public @Nullable Quote quote(
            TownsfolkEntity buyer,
            BlockPos chest,
            Building seller,
            Predicate<ItemStack> item,
            int requested,
            Container destination) {
        return reservations.quote(buyer, chest, seller, item, requested, destination);
    }

    public int queuePlace(ServerLevel level, UUID buyer, Quote order) {
        return reservations.queuePlace(level, buyer, order);
    }

    public boolean active(ServerLevel level, UUID buyer, Quote quote) {
        return reservations.active(level, buyer, quote);
    }

    public ItemStack collectForDelivery(TownsfolkEntity buyer, Quote quote) {
        return reservations.collectForDelivery(buyer, quote);
    }

    public void payCarrier(
            ServerLevel level,
            TownsfolkEntity buyer,
            TownsfolkEntity carrier,
            ItemStack goods,
            int fee) {
        int paid = payForWork(buyer, Math.min(fee, workBudget(buyer)));
        if (paid <= 0) return;
        workingExpense(buyer, paid);
        carrier.earn(paid);
        record(level, buyer.getFolkName(), carrier.getFolkName(), goods, paid, Purpose.DELIVERY);
    }

    public void cancel(UUID buyer, Quote quote) {
        reservations.cancel(buyer, quote);
    }

    /** Recheck a work order at the counter before transferring stock and settling payment. */
    public ItemStack complete(TownsfolkEntity buyer, Quote quote, double reach) {
        return reservations.complete(buyer, quote, reach);
    }

    public ItemStack sellToMerchant(
            TownsfolkEntity merchant, BlockPos chest, Building seller, double reach) {
        ServerLevel level = (ServerLevel) merchant.level();
        if (merchant.getProfession() != com.eli.townsfolk.entity.Profession.MERCHANT
                || !village.id.equals(merchant.getVisitVillageId())
                || !NavigationTargets.atInteraction(merchant, chest, null, reach))
            return ItemStack.EMPTY;
        return checkout(
                level,
                merchant,
                chest,
                seller,
                VillageEconomy::exportable,
                8,
                Purpose.EXPORT,
                merchant.inventory,
                0);
    }

    public static boolean exportable(ItemStack stack) {
        return saleStock(stack)
                && !FarmGoods.seed(stack)
                && !meal(stack)
                && !stack.isDamageableItem();
    }

    boolean sourceValid(Building seller, BlockPos chest, TownsfolkEntity buyer) {
        return village.buildings.get(seller.framePos.asLong()) == seller
                && !seller.shopBusy
                && Shops.isShopType(seller.type)
                && seller.containers.contains(chest)
                && !Shops.isKeeperOf(village, seller, buyer);
    }

    boolean tradeOpen(ServerLevel level) {
        return imports.tradeOpen(level);
    }

    int importCost(ServerLevel level, Predicate<ItemStack> matches, int count) {
        return imports.importCost(level, matches, count);
    }

    public @Nullable BlockPos importPoint(
            ServerLevel level, TownsfolkEntity buyer, Predicate<ItemStack> matches) {
        return imports.importPoint(level, buyer, matches);
    }

    public ItemStack importGoods(
            ServerLevel level,
            TownsfolkEntity buyer,
            BlockPos point,
            Predicate<ItemStack> matches,
            int requested,
            double reach) {
        return imports.importGoods(level, buyer, point, matches, requested, reach);
    }

    /** Fund eligible first-time shopkeepers within the town’s limited startup allowance. */
    public void starterAdvances(ServerLevel level) {
        if (starterFund < 300 || !tradeOpen(level)) return;
        for (TownsfolkEntity resident : village.residents()) {
            Profession role = resident.getProfession();
            UUID id = resident.getUUID();
            if (resident.isChild()
                    || !role.keepsShop()
                    || role == Profession.CARRIER
                    || role == Profession.SHOPKEEPER
                    || role == Profession.TAVERN_KEEPER
                    || resident.isJailed()
                    || resident.isUnderArrest()
                    || resident.inDebt()
                    || cash(resident) >= 300
                    || starterRecipients.contains(id)) continue;
            ResourceLoan loan = village.resourceLoans.get(id);
            Account account = accounts.get(id);
            if (loan != null && loan.balance > 0
                    || account != null && (account.sales > 0 || account.taxDue > 0)) continue;
            var assignment = village.farms.get(id);
            if (assignment == null) continue;
            Building workshop = village.buildings.get(assignment.building());
            if (workshop == null
                    || !role.worksAt(workshop.type)
                    || !Shops.isKeeperOf(village, workshop, resident)) continue;
            if (starterFund < 300 || publicCash(level) < 1200 || discretionaryCash(level) < 300)
                break;
            int payment = village.withdraw(level, 300, BookAccounts.Flow.ADVANCE, false);
            if (payment < 300) break;
            starterRecipients.add(resident.getUUID());
            starterFund -= payment;
            resident.credit(payment);
            VillageSavedData.get(level).setDirty();
        }
    }

    /**
     * Revisit surplus throughout the day. The office counts only goods that actually leave stock.
     */
    public void exportSurplus(ServerLevel level) {
        exports.ship(level);
    }

    void settleExport(
            ServerLevel level,
            List<TownsfolkEntity> keepers,
            ItemStack goods,
            int gross,
            int premium) {
        closeWeek(level);
        int townShare = gross / 6;
        village.earn(level, townShare, BookAccounts.Flow.EXPORT);
        village.earn(level, premium, BookAccounts.Flow.CONTRACT);
        payVendors(keepers, goods, gross - townShare);
        record(level, "", keepers.getFirst().getFolkName(), goods, gross, Purpose.EXPORT);
        village.contentsChanged();
    }

    public static int mealCapacity(TownsfolkEntity buyer, ItemStack sample, int available) {
        return MealPurchases.mealCapacity(buyer, sample, available);
    }

    public @Nullable Quote mealOffer(
            TownsfolkEntity buyer, BlockPos chest, Building seller, int extraCash) {
        return meals.mealOffer(buyer, chest, seller, extraCash);
    }

    public @Nullable Quote reserveMeal(TownsfolkEntity buyer, BlockPos chest, Building seller) {
        return meals.reserveMeal(buyer, chest, seller);
    }

    public ItemStack collectMeal(TownsfolkEntity buyer, Quote offer, double reach) {
        return meals.collectMeal(buyer, offer, reach);
    }

    public @Nullable BlockPos importedMealPoint(ServerLevel level, TownsfolkEntity buyer) {
        return meals.importedMealPoint(level, buyer);
    }

    public @Nullable BlockPos importedMealPoint(
            ServerLevel level, TownsfolkEntity buyer, int extraCash) {
        return meals.importedMealPoint(level, buyer, extraCash);
    }

    public ItemStack importedMeal(
            ServerLevel level, TownsfolkEntity buyer, BlockPos point, double reach) {
        return meals.importedMeal(level, buyer, point, reach);
    }

    public ItemStack importedMeal(
            ServerLevel level, TownsfolkEntity buyer, BlockPos point, double reach, int requested) {
        return meals.importedMeal(level, buyer, point, reach, requested);
    }

    /**
     * At most one stack variant is transferred. A failed checkout leaves stock and wallets intact.
     */
    public ItemStack buy(
            TownsfolkEntity buyer,
            BlockPos chest,
            Building seller,
            Predicate<ItemStack> matches,
            int requested,
            Purpose purpose,
            double reach,
            @Nullable Container destination) {
        ServerLevel level = (ServerLevel) buyer.level();
        if (buyer.getVillage() != village
                || !NavigationTargets.atInteraction(buyer, chest, null, reach))
            return ItemStack.EMPTY;
        return checkout(level, buyer, chest, seller, matches, requested, purpose, destination, 0);
    }

    ItemStack checkout(
            ServerLevel level,
            TownsfolkEntity buyer,
            BlockPos chest,
            Building seller,
            Predicate<ItemStack> matches,
            int requested,
            Purpose purpose,
            @Nullable Container destination,
            int agreedPrice) {
        if (requested <= 0 || !sourceValid(seller, chest, buyer)) return ItemStack.EMPTY;
        var keepers = Shops.keepers(village, seller);
        if (keepers.isEmpty() || keepers.contains(buyer)) return ItemStack.EMPTY;
        Container stock = StorageAccess.container(level, chest);
        if (stock == null) return ItemStack.EMPTY;

        TownsfolkEntity payer =
                purpose == Purpose.MEAL && buyer.isChild()
                        ? meals.mealSponsor(level, buyer)
                        : buyer;
        boolean publicPayment =
                purpose == Purpose.PUBLIC
                        || purpose == Purpose.MEAL && meals.publicMeal(buyer, payer);
        int budget =
                publicPayment
                        ? publicCash(level)
                        : purpose == Purpose.MEAL
                                ? meals.foodFunds(buyer, payer)
                                : payer == null
                                        ? 0
                                        : purpose == Purpose.WORK
                                                ? workBudget(payer)
                                                : tradingCash(payer);
        for (int slot = 0; slot < stock.getContainerSize(); slot++) {
            ItemStack stack = stock.getItem(slot);
            if (!saleStock(stack) || !matches.test(stack)) continue;
            int forSale = tradeAmount(level, seller, chest, stack, buyer.getProfession());
            int unit = agreedPrice == 0 ? price(stack, 1, forSale) : agreedPrice;
            int quantity = Math.min(Math.min(forSale, requested), budget / unit);
            while (quantity > 0
                    && destination != null
                    && !WorkSupplies.room(
                            destination,
                            purpose == Purpose.WORK
                                    ? purchaseBasis(stack.copyWithCount(quantity), unit * quantity)
                                    : WorkSupplies.withCost(stack.copyWithCount(quantity), 0)))
                quantity--;
            if (quantity == 0) continue;

            ItemStack sample = stack.copyWithCount(1);
            ItemStack goods =
                    StorageAccess.take(
                            level,
                            java.util.List.of(chest),
                            other -> ItemStack.isSameItemSameComponents(other, sample),
                            quantity);
            if (goods.isEmpty()) continue;
            int total = unit * goods.getCount();
            int paid =
                    publicPayment
                            ? village.withdraw(
                                    level,
                                    total,
                                    purpose == Purpose.MEAL
                                            ? BookAccounts.Flow.FOOD
                                            : BookAccounts.Flow.ORDER,
                                    false)
                            : purpose == Purpose.MEAL
                                    ? village.families.payMeal(buyer.getUUID(), payer, total)
                                    : purpose == Purpose.WORK
                                            ? payForWork(payer, total)
                                            : payer.spend(total);
            if (paid != total) {
                if (!publicPayment) payer.credit(paid);
                Village.insert(stock, goods);
                return ItemStack.EMPTY;
            }

            closeWeek(level);
            payVendors(keepers, goods, paid);
            if (purpose == Purpose.WORK) acquired(buyer, goods, paid);
            else WorkSupplies.withCost(goods, 0);
            record(
                    level,
                    publicPayment ? village.name : payer.getFolkName(),
                    keepers.getFirst().getFolkName(),
                    goods,
                    paid,
                    publicPayment ? Purpose.PUBLIC : purpose);
            village.contentsChanged();
            return goods;
        }
        return ItemStack.EMPTY;
    }

    public static boolean wantsPlayerSupply(
            com.eli.townsfolk.entity.Profession profession, ItemStack goods) {
        return WorkshopTrade.wantsPlayerSupply(profession, goods);
    }

    public void buyFromPlayer(
            ServerLevel level,
            TownsfolkEntity buyer,
            net.minecraft.world.entity.player.Player player,
            ItemStack offered) {
        workshops.buyFromPlayer(level, buyer, player, offered);
    }

    public boolean repair(
            ServerLevel level,
            TownsfolkEntity customer,
            TownsfolkEntity artisan,
            ItemStack tool,
            boolean municipal) {
        return workshops.repair(level, customer, artisan, tool, municipal);
    }

    public void record(
            ServerLevel level,
            String buyer,
            String seller,
            ItemStack goods,
            int amount,
            Purpose purpose) {
        sales.addFirst(
                new Sale(
                        Calendar.day(level),
                        buyer,
                        seller,
                        BuiltInRegistries.ITEM.getKey(goods.getItem()).toString(),
                        goods.getCount(),
                        amount,
                        purpose));
        while (sales.size() > JOURNAL_LIMIT) sales.removeLast();
        VillageSavedData.get(level).setDirty();
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Week", fiscalWeek);
        tag.putInt("Taxes", taxesCollected);
        tag.putInt("StarterFund", starterFund);
        imports.save(tag);
        tag.put("Exports", exports.save());
        tag.put("CivicPolicy", policy.save());
        tag.put("Services", services.save());
        ListTag starters = new ListTag();
        starterRecipients.forEach(id -> starters.add(net.minecraft.nbt.NbtUtils.createUUID(id)));
        tag.put("StarterRecipients", starters);
        ListTag rows = new ListTag();
        accounts.forEach(
                (id, account) -> {
                    CompoundTag row = new CompoundTag();
                    row.putUUID("Resident", id);
                    row.putLong("Sales", account.sales);
                    row.putLong("Wages", account.wages);
                    row.putLong("Supplies", account.supplies);
                    row.putLong("TaxDue", account.taxDue);
                    row.putLong("TaxPaid", account.taxPaid);
                    row.putLong("TaxResponse", account.lastTaxResponse);
                    row.putLong("Revenue", account.periodRevenue);
                    row.putLong("Pay", account.periodWages);
                    row.putLong("CostUnits", account.deductibleCosts);
                    rows.add(row);
                });
        tag.put("Accounts", rows);
        ListTag holds = new ListTag();
        publicHolds.forEach(
                (id, hold) -> {
                    CompoundTag row = new CompoundTag();
                    row.putUUID("Resident", id);
                    row.putInt("Amount", hold.amount());
                    row.putLong("Expires", hold.expires());
                    holds.add(row);
                });
        tag.put("PublicHolds", holds);
        ListTag history = new ListTag();
        for (Sale sale : sales) {
            CompoundTag row = new CompoundTag();
            row.putLong("Day", sale.day());
            row.putString("Buyer", sale.buyer());
            row.putString("Seller", sale.seller());
            row.putString("Item", sale.item());
            row.putInt("Count", sale.count());
            row.putInt("Amount", sale.amount());
            row.putString("Purpose", sale.purpose().name());
            history.add(row);
        }
        tag.put("Sales", history);
        tag.put("TreasuryFlow", book.save());
        return tag;
    }

    public void load(CompoundTag tag) {
        book.load(tag.getCompound("TreasuryFlow"));
        fiscalWeek = tag.contains("Week") ? tag.getLong("Week") : Long.MIN_VALUE;
        taxesCollected = tag.getInt("Taxes");
        starterFund =
                tag.contains("StarterFund") ? Math.clamp(tag.getInt("StarterFund"), 0, 2400) : 2400;
        imports.load(tag);
        exports.load(tag);
        policy.load(tag.getCompound("CivicPolicy"));
        services.load(tag);
        for (Tag id : tag.getList("StarterRecipients", Tag.TAG_INT_ARRAY))
            starterRecipients.add(net.minecraft.nbt.NbtUtils.loadUUID(id));
        for (Tag entry : tag.getList("Accounts", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            if (!row.hasUUID("Resident")) continue;
            Account account = account(row.getUUID("Resident"));
            account.sales = row.getLong("Sales");
            account.wages = row.getLong("Wages");
            account.supplies = row.getLong("Supplies");
            account.taxDue = row.getLong("TaxDue");
            account.taxPaid = row.getLong("TaxPaid");
            account.lastTaxResponse =
                    row.contains("TaxResponse") ? row.getLong("TaxResponse") : Long.MIN_VALUE;
            account.periodRevenue = row.getLong("Revenue");
            account.periodWages = row.getLong("Pay");
            account.deductibleCosts =
                    row.contains("CostUnits")
                            ? row.getLong("CostUnits")
                            : row.getLong("Costs") * WorkSupplies.COST_SCALE;
        }
        for (Tag entry : tag.getList("PublicHolds", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            if (row.hasUUID("Resident") && row.getInt("Amount") > 0)
                publicHolds.put(
                        row.getUUID("Resident"),
                        new Hold(row.getInt("Amount"), row.getLong("Expires")));
        }
        for (Tag entry : tag.getList("Sales", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            if (sales.size() == JOURNAL_LIMIT) break;
            try {
                sales.addLast(
                        new Sale(
                                row.getLong("Day"),
                                row.getString("Buyer"),
                                row.getString("Seller"),
                                row.getString("Item"),
                                row.getInt("Count"),
                                row.getInt("Amount"),
                                Purpose.valueOf(row.getString("Purpose"))));
            } catch (IllegalArgumentException ignored) {
                // Older or incompatible journal entries do not affect wallets.
            }
        }
    }
}
