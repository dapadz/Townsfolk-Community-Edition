package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.CivicPolicy.Setting;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Supplies the external market from local surplus. Quotas follow the village calendar, not chunk
 * loads or server restarts. A weekly contract pays its premium only on completion.
 */
final class ExportOffice {
    private static final int SHOPS_PER_PASS = 12;
    private static final int MAX_DAILY = 256;
    private final Village village;
    private final VillageEconomy economy;
    private final Map<String, Integer> shipped = new HashMap<>();
    private long day = Long.MIN_VALUE, week = Long.MIN_VALUE;
    private int units, cursor;
    private int contract, target, delivered, value;
    private String status = "waiting";

    ExportOffice(Village village, VillageEconomy economy) {
        this.village = village;
        this.economy = economy;
    }

    int quota() {
        return village.exportLevel * (8 + Math.min(56, village.population()));
    }

    private int goal() {
        return Math.clamp(16L + 2L * village.population(), 16, 96);
    }

    private static int category(ItemStack stack) {
        if (VillageEconomy.meal(stack) || AgriculturalDemand.agricultural(stack)) return 2;
        if (stack.is(ItemTags.LOGS)
                || stack.is(ItemTags.PLANKS)
                || stack.is(Items.STONE)
                || stack.is(Items.COBBLESTONE)
                || stack.is(Items.BRICKS)
                || stack.is(Items.GLASS)
                || stack.is(Items.IRON_INGOT)
                || stack.is(Items.COPPER_INGOT)) return 3;
        return 4;
    }

    /** Rewinding time cannot reopen yesterday's quota or a previously settled contract. */
    boolean open(long today) {
        if (today < day || village.exportLevel == 0) return false;
        if (today > day) {
            day = today;
            units = 0;
            shipped.clear();
        }
        long current = Math.floorDiv(today, 7);
        if (current > week) {
            week = current;
            contract = target = delivered = value = 0;
        }
        return units < quota();
    }

    int allowance(String item) {
        // Keep room for several trades even when a single workshop is very well stocked.
        int perItem = Math.max(8, quota() / 2);
        return Math.max(0, Math.min(quota() - units, perItem - shipped.getOrDefault(item, 0)));
    }

    /**
     * Record a committed sale. The target and specialty are locked by the first matching shipment.
     */
    int accept(String item, int kind, int count, int gross) {
        units += count;
        shipped.merge(item, count, Integer::sum);
        int requested = economy.policy.get(Setting.CONTRACT);
        int active = contract == 0 ? requested : contract;
        if (requested == 0 || active != 1 && active != kind) return 0;
        if (contract == 0) {
            contract = active;
            target = goal();
        }
        int credited = Math.min(count, target - delivered);
        if (credited <= 0) return 0;
        delivered += credited;
        value += (int) ((long) gross * credited / count);
        return delivered == target ? premium() : 0;
    }

    private int premium() {
        return value / (contract == 1 ? 4 : 2);
    }

    /**
     * The reserve applies once per product at the supplier. Different cost components and shelves
     * must not each retain a full reserve. Quoted stock is still checked at the actual source.
     */
    private Map<Item, Integer> surplus(ServerLevel level, Building supplier) {
        if (supplier.type == BuildingType.FARM)
            AgriculturalFields.planning(level, village, supplier);
        Map<Item, Integer> totals = new HashMap<>();
        for (var chest : Shops.chests(level, supplier)) {
            for (int i = 0; i < chest.getContainerSize(); i++) {
                var stack = chest.getItem(i);
                if (!VillageEconomy.saleStock(stack)
                        || FarmGoods.seed(stack)
                        || stack.isDamageableItem()) continue;
                totals.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }
        totals.replaceAll(
                (item, total) -> {
                    ItemStack sample = new ItemStack(item);
                    // Craft workshops often stop at twenty units, below the standard food reserve.
                    int floor =
                            category(sample) == 2 || FarmGoods.feedGrain(sample)
                                    ? AgriculturalDemand.exportFloor(village, sample)
                                    : Math.max(4, village.exportReserve() / 16);
                    int held =
                            AgriculturalFields.reserve(supplier, sample)
                                    + economy.reserved(level, supplier, item);
                    return Math.max(0, total - floor - held);
                });
        return totals;
    }

    void ship(ServerLevel level) {
        long today = Calendar.day(level);
        if (!open(today)) {
            status = village.exportLevel == 0 ? "off" : today < day ? "waiting" : "full";
            return;
        }
        if (!economy.tradeOpen(level)) {
            status = "office";
            return;
        }
        var shops = new ArrayList<Building>();
        for (Building supplier : village.buildings.values()) {
            if (Shops.isShopType(supplier.type) && !supplier.shopBusy) shops.add(supplier);
        }
        status = "stock";
        int start = units;
        int visits = Math.min(shops.size(), SHOPS_PER_PASS);
        for (int i = 0; i < visits && units < quota(); i++) {
            cursor = Math.floorMod(cursor, shops.size());
            Building supplier = shops.get(cursor++);
            var keepers = Shops.keepers(village, supplier);
            if (keepers.isEmpty()) continue;
            var available = surplus(level, supplier);
            for (var chest : StorageAccess.positions(level, supplier.containers)) {
                if (units >= quota()) break;
                var store = StorageAccess.container(level, chest);
                if (store == null) continue;
                for (int slot = 0; slot < store.getContainerSize() && units < quota(); slot++) {
                    ItemStack stack = store.getItem(slot);
                    if (!VillageEconomy.saleStock(stack)
                            || FarmGoods.seed(stack)
                            || stack.isDamageableItem()) continue;
                    String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                    int remaining = available.getOrDefault(stack.getItem(), 0);
                    int limit = Math.min(remaining, Math.min(8, allowance(item)));
                    if (limit == 0) continue;
                    int count = Math.min(limit, economy.forSale(level, supplier, chest, stack));
                    if (count <= 0) continue;
                    ItemStack sample = stack.copyWithCount(1);
                    ItemStack goods =
                            StorageAccess.take(
                                    level,
                                    java.util.List.of(chest),
                                    candidate ->
                                            ItemStack.isSameItemSameComponents(candidate, sample),
                                    count);
                    if (goods.isEmpty()) continue;
                    available.put(goods.getItem(), remaining - goods.getCount());
                    int gross = Math.max(1, Economy.exportPrice(goods, goods.getCount()));
                    int extra = accept(item, category(goods), goods.getCount(), gross);
                    economy.settleExport(level, keepers, goods, gross, extra);
                }
            }
        }
        if (units >= quota()) status = "full";
        else if (units > start) status = "shipped";
    }

    void describe(long today, JsonObject out) {
        boolean current = Math.floorDiv(today, 7) == week && contract != 0;
        out.addProperty("shipped", today == day ? units : 0);
        out.addProperty("quota", quota());
        out.addProperty(
                "tradeStatus",
                village.exportLevel == 0 ? "off" : today == day ? status : "waiting");
        out.addProperty("contract", current ? contract : economy.policy.get(Setting.CONTRACT));
        out.addProperty("target", current ? target : goal());
        out.addProperty("delivered", current ? delivered : 0);
        out.addProperty("premium", current ? premium() : 0);
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putLong("Day", day);
        tag.putLong("Week", week);
        tag.putInt("Units", units);
        tag.putInt("Cursor", cursor);
        tag.putInt("Contract", contract);
        tag.putInt("Target", target);
        tag.putInt("Delivered", delivered);
        tag.putInt("Value", value);
        var products = new CompoundTag();
        shipped.forEach(products::putInt);
        tag.put("Products", products);
        return tag;
    }

    void load(CompoundTag economyTag) {
        shipped.clear();
        if (!economyTag.contains("Exports")) {
            // Previous versions allowed one attempt per day and saved no item counts.
            day =
                    economyTag.contains("ExportDay")
                            ? economyTag.getLong("ExportDay")
                            : Long.MIN_VALUE;
            units = day == Long.MIN_VALUE ? 0 : MAX_DAILY;
            return;
        }
        var tag = economyTag.getCompound("Exports");
        day = tag.getLong("Day");
        week = tag.getLong("Week");
        units = Math.clamp(tag.getInt("Units"), 0, MAX_DAILY);
        cursor = Math.max(0, tag.getInt("Cursor"));
        contract = Math.clamp(tag.getInt("Contract"), 0, Setting.CONTRACT.maximum);
        target = Math.clamp(tag.getInt("Target"), 0, 96);
        delivered = Math.clamp(tag.getInt("Delivered"), 0, target);
        value = Math.max(0, tag.getInt("Value"));
        var products = tag.getCompound("Products");
        for (String id : products.getAllKeys()) {
            if (shipped.size() >= MAX_DAILY) break;
            shipped.put(id, Math.clamp(products.getInt(id), 0, MAX_DAILY));
        }
    }
}
