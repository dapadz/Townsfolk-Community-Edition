package com.eli.townsfolk.village.food;

import static com.eli.townsfolk.village.food.DrinkProduction.*;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.VineyardRoutes;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.farming.FarmPlots;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.logistics.WorkSupplies.Input;
import com.eli.townsfolk.world.LoadedChunks;
import com.mojang.authlib.GameProfile;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/** One physical trip at a time. A multiblock station is locked by its controller. */
public final class DrinkWork {
    private static final GameProfile OPERATOR =
            new GameProfile(UUID.fromString("69efb953-a010-4326-976f-2e5ad68bd663"), "[TFCellar]");
    private static final Map<ServerLevel, Map<BlockPos, Long>> BUSY = new WeakHashMap<>();
    private final Map<BlockPos, Long> busy;
    final TownsfolkEntity folk;
    final ServerLevel level;
    final Building site;
    private final boolean brewer;
    private String reason;
    private Task pickup;

    public static boolean reserved(ServerLevel level, BlockPos pos) {
        var locks = BUSY.get(level);
        return locks != null && locks.getOrDefault(pos, 0L) > level.getGameTime();
    }

    private DrinkWork(TownsfolkEntity folk, Building site) {
        this.folk = folk;
        this.level = (ServerLevel) folk.level();
        this.site = site;
        this.brewer = folk.getProfession() == Profession.BREWER;
        this.busy = BUSY.computeIfAbsent(level, key -> new HashMap<>());
        busy.values().removeIf(until -> until <= level.getGameTime());
    }

    public static boolean handles(Profession profession) {
        return profession == Profession.VINE_GROWER
                || profession == Profession.WINEMAKER
                || profession == Profession.BREWER;
    }

    public static Task next(TownsfolkEntity folk, Building site) {
        DrinkWork plan = new DrinkWork(folk, site);
        Task task = plan.select();
        if (task == null) {
            folk.setWorkStatus(
                    Text.t(plan.reason == null ? "village.harvest.growing" : plan.reason));
            return null;
        }
        plan.busy.put(task.controller, task.expires);
        return task;
    }

    public final class Task {
        private final BlockPos controller, target;
        private final BlockState before, atTarget;
        private final long expires = level.getGameTime() + 3700;
        private final Runnable action;

        Task(BlockPos controller, BlockPos target, Runnable action) {
            this.controller = controller;
            this.target = target;
            this.before = level.getBlockState(controller);
            this.atTarget = level.getBlockState(target);
            this.action = action;
        }

        public BlockPos target() {
            return target;
        }

        public void release() {
            busy.remove(controller, expires);
        }

        public void blocked() {
            busy.put(controller, level.getGameTime() + 400);
        }

        public void perform() {
            if (busy.getOrDefault(controller, 0L) != expires) return;
            try {
                if (LoadedChunks.contains(level, controller)
                        && LoadedChunks.contains(level, target)
                        && level.getBlockState(controller) == before
                        && level.getBlockState(target) == atTarget) action.run();
            } finally {
                release();
            }
        }
    }

    boolean free(BlockPos pos) {
        return !busy.containsKey(pos)
                && site.ownsPointsAt(pos)
                && LoadedChunks.contains(level, pos);
    }

    Task at(BlockPos pos, Runnable action) {
        return new Task(pos, pos, action);
    }

    void waiting(String message) {
        if (reason == null) reason = message;
    }

    private Task select() {
        boolean grower = folk.getProfession() == Profession.VINE_GROWER;
        if (!grower) {
            Task processing =
                    (brewer ? prefersBeerStation() : prefersWineStation())
                            ? new NativeDrinks(this).next(brewer)
                            : basicBatch();
            if (processing != null) return processing;
        }
        if (site.type == BuildingType.VINEYARD || brewer) {
            Task plant = field();
            if (plant != null) return plant;
        }
        return pickup;
    }

    /**
     * Fetch unmarked donations at the actual chest. Shop and loan requests use the normal supply
     * path.
     */
    boolean need(Input input, String missing) {
        if (WorkSupplies.count(folk.services.supplies, input.matches()) >= input.count())
            return true;
        if (pickup != null) return false;
        if (WorkSupplies.count(folk.inventory, input.matches()) == 0) {
            for (BlockPos chest : site.containers) {
                if (!free(chest) || NavigationTargets.atInteraction(folk, chest, null, 2.8))
                    continue;
                var source = StorageAccess.container(level, chest);
                if (source != null
                        && WorkSupplies.count(
                                        source,
                                        s -> !ModComponents.isMarked(s) && input.matches().test(s))
                                > 0) {
                    pickup = at(chest, () -> WorkSupplies.obtain(folk, site, input));
                    return false;
                }
            }
        }
        if (WorkSupplies.obtain(folk, site, input)) return true;
        waiting(missing);
        return false;
    }

    boolean need(Item item, String message) {
        return item != Items.AIR && need(Input.of(item, 1), message);
    }

    int available(Predicate<ItemStack> match) {
        return WorkSupplies.available(folk, site, match);
    }

    boolean room(ItemStack stack) {
        if (WorkSupplies.outputRoom(folk, site, stack)) return true;
        waiting("text.townsfolk.services.stock_full");
        return false;
    }

    void cost(ItemStack input) {
        if (folk.getVillage() != null) folk.getVillage().economy.useForWork(folk, input);
    }

    void sell(ItemStack output) {
        WorkSupplies.product(folk, site, output);
        folk.addXp(8);
    }

    private Task basicBatch() {
        BlockPos barrel =
                site.containers.stream()
                        .filter(this::free)
                        .filter(p -> level.getBlockState(p).is(Blocks.BARREL))
                        .findFirst()
                        .orElse(null);
        if (barrel == null) return null;
        ItemStack result =
                brewer
                        ? new ItemStack(ModItems.MUG_OF_BEER.get(), 2)
                        : new ItemStack(ModItems.WINE.get());
        if (Shops.count(level, site, brewer ? DrinkProduction::beer : DrinkProduction::wine)
                >= 24) {
            waiting("text.townsfolk.services.stock_full");
            return null;
        }
        List<Input> recipe =
                brewer
                        ? List.of(new Input(DrinkProduction::hops, 2), Input.of(Items.WHEAT, 3))
                        : List.of(
                                new Input(DrinkProduction::grapes, 2),
                                Input.of(Items.GLASS_BOTTLE, 1));
        if (!need(recipe.getFirst(), brewer ? "village.drink.hops" : "village.drink.grapes")
                || !need(recipe.getLast(), brewer ? "village.drink.wheat" : "village.drink.bottle")
                || !room(result)) return null;
        return at(
                barrel,
                () -> {
                    ItemStack made = WorkSupplies.craft(folk, site, recipe, result);
                    if (!made.isEmpty()) sell(made);
                });
    }

    private boolean soil(BlockState state) {
        return brewer ? FarmPlots.soil(state) : vineSoil(state);
    }

    private Task field() {
        BlockPos empty = null, lattice = null;
        for (BlockPos station : site.workstations) {
            if (!free(station)) continue;
            BlockPos pos = soil(level.getBlockState(station)) ? station.above() : station;
            if (!free(pos)) continue;
            BlockState plant = level.getBlockState(pos);
            if (plant.isAir()) {
                if (empty == null
                        && soil(level.getBlockState(pos.below()))
                        && (brewer
                                || !prefersWineStation()
                                || level.getBlockState(pos.below())
                                        .isSolidRender(level, pos.below()))
                        && (brewer || VineyardRoutes.canPlant(folk, site, pos, false))) empty = pos;
                continue;
            }
            if (plant.is(brewer ? ModBlocks.HOP_CROP.get() : ModBlocks.GRAPE_CROP.get())
                    && plant.getBlock() instanceof CropBlock crop
                    && crop.isMaxAge(plant)) {
                ItemStack yield =
                        brewer
                                ? new ItemStack(ModItems.HOPS.get(), 2)
                                : new ItemStack(ModItems.GRAPES.get(), 3);
                if (!room(yield) && !WorkSupplies.room(folk.services.supplies, yield)) continue;
                return at(
                        pos,
                        () -> {
                            if (level.setBlock(pos, crop.getStateForAge(0), 3)) harvest(yield);
                        });
            }
            String name = id(plant);
            boolean supported =
                    brewer
                            ? name.equals("brewery:hops_crop")
                                    || name.equals("brewery:hops_crop_body")
                            : vine(plant) && name.startsWith("vinery:");
            if (!supported) continue;
            int age = NativeDrinks.number(plant, "age");
            if (age == 0 && name.endsWith("_lattice")) lattice = pos;
            if (age < (brewer ? 4 : 3)) continue;
            if (folk.inventoryFull()
                    && folk.services.supplies.getItems().stream().noneMatch(ItemStack::isEmpty)) {
                waiting("text.townsfolk.services.stock_full");
                continue;
            }
            return at(
                    pos,
                    () -> {
                        AABB around = new AABB(pos).inflate(1.0);
                        List<ItemEntity> old = level.getEntitiesOfClass(ItemEntity.class, around);
                        interact(pos, null, brewer);
                        for (ItemEntity entity :
                                level.getEntitiesOfClass(ItemEntity.class, around)) {
                            if (old.contains(entity)
                                    || !(brewer
                                            ? hops(entity.getItem())
                                            : grapes(entity.getItem()))) continue;
                            ItemStack stack = entity.getItem().copy();
                            entity.discard();
                            harvest(stack);
                        }
                    });
        }
        if (lattice != null) {
            Predicate<ItemStack> suitable =
                    s -> grapeSeed(s) && id(s).startsWith("vinery:") && id(s).contains("jungle");
            if (need(new Input(suitable, 1), "village.drink.seeds")) {
                BlockPos support = lattice;
                return at(support, () -> interact(support, suitable, false));
            }
        }
        if (empty == null) return null;
        BlockPos pos = empty;
        Predicate<ItemStack> suitable =
                s ->
                        !s.isEmpty()
                                && (brewer
                                        ? (prefersBeerStation()
                                                ? id(s).equals("brewery:hops")
                                                : s.is(ModItems.HOP_SEEDS.get()))
                                        : grapeSeed(s)
                                                && (!prefersWineStation()
                                                        || id(s).startsWith("vinery:")))
                                && s.getItem() instanceof BlockItem seed
                                && seed.getBlock().defaultBlockState().canSurvive(level, pos);
        if (!need(new Input(suitable, 1), "village.drink.seeds")) return null;
        return at(
                pos,
                () -> {
                    // A second resident may have entered the bed during the trip or the work
                    // animation.
                    if (!soil(level.getBlockState(pos.below()))
                            || !brewer && !VineyardRoutes.canPlant(folk, site, pos, true)) return;
                    ItemStack seed = WorkSupplies.take(folk.services.supplies, suitable, 1);
                    if (seed.isEmpty()) return;
                    if (level.setBlock(
                            pos, ((BlockItem) seed.getItem()).getBlock().defaultBlockState(), 3))
                        cost(seed);
                    else WorkSupplies.keep(folk, seed);
                });
    }

    private void harvest(ItemStack stack) {
        boolean nativeCrop =
                brewer ? id(stack).equals("brewery:hops") : id(stack).startsWith("vinery:");
        boolean compatible = nativeCrop == (brewer ? prefersBeerStation() : prefersWineStation());
        int reserve = nativeCrop ? 6 : 2;
        if (compatible && folk.getProfession() != Profession.VINE_GROWER) {
            int left = reserve - folk.services.supplies.countItem(stack.getItem());
            if (left > 0
                    && WorkSupplies.room(
                            folk.services.supplies,
                            stack.copyWithCount(Math.min(left, stack.getCount()))))
                WorkSupplies.keep(folk, stack.split(left));
        }
        if (!stack.isEmpty()) WorkSupplies.product(folk, site, stack);
        folk.addXp(3);
    }

    /**
     * Run the native block interaction, including any consumption, output components and changed
     * vessel.
     */
    void interact(BlockPos pos, Predicate<ItemStack> ingredient, boolean emptyHand) {
        var player = FakePlayerFactory.get(level, OPERATOR);
        if (!player.getInventory().isEmpty() || player.isCreative()) return;
        ItemStack hand =
                ingredient == null
                        ? ItemStack.EMPTY
                        : WorkSupplies.take(folk.services.supplies, ingredient, 1);
        if (ingredient != null && hand.isEmpty()) return;
        ItemStack original = hand.copy();
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        player.moveTo(folk.getX(), folk.getY(), folk.getZ(), folk.getYRot(), folk.getXRot());
        player.setItemInHand(InteractionHand.MAIN_HAND, hand);
        try {
            var state = level.getBlockState(pos);
            if (emptyHand) state.useWithoutItem(level, player, hit);
            else state.useItemOn(hand, level, player, InteractionHand.MAIN_HAND, hit);
        } finally {
            if (!original.isEmpty() && !ItemStack.matches(original, player.getMainHandItem()))
                cost(original);
            var inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                ItemStack stack = inventory.removeItemNoUpdate(i);
                if (stack.isEmpty()) continue;
                if (wine(stack) || beer(stack)) sell(stack);
                else if (juice(stack)
                        && (WorkSupplies.count(folk.services.supplies, DrinkProduction::juice) >= 2
                                || site.workstations.stream()
                                        .noneMatch(
                                                p ->
                                                        LoadedChunks.contains(level, p)
                                                                && id(level.getBlockState(p))
                                                                        .equals(
                                                                                "vinery:fermentation_barrel"))))
                    sell(stack);
                else WorkSupplies.keep(folk, stack);
            }
        }
    }
}
