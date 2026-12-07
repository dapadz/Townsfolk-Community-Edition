package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.hospitality.Hospitality;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A planting preference is a forecast, never a paid order. */
public final class AgriculturalDemand {
    private AgriculturalDemand() {}

    /** Read actual shelves periodically. A sleeping venue only contributes a recent estimate. */
    public static void update(ServerLevel level, Village village) {
        long today = Calendar.day(level);
        int missing = 0;
        for (var b : village.buildings.values()) {
            if (!b.type.isVenue() || !b.enclosed) continue;
            b.tavern.rotate(level);
            if (!b.shopBusy && BuildingScanner.contentsLoaded(level, b))
                b.tavern.observeStock(
                        today,
                        Hospitality.counts(level, village, b)[Hospitality.Kind.FOOD.ordinal()]);
            int incoming = village.deliveries.committed(b.framePos, Hospitality.Kind.FOOD::accepts);
            missing += b.tavern.missing(today, incoming);
        }
        village.additionalMeals = Math.min(64, missing);
    }

    public static int flourTarget(Village village) {
        return Math.clamp(village.population(), 12, 64) + (village.additionalMeals + 1) / 2;
    }

    public static int breadTarget(Village village) {
        return Math.clamp(village.population(), 6, 24) + (village.additionalMeals + 3) / 4;
    }

    public static boolean flour(ItemStack stack) {
        return stack.is(ModItems.FLOUR.get()) || id(stack).equals("farm_and_charm:flour");
    }

    public static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    public static int score(Village village, Item seed) {
        var key = BuiltInRegistries.ITEM.getKey(seed);
        String crop = key.getPath().replaceFirst("_seeds$", "");
        int n = 1;
        if (seed == Items.WHEAT_SEEDS || seed == Items.POTATO || seed == Items.CARROT)
            n += Math.min(6, (village.additionalMeals + 3) / 4);
        if (seed == Items.WHEAT_SEEDS) n += 3 * village.buildingsOf(BuildingType.MILL).size();
        if (seed == Items.POTATO || seed == Items.CARROT)
            n += village.buildingsOf(BuildingType.KITCHEN).size();
        if (seed == Items.PUMPKIN_SEEDS) n += village.buildingsOf(BuildingType.BAKERY).size();
        if (crop.equals("barley") || crop.equals("hop"))
            n += 2 * village.buildingsOf(BuildingType.BREWERY).size();
        if (seed == Items.CARROT || seed == Items.WHEAT_SEEDS || crop.equals("oat")) {
            for (var b : village.buildings.values())
                if (b.animalLimit > 0) n += Math.min(3, (b.herd.size() + 3) / 4);
        }
        String product = key.getNamespace() + ":" + crop;
        int i = 0;
        for (var sale : village.economy.recentSales()) {
            if (sale.purpose() == VillageEconomy.Purpose.DELIVERY) continue;
            if (++i > 32) break;
            if (sale.item().equals(product) && sale.purpose() != VillageEconomy.Purpose.EXPORT)
                n += Math.min(6, sale.count());
        }
        return n;
    }

    /**
     * Share one village target between staffed, loaded kitchens. Unstaffed shells never dilute it.
     */
    public static int mealTarget(ServerLevel level, Village village, Building kitchen) {
        int meals = Math.clamp(village.population() * 3, 8, 64) + village.additionalMeals;
        if (kitchen.type != BuildingType.KITCHEN) return meals;
        // A ledger refresh must not assign jobs. Only count already staffed sites.
        var staffed = new java.util.HashSet<Long>();
        for (var worker : village.residents()) {
            if (!worker.isAlive() || worker.getProfession() != Profession.CHEF) continue;
            var assignment = village.farms.get(worker.getUUID());
            if (assignment != null) staffed.add(assignment.building());
        }
        var kitchens =
                village.buildingsOf(BuildingType.KITCHEN).stream()
                        .filter(
                                b ->
                                        b == kitchen
                                                || staffed.contains(b.framePos.asLong())
                                                        && !b.workstations.isEmpty()
                                                        && !Shops.chests(level, b).isEmpty())
                        .sorted(java.util.Comparator.comparingLong(b -> b.framePos.asLong()))
                        .toList();
        if (kitchens.size() < 2) return meals;
        int other = 0;
        for (Building b : kitchens)
            if (b != kitchen) other += Shops.count(level, b, VillageEconomy::meal);
        return Math.max(
                0,
                Math.min(meals - other, share(meals, kitchens.size(), kitchens.indexOf(kitchen))));
    }

    static int share(int total, int participants, int index) {
        return total / participants + (index < total % participants ? 1 : 0);
    }

    /** Merchants use their trade budget for shortages before buying miscellaneous imports. */
    public static Item importChoice(ServerLevel level, Village village, Item fallback) {
        var needs = new java.util.LinkedHashMap<Item, Integer>();
        if (village.has(BuildingType.MILL)) needs.put(Items.WHEAT, 6);
        if (village.has(BuildingType.BAKERY) || village.has(BuildingType.MILL))
            needs.put(Items.COAL, 4);
        if (village.has(BuildingType.WINERY))
            needs.put(
                    DrinkProduction.prefersWineStation()
                            ? DrinkProduction.item("vinery:wine_bottle")
                            : Items.GLASS_BOTTLE,
                    4);
        if (village.has(BuildingType.BREWERY) && DrinkProduction.prefersBeerStation()) {
            needs.put(DrinkProduction.item("farm_and_charm:yeast"), 3);
            needs.put(DrinkProduction.item("brewery:beer_mug"), 4);
        }
        for (var entry : needs.entrySet()) {
            var item = entry.getKey();
            if (item == Items.AIR) continue;
            if (Shops.countForSale(level, village, s -> s.is(item)) >= entry.getValue()) continue;
            if (village.expeditions.stream()
                    .anyMatch(
                            t ->
                                    t.getString("import")
                                            .equals(
                                                    BuiltInRegistries.ITEM
                                                            .getKey(item)
                                                            .toString()))) continue;
            return item;
        }
        return fallback;
    }

    public static int exportFloor(Village village, ItemStack stack) {
        int reserve = Math.max(8, village.exportReserve() / 4);
        if (VillageEconomy.meal(stack))
            return Math.max(reserve, village.population() * 2 + village.additionalMeals);
        if (FarmGoods.feedGrain(stack) || flour(stack) || stack.is(ModItems.MIXED_FEED.get())) {
            int animals = village.buildings.values().stream().mapToInt(b -> b.herd.size()).sum();
            return Math.max(reserve, (animals + village.population() + 2) / 3);
        }
        return reserve;
    }

    public static boolean agricultural(ItemStack stack) {
        return FarmGoods.crop(stack)
                || flour(stack)
                || stack.is(ModItems.MIXED_FEED.get())
                || Orchard.fruit(stack)
                || DrinkProduction.grapes(stack)
                || DrinkProduction.hops(stack);
    }
}
