package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.hospitality.Hospitality;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.google.gson.JsonObject;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * One till per venue. Balances are real hundredths of an emerald, never a copy of a resident's
 * purse.
 */
public final class TavernAccount {
    private UUID owner;
    private long day = -1;
    private long banquetDay = -1;
    private int banquetGuests;
    private int balance,
            income,
            purchases,
            tips,
            wages,
            visits,
            orders,
            nights,
            previousDemand,
            refusals,
            conflicts;
    private int reputation = 50;
    private int wanted, unserved, noMoney, mealForecast;
    private int lastStock = -1;
    private long stockDay = -1;

    public void requested(ServerLevel level, boolean funded) {
        rotate(level);
        if (funded) wanted++;
        else noMoney++;
        dirty(level);
    }

    public void leftWaiting(ServerLevel level) {
        rotate(level);
        unserved++;
        dirty(level);
    }

    /** The last observed shelf is an estimate only and can never be spent. */
    public void observeStock(long today, int meals) {
        stockDay = today;
        lastStock = meals;
    }

    int forecast(long today, int nightsAhead) {
        int meals = Math.clamp(Math.max(mealForecast, day == today ? sold[3] : 0), 0, 48);
        int party = banquetDay >= today && banquetDay < today + nightsAhead ? banquetGuests : 0;
        return meals * nightsAhead + party;
    }

    public int missing(long today, int incoming) {
        if (stockDay < today - 2 || lastStock < 0) return 0;
        int served = day == today ? sold[Hospitality.Kind.FOOD.ordinal()] : 0;
        return Math.max(0, forecast(today, 2) - served - lastStock - Math.max(0, incoming));
    }

    private final int[] sold = new int[4], previous = new int[4];
    private final Map<UUID, Long> shifts = new HashMap<>();
    private final Map<UUID, Integer> due = new HashMap<>();

    private static void dirty(ServerLevel level) {
        VillageSavedData.get(level).setDirty();
    }

    public void rotate(ServerLevel level) {
        long today = Calendar.day(level);
        if (today == day) return;
        if (day >= 0) {
            // Actual meals plus unmet visits, with a damped two-day trend.
            int observed = Math.min(48, sold[3] + unserved);
            mealForecast = today == day + 1 ? (mealForecast + 2 * observed + 2) / 3 : 0;
        }
        wanted = unserved = noMoney = 0;
        previousDemand = today == day + 1 ? Math.max(visits, orders) + nights + refusals : 0;
        for (int i = 0; i < sold.length; i++) previous[i] = today == day + 1 ? sold[i] : 0;
        Arrays.fill(sold, 0);
        if (day >= 0 && visits > 0) adjust(orders * 2 >= visits ? 2 : -2);
        shifts.clear();
        visits = orders = nights = income = purchases = tips = wages = refusals = conflicts = 0;
        day = today;
        dirty(level);
    }

    private void adjust(int amount) {
        reputation = Math.clamp(reputation + amount, 0, 100);
    }

    public boolean needsTidying(ServerLevel level) {
        return day == Calendar.day(level) && orders >= 3;
    }

    public void tidied() {
        adjust(1);
    }

    public int balance() {
        return balance;
    }

    public int reputation() {
        return reputation;
    }

    public int demand() {
        return Math.max(previousDemand, Math.max(visits, orders) + nights + refusals);
    }

    /**
     * A repeated update is a replacement head count, never another order for the same celebration.
     */
    public void planBanquet(long day, int persons) {
        banquetDay = day;
        banquetGuests = Math.clamp(persons, 0, 128);
    }

    public boolean banquetTomorrow() {
        return banquetGuests > 0 && banquetDay == day + 1;
    }

    public void conflict(ServerLevel level) {
        rotate(level);
        conflicts++;
        adjust(-3);
        dirty(level);
    }

    public void refused(ServerLevel level) {
        rotate(level);
        refusals++;
        dirty(level);
    }

    public int arrears() {
        return due.values().stream().mapToInt(Integer::intValue).sum();
    }

    public static int rate(Profession role) {
        return switch (role) {
            case BOUNCER -> 200;
            case TAVERN_KEEPER -> 150;
            case BARD, DANCER -> 100;
            default -> 0;
        };
    }

    public boolean canHire(Profession role) {
        return role == Profession.TAVERN_KEEPER && owner == null
                || rate(role) > 0 && owner != null && balance - arrears() >= 2 * rate(role) + 120;
    }

    public int target(ServerLevel level, Hospitality.Kind kind, boolean signature, int booked) {
        rotate(level);
        int i = kind.ordinal();
        int usual =
                Math.clamp((signature ? 4 : 2) + (previous[i] + sold[i] + booked + 1) / 2, 2, 16);
        if (kind == Hospitality.Kind.FOOD)
            usual = Math.max(usual, Math.max(0, mealForecast - sold[i]));
        if (banquetDay < day
                || banquetDay > day + 1
                || kind != Hospitality.Kind.FOOD && kind != Hospitality.Kind.SOFT) return usual;
        return usual + Math.max(0, banquetGuests - (banquetDay == day ? sold[i] : 0));
    }

    public void visit(ServerLevel level) {
        rotate(level);
        visits++;
        dirty(level);
    }

    public void order(ServerLevel level) {
        rotate(level);
        orders++;
        dirty(level);
    }

    /** Keep the incumbent while assigned, including across chunk unloads. */
    public @Nullable TownsfolkEntity owner(ServerLevel level, Village village, Building venue) {
        if (owner != null) {
            var assignment = village.farms.get(owner);
            if (assignment != null && assignment.building() == venue.framePos.asLong()) {
                var entity = level.getEntity(owner);
                if (entity instanceof TownsfolkEntity f
                        && f.isAlive()
                        && f.getProfession() == Profession.TAVERN_KEEPER) return f;
                if (entity == null && village.roster.containsKey(owner)) return null;
            }
        }
        var keeper = Shops.keeper(village, venue);
        if (keeper != null && !keeper.getUUID().equals(owner)) {
            owner = keeper.getUUID();
            dirty(level);
        }
        return keeper;
    }

    static @Nullable Building workplace(Village village, TownsfolkEntity keeper) {
        if (keeper.getProfession() != Profession.TAVERN_KEEPER) return null;
        var job = village.farms.get(keeper.getUUID());
        var venue = job == null ? null : village.buildings.get(job.building());
        return venue != null && venue.type.isVenue() ? venue : null;
    }

    /** One operator orders for the whole bar. Other employees can serve its stock. */
    public boolean operates(
            ServerLevel level, Village village, Building venue, TownsfolkEntity keeper) {
        if (owner(level, village, venue) != keeper) return false;
        rotate(level);
        if (balance == 0 && demand() == 0 && income == 0 && purchases == 0) {
            balance +=
                    keeper.spend(
                            Math.min(
                                    600,
                                    Math.max(0, keeper.spendable() - VillageEconomy.FOOD_RESERVE)));
            dirty(level);
        }
        return true;
    }

    public int available(TownsfolkEntity keeper) {
        return keeper.getUUID().equals(owner)
                ? Math.max(0, balance - arrears())
                        + Math.max(0, keeper.spendable() - VillageEconomy.FOOD_RESERVE)
                : 0;
    }

    public int purchase(TownsfolkEntity keeper, int amount) {
        if (amount <= 0 || available(keeper) < amount) return 0;
        var level = (ServerLevel) keeper.level();
        rotate(level);
        int contribution = Math.max(0, amount - Math.max(0, balance - arrears()));
        if (contribution > 0) balance += keeper.spend(contribution);
        balance -= amount;
        purchases += amount;
        dirty(level);
        return amount;
    }

    /**
     * Book revenue through the ordinary taxable income path exactly once, then retain working
     * capital.
     */
    private void receive(ServerLevel level, TownsfolkEntity proprietor, int amount) {
        rotate(level);
        proprietor.earn(amount);
        balance += proprietor.spend(Math.min(amount, Math.max(0, 1200 + arrears() - balance)));
        income += amount;
        dirty(level);
    }

    public void merchandise(
            ServerLevel level,
            Village village,
            TownsfolkEntity proprietor,
            ItemStack goods,
            int amount) {
        receive(level, proprietor, amount);
        village.economy.useForWork(proprietor, goods);
        var kind = Hospitality.kind(goods);
        if (kind != null) sold[kind.ordinal()] += goods.getCount();
    }

    public void lodging(
            ServerLevel level, Village village, Building venue, TownsfolkEntity guest, int paid) {
        lodging(level, village, venue, guest.getFolkName(), paid);
    }

    void lodging(ServerLevel level, Village village, Building venue, String guestName, int paid) {
        lodging(level, village, venue, guestName, paid, false);
    }

    public void lodging(
            ServerLevel level,
            Village village,
            Building venue,
            String guestName,
            int paid,
            boolean municipal) {
        rotate(level);
        var keeper = owner(level, village, venue);
        boolean privateRoom = keeper != null && !municipal;
        if (privateRoom) receive(level, keeper, paid);
        else {
            // Old village inns can let rooms before their very first keeper is hired.
            village.economy.services.lodging(level, venue, keeper, paid);
        }
        nights++;
        village.economy.record(
                level,
                guestName,
                privateRoom ? keeper.getFolkName() : village.name,
                new ItemStack(net.minecraft.world.item.Items.WHITE_BED),
                paid,
                VillageEconomy.Purpose.PERSONAL);
        dirty(level);
    }

    /** Tips go directly to the employee and are reported separately from the till. */
    public void tip(
            ServerLevel level, TownsfolkEntity guest, TownsfolkEntity employee, int proposed) {
        if (guest == employee || guest.isChild() || proposed <= 0) return;
        int free = Math.max(0, guest.spendable() - VillageEconomy.FOOD_RESERVE);
        int paid = guest.spend(Math.min(proposed, free / 10));
        if (paid == 0) return;
        rotate(level);
        employee.earn(paid);
        tips += paid;
        dirty(level);
    }

    public void performance(
            ServerLevel level,
            Building venue,
            TownsfolkEntity employee,
            TownsfolkEntity guest,
            int suggested) {
        if (!venue.venuePolicy.events()
                || guest.isChild()
                || rate(guest.getProfession()) != 0
                || !venue.contains(Hospitality.place(guest))
                || !employee.hasLineOfSight(guest)) return;
        var data = guest.getPersistentData();
        String key =
                employee.getProfession() == Profession.BARD
                        ? "townsfolk:bard_tip_day"
                        : "townsfolk:dance_tip_day";
        long today = Calendar.day(level);
        if (data.contains(key) && data.getLong(key) == today) return;
        data.putLong(key, today);
        tip(level, guest, employee, suggested);
    }

    /**
     * Only actual attendance creates a shift. Unpaid wages survive saving and take priority over
     * new orders.
     */
    public void tick(ServerLevel level, Village village, Building venue) {
        rotate(level);
        var keeper = owner(level, village, venue);
        if (keeper == null) return;
        boolean open = ResidentRoutine.venueOpen(level.getDayTime(), village, venue.type);
        if (open)
            for (var worker : village.residents()) {
                int amount = rate(worker.getProfession());
                if (amount == 0
                        || worker == keeper
                        || !worker.isAlive()
                        || worker.isIll()
                        || worker.isSleeping()
                        || worker.isJailed()
                        || worker.isUnderArrest()
                        || !venue.contains(worker.blockPosition())) continue;
                var assignment = village.farms.get(worker.getUUID());
                if (assignment == null || assignment.building() != venue.framePos.asLong())
                    continue;
                if (worker.getProfession() == Profession.BARD
                                && worker.getAction() != TownsfolkEntity.Action.FLUTE
                        || worker.getProfession() == Profession.DANCER
                                && worker.getAction() != TownsfolkEntity.Action.DANCE) continue;
                if (shifts.putIfAbsent(worker.getUUID(), day) != null) continue;
                due.merge(worker.getUUID(), amount, Integer::sum);
                dirty(level);
            }
        settle(level, village, keeper);
    }

    private void settle(ServerLevel level, Village village, TownsfolkEntity keeper) {
        for (var it = due.entrySet().iterator(); it.hasNext(); ) {
            var debt = it.next();
            if (!(level.getEntity(debt.getKey()) instanceof TownsfolkEntity worker)
                    || !worker.isAlive()) {
                if (!village.roster.containsKey(debt.getKey())) it.remove();
                continue;
            }
            int pay = Math.min(balance, debt.getValue());
            if (pay <= 0) break;
            balance -= pay;
            wages += pay;
            worker.earn(pay);
            if (keeper != null) village.economy.workingExpense(keeper, pay);
            if (pay == debt.getValue()) it.remove();
            else debt.setValue(debt.getValue() - pay);
            dirty(level);
        }
    }

    public void close(ServerLevel level, Village village, Building venue) {
        if (balance <= 0) return;
        var keeper = owner == null ? null : level.getEntity(owner);
        TownsfolkEntity proprietor = keeper instanceof TownsfolkEntity f && f.isAlive() ? f : null;
        settle(level, village, proprietor);
        if (proprietor != null) proprietor.credit(balance);
        else village.earn(level, balance);
        balance = 0;
        dirty(level);
    }

    public void describe(ServerLevel level, Village village, Building venue, JsonObject out) {
        var row = new JsonObject();
        boolean today = Calendar.day(level) == day;
        row.addProperty("balance", balance);
        row.addProperty("income", today ? income : 0);
        row.addProperty("purchases", today ? purchases : 0);
        row.addProperty("tips", today ? tips : 0);
        row.addProperty("wages", today ? wages : 0);
        row.addProperty("arrears", arrears());
        row.addProperty("visits", today ? visits : 0);
        row.addProperty("orders", today ? orders : 0);
        row.addProperty("nights", today ? nights : 0);
        row.addProperty("wanted", today ? wanted : 0);
        row.addProperty("unserved", today ? unserved : 0);
        row.addProperty("noMoney", today ? noMoney : 0);
        row.addProperty("forecast", forecast(Calendar.day(level), 2));
        row.addProperty(
                "mealsComing",
                village.deliveries.committed(venue.framePos, Hospitality.Kind.FOOD::accepts));
        row.addProperty("refusals", today ? refusals : 0);
        row.addProperty("conflicts", today ? conflicts : 0);
        row.addProperty(
                "banquetTomorrow", banquetGuests > 0 && banquetDay == Calendar.day(level) + 1);
        row.addProperty("banquetGuests", banquetDay >= Calendar.day(level) ? banquetGuests : 0);
        row.addProperty("reputation", reputation);
        row.addProperty("demand", demand());
        row.addProperty("day", Calendar.day(level));
        var stock = Hospitality.stock(level, village, venue);
        row.addProperty("beer", stock[0]);
        row.addProperty("wine", stock[1]);
        row.addProperty("soft", stock[2]);
        row.addProperty("meals", stock[3]);
        int excluded = 0;
        for (var chest : Shops.chests(level, venue)) {
            excluded +=
                    WorkSupplies.count(
                            chest,
                            s ->
                                    s.has(net.minecraft.core.component.DataComponents.FOOD)
                                            && !Hospitality.permitted(venue, Hospitality.kind(s)));
        }
        row.addProperty("offMenu", excluded);
        out.add("tavern", row);
    }

    public CompoundTag save() {
        var t = new CompoundTag();
        if (owner != null) t.putUUID("Owner", owner);
        t.putLong("Day", day);
        t.putLong("BanquetDay", banquetDay);
        t.putInt("BanquetGuests", banquetGuests);
        t.putInt("Balance", balance);
        t.putInt("Revenue", income);
        t.putInt("Purchases", purchases);
        t.putInt("Tips", tips);
        t.putInt("Wages", wages);
        t.putInt("Visitors", visits);
        t.putInt("Orders", orders);
        t.putInt("Nights", nights);
        t.putInt("Wanted", wanted);
        t.putInt("Unserved", unserved);
        t.putInt("NoMoney", noMoney);
        t.putInt("Forecast", mealForecast);
        t.putInt("LastStock", lastStock);
        t.putLong("StockDay", stockDay);
        t.putInt("Refusals", refusals);
        t.putInt("Conflicts", conflicts);
        t.putInt("Demand", previousDemand);
        t.putInt("Reputation", reputation);
        t.putIntArray("Sold", sold.clone());
        t.putIntArray("Previous", previous.clone());
        ListTag list = new ListTag();
        var ids = new java.util.HashSet<>(shifts.keySet());
        ids.addAll(due.keySet());
        for (var id : ids) {
            var row = new CompoundTag();
            row.putUUID("Worker", id);
            row.putInt("Due", due.getOrDefault(id, 0));
            if (shifts.containsKey(id)) row.putLong("Shift", day);
            list.add(row);
        }
        t.put("Staff", list);
        return t;
    }

    public void load(CompoundTag t) {
        owner = t.hasUUID("Owner") ? t.getUUID("Owner") : null;
        day = t.contains("Day") ? t.getLong("Day") : -1;
        planBanquet(t.getLong("BanquetDay"), t.getInt("BanquetGuests"));
        balance = Math.max(0, t.getInt("Balance"));
        income = Math.max(0, t.getInt("Revenue"));
        purchases = Math.max(0, t.getInt("Purchases"));
        tips = Math.max(0, t.getInt("Tips"));
        wages = Math.max(0, t.getInt("Wages"));
        visits = Math.max(0, t.getInt("Visitors"));
        orders = Math.max(0, t.getInt("Orders"));
        nights = Math.max(0, t.getInt("Nights"));
        wanted = Math.max(0, t.getInt("Wanted"));
        unserved = Math.max(0, t.getInt("Unserved"));
        noMoney = Math.max(0, t.getInt("NoMoney"));
        mealForecast = Math.clamp(t.getInt("Forecast"), 0, 48);
        lastStock = t.contains("LastStock") ? t.getInt("LastStock") : -1;
        stockDay = t.getLong("StockDay");
        refusals = Math.max(0, t.getInt("Refusals"));
        conflicts = Math.max(0, t.getInt("Conflicts"));
        previousDemand = Math.max(0, t.getInt("Demand"));
        reputation = t.contains("Reputation") ? Math.clamp(t.getInt("Reputation"), 0, 100) : 50;
        int[] a = t.getIntArray("Sold"), b = t.getIntArray("Previous");
        for (int i = 0; i < sold.length; i++) {
            sold[i] = i < a.length ? Math.max(0, a[i]) : 0;
            previous[i] = i < b.length ? Math.max(0, b[i]) : 0;
        }
        shifts.clear();
        due.clear();
        for (var entry : t.getList("Staff", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            if (!row.hasUUID("Worker")) continue;
            UUID id = row.getUUID("Worker");
            if (row.contains("Shift") && row.getLong("Shift") == day) shifts.put(id, day);
            if (row.getInt("Due") > 0) due.put(id, row.getInt("Due"));
        }
    }
}
