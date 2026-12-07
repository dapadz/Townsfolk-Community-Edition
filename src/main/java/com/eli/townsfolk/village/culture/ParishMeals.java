package com.eli.townsfolk.village.culture;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.ResidentHabits;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.world.LoadedChunks;
import com.google.gson.JsonObject;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * A real meal is carried in the helper's saved work satchel until a hungry resident receives it.
 * One chest emerald breaks into 100 pennies. Keep change in this parish, never the municipal
 * budget.
 */
public final class ParishMeals {
    private static final String LAST_MEAL = "townsfolk_parish_meal";
    private final Village village;

    private static final class Account {
        int change, spent, portions, withdrawn;
        long day = -1;

        void today(long date) {
            if (day == date) return;
            day = date;
            withdrawn = spent = portions = 0;
        }
    }

    private final Map<Long, Account> accounts = new HashMap<>();

    public record Order(Building vendor, BlockPos chest) {}

    ParishMeals(Village village) {
        this.village = village;
    }

    private Account account(ServerLevel level, Building church) {
        var a = accounts.computeIfAbsent(church.framePos.asLong(), ignored -> new Account());
        a.today(Calendar.day(level));
        return a;
    }

    void withdrawn(ServerLevel level, Building church, int amount) {
        account(level, church).withdrawn += amount;
    }

    public @Nullable TownsfolkEntity recipient(TownsfolkEntity helper) {
        return village.residents().stream()
                .filter(r -> helper != r && needsMeal(r))
                .min(Comparator.comparingInt(r -> r.getHunger() - (r.isChild() ? 12 : 0)))
                .orElse(null);
    }

    private boolean needsMeal(TownsfolkEntity r) {
        if (!r.isAlive()
                || r.isJailed()
                || r.isSleeping()
                || r.getVillage() != village
                || r.inventoryHas(VillageEconomy::meal)) return false;
        long day = Calendar.day(r.level());
        if (r.getPersistentData().contains(LAST_MEAL)
                && r.getPersistentData().getLong(LAST_MEAL) == day) return false;
        if (village.funeralDay == day
                && village.funeralMourners.contains(r.getUUID())
                && Math.floorMod(r.level().getDayTime(), 24000L) >= Events.funeralWindow(village)[1]
                && r.getHunger() < 75) return true;
        return r.isHungry()
                && (r.needsAlms()
                        || r.isChild()
                                && (village.historyFamily.needsGuardian(r.getUUID())
                                        || r.getMotherId() == null && r.getFatherId() == null
                                        || village.historyFamily.departed(r.getMotherId())
                                                && village.historyFamily.departed(
                                                        r.getFatherId())));
    }

    public static boolean carries(TownsfolkEntity helper) {
        return WorkSupplies.count(helper.services.supplies, VillageEconomy::meal) > 0;
    }

    public @Nullable Order order(ServerLevel level, Building church, TownsfolkEntity helper) {
        if (!BuildingScanner.contentsLoaded(level, church)) return null;
        int available = ChurchFunds.balance(level, church) * 100 + account(level, church).change;
        if (available == 0) return null;
        Order best = null;
        double distance = Double.MAX_VALUE;
        for (var kitchen : village.buildingsOf(BuildingType.KITCHEN)) {
            if (kitchen.shopBusy
                    || !BuildingScanner.contentsLoaded(level, kitchen)
                    || Shops.keepers(village, kitchen).isEmpty()) continue;
            for (var p : kitchen.containers) {
                double d = helper.blockPosition().distSqr(p);
                if (d >= distance) continue;
                var store = StorageAccess.container(level, p);
                if (store == null) continue;
                for (int i = 0; i < store.getContainerSize(); i++) {
                    var food = store.getItem(i);
                    if (!VillageEconomy.saleStock(food) || !VillageEconomy.meal(food)) continue;
                    int count = village.economy.forSale(level, kitchen, p, food);
                    if (count <= 0 || VillageEconomy.price(food, 1, count) > available) continue;
                    distance = d;
                    best = new Order(kitchen, p);
                    break;
                }
            }
        }
        return best;
    }

    public boolean collect(
            ServerLevel level, Building church, TownsfolkEntity helper, Order order) {
        if (order == null
                || carries(helper)
                || helper.getVillage() != village
                || recipient(helper) == null
                || church.type != BuildingType.CHURCH
                || village.buildings.get(church.framePos.asLong()) != church
                || !BuildingScanner.contentsLoaded(level, church)
                || order.vendor.type != BuildingType.KITCHEN
                || village.buildings.get(order.vendor.framePos.asLong()) != order.vendor
                || order.vendor.shopBusy
                || !order.vendor.containers.contains(order.chest)
                || !LoadedChunks.contains(level, order.chest)
                || !NavigationTargets.atInteraction(helper, order.chest, null, 2.8)) return false;
        var keepers = Shops.keepers(village, order.vendor);
        var store = StorageAccess.container(level, order.chest);
        if (keepers.isEmpty() || store == null) return false;
        Account a = account(level, church);
        for (int slot = 0; slot < store.getContainerSize(); slot++) {
            var sample = store.getItem(slot);
            if (!VillageEconomy.saleStock(sample) || !VillageEconomy.meal(sample)) continue;
            int stock = village.economy.forSale(level, order.vendor, order.chest, sample);
            if (stock <= 0) continue;
            int price = VillageEconomy.price(sample, 1, stock);
            int emeralds = Math.max(0, Math.ceilDiv(price - a.change, 100));
            var serving = WorkSupplies.withCost(sample.copyWithCount(1), 0);
            ModComponents.unmark(serving);
            if (ChurchFunds.balance(level, church) < emeralds
                    || !WorkSupplies.room(helper.services.supplies, serving)) continue;
            var food = store.removeItem(slot, 1);
            store.setChanged();
            if (food.isEmpty()) continue;
            a.change += ChurchFunds.withdraw(level, village, church, emeralds) * 100;
            if (a.change < price) {
                Village.insert(store, food);
                return false;
            }
            a.change -= price;
            a.spent += price;
            village.economy.parishPurchase(level, keepers, food, price);
            Village.insert(helper.services.supplies, serving);
            village.contentsChanged();
            VillageSavedData.get(level).setDirty();
            return true;
        }
        return false;
    }

    public boolean give(
            ServerLevel level, Building church, TownsfolkEntity helper, TownsfolkEntity guest) {
        if (!needsMeal(guest)
                || helper.getVillage() != village
                || helper.distanceToSqr(guest) > 9
                || !helper.hasLineOfSight(guest)) return false;
        ItemStack food = WorkSupplies.take(helper.services.supplies, VillageEconomy::meal, 1);
        if (food.isEmpty()) return false;
        var value = food.get(DataComponents.FOOD);
        guest.feed(value == null ? 3 : value.nutrition());
        ResidentHabits.ate(guest, food);
        guest.remember(Text.t("village.parish.shared", helper.getFullName()));
        guest.getPersistentData().putLong(LAST_MEAL, Calendar.day(level));
        guest.addHappiness(4);
        account(level, church).portions++;
        VillageSavedData.get(level).setDirty();
        return true;
    }

    void describe(ServerLevel level, Building church, JsonObject row) {
        var a = account(level, church);
        row.addProperty("churchChange", a.change);
        row.addProperty("churchExpense", a.withdrawn);
        row.addProperty("churchMeals", a.portions);
        row.addProperty("churchFoodCost", a.spent);
    }

    ListTag save() {
        var data = new ListTag();
        accounts.forEach(
                (key, a) -> {
                    var t = new CompoundTag();
                    t.putLong("Church", key);
                    t.putLong("Day", a.day);
                    t.putInt("Change", a.change);
                    t.putInt("Draw", a.withdrawn);
                    t.putInt("Spent", a.spent);
                    t.putInt("Meals", a.portions);
                    data.add(t);
                });
        return data;
    }

    void load(ListTag data) {
        accounts.clear();
        for (Tag row : data) {
            var t = (CompoundTag) row;
            var a = new Account();
            a.day = t.getLong("Day");
            a.change = t.getInt("Change");
            a.withdrawn = t.getInt("Draw");
            a.spent = t.getInt("Spent");
            a.portions = t.getInt("Meals");
            accounts.put(t.getLong("Church"), a);
        }
    }
}
