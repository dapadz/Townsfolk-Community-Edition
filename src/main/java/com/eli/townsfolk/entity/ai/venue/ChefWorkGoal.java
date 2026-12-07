package com.eli.townsfolk.entity.ai.venue;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.food.KitchenRecipes;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** Manages the chef's use of ingredients and cooking stations. */
public final class ChefWorkGoal extends AbstractWorkGoal {
    private record Dish(ItemStack result, List<WorkSupplies.Input> ingredients) {
        Dish(ItemStack result, WorkSupplies.Input... ingredients) {
            this(result, List.of(ingredients));
        }
    }

    private final List<Dish> menu;
    private Dish dish;
    private int nextDish;
    private KitchenRecipes.Task task;
    private final List<Item> recent = new ArrayList<>();
    private boolean enoughMeals;
    private long nextSearch;
    private long waitUntil;
    private int lastHeld;

    public ChefWorkGoal(TownsfolkEntity folk) {
        this(folk, Profession.CHEF);
    }

    public ChefWorkGoal(TownsfolkEntity folk, Profession profession) {
        super(folk, profession);
        this.depositThreshold = 4;
        List<Dish> available = new ArrayList<>();
        available.add(
                new Dish(
                        new ItemStack(Items.PUMPKIN_PIE, 2),
                        WorkSupplies.Input.of(Items.PUMPKIN, 2),
                        WorkSupplies.Input.of(Items.EGG, 2),
                        WorkSupplies.Input.of(Items.SUGAR, 2)));
        available.add(
                new Dish(
                        new ItemStack(ModItems.FRIED_EGG.get(), 4),
                        WorkSupplies.Input.of(Items.EGG, 4)));
        available.add(
                new Dish(
                        new ItemStack(Items.BREAD, 3),
                        new WorkSupplies.Input(AgriculturalDemand::flour, 3)));
        available.add(
                new Dish(new ItemStack(Items.BREAD, 2), WorkSupplies.Input.of(Items.WHEAT, 6)));
        for (var pair : TradeTables.COOKABLE) {
            available.add(new Dish(new ItemStack(pair[1], 4), WorkSupplies.Input.of(pair[0], 4)));
        }
        available.add(
                new Dish(
                        new ItemStack(Items.MUSHROOM_STEW),
                        WorkSupplies.Input.of(Items.BROWN_MUSHROOM, 1),
                        WorkSupplies.Input.of(Items.RED_MUSHROOM, 1),
                        WorkSupplies.Input.of(Items.BOWL, 1)));
        menu = List.copyOf(available);
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        if (workplace == null || workplace.workstations.isEmpty() || workplace.containers.isEmpty())
            return null;
        long now = level().getGameTime();
        var village = requireVillage();
        enoughMeals = false;
        if (task != null && (!task.valid(level(), workplace) || isBlacklisted(task.pos())))
            task = null;
        // A ready serving still belongs on the shelf when another cook has reached the village
        // target.
        if (task == null)
            task = KitchenRecipes.pickup(level(), folk, workplace, this::isBlacklisted);
        if (task != null && task.pickup()) return task.pos();
        int target = AgriculturalDemand.mealTarget(level(), village, workplace);
        int ready =
                Shops.count(level(), workplace, VillageEconomy::meal)
                        + WorkSupplies.count(
                                folk.inventory,
                                s -> ModComponents.isMarked(s) && VillageEconomy.meal(s));
        if (ready >= target) {
            enoughMeals = true;
            return null;
        }
        if (task == null && dish == null && now >= nextSearch) {
            task = KitchenRecipes.plan(level(), folk, workplace, this::isBlacklisted, recent);
            if (task != null) {
                lastHeld = heldFor(task.inputs());
                waitUntil = now + 2200;
            }
        }
        if (task != null) {
            int held = heldFor(task.inputs());
            if (held > lastHeld
                    || village.deliveries.inTransit(folk)
                    || village.deliveries.order(level(), folk.getUUID()) != null)
                waitUntil = now + 2200;
            lastHeld = held;
            if (task.prepare(folk, workplace)) return task.pos();
            if (now < waitUntil) return null;
            // Keep every delivered item; another dish may be possible even after a supplier
            // disappears.
            task = null;
        }

        var station =
                workplace.workstations.stream()
                        .filter(chunkPosition -> LoadedChunks.contains(level(), chunkPosition))
                        .filter(pos -> !KitchenRecipes.station(state(pos)) && !isBlacklisted(pos))
                        .min(
                                java.util.Comparator.comparingDouble(
                                        pos -> pos.distSqr(folk.blockPosition())))
                        .orElse(null);
        if (station == null) {
            dish = null;
            nextSearch = now + 60;
            return null;
        }
        if (dish != null) {
            // FetchSupplyGoal can interrupt the work goal between individual purchases.
            int held = heldFor(dish);
            if (held > lastHeld
                    || village.deliveries.inTransit(folk)
                    || village.deliveries.order(level(), folk.getUUID()) != null)
                waitUntil = now + 2200;
            lastHeld = held;
            if (prepare(dish)) return station;
            if (now < waitUntil) return null;
            // A lost supplier must not stall this kitchen forever. Keep all paid ingredients.
            advanceMenu();
        }
        if (now < nextSearch) return null;
        nextSearch = now + 100;
        dish = selectDish();
        if (dish == null) {
            if (folk.getProfession() == Profession.CHEF)
                FetchSupplyGoal.request(folk, stack -> stack.is(Items.POTATO), 4, false);
            return null;
        }
        lastHeld = heldFor(dish);
        waitUntil = now + 2200;
        return prepare(dish) ? station : null;
    }

    private int heldFor(Dish recipe) {
        return heldFor(recipe.ingredients());
    }

    private int heldFor(List<WorkSupplies.Input> inputs) {
        int held = 0;
        for (var input : inputs) {
            held +=
                    Math.min(
                            input.count(),
                            WorkSupplies.count(folk.inventory, input.matches())
                                    + WorkSupplies.count(folk.services.supplies, input.matches()));
        }
        return held;
    }

    private void advanceMenu() {
        nextDish = (menu.indexOf(dish) + 1) % menu.size();
        dish = null;
        nextSearch = 0;
    }

    private @Nullable Dish selectDish() {
        boolean mess = folk.getProfession() == Profession.GUARD_COOK;
        List<ItemStack> available = new ArrayList<>();
        for (var chest : Shops.chests(level(), workplace)) {
            for (int i = 0; i < chest.getContainerSize(); i++) {
                var stack = chest.getItem(i);
                if (!stack.isEmpty() && (mess || !ModComponents.isMarked(stack)))
                    available.add(stack);
            }
        }
        // A completed batch can be started without looking at the village market.
        Dish local = chooseFrom(available);
        if (local != null || mess) return local;
        var village = requireVillage();
        // Inspect each loaded shelf once, not once for every ingredient of every dish.
        for (var seller : village.buildings.values()) {
            if (seller == workplace
                    || seller.shopBusy
                    || !Shops.isShopType(seller.type)
                    || Shops.isKeeperOf(village, seller, folk)
                    || Shops.keeper(village, seller) == null) continue;
            for (var pos : StorageAccess.positions(level(), seller.containers)) {
                var store = StorageAccess.container(level(), pos);
                if (store == null) continue;
                List<ItemStack> counted = new ArrayList<>();
                for (int i = 0; i < store.getContainerSize(); i++) {
                    var stack = store.getItem(i);
                    if (!VillageEconomy.saleStock(stack)
                            || counted.stream()
                                    .anyMatch(s -> ItemStack.isSameItemSameComponents(s, stack))
                            || menu.stream()
                                    .noneMatch(
                                            r ->
                                                    r.ingredients().stream()
                                                            .anyMatch(
                                                                    input ->
                                                                            input.matches()
                                                                                    .test(stack))))
                        continue;
                    counted.add(stack);
                    int amount = village.economy.forSale(level(), seller, pos, stack);
                    amount =
                            Math.min(
                                    amount,
                                    folk.spendable() / VillageEconomy.price(stack, 1, amount));
                    if (amount > 0) available.add(stack.copyWithCount(amount));
                }
            }
        }
        return chooseFrom(available);
    }

    private @Nullable Dish chooseFrom(List<ItemStack> available) {
        Dish first = null;
        for (int i = 0; i < menu.size(); i++) {
            Dish recipe = menu.get((nextDish + i) % menu.size());
            boolean enough = true;
            for (var input : recipe.ingredients()) {
                int count =
                        WorkSupplies.count(folk.inventory, input.matches())
                                + WorkSupplies.count(folk.services.supplies, input.matches());
                for (var stack : available) {
                    if (count >= input.count()) break;
                    if (input.matches().test(stack)) count += stack.getCount();
                }
                if (count < input.count()) {
                    enough = false;
                    break;
                }
            }
            if (!enough || !WorkSupplies.outputRoom(folk, workplace, recipe.result())) continue;
            if (heldFor(recipe) > 0) return recipe;
            if (first == null) first = recipe;
        }
        return first;
    }

    private boolean prepare(Dish recipe) {
        return WorkSupplies.outputRoom(folk, workplace, recipe.result())
                && recipe.ingredients().stream()
                        .allMatch(input -> WorkSupplies.obtain(folk, workplace, input));
    }

    @Override
    protected Component idleReason() {
        if (workplace != null && workplace.containers.isEmpty())
            return Text.t("village.economy.needs_chest");
        if (enoughMeals) return Text.t("village.kitchen.target");
        if (task != null && !task.pickup())
            return Text.t("village.kitchen.waiting_for", task.result().getDescription());
        if (dish != null) return Text.t("village.kitchen.ingredients");
        return Text.t("village.economy.kitchen_wait");
    }

    @Override
    protected int duration() {
        // Cleaning and laying out utensils shortens hands-on prep, never a mod appliance timer.
        if (task != null) return task.duration();
        return workplace != null && workplace.helpedToday(level()) ? 65 : 90;
    }

    @Override
    public void tick() {
        if (task != null
                && task.manual()
                && phase == Phase.ACT
                && workplace != null
                && target != null
                && task.pos().equals(target)
                && actionTimer % 4 == 0
                && withinReach(target)) task.operate(level(), folk, workplace);
        super.tick();
    }

    private void remember(Item food) {
        recent.addFirst(food);
        if (recent.size() > 5) recent.removeLast();
    }

    @Override
    protected void performAction(BlockPos pos) {
        if (task != null) {
            if (workplace != null
                    && task.pos().equals(pos)
                    && task.perform(level(), folk, workplace)) {
                if (!task.pickup()) remember(task.result());
            }
            task = null;
            nextSearch = 0;
            return;
        }
        if (dish == null
                || workplace == null
                || !workplace.workstations.contains(pos)
                || KitchenRecipes.station(state(pos))) return;
        ItemStack product = WorkSupplies.craft(folk, workplace, dish.ingredients(), dish.result());
        if (!product.isEmpty()) {
            remember(product.getItem());
            WorkSupplies.product(folk, workplace, product);
            advanceMenu();
            playSound(SoundEvents.FURNACE_FIRE_CRACKLE, 1, 1.1F);
        }
    }
}
