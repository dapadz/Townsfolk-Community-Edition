package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.GardenFlowers;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.Bank;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.Dairy;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.farming.FarmPlots;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.Orchard;
import com.eli.townsfolk.village.farming.RiceProcessing;
import com.eli.townsfolk.village.food.DrinkWork;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Production jobs share movement, supply reservation and atomic recipe commits. */
public final class ProfessionWorkGoal extends TownsfolkGoal {
    private static final double REACH = 2.8;

    private enum Job {
        FRUIT,
        CRAFT,
        STOCK,
        SEED,
        HERB,
        MUSHROOM,
        HONEY,
        DRINK,
        HARVEST_PLOT,
        PLANT,
        MILK,
        DAIRY,
        TRADE,
        BANK
    }

    private static final List<Item> GARDEN_FLOWERS =
            List.of(Items.POPPY, Items.DANDELION, Items.CORNFLOWER);
    private Building workplace;
    private BlockPos target;
    private Animal milkAnimal;
    private Dairy.Batch batch;
    private DrinkWork.Task drink;
    private Job job;
    private List<WorkSupplies.Input> inputs = List.of();
    private ItemStack output = ItemStack.EMPTY;
    private int retry, ticks, action;
    private int scanCursor;
    private final Profession profession;
    private static final Predicate<ItemStack> HERB = s -> s.is(ItemTags.FLOWERS);
    private static final Predicate<ItemStack> MUSHROOM = Hospital::mushroom;

    public ProfessionWorkGoal(TownsfolkEntity folk) {
        super(folk);
        profession = folk.getProfession();
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (--retry > 0) return false;
        retry = 100;
        if (phase() != Schedule.Activity.WORK
                || folk.isIll()
                || folk.isSleeping()
                || folk.isJailed()
                || folk.isUnderArrest()
                || folk.isChatting()
                || folk.getHunger() < 12
                || village() == null) return false;
        workplace = ProfessionBuildings.workplace(folk);
        if (workplace == null) return false;
        if (!ProfessionBuildings.equipped(level(), workplace)) {
            folk.setWorkStatus(ProfessionBuildings.missing(workplace));
            folk.workState = WorkState.SUPPLIES;
            return false;
        }
        target = null;
        milkAnimal = null;
        batch = null;
        inputs = List.of();
        output = ItemStack.EMPTY;
        if (folk.hasStockFor(workplace)) {
            target = Shops.stockPoint(level(), workplace, folk);
            if (target != null) {
                job = Job.STOCK;
                return true;
            }
        }
        if (profession == Profession.GARDENER && workplace.type == BuildingType.ORCHARD) {
            target = Orchard.next(level(), workplace, folk.blockPosition(), scanCursor++);
            if (target == null) {
                folk.setWorkStatus(Text.t("village.harvest.growing"));
                return false;
            }
            output = Orchard.crop(level(), workplace, target);
            job = Job.FRUIT;
        } else choose();
        if (target == null) {
            if (!DrinkWork.handles(profession))
                folk.setWorkStatus(Text.t("text.townsfolk.services.no_supplies"));
            return false;
        }
        if (!output.isEmpty() && !WorkSupplies.outputRoom(folk, workplace, output)) {
            folk.setWorkStatus(Text.t("text.townsfolk.services.stock_full"));
            return false;
        }
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        Village village = village();
        return target != null
                && ticks < 3600
                && phase() == Schedule.Activity.WORK
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isChatting()
                && folk.getHunger() >= 8
                && village != null
                && village.buildings.get(workplace.framePos.asLong()) == workplace;
    }

    @Override
    public void start() {
        ticks = 0;
        action = 0;
        startTrip();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (target == null) return;
        ticks++;
        if (milkAnimal != null) {
            if (!milkAnimal.isAlive()
                    || ticks % 20 == 0
                            && !Husbandry.canMilk(level(), village(), workplace, milkAnimal)) {
                target = null;
                return;
            }
            target = milkAnimal.blockPosition();
        }
        Building room = workplace.contains(target) ? workplace : null;
        if (!NavigationTargets.atInteraction(folk, target, room, REACH)) {
            action = 0;
            folk.setWorking(false);
            if (!continueTrip(() -> approachForTrip(target, room, REACH, 0.65))) {
                if (drink != null) drink.blocked();
                ProfessionBuildings.workplaceStatus(folk, WorkState.BLOCKED);
                target = null;
            }
            return;
        }
        folk.getNavigation().stop();
        lookAt(target);
        folk.setWorking(true);
        folk.setWorkStatus(Text.t("text.townsfolk.services.working", profession.displayName));
        if (++action < 80) {
            if (action % 12 == 0) swing();
            return;
        }
        if (ProfessionBuildings.equipped(level(), workplace)
                && (output.isEmpty() || WorkSupplies.outputRoom(folk, workplace, output)))
            perform();
        target = null;
    }

    @Override
    public void stop() {
        folk.setWorking(false);
        folk.getNavigation().stop();
        target = null;
        milkAnimal = null;
        batch = null;
        retry = drink != null ? 16 : 80;
        if (drink != null) drink.release();
        drink = null;
    }

    private boolean need(WorkSupplies.Input input) {
        return WorkSupplies.obtain(folk, workplace, input);
    }

    private BlockPos station(Predicate<BlockState> test) {
        return ProfessionBuildings.station(level(), workplace, test);
    }

    private void craft(BlockPos position, ItemStack result, WorkSupplies.Input... ingredients) {
        if (position == null) return;
        boolean ready = true;
        for (var input : ingredients) ready &= need(input);
        if (!ready) return;
        job = Job.CRAFT;
        target = position;
        output = result;
        inputs = List.of(ingredients);
    }

    private void choose() {
        switch (profession) {
            case BLACKSMITH, TOOLMAKER, ARMORER -> chooseIndustry();
            case TAILOR ->
                    craft(
                            station(s -> s.is(Blocks.LOOM)),
                            new ItemStack(ModItems.WOOL_CLOTHES.get()),
                            new WorkSupplies.Input(s -> s.is(ItemTags.WOOL), 4));
            case WRITER ->
                    craft(
                            station(s -> s.is(Blocks.LECTERN)),
                            new ItemStack(Items.BOOK),
                            WorkSupplies.Input.of(Items.PAPER, 3),
                            WorkSupplies.Input.of(Items.LEATHER, 1));
            case BAKER -> chooseBaking();
            case MILLER -> {
                if (Shops.count(level(), workplace, s -> s.is(ModItems.MIXED_FEED.get())) < 12
                        && WorkSupplies.available(folk, workplace, s -> s.is(Items.CARROT)) > 0
                        && WorkSupplies.available(folk, workplace, FarmGoods::feedGrain) >= 2) {
                    craft(
                            station(s -> s.is(ModBlocks.MILLSTONE.get())),
                            new ItemStack(ModItems.MIXED_FEED.get(), 4),
                            new WorkSupplies.Input(FarmGoods::feedGrain, 2),
                            WorkSupplies.Input.of(Items.CARROT, 1));
                    if (target != null) return;
                }
                var rice = RiceProcessing.mill(level(), folk, workplace);
                if (!rice.isEmpty()) {
                    craft(
                            station(s -> s.is(ModBlocks.MILLSTONE.get())),
                            rice,
                            new WorkSupplies.Input(RiceProcessing::panicle, 1));
                    if (target != null) return;
                }
                int flour =
                        WorkSupplies.count(folk.services.supplies, s -> s.is(ModItems.FLOUR.get()));
                if (flour >= 3 && Shops.count(level(), workplace, s -> s.is(Items.BREAD)) < 12) {
                    craft(
                            station(ProfessionWorkGoal::oven),
                            new ItemStack(Items.BREAD, 3),
                            WorkSupplies.Input.of(ModItems.FLOUR.get(), 3),
                            new WorkSupplies.Input(ProfessionWorkGoal::fuel, 1));
                    if (target != null) return;
                }
                if (Shops.count(level(), workplace, AgriculturalDemand::flour)
                        < AgriculturalDemand.flourTarget(village())) {
                    craft(
                            station(s -> s.is(ModBlocks.MILLSTONE.get())),
                            new ItemStack(ModItems.FLOUR.get(), 4),
                            WorkSupplies.Input.of(Items.WHEAT, 3));
                }
            }
            case APOTHECARY -> {
                var orders = com.eli.townsfolk.village.health.Pharmacy.orders(level(), workplace);
                if (orders.isEmpty()) return;
                var formula =
                        orders.stream()
                                .filter(
                                        recipe ->
                                                recipe.inputs().stream()
                                                        .allMatch(
                                                                input ->
                                                                        WorkSupplies.available(
                                                                                        folk,
                                                                                        workplace,
                                                                                        input
                                                                                                .matches())
                                                                                >= input.count()))
                                .findFirst()
                                .orElse(orders.getFirst());
                craft(
                        station(s -> s.is(Blocks.BREWING_STAND)),
                        new ItemStack(formula.result()),
                        formula.inputs().toArray(WorkSupplies.Input[]::new));
            }
            case HERBALIST -> {
                if (Shops.count(
                                level(),
                                workplace,
                                com.eli.townsfolk.village.farming.FarmGoods::seed)
                        < 12) {
                    target = search(s -> s.is(Blocks.SHORT_GRASS) || s.is(Blocks.FERN));
                    if (target != null) {
                        job = Job.SEED;
                        return;
                    }
                }
                if (!need(WorkSupplies.Input.of(Items.SHEARS, 1))) return;
                if (WorkSupplies.count(folk.services.supplies, HERB) < 1
                        || Shops.count(level(), workplace, HERB) < 2) {
                    target = search(s -> s.is(BlockTags.SMALL_FLOWERS));
                    job = Job.HERB;
                    if (target != null) return;
                }
                if (WorkSupplies.count(folk.services.supplies, MUSHROOM) < 1
                        || Shops.count(level(), workplace, MUSHROOM) < 2) {
                    target = search(s -> s.is(Blocks.RED_MUSHROOM) || s.is(Blocks.BROWN_MUSHROOM));
                    job = Job.MUSHROOM;
                    if (target != null) return;
                }
                craft(
                        station(s -> s.is(Blocks.BREWING_STAND)),
                        new ItemStack(ModItems.HERBAL_REMEDY.get()),
                        new WorkSupplies.Input(HERB, 1),
                        new WorkSupplies.Input(MUSHROOM, 1),
                        WorkSupplies.Input.of(Items.GLASS_BOTTLE, 1));
            }
            case BEEKEEPER -> {
                if (!need(WorkSupplies.Input.of(Items.GLASS_BOTTLE, 1))) return;
                target =
                        station(
                                s ->
                                        s.hasProperty(BeehiveBlock.HONEY_LEVEL)
                                                && s.getValue(BeehiveBlock.HONEY_LEVEL) == 5);
                output = new ItemStack(Items.HONEY_BOTTLE);
                job = Job.HONEY;
            }
            case GARDENER -> chooseGardenWork();
            case BREWER, WINEMAKER, VINE_GROWER -> {
                drink = DrinkWork.next(folk, workplace);
                if (drink != null) {
                    target = drink.target();
                    job = Job.DRINK;
                }
            }
            case DAIRYMAN -> {
                milkAnimal =
                        level()
                                .getEntitiesOfClass(
                                        Animal.class,
                                        workplace.aabb(),
                                        animal ->
                                                Husbandry.canMilk(
                                                        level(), village(), workplace, animal))
                                .stream()
                                .min(
                                        java.util.Comparator.comparingDouble(
                                                animal -> animal.distanceToSqr(folk)))
                                .orElse(null);
                if (milkAnimal == null || !need(WorkSupplies.Input.of(Items.BUCKET, 1))) return;
                target = milkAnimal.blockPosition();
                job = Job.MILK;
                output = new ItemStack(Items.MILK_BUCKET);
            }
            case CHEESEMAKER -> {
                batch = Dairy.next(folk, workplace);
                if (batch == null) return;
                for (var input : batch.inputs()) if (!need(input)) return;
                target = station(Dairy::station);
                output = batch.product();
                job = Job.DAIRY;
            }
            case JEWELER, SHOPKEEPER -> {
                target = station(ProfessionBuildings::shopCounter);
                job = Job.TRADE;
            }
            case BANKER -> {
                target = station(s -> s.is(Blocks.LECTERN));
                job = Job.BANK;
            }
            default -> {}
        }
    }

    private void chooseGardenWork() {
        for (int i = 0; i < folk.services.supplies.getContainerSize(); i++) {
            var flower = folk.services.supplies.getItem(i);
            if (!flower.is(ItemTags.SMALL_FLOWERS)) continue;
            var dye = GardenFlowers.dye(level(), flower);
            if (dye.isEmpty()) continue;
            craft(
                    station(s -> s.is(Blocks.CRAFTING_TABLE)),
                    dye,
                    WorkSupplies.Input.of(flower.getItem(), 1));
            if (target != null) return;
        }
        BlockPos empty = null;
        for (BlockPos soil : workplace.workstations) {
            if (!LoadedChunks.contains(level(), soil) || !FarmPlots.soil(state(soil))) continue;
            BlockPos plot = soil.above();
            if (!workplace.ownsPointsAt(plot)) continue;
            BlockState plant = state(plot);
            if (plant.is(gardenCrop()) && gardenCrop().isMaxAge(plant)) {
                target = plot;
                job = Job.HARVEST_PLOT;
                return;
            }
            if (empty == null && plant.isAir()) empty = plot;
        }
        if (empty != null && need(WorkSupplies.Input.of(seed(), 1))) {
            target = empty;
            job = Job.PLANT;
        }
    }

    private CropBlock gardenCrop() {
        return ModBlocks.FLOWER_CROP.get();
    }

    private Item seed() {
        return ModItems.FLOWER_SEEDS.get();
    }

    private static boolean oven(BlockState state) {
        return state.is(Blocks.FURNACE) || state.is(Blocks.SMOKER);
    }

    private static boolean fuel(ItemStack stack) {
        return stack.is(Items.COAL) || stack.is(Items.CHARCOAL);
    }

    private void chooseBaking() {
        var oven = station(ProfessionWorkGoal::oven);
        var fuel = new WorkSupplies.Input(ProfessionWorkGoal::fuel, 1);
        long day = Calendar.day(level());
        if ((Calendar.festivalOn(day) == Calendar.Festival.HARVEST
                        || Calendar.festivalOn(day + 1) == Calendar.Festival.HARVEST)
                && Shops.count(level(), workplace, s -> s.is(ModItems.HARVEST_LOAF.get())) < 8
                && WorkSupplies.available(folk, workplace, AgriculturalDemand::flour) >= 3
                && WorkSupplies.available(folk, workplace, Orchard::fruit) > 0) {
            craft(
                    oven,
                    new ItemStack(ModItems.HARVEST_LOAF.get(), 3),
                    new WorkSupplies.Input(AgriculturalDemand::flour, 3),
                    new WorkSupplies.Input(Orchard::fruit, 1),
                    fuel);
            if (target != null) return;
        }
        int targetBread = AgriculturalDemand.breadTarget(village());
        boolean bread = Shops.count(level(), workplace, s -> s.is(Items.BREAD)) < targetBread;
        if (bread && WorkSupplies.available(folk, workplace, AgriculturalDemand::flour) >= 3) {
            craft(
                    oven,
                    new ItemStack(Items.BREAD, 3),
                    new WorkSupplies.Input(AgriculturalDemand::flour, 3),
                    fuel);
            if (target != null) return;
        }
        if (Shops.count(level(), workplace, s -> s.is(Items.PUMPKIN_PIE)) < 6
                && WorkSupplies.available(folk, workplace, s -> s.is(Items.PUMPKIN)) > 0
                && WorkSupplies.available(folk, workplace, s -> s.is(Items.EGG)) > 0
                && WorkSupplies.available(folk, workplace, s -> s.is(Items.SUGAR)) > 0) {
            craft(
                    oven,
                    new ItemStack(Items.PUMPKIN_PIE),
                    WorkSupplies.Input.of(Items.PUMPKIN, 1),
                    WorkSupplies.Input.of(Items.EGG, 1),
                    WorkSupplies.Input.of(Items.SUGAR, 1),
                    fuel);
            if (target != null) return;
        }
        if (Shops.count(level(), workplace, s -> s.is(Items.COOKIE)) < 8
                && WorkSupplies.available(folk, workplace, s -> s.is(Items.COCOA_BEANS)) > 0) {
            craft(
                    oven,
                    new ItemStack(Items.COOKIE, 8),
                    WorkSupplies.Input.of(Items.WHEAT, 2),
                    WorkSupplies.Input.of(Items.COCOA_BEANS, 1),
                    fuel);
            if (target != null) return;
        }
        if (bread)
            craft(
                    oven,
                    new ItemStack(Items.BREAD, 3),
                    new WorkSupplies.Input(AgriculturalDemand::flour, 3),
                    fuel);
    }

    private void chooseIndustry() {
        var station =
                station(
                        state ->
                                profession != Profession.BLACKSMITH
                                        || state.is(Blocks.FURNACE)
                                        || state.is(Blocks.BLAST_FURNACE));
        if (station == null) return;
        if (profession == Profession.BLACKSMITH
                && village().defense.needsPumpkin(workplace)
                && !village().defense.hasPumpkin(level(), workplace, folk)) {
            need(
                    new WorkSupplies.Input(
                            com.eli.townsfolk.village.security.CityDefense::pumpkin, 1));
        }
        if (profession != Profession.BLACKSMITH) {
            for (TownsfolkEntity resident : village().residents()) {
                ItemStack worn = resident.getTool();
                if (profession == Profession.ARMORER
                        && resident.getProfession() == Profession.GUARD) {
                    worn = resident.getMainHandItem();
                    if (!com.eli.townsfolk.village.production.IndustryRecipes.worn(worn)) {
                        worn =
                                com.eli.townsfolk.village.economy.MunicipalSupply.ARMOR_SLOTS
                                        .stream()
                                        .map(resident::getItemBySlot)
                                        .filter(
                                                com.eli.townsfolk.village.production.IndustryRecipes
                                                        ::worn)
                                        .findFirst()
                                        .orElse(ItemStack.EMPTY);
                    }
                }
                if (!com.eli.townsfolk.village.production.IndustryRecipes.worn(worn)
                        || !com.eli.townsfolk.village.production.IndustryRecipes.makes(
                                profession, worn)) continue;
                var material =
                        com.eli.townsfolk.village.production.IndustryRecipes.repairMaterial(worn);
                if (material != null && WorkSupplies.count(folk.services.supplies, material) == 0)
                    need(new WorkSupplies.Input(material, 1));
            }
        }
        var recipes =
                com.eli.townsfolk.village.production.IndustryRecipes.forProfession(profession)
                        .stream()
                        .filter(
                                recipe -> {
                                    int target =
                                            profession == Profession.BLACKSMITH
                                                    ? village()
                                                            .defense
                                                            .stockLimit(workplace, recipe.item())
                                                    : recipe.count() == 1 ? 1 : recipe.count() * 2;
                                    return Shops.count(level(), workplace, s -> s.is(recipe.item()))
                                            < target;
                                })
                        .sorted(java.util.Comparator.comparingInt(this::industryDemand).reversed())
                        .toList();
        var orders = recipes.stream().filter(recipe -> industryDemand(recipe) > 0).toList();
        var candidates = profession == Profession.BLACKSMITH || orders.isEmpty() ? recipes : orders;
        for (var recipe : candidates) {
            if (recipe.inputs().stream()
                    .allMatch(
                            input ->
                                    WorkSupplies.available(folk, workplace, input.matches())
                                            >= input.count())) {
                craft(
                        station,
                        new ItemStack(recipe.item(), recipe.count()),
                        recipe.inputs().toArray(WorkSupplies.Input[]::new));
                if (target != null) return;
            }
        }
        // Keep materials for requested tools while the remaining supplies are in transit.
        if (!orders.isEmpty()) {
            var next = orders.getFirst();
            craft(
                    station,
                    new ItemStack(next.item(), next.count()),
                    next.inputs().toArray(WorkSupplies.Input[]::new));
        }
    }

    private int industryDemand(com.eli.townsfolk.village.production.IndustryRecipes.Recipe recipe) {
        ItemStack sample = new ItemStack(recipe.item());
        if (profession == Profession.BLACKSMITH) return sample.is(Items.IRON_INGOT) ? 1 : 0;
        if (profession == Profession.ARMORER
                && com.eli.townsfolk.village.economy.MunicipalSupply.wantedByGuard(
                        village(), sample)) return 4;
        return (int)
                village().residents().stream()
                        .filter(
                                resident -> {
                                    var tool = WorkGoals.toolFor(resident.getProfession());
                                    if (tool.matches(sample)
                                            && (!resident.hasTool()
                                                    || com.eli.townsfolk.village.production
                                                            .IndustryRecipes.worn(
                                                            resident.getTool()))) return true;
                                    return resident.getProfession() == Profession.HUNTER
                                                    && (sample.is(Items.BOW)
                                                            || sample.is(Items.ARROW))
                                            || resident.getProfession() == Profession.HERBALIST
                                                    && sample.is(Items.SHEARS)
                                            || resident.getProfession() == Profession.DAIRYMAN
                                                    && sample.is(Items.BUCKET);
                                })
                        .count();
    }

    /** Bounded incremental search of the hut's surroundings, no chunk loading. */
    private BlockPos search(Predicate<BlockState> test) {
        BlockPos origin = workplace.center();
        for (BlockPos nearby : BlockPos.withinManhattan(origin, 6, 3, 6)) {
            if (LoadedChunks.contains(level(), nearby) && test.test(state(nearby)))
                return nearby.immutable();
        }
        for (int n = 0; n < 768; n++) {
            int index = Math.floorMod(scanCursor++, 49 * 49 * 9);
            BlockPos pos =
                    origin.offset(index % 49 - 24, index / (49 * 49) - 4, (index / 49) % 49 - 24);
            if (LoadedChunks.contains(level(), pos) && test.test(state(pos))) return pos;
        }
        return null;
    }

    private void perform() {
        switch (job) {
            case FRUIT -> {
                if (Orchard.pick(level(), workplace, target, output)) {
                    WorkSupplies.product(folk, workplace, output.copy());
                    folk.addXp(5);
                }
            }
            case CRAFT -> {
                ItemStack made = WorkSupplies.craft(folk, workplace, inputs, output);
                if (!made.isEmpty()) {
                    if (profession == Profession.MILLER
                            && made.is(ModItems.FLOUR.get())
                            && station(ProfessionWorkGoal::oven) != null
                            && !village().has(BuildingType.BAKERY)
                            && folk.services.supplies.countItem(ModItems.FLOUR.get()) < 3) {
                        WorkSupplies.keep(folk, made.copyWithCount(3));
                        WorkSupplies.product(folk, workplace, made.copyWithCount(1));
                    } else WorkSupplies.product(folk, workplace, made);
                    folk.addXp(8);
                }
            }
            case STOCK -> folk.stockShop(workplace);
            case SEED -> {
                BlockState plant = state(target);
                ItemStack seeds = new ItemStack(Items.WHEAT_SEEDS);
                if ((plant.is(Blocks.SHORT_GRASS) || plant.is(Blocks.FERN))
                        && WorkSupplies.outputRoom(folk, workplace, seeds)) {
                    level().removeBlock(target, false);
                    WorkSupplies.product(folk, workplace, seeds);
                }
            }
            case HERB, MUSHROOM -> {
                BlockState state = state(target);
                if ((job == Job.HERB && state.is(BlockTags.SMALL_FLOWERS))
                        || (job == Job.MUSHROOM
                                && (state.is(Blocks.BROWN_MUSHROOM)
                                        || state.is(Blocks.RED_MUSHROOM)))) {
                    ItemStack picked = new ItemStack(state.getBlock().asItem());
                    if (WorkSupplies.room(folk.services.supplies, picked)) {
                        level().removeBlock(target, false);
                        if (WorkSupplies.count(
                                        folk.services.supplies, job == Job.HERB ? HERB : MUSHROOM)
                                < 1) WorkSupplies.keep(folk, picked);
                        else WorkSupplies.product(folk, workplace, picked);
                        damageShears();
                    }
                }
            }
            case HONEY -> {
                BlockState state = state(target);
                if (state.hasProperty(BeehiveBlock.HONEY_LEVEL)
                        && state.getValue(BeehiveBlock.HONEY_LEVEL) == 5
                        && WorkSupplies.consume(
                                folk.services.supplies,
                                List.of(WorkSupplies.Input.of(Items.GLASS_BOTTLE, 1)))) {
                    level().setBlock(target, state.setValue(BeehiveBlock.HONEY_LEVEL, 0), 3);
                    if (level().getBlockEntity(target) instanceof BeehiveBlockEntity hive)
                        hive.emptyAllLivingFromHive(
                                null, state, BeehiveBlockEntity.BeeReleaseStatus.HONEY_DELIVERED);
                    WorkSupplies.product(folk, workplace, output.copy());
                }
            }
            case DRINK -> drink.perform();
            case HARVEST_PLOT -> {
                CropBlock crop = gardenCrop();
                BlockState plant = state(target);
                if (!plant.is(crop) || !crop.isMaxAge(plant)) return;
                Item harvested = GardenFlowers.variety(level(), workplace, target);
                if (harvested == null)
                    harvested = GARDEN_FLOWERS.get(folk.getRandom().nextInt(GARDEN_FLOWERS.size()));
                ItemStack yield = new ItemStack(harvested, 2);
                if (WorkSupplies.room(folk.services.supplies, yield)
                        && level().setBlock(target, crop.getStateForAge(0), 3)) {
                    WorkSupplies.keep(folk, yield);
                }
            }
            case PLANT -> {
                if (state(target).isAir()
                        && FarmPlots.soil(state(target.below()))
                        && WorkSupplies.consume(
                                folk.services.supplies, List.of(WorkSupplies.Input.of(seed(), 1))))
                    level().setBlock(target, gardenCrop().defaultBlockState(), 3);
            }
            case MILK -> {
                if (milkAnimal != null
                        && milkAnimal.distanceToSqr(folk) < 12
                        && Husbandry.canMilk(level(), village(), workplace, milkAnimal)) {
                    var milk =
                            WorkSupplies.craft(
                                    folk,
                                    workplace,
                                    List.of(WorkSupplies.Input.of(Items.BUCKET, 1)),
                                    output);
                    if (milk.isEmpty()) return;
                    Husbandry.milked(level(), milkAnimal);
                    WorkSupplies.product(folk, workplace, milk);
                }
            }
            case DAIRY -> {
                if (batch != null && Dairy.station(state(target)) && batch.finish(folk, workplace))
                    folk.addXp(8);
                else folk.setWorkStatus(Text.t("text.townsfolk.services.stock_full"));
            }
            case BANK -> Bank.collect(level(), village(), workplace);
            case TRADE -> {
                if (Shops.count(level(), workplace, s -> true) >= 64) return;
                Predicate<ItemStack> accepts =
                        s ->
                                !s.isEmpty()
                                        && (profession == Profession.SHOPKEEPER
                                                || s.is(Items.DIAMOND)
                                                || s.is(Items.EMERALD)
                                                || s.is(Items.AMETHYST_SHARD));
                ItemStack bought = folk.buyForTrade(village(), accepts, 4);
                if (!bought.isEmpty()) WorkSupplies.product(folk, workplace, bought);
            }
        }
    }

    private void damageShears() {
        for (int i = 0; i < folk.services.supplies.getContainerSize(); i++) {
            ItemStack shears = folk.services.supplies.getItem(i);
            if (shears.is(Items.SHEARS)) {
                shears.setDamageValue(shears.getDamageValue() + 1);
                if (shears.getDamageValue() >= shears.getMaxDamage()) shears.shrink(1);
                return;
            }
        }
    }
}
