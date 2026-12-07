package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.VillageEconomy.Purpose;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** Handles town hall imports and persists each item’s remaining daily allowance. */
final class ImportOffice {
    private final Village village;
    private final VillageEconomy economy;

    ImportOffice(Village village, VillageEconomy economy) {
        this.village = village;
        this.economy = economy;
    }

    private final Map<Item, Integer> imported = new HashMap<>();
    private long importDay = Long.MIN_VALUE;

    /** Resolve optional mod items only after registries are ready. */
    private static final class ImportCatalog {
        static final List<Item> ITEMS = available();

        private static List<Item> available() {
            var items =
                    new java.util.LinkedHashSet<>(
                            List.of(
                                    ModItems.GRAPE_SEEDS.get(),
                                    ModItems.HOP_SEEDS.get(),
                                    ModItems.FLOWER_SEEDS.get(),
                                    Items.WHEAT_SEEDS,
                                    Items.CARROT,
                                    Items.POTATO,
                                    Items.BEETROOT_SEEDS,
                                    Items.BREAD,
                                    Items.WHEAT,
                                    Items.STONE_HOE,
                                    Items.STONE_PICKAXE,
                                    Items.STONE_AXE,
                                    Items.STONE_SWORD,
                                    Items.FISHING_ROD,
                                    Items.SHEARS,
                                    Items.BUCKET,
                                    Items.SADDLE,
                                    Items.BOW,
                                    Items.ARROW,
                                    Items.LEAD,
                                    Items.STRING,
                                    Items.GLASS_BOTTLE,
                                    Items.SLIME_BALL,
                                    Items.COAL,
                                    Items.IRON_INGOT,
                                    Items.RAW_IRON,
                                    Items.OAK_LOG,
                                    Items.COBBLESTONE,
                                    Items.FEATHER,
                                    Items.FLINT,
                                    Items.LEATHER,
                                    Items.PAPER,
                                    Items.BOWL,
                                    Items.SUGAR,
                                    Items.COD,
                                    Items.POPPY,
                                    Items.BROWN_MUSHROOM,
                                    Items.BOOK,
                                    Items.MELON_SEEDS,
                                    Items.PUMPKIN_SEEDS,
                                    Items.COCOA_BEANS));
            for (var item : AgriculturalFields.seeds()) {
                var namespace = BuiltInRegistries.ITEM.getKey(item).getNamespace();
                if (namespace.equals("farmersdelight") || namespace.equals("farm_and_charm"))
                    items.add(item);
            }
            for (var item : BuiltInRegistries.ITEM) {
                if (BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("vinery")
                        && DrinkProduction.grapeSeed(new ItemStack(item))) items.add(item);
            }
            for (String id :
                    List.of(
                            "vinery:wine_bottle",
                            "brewery:beer_mug",
                            "brewery:hops",
                            "farm_and_charm:yeast")) {
                BuiltInRegistries.ITEM
                        .getOptional(ResourceLocation.parse(id))
                        .ifPresent(items::add);
            }
            return List.copyOf(items);
        }
    }

    boolean tradeOpen(ServerLevel level) {
        Building hall = village.townHall();
        return hall != null
                && LoadedChunks.contains(level, hall.framePos)
                && village.residents().stream()
                        .anyMatch(
                                folk ->
                                        folk.getProfession() == Profession.MAYOR
                                                || folk.getProfession() == Profession.TRADER);
    }

    ItemStack importSample(ServerLevel level, Predicate<ItemStack> matches) {
        int time = Math.floorMod(level.getDayTime(), 24000);
        if (!tradeOpen(level) || time < 1000 || time >= 9000) return ItemStack.EMPTY;
        long day = Calendar.day(level);
        if (day > importDay) {
            importDay = day;
            imported.clear();
            VillageSavedData.get(level).setDirty();
        }
        for (Item item : ImportCatalog.ITEMS) {
            ItemStack candidate = new ItemStack(item);
            if (matches.test(candidate) && remaining(candidate) > 0) return candidate;
        }
        return ItemStack.EMPTY;
    }

    /** Meal imports and workshop purchases share the same daily quota for each item. */
    int remaining(ItemStack sample) {
        return importLimit(sample) - imported.getOrDefault(sample.getItem(), 0);
    }

    void consume(ItemStack sample, int quantity) {
        imported.merge(sample.getItem(), quantity, Integer::sum);
    }

    private static int importLimit(ItemStack stack) {
        return stack.getMaxStackSize() == 1 ? 2 : 16;
    }

    static int importPrice(ItemStack stack) {
        return Math.max(2, (Economy.worth(stack) * 145 + 99) / 100);
    }

    int importCost(ServerLevel level, Predicate<ItemStack> matches, int count) {
        var sample = importSample(level, matches);
        if (sample.isEmpty() || sample.is(Items.EMERALD)) return 0;
        return importPrice(sample) * Math.min(count, remaining(sample));
    }

    @Nullable BlockPos importPoint(
            ServerLevel level, TownsfolkEntity buyer, Predicate<ItemStack> matches) {
        var sample = importSample(level, matches);
        if (sample.isEmpty() || economy.tradingCash(buyer) < importPrice(sample)) return null;
        BlockPos point = village.townHall().doorPos;
        return NavigationTargets.reachable(buyer, point, null) ? point : null;
    }

    ItemStack importGoods(
            ServerLevel level,
            TownsfolkEntity buyer,
            BlockPos point,
            Predicate<ItemStack> matches,
            int requested,
            double reach) {
        var sample = importSample(level, matches);
        if (sample.isEmpty()
                || buyer.getVillage() != village
                || !point.equals(village.townHall().doorPos)
                || !NavigationTargets.atInteraction(buyer, point, null, reach))
            return ItemStack.EMPTY;
        int unit = importPrice(sample);
        int quantity =
                Math.min(
                        Math.min(requested, economy.tradingCash(buyer) / unit),
                        Math.min(sample.getMaxStackSize(), remaining(sample)));
        ModComponents.mark(sample);
        while (quantity > 0
                && !WorkSupplies.room(
                        buyer.inventory,
                        economy.purchaseBasis(sample.copyWithCount(quantity), unit * quantity)))
            quantity--;
        if (quantity <= 0) return ItemStack.EMPTY;
        int total = unit * quantity;
        buyer.spend(total);
        consume(sample, quantity);
        economy.closeWeek(level);
        ItemStack cargo = economy.acquired(buyer, sample.copyWithCount(quantity), total);
        economy.record(level, buyer.getFolkName(), "", cargo, total, Purpose.IMPORT);
        return cargo;
    }

    void save(CompoundTag tag) {
        tag.putLong("ImportDay", importDay);
        CompoundTag imports = new CompoundTag();
        imported.forEach(
                (item, count) ->
                        imports.putInt(BuiltInRegistries.ITEM.getKey(item).toString(), count));
        tag.put("Imported", imports);
    }

    void load(CompoundTag tag) {
        importDay = tag.contains("ImportDay") ? tag.getLong("ImportDay") : Long.MIN_VALUE;
        CompoundTag imports = tag.getCompound("Imported");
        for (String id : imports.getAllKeys()) {
            var key = ResourceLocation.tryParse(id);
            if (key != null && BuiltInRegistries.ITEM.containsKey(key))
                imported.put(BuiltInRegistries.ITEM.get(key), imports.getInt(id));
        }
    }
}
