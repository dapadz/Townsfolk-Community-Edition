package com.eli.townsfolk.village.production;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.MunicipalSupply;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.farming.Orchard;
import com.eli.townsfolk.village.farming.RiceProcessing;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.health.Pharmacy;
import com.eli.townsfolk.village.logistics.WorkSupplies.Input;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;

/**
 * Storage-only work for a missed shift. The caller checks equipment, tests each batch on copies of
 * actual supplies and commits at most one before asking for the next order.
 */
public final class ShiftRecipes {
    public record Batch(ItemStack product, ItemStack empties, List<Input> inputs) {}

    private static final Input FUEL =
            new Input(stack -> stack.is(Items.COAL) || stack.is(Items.CHARCOAL), 1);
    private static final ResourceLocation MILK_BOTTLE =
            ResourceLocation.parse("farmersdelight:milk_bottle");
    private static final ResourceLocation PANICLE =
            ResourceLocation.parse("farmersdelight:rice_panicle");

    private ShiftRecipes() {}

    public static boolean supports(Profession role) {
        return switch (role) {
            case BLACKSMITH,
                    TOOLMAKER,
                    ARMORER,
                    TAILOR,
                    WRITER,
                    BAKER,
                    MILLER,
                    HERBALIST,
                    APOTHECARY,
                    CHEESEMAKER ->
                    true;
            case BREWER -> !DrinkProduction.prefersBeerStation();
            case WINEMAKER -> !DrinkProduction.prefersWineStation();
            default -> false;
        };
    }

    public static List<Batch> orders(
            ServerLevel level, Village village, Building site, Profession role) {
        if (!role.worksAt(site.type) || !supports(role)) return List.of();
        List<Batch> orders = new ArrayList<>();
        switch (role) {
            case BLACKSMITH, TOOLMAKER, ARMORER -> industry(orders, level, village, site, role);
            case TAILOR -> {
                if (ProfessionBuildings.station(level, site, s -> s.is(Blocks.LOOM)) != null)
                    orders.add(
                            make(
                                    ModItems.WOOL_CLOTHES.get(),
                                    1,
                                    new Input(s -> s.is(ItemTags.WOOL), 4)));
            }
            case WRITER -> {
                if (ProfessionBuildings.station(level, site, s -> s.is(Blocks.LECTERN)) != null)
                    orders.add(
                            make(
                                    Items.BOOK,
                                    1,
                                    Input.of(Items.PAPER, 3),
                                    Input.of(Items.LEATHER, 1)));
            }
            case BAKER -> bake(orders, level, village, site);
            case MILLER -> mill(orders, level, village, site);
            case HERBALIST ->
                    orders.add(
                            make(
                                    ModItems.HERBAL_REMEDY.get(),
                                    1,
                                    new Input(s -> s.is(ItemTags.FLOWERS), 1),
                                    new Input(Hospital::mushroom, 1),
                                    Input.of(Items.GLASS_BOTTLE, 1)));
            case APOTHECARY -> {
                for (var formula : Pharmacy.orders(level, site))
                    orders.add(
                            new Batch(
                                    new ItemStack(formula.result()),
                                    ItemStack.EMPTY,
                                    formula.inputs()));
            }
            case CHEESEMAKER -> dairy(orders, level, site);
            case BREWER, WINEMAKER -> {
                // DrinkWork.basicBatch uses an actual barrel. In particular a vineyard
                // with growing plots alone is not a winery.
                if (site.containers.stream()
                        .noneMatch(
                                p ->
                                        LoadedChunks.contains(level, p)
                                                && site.ownsPointsAt(p)
                                                && level.getBlockState(p).is(Blocks.BARREL))) break;
                if (role == Profession.BREWER) {
                    if (Shops.count(level, site, DrinkProduction::beer) < 24)
                        orders.add(
                                make(
                                        ModItems.MUG_OF_BEER.get(),
                                        2,
                                        new Input(DrinkProduction::hops, 2),
                                        Input.of(Items.WHEAT, 3)));
                } else if (Shops.count(level, site, DrinkProduction::wine) < 24) {
                    orders.add(
                            make(
                                    ModItems.WINE.get(),
                                    1,
                                    new Input(DrinkProduction::grapes, 2),
                                    Input.of(Items.GLASS_BOTTLE, 1)));
                }
            }
            default -> {}
        }
        return orders;
    }

    private static Batch make(Item item, int count, Input... inputs) {
        return new Batch(new ItemStack(item, count), ItemStack.EMPTY, List.of(inputs));
    }

    private static void bake(
            List<Batch> orders, ServerLevel level, Village village, Building site) {
        long day = Calendar.day(level);
        var flour = new Input(AgriculturalDemand::flour, 3);
        if ((Calendar.festivalOn(day) == Calendar.Festival.HARVEST
                        || Calendar.festivalOn(day + 1) == Calendar.Festival.HARVEST)
                && Shops.count(level, site, s -> s.is(ModItems.HARVEST_LOAF.get())) < 8)
            orders.add(
                    make(
                            ModItems.HARVEST_LOAF.get(),
                            3,
                            flour,
                            new Input(Orchard::fruit, 1),
                            FUEL));
        if (Shops.count(level, site, s -> s.is(Items.BREAD))
                < AgriculturalDemand.breadTarget(village))
            orders.add(make(Items.BREAD, 3, flour, FUEL));
        if (Shops.count(level, site, s -> s.is(Items.PUMPKIN_PIE)) < 6)
            orders.add(
                    make(
                            Items.PUMPKIN_PIE,
                            1,
                            Input.of(Items.PUMPKIN, 1),
                            Input.of(Items.EGG, 1),
                            Input.of(Items.SUGAR, 1),
                            FUEL));
        if (Shops.count(level, site, s -> s.is(Items.COOKIE)) < 8)
            orders.add(
                    make(
                            Items.COOKIE,
                            8,
                            Input.of(Items.WHEAT, 2),
                            Input.of(Items.COCOA_BEANS, 1),
                            FUEL));
    }

    private static void mill(
            List<Batch> orders, ServerLevel level, Village village, Building site) {
        if (Shops.count(level, site, s -> s.is(ModItems.MIXED_FEED.get())) < 12)
            orders.add(
                    make(
                            ModItems.MIXED_FEED.get(),
                            4,
                            new Input(FarmGoods::feedGrain, 2),
                            Input.of(Items.CARROT, 1)));
        // As in RiceProcessing.mill, the loaded crafting recipe determines the yield.
        var grain = BuiltInRegistries.ITEM.getOptional(PANICLE).orElse(null);
        if (grain != null && Shops.count(level, site, RiceProcessing::rice) < 12) {
            var input = CraftingInput.of(1, 1, List.of(new ItemStack(grain)));
            level.getRecipeManager()
                    .getRecipeFor(RecipeType.CRAFTING, input, level)
                    .filter(
                            holder ->
                                    holder.value().getRemainingItems(input).stream()
                                            .allMatch(ItemStack::isEmpty))
                    .map(holder -> holder.value().assemble(input, level.registryAccess()))
                    .filter(RiceProcessing::rice)
                    .ifPresent(
                            rice ->
                                    orders.add(
                                            new Batch(
                                                    rice,
                                                    ItemStack.EMPTY,
                                                    List.of(Input.of(grain, 1)))));
        }
        if (ProfessionBuildings.station(
                                level, site, s -> s.is(Blocks.FURNACE) || s.is(Blocks.SMOKER))
                        != null
                && Shops.count(level, site, s -> s.is(Items.BREAD)) < 12)
            orders.add(make(Items.BREAD, 3, Input.of(ModItems.FLOUR.get(), 3), FUEL));
        if (Shops.count(level, site, AgriculturalDemand::flour)
                < AgriculturalDemand.flourTarget(village))
            orders.add(make(ModItems.FLOUR.get(), 4, Input.of(Items.WHEAT, 3)));
    }

    private static void dairy(List<Batch> orders, ServerLevel level, Building site) {
        var stock = saleStock(level, site);
        if (stock.getOrDefault(ModItems.BUTTER.get(), 0) < 4)
            orders.add(make(ModItems.BUTTER.get(), 2, Input.of(ModItems.CREAM.get(), 2)));
        record Product(Item item, int count, Item extra) {}
        var products =
                new ArrayList<>(
                        List.of(
                                new Product(ModItems.CHEESE.get(), 3, null),
                                new Product(ModItems.CREAM.get(), 4, Items.BOWL),
                                new Product(ModItems.COTTAGE_CHEESE.get(), 4, Items.EGG),
                                new Product(ModItems.YOGURT.get(), 4, Items.SUGAR)));
        products.sort(Comparator.comparingInt(p -> stock.getOrDefault(p.item(), 0)));
        var bottle = BuiltInRegistries.ITEM.getOptional(MILK_BOTTLE).orElse(null);
        for (var p : products) {
            if (stock.getOrDefault(p.item(), 0) >= p.count() * 2) continue;
            orders.add(milk(p.item(), p.count(), p.extra(), Items.MILK_BUCKET, 1, Items.BUCKET));
            if (bottle != null)
                orders.add(milk(p.item(), p.count(), p.extra(), bottle, 4, Items.GLASS_BOTTLE));
        }
    }

    private static Batch milk(
            Item item, int count, Item extra, Item milk, int vessels, Item empty) {
        Input input = Input.of(milk, vessels);
        return new Batch(
                new ItemStack(item, count),
                new ItemStack(empty, vessels),
                extra == null ? List.of(input) : List.of(input, Input.of(extra, 1)));
    }

    /** Same stock filter as Shops.count, scanning the shelves once for the whole catalogue. */
    private static java.util.Map<Item, Integer> saleStock(ServerLevel level, Building site) {
        var stock = new HashMap<Item, Integer>();
        for (var chest : Shops.chests(level, site)) {
            for (int i = 0; i < chest.getContainerSize(); i++) {
                var stack = chest.getItem(i);
                if (!stack.isEmpty()
                        && ModComponents.isMarked(stack)
                        && !HouseholdStorage.forRestock(stack))
                    stock.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }
        return stock;
    }

    private static void industry(
            List<Batch> orders,
            ServerLevel level,
            Village village,
            Building site,
            Profession role) {
        record Request(Batch batch, int demand) {}
        List<Request> available = new ArrayList<>();
        var stock = saleStock(level, site);
        for (var recipe : IndustryRecipes.forProfession(role)) {
            int limit =
                    role == Profession.BLACKSMITH
                            ? village.defense.stockLimit(site, recipe.item())
                            : recipe.count() == 1 ? 1 : recipe.count() * 2;
            if (stock.getOrDefault(recipe.item(), 0) >= limit) continue;
            var product = new ItemStack(recipe.item(), recipe.count());
            available.add(
                    new Request(
                            new Batch(product, ItemStack.EMPTY, recipe.inputs()),
                            demand(village, role, product)));
        }
        available.sort(Comparator.comparingInt(Request::demand).reversed());
        boolean requestedOnly =
                role != Profession.BLACKSMITH
                        && !available.isEmpty()
                        && available.getFirst().demand() > 0;
        for (var request : available) {
            if (requestedOnly && request.demand() <= 0) break;
            orders.add(request.batch());
        }
    }

    private static int demand(Village village, Profession role, ItemStack sample) {
        if (role == Profession.BLACKSMITH) return sample.is(Items.IRON_INGOT) ? 1 : 0;
        if (role == Profession.ARMORER && MunicipalSupply.wantedByGuard(village, sample)) return 4;
        int count = 0;
        for (var resident : village.residents()) {
            var job = resident.getProfession();
            if (WorkGoals.toolFor(job).matches(sample)
                            && (!resident.hasTool() || IndustryRecipes.worn(resident.getTool()))
                    || job == Profession.HUNTER && (sample.is(Items.BOW) || sample.is(Items.ARROW))
                    || job == Profession.HERBALIST && sample.is(Items.SHEARS)
                    || job == Profession.DAIRYMAN && sample.is(Items.BUCKET)) count++;
        }
        return count;
    }
}
