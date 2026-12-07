package com.eli.townsfolk.village.food;

import static com.eli.townsfolk.village.food.DrinkProduction.*;

import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.food.DrinkWork.Task;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.logistics.WorkSupplies.Input;
import com.eli.townsfolk.world.LoadedChunks;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * Operate Vinery 1.5 / Brewery 2.1 using the same sided inventories and block interactions as
 * players. All timers and all final drink stacks belong to the native block entities.
 */
public final class NativeDrinks {
    private static final String BOTTLE = "vinery:wine_bottle";
    private static final String MUG = "brewery:beer_mug";
    private static final String BARREL = "vinery:fermentation_barrel";
    private static final String POT = "vinery:grapevine_pot";
    private static final String APPLE_PRESS = "vinery:apple_press";
    private static final String APPLE_MASH = "vinery:apple_mash";
    private static final String APPLE_JUICE = "vinery:apple_juice";
    private static final String DRIED = "brewery:dried_barley";
    private static final String BARLEY = "farm_and_charm:barley";
    private static final String MATERIALS = "village.drink.ingredients";
    private static final String MANUAL = "village.drink.manual";
    private final DrinkWork work;
    private final ServerLevel level;
    private final Building site;
    private final Map<Item, Integer> available = new HashMap<>();

    NativeDrinks(DrinkWork work) {
        this.work = work;
        level = work.level;
        site = work.site;
    }

    private static Object property(BlockState state, String key) {
        var property = state.getBlock().getStateDefinition().getProperty(key);
        return property == null ? null : state.getValue(property);
    }

    public static int number(BlockState state, String key) {
        return property(state, key) instanceof Integer n ? n : -1;
    }

    private static String text(BlockState state, String key) {
        var value = property(state, key);
        return value instanceof StringRepresentable named
                ? named.getSerializedName()
                : String.valueOf(value);
    }

    private int count(Item item) {
        if (item == Items.AIR) return 0;
        return available.computeIfAbsent(item, it -> work.available(s -> s.is(it)));
    }

    Task next(boolean brewer) {
        List<BlockPos> stations =
                site.workstations.stream()
                        .filter(work::free)
                        .filter(
                                p ->
                                        brewer
                                                ? beerStation(level.getBlockState(p))
                                                : wineStation(level.getBlockState(p)))
                        .toList();
        if (stations.isEmpty()) return null;
        for (var pos : stations) {
            var state = level.getBlockState(pos);
            if (brewer && text(state, "liquid").equals("beer")) {
                var machine = level.getBlockEntity(pos);
                if (machine == null) continue;
                ItemStack output =
                        ItemStack.parseOptional(
                                level.registryAccess(),
                                machine.saveWithoutMetadata(level.registryAccess())
                                        .getCompound("beer"));
                // Leave other player-made spirits in their kettle. Only native beer takes a mug.
                if (!beer(output)) {
                    work.waiting(MANUAL);
                    continue;
                }
                if (work.room(output.copyWithCount(1)) && work.need(item(MUG), "village.drink.mug"))
                    return work.at(pos, () -> work.interact(pos, s -> s.is(item(MUG)), false));
            } else if (!brewer
                    && id(state).equals(BARREL)
                    && level.getBlockEntity(pos) instanceof WorldlyContainer barrel
                    && barrel.getContainerSize() == 6
                    && wine(barrel.getItem(5))) {
                Task collect = collect(pos, barrel, 5, DrinkProduction::wine, true);
                if (collect != null) return collect;
            } else if (!brewer
                    && id(state).equals(APPLE_PRESS)
                    && level.getBlockEntity(pos) instanceof WorldlyContainer press
                    && press.getContainerSize() == 4
                    && press.getItem(3).is(item(APPLE_JUICE))) {
                Task collect = collectAppleJuice(pos, press);
                if (collect != null) return collect;
            }
        }
        if (Shops.count(level, site, brewer ? DrinkProduction::beer : DrinkProduction::wine)
                >= 24) {
            work.waiting("text.townsfolk.services.stock_full");
            return null;
        }
        for (var pos : stations) {
            if (brewer && text(level.getBlockState(pos), "liquid").equals("beer")) continue;
            if (!brewer && !id(level.getBlockState(pos)).equals(BARREL)) continue;
            Task task = brewer ? brewery(pos) : winery(pos);
            if (task != null) return task;
        }
        if (!brewer) {
            if (Shops.count(level, site, DrinkProduction::juice) >= 12) {
                work.waiting("text.townsfolk.services.stock_full");
                return null;
            }
            for (var pos : stations)
                if (id(level.getBlockState(pos)).equals(APPLE_PRESS)) {
                    Task task = applePress(pos);
                    if (task != null) return task;
                }
            for (var pos : stations)
                if (id(level.getBlockState(pos)).equals(POT)) {
                    Task task = press(pos);
                    if (task != null) return task;
                }
        }
        return null;
    }

    private Task collect(
            BlockPos pos,
            WorldlyContainer machine,
            int slot,
            Predicate<ItemStack> accepts,
            boolean sale) {
        var stack = machine.getItem(slot);
        if (stack.isEmpty()
                || !accepts.test(stack)
                || !machine.canTakeItemThroughFace(slot, stack, Direction.DOWN)
                || !(sale
                        ? work.room(stack)
                        : WorkSupplies.room(work.folk.services.supplies, stack))) return null;
        return work.at(
                pos,
                () -> {
                    if (level.getBlockEntity(pos) != machine) return;
                    ItemStack current = machine.getItem(slot);
                    if (current.isEmpty()
                            || !accepts.test(current)
                            || !machine.canTakeItemThroughFace(slot, current, Direction.DOWN)
                            || !(sale
                                    ? work.room(current)
                                    : WorkSupplies.room(work.folk.services.supplies, current)))
                        return;
                    ItemStack result = machine.removeItem(slot, current.getCount());
                    machine.setChanged();
                    if (sale) work.sell(result);
                    else WorkSupplies.keep(work.folk, result);
                });
    }

    private Task insert(
            BlockPos pos,
            WorldlyContainer machine,
            int slot,
            Direction side,
            Item item,
            String reason) {
        return insert(pos, machine, slot, side, item, reason, () -> true);
    }

    private Task insert(
            BlockPos pos,
            WorldlyContainer machine,
            int slot,
            Direction side,
            Item item,
            String reason,
            BooleanSupplier stillValid) {
        if (item == Items.AIR
                || !machine.getItem(slot).isEmpty()
                || !machine.canPlaceItemThroughFace(slot, new ItemStack(item), side)
                || !work.need(item, reason)) return null;
        return work.at(
                pos,
                () -> {
                    if (level.getBlockEntity(pos) != machine
                            || !machine.getItem(slot).isEmpty()
                            || !stillValid.getAsBoolean()) return;
                    ItemStack input =
                            WorkSupplies.take(work.folk.services.supplies, s -> s.is(item), 1);
                    if (input.isEmpty()) return;
                    if (!machine.canPlaceItemThroughFace(slot, input, side)) {
                        WorkSupplies.keep(work.folk, input);
                        return;
                    }
                    work.cost(input);
                    machine.setItem(slot, input);
                    machine.setChanged();
                });
    }

    private boolean applePressIntact(BlockPos pos) {
        return site.ownsPointsAt(pos.above())
                && applePressHalf(level.getBlockState(pos), DoubleBlockHalf.LOWER)
                && applePressHalf(level.getBlockState(pos.above()), DoubleBlockHalf.UPPER);
    }

    // The same press also processes honeycomb. Do not mix the two lines or spend the player's
    // bottle.
    private boolean appleBatch(BlockPos pos, WorldlyContainer press) {
        return applePressIntact(pos)
                && press.getContainerSize() == 4
                && (press.getItem(0).isEmpty() || press.getItem(0).is(Items.APPLE))
                && (press.getItem(1).isEmpty() || press.getItem(1).is(item(APPLE_MASH)))
                && (press.getItem(2).isEmpty() || press.getItem(2).is(item(BOTTLE)))
                && press.getItem(3).isEmpty();
    }

    private Task applePress(BlockPos pos) {
        if (!applePressIntact(pos)) {
            work.waiting("village.drink.press_incomplete");
            return null;
        }
        if (!(level.getBlockEntity(pos) instanceof WorldlyContainer press)
                || !appleBatch(pos, press)
                || !press.canPlaceItemThroughFace(0, new ItemStack(Items.APPLE), Direction.NORTH)
                || !press.canPlaceItemThroughFace(
                        1, new ItemStack(item(APPLE_MASH)), Direction.NORTH)) {
            work.waiting(MANUAL);
            return null;
        }
        boolean processing = !press.getItem(0).isEmpty() || !press.getItem(1).isEmpty();
        if (!processing && count(Items.APPLE) == 0) {
            work.waiting("village.drink.apples");
            return null;
        }
        if (press.getItem(2).isEmpty()) {
            return insert(
                    pos,
                    press,
                    2,
                    Direction.NORTH,
                    item(BOTTLE),
                    "village.drink.wine_bottle",
                    () -> appleBatch(pos, press));
        }
        if (processing) {
            work.waiting("village.drink.pressing");
            return null;
        }
        return insert(
                pos,
                press,
                0,
                Direction.NORTH,
                Items.APPLE,
                "village.drink.apples",
                () ->
                        appleBatch(pos, press)
                                && press.getItem(1).isEmpty()
                                && press.getItem(2).is(item(BOTTLE)));
    }

    private boolean reserveAppleJuice() {
        if (work.folk.services.supplies.countItem(item(APPLE_JUICE)) >= 2
                || Shops.count(level, site, DrinkProduction::wine) >= 24) return false;
        for (var p : site.workstations) {
            if (!LoadedChunks.contains(level, p) || !id(level.getBlockState(p)).equals(BARREL))
                continue;
            var barrel = level.getBlockEntity(p);
            if (barrel == null) continue;
            var data = barrel.saveWithoutMetadata(level.registryAccess());
            if (data.getInt("FluidLevel") == 0 || data.getString("JuiceType").equals("apple"))
                return true;
        }
        return false;
    }

    private boolean juiceReady(BlockPos pos, WorldlyContainer press, boolean reserve) {
        if (!applePressIntact(pos) || level.getBlockEntity(pos) != press) return false;
        var juice = press.getItem(3);
        if (!juice.is(item(APPLE_JUICE)) || !press.canTakeItemThroughFace(3, juice, Direction.DOWN))
            return false;
        var one = juice.copyWithCount(1);
        if (!reserve) return work.room(one);
        if (WorkSupplies.room(work.folk.services.supplies, one)) return true;
        work.waiting("text.townsfolk.services.stock_full");
        return false;
    }

    private Task collectAppleJuice(BlockPos pos, WorldlyContainer press) {
        boolean reserve = reserveAppleJuice();
        if (!juiceReady(pos, press, reserve)) return null;
        return work.at(
                pos,
                () -> {
                    if (!juiceReady(pos, press, reserve)) return;
                    ItemStack bottle = press.removeItem(3, 1);
                    press.setChanged();
                    if (reserve) WorkSupplies.keep(work.folk, bottle);
                    else work.sell(bottle);
                });
    }

    private Task press(BlockPos pos) {
        var state = level.getBlockState(pos);
        int stage = number(state, "stage");
        if (stage == 6) {
            if (!work.need(item(BOTTLE), "village.drink.wine_bottle")
                    || !work.room(new ItemStack(item("vinery:red_grapejuice")))) return null;
            return work.at(pos, () -> work.interact(pos, s -> s.is(item(BOTTLE)), false));
        }
        if (stage >= 3 && stage < 6)
            return work.at(pos, () -> state.getBlock().fallOn(level, state, pos, work.folk, 0f));
        int stored = number(state, "storage");
        if (stage < 0 || stored < 0 || stored >= 6) return null;
        Item fruit = stored > 0 ? grape(text(state, "type")) : chooseGrapes();
        if (fruit == Items.AIR || !work.need(fruit, "village.drink.grapes")) {
            work.waiting("village.drink.grapes");
            return null;
        }
        return work.at(pos, () -> work.interact(pos, s -> s.is(fruit), false));
    }

    private static Item grape(String type) {
        String[] parts = type.split("_", 2);
        return item(
                "vinery:"
                        + (parts.length == 1
                                ? parts[0] + "_grape"
                                : parts[0] + "_grapes_" + parts[1]));
    }

    private Item chooseGrapes() {
        Item best = Items.AIR;
        int most = 0;
        for (String type :
                List.of(
                        "red",
                        "white",
                        "savanna_red",
                        "savanna_white",
                        "taiga_red",
                        "taiga_white",
                        "jungle_red",
                        "jungle_white")) {
            Item fruit = grape(type);
            int stock = count(fruit);
            if (stock > most) {
                most = stock;
                best = fruit;
            }
            if (most >= 6) break;
        }
        return best;
    }

    private static Item juiceFor(String type) {
        if (type.equals("apple")) return item(APPLE_JUICE);
        if (type.isEmpty()) return Items.AIR;
        return item("vinery:" + type.replace("_general", "") + "_grapejuice");
    }

    private Task winery(BlockPos pos) {
        var be = level.getBlockEntity(pos);
        if (!(be instanceof WorldlyContainer barrel) || barrel.getContainerSize() != 6) {
            work.waiting(MANUAL);
            return null;
        }
        var data = be.saveWithoutMetadata(level.registryAccess());
        if (data.getInt("FermentationTime") > 0 || !barrel.getItem(0).isEmpty()) {
            work.waiting("village.drink.fermenting");
            return null;
        }
        int fluid = data.getInt("FluidLevel");
        String juice = data.getString("JuiceType");
        for (var batch : recipes()) {
            if (batch.beer || fluid > 0 && !batch.juice.equals(juice)) continue;
            if (fluid < batch.volume && count(juiceFor(batch.juice)) == 0) continue;
            List<Item> needed = missing(batch, barrel, 1);
            if (needed == null) continue;
            if (fluid < batch.volume)
                return insert(
                        pos, barrel, 0, Direction.UP, juiceFor(batch.juice), "village.drink.juice");
            if (batch.bottle && barrel.getItem(4).isEmpty())
                return insert(
                        pos, barrel, 4, Direction.UP, item(BOTTLE), "village.drink.wine_bottle");
            if (needed.isEmpty()) {
                work.waiting("village.drink.fermenting");
                return null;
            }
            for (int slot = 1; slot <= 3; slot++)
                if (barrel.getItem(slot).isEmpty())
                    return insert(pos, barrel, slot, Direction.NORTH, needed.getFirst(), MATERIALS);
        }
        if (site.workstations.stream()
                .anyMatch(
                        p ->
                                LoadedChunks.contains(level, p)
                                        && (fluid == 0 && id(level.getBlockState(p)).equals(POT)
                                                || (fluid == 0 || juice.equals("apple"))
                                                        && id(level.getBlockState(p))
                                                                .equals(APPLE_PRESS)))) return null;
        work.waiting(fluid == 0 ? "village.drink.juice_recipe" : MATERIALS);
        return null;
    }

    private boolean part(BlockPos pos, String part) {
        return site.ownsPointsAt(pos)
                && LoadedChunks.contains(level, pos)
                && id(level.getBlockState(pos)).equals("brewery:" + part);
    }

    private Task brewery(BlockPos pos) {
        var kettle = level.getBlockState(pos);
        var be = level.getBlockEntity(pos);
        if (!(be instanceof Container machine)
                || machine.getContainerSize() != 3
                || !kettle.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            work.waiting(MANUAL);
            return null;
        }
        Direction facing = kettle.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockPos timer = pos.relative(facing.getOpposite());
        BlockPos whistle = pos.relative(facing.getCounterClockWise());
        BlockPos oven = timer.relative(facing.getCounterClockWise());
        if (!part(timer, "brew_timer")
                || !part(oven, "brew_oven")
                || !part(whistle, "brew_whistle")
                || !part(pos.above(), "brew_kettle_top")) {
            work.waiting("village.drink.incomplete");
            return null;
        }
        String liquid = text(kettle, "liquid");
        String heat = text(level.getBlockState(oven), "heat");
        boolean started = be.saveWithoutMetadata(level.registryAccess()).getBoolean("started");
        if (started && Boolean.TRUE.equals(property(level.getBlockState(timer), "time")))
            return timer(pos, timer);
        if (started && liquid.equals("overflowing")) {
            if (!work.need(Items.BUCKET, "village.drink.bucket")) return null;
            return work.at(pos, () -> work.interact(pos, s -> s.is(Items.BUCKET), false));
        }
        if (started && heat.equals("weak")) return light(pos, oven);
        if (started && liquid.equals("filled")) {
            work.waiting("village.drink.brewing");
            return null;
        }
        List<Item> needed = null;
        for (var batch : recipes()) {
            if (!batch.beer) continue;
            needed = missing(batch, machine, 0);
            if (needed != null) break;
        }
        if (needed == null && !started) {
            Task dry = dryBarley();
            if (dry != null) return dry;
            work.waiting("village.drink.beer_recipe");
            return null;
        }
        if (liquid.equals("empty") || liquid.equals("drained")) {
            if (count(Items.WATER_BUCKET) == 0) {
                for (BlockPos water : site.workstations) {
                    if (!work.free(water)) continue;
                    var state = level.getBlockState(water);
                    if (state.is(Blocks.WATER)
                            && state.getFluidState().isSource()
                            && state.getBlock() instanceof BucketPickup source) {
                        if (!work.need(Items.BUCKET, "village.drink.bucket")) return null;
                        return work.at(
                                water,
                                () -> {
                                    ItemStack empty =
                                            WorkSupplies.take(
                                                    work.folk.services.supplies,
                                                    s -> s.is(Items.BUCKET),
                                                    1);
                                    if (empty.isEmpty()) return;
                                    ItemStack filled =
                                            source.pickupBlock(null, level, water, state);
                                    WorkSupplies.keep(work.folk, filled.isEmpty() ? empty : filled);
                                });
                    }
                }
            }
            if (!work.need(Items.WATER_BUCKET, "village.drink.water")) return null;
            return work.at(pos, () -> work.interact(pos, s -> s.is(Items.WATER_BUCKET), false));
        }
        if (started || !liquid.equals("filled")) return null;
        if (!needed.isEmpty()) {
            Item next = needed.getFirst();
            if (!work.need(next, MATERIALS)) return null;
            var snapshot = WorkSupplies.copy(machine);
            return work.at(
                    pos,
                    () -> {
                        if (level.getBlockEntity(pos) != machine) return;
                        for (int i = 0; i < 3; i++)
                            if (!ItemStack.matches(snapshot.getItem(i), machine.getItem(i))) return;
                        work.interact(pos, s -> s.is(next), false);
                        be.setChanged();
                    });
        }
        if (heat.equals("off") || heat.equals("weak")) return light(pos, oven);
        return timer(pos, timer);
    }

    private Task light(BlockPos pos, BlockPos oven) {
        Predicate<ItemStack> fuel = s -> s.is(Items.COAL) || s.is(Items.CHARCOAL);
        if (!work.need(new Input(fuel, 1), "village.drink.fuel")) return null;
        return work.new Task(pos, oven, () -> work.interact(oven, fuel, false));
    }

    private Task timer(BlockPos pos, BlockPos timer) {
        return work.new Task(pos, timer, () -> work.interact(timer, null, true));
    }

    private Task dryBarley() {
        for (var pos : site.workstations) {
            if (!work.free(pos)
                    || !id(level.getBlockState(pos)).startsWith("farm_and_charm:silo_")
                    || !(level.getBlockEntity(pos) instanceof WorldlyContainer silo)) continue;
            for (var i : silo.getSlotsForFace(Direction.DOWN))
                if (silo.getItem(i).is(item(DRIED)))
                    return collect(pos, silo, i, s -> s.is(item(DRIED)), false);
            int[] inputs = silo.getSlotsForFace(Direction.UP);
            for (var i : inputs)
                if (silo.getItem(i).is(item(BARLEY))) {
                    work.waiting("village.drink.drying");
                    return null;
                }
            for (var i : inputs)
                if (silo.getItem(i).isEmpty() && count(item(BARLEY)) > 0)
                    return insert(pos, silo, i, Direction.UP, item(BARLEY), MATERIALS);
        }
        return null;
    }

    /**
     * Respect ingredients already inserted by a player. A repeated ingredient needs two distinct
     * units.
     */
    private List<Item> missing(Batch batch, Container machine, int start) {
        List<Ingredient> remaining = new ArrayList<>(batch.ingredients);
        for (int i = start; i < start + 3; i++) {
            ItemStack stack = machine.getItem(i);
            if (stack.isEmpty()) continue;
            var match = remaining.stream().filter(ingredient -> ingredient.test(stack)).findFirst();
            if (match.isEmpty()) return null;
            remaining.remove(match.get());
        }
        List<Item> needed = new ArrayList<>();
        for (var ingredient : remaining) {
            Item candidate = null;
            for (var option : ingredient.getItems()) {
                var item = option.getItem();
                if (ingredient.test(option)
                        && count(item) > java.util.Collections.frequency(needed, item)) {
                    candidate = item;
                    break;
                }
            }
            if (candidate == null) return null;
            needed.add(candidate);
        }
        return needed;
    }

    private record Batch(
            boolean beer,
            List<Ingredient> ingredients,
            String juice,
            int volume,
            boolean bottle,
            int priority) {}

    private static final Map<RecipeManager, List<Batch>> CACHE = new WeakHashMap<>();

    /**
     * The serializer exposes juice variety, fluid amount and material without a hard class
     * dependency. Each server resources reload supplies a new recipe manager.
     */
    private List<Batch> recipes() {
        return CACHE.computeIfAbsent(
                level.getRecipeManager(),
                manager -> {
                    List<Batch> batches = new ArrayList<>();
                    var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
                    for (var holder : manager.getRecipes()) {
                        var recipe = holder.value();
                        String key =
                                String.valueOf(
                                        BuiltInRegistries.RECIPE_SERIALIZER.getKey(
                                                recipe.getSerializer()));
                        boolean brew = key.equals("brewery:brewing");
                        if (!brew && !key.equals("vinery:wine_fermentation")) continue;
                        var output = recipe.getResultItem(level.registryAccess());
                        var ingredients = recipe.getIngredients();
                        if (ingredients.isEmpty()
                                || ingredients.size() > 3
                                || !(brew ? beer(output) : wine(output))) continue;
                        var encoded = Recipe.CODEC.encodeStart(ops, recipe).result();
                        if (encoded.isEmpty() || !encoded.get().isJsonObject()) continue;
                        var json = encoded.get().getAsJsonObject();
                        if (brew) {
                            if (!json.has("material")
                                    || !json.get("material").getAsString().equalsIgnoreCase("WOOD"))
                                continue;
                            batches.add(
                                    new Batch(
                                            true,
                                            List.copyOf(ingredients),
                                            "",
                                            0,
                                            false,
                                            id(output).equals("brewery:beer_barley")
                                                    ? 0
                                                    : id(output).equals("brewery:beer_hops")
                                                            ? 2
                                                            : 1));
                        } else {
                            if (!json.has("juice") || !json.has("wine_bottle")) continue;
                            var juice = json.getAsJsonObject("juice");
                            if (!juice.has("type")
                                    || !juice.has("amount")
                                    || !json.getAsJsonObject("wine_bottle").has("required"))
                                continue;
                            batches.add(
                                    new Batch(
                                            false,
                                            List.copyOf(ingredients),
                                            juice.get("type").getAsString(),
                                            juice.get("amount").getAsInt(),
                                            json.getAsJsonObject("wine_bottle")
                                                    .get("required")
                                                    .getAsBoolean(),
                                            switch (id(output)) {
                                                case "vinery:red_wine", "vinery:apple_cider" -> 0;
                                                default -> ingredients.size();
                                            }));
                        }
                    }
                    batches.sort(Comparator.comparingInt(Batch::priority));
                    return List.copyOf(batches);
                });
    }
}
