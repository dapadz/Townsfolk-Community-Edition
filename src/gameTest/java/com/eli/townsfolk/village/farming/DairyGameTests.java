package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.entity.ai.work.ProfessionWorkGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class DairyGameTests {
    @GameTest(template = "service_test", batch = "dairy")
    public static void craftedProductsAndEmptyContainersMatchVillageRecipes(GameTestHelper h) {
        var level = h.getLevel();
        record Product(String key, Item item, int count, Item extra) {}
        for (var entry :
                List.of(
                        new Product("cheese", ModItems.CHEESE.get(), 3, Items.AIR),
                        new Product("cream", ModItems.CREAM.get(), 4, Items.BOWL),
                        new Product("cottage_cheese", ModItems.COTTAGE_CHEESE.get(), 4, Items.EGG),
                        new Product("yogurt", ModItems.YOGURT.get(), 4, Items.SUGAR))) {
            for (boolean bottled : List.of(false, true)) {
                var name =
                        ResourceLocation.parse(
                                "townsfolk:" + entry.key() + (bottled ? "_from_bottles" : ""));
                var holder = level.getRecipeManager().byKey(name);
                if (bottled && !ModList.get().isLoaded("farmersdelight")) {
                    h.assertTrue(
                            holder.isEmpty(),
                            "Optional bottle recipe loaded without Farmer's Delight");
                    continue;
                }
                var recipe = (CraftingRecipe) holder.orElseThrow().value();
                var slots = new ArrayList<ItemStack>();
                int amount = bottled ? 4 : 1;
                for (int i = 0; i < amount; i++)
                    slots.add(
                            new ItemStack(
                                    bottled
                                            ? item("farmersdelight:milk_bottle")
                                            : Items.MILK_BUCKET));
                if (entry.extra() != Items.AIR) slots.add(new ItemStack(entry.extra()));
                while (slots.size() < 9) slots.add(ItemStack.EMPTY);
                var input = CraftingInput.of(3, 3, slots);
                var result = recipe.assemble(input, level.registryAccess());
                var returned = recipe.getRemainingItems(input);
                h.assertTrue(
                        recipe.matches(input, level)
                                && result.is(entry.item())
                                && result.getCount() == entry.count()
                                && returned.stream()
                                                .filter(
                                                        s ->
                                                                s.is(
                                                                        bottled
                                                                                ? Items.GLASS_BOTTLE
                                                                                : Items.BUCKET))
                                                .mapToInt(ItemStack::getCount)
                                                .sum()
                                        == amount,
                        "Wrong ingredients, yield or reusable containers in " + name);
            }
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "dairy")
    public static void cheesemakerBuysMilkReturnsBucketAndFeedsCustomer(GameTestHelper h) {
        try (var s = new Scene(h, Profession.CHEESEMAKER)) {
            var milk = s.room(BuildingType.COWSHED, 7, 10, 7);
            var seller = s.person(Profession.DAIRYMAN, 7, 5);
            s.village.farms.assignHire(seller.getUUID(), milk.framePos.asLong());
            var source = StorageAccess.container(s.level, s.at(7, 4));
            source.setItem(0, ModComponents.mark(new ItemStack(Items.MILK_BUCKET)));
            int before = seller.getPurse() + s.worker.getPurse();
            h.assertTrue(
                    !new ProfessionWorkGoal(s.worker).canUse()
                            && source.countItem(Items.MILK_BUCKET) == 1,
                    "Milk was processed before a purchase");
            s.run(new FetchSupplyGoal(s.worker));
            h.assertTrue(
                    source.isEmpty()
                            && seller.getPurse() > 2000
                            && seller.getPurse() + s.worker.getPurse() == before,
                    "Milk sale failed to move stock and payment together");
            s.run(new ProfessionWorkGoal(s.worker));
            h.assertTrue(
                    s.sales(ModItems.CHEESE.get()) == 3 && s.sales(Items.BUCKET) == 1,
                    "Missing cheese or reusable bucket");
            FetchSupplyGoal.request(seller, stack -> stack.is(Items.BUCKET), 1, false);
            s.run(new FetchSupplyGoal(seller));
            h.assertTrue(
                    seller.inventory.countItem(Items.BUCKET) == 1 && s.sales(Items.BUCKET) == 0,
                    "Dairyman could not buy the empty bucket back");
            var buyer = s.person(Profession.UNEMPLOYED, 5, 3);
            var data = new CompoundTag();
            buyer.addAdditionalSaveData(data);
            data.putInt("Hunger", 0);
            buyer.readAdditionalSaveData(data);
            s.run(new EatGoal(buyer));
            h.assertTrue(
                    buyer.getHunger() == 24
                            && buyer.inventory.countItem(ModItems.CHEESE.get()) == 2
                            && s.sales(ModItems.CHEESE.get()) == 0,
                    "Customer could not eat and carry the cheese");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "dairy")
    public static void dairyBalancesItsMenuAndReusesEveryContainer(GameTestHelper h) {
        try (var s = new Scene(h, Profession.CHEESEMAKER)) {
            s.level.setBlockAndUpdate(s.at(6, 5), Blocks.WATER_CAULDRON.defaultBlockState());
            BuildingScanner.refreshFully(s.level, s.room);
            for (int i = 0; i < 4; i++) s.counter.setItem(i, new ItemStack(Items.MILK_BUCKET));
            s.counter.setItem(4, new ItemStack(Items.BOWL));
            s.counter.setItem(5, new ItemStack(Items.EGG));
            s.counter.setItem(6, new ItemStack(Items.SUGAR));
            for (int i = 0; i < 5; i++) s.run(new ProfessionWorkGoal(s.worker));
            h.assertTrue(
                    s.sales(ModItems.CHEESE.get()) == 3
                            && s.sales(ModItems.CREAM.get()) == 2
                            && s.sales(ModItems.BUTTER.get()) == 2
                            && s.sales(ModItems.YOGURT.get()) == 4
                            && s.sales(ModItems.COTTAGE_CHEESE.get()) == 4
                            && s.sales(Items.BUCKET) == 4
                            && s.worker.services.supplies.isEmpty()
                            && WorkSupplies.count(s.counter, VillageEconomy::meal) == 15,
                    "Wrong menu, unspent milk or lost bucket");
            var butter = TagKey.create(Registries.ITEM, ResourceLocation.parse("c:butter"));
            h.assertTrue(
                    ModItems.BUTTER.toStack().is(butter),
                    "Butter cannot be used in shared recipes");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "dairy")
    public static void dairyCannotChargeBothOutputsToOneSlot(GameTestHelper h) {
        try (var s = new Scene(h, Profession.CHEESEMAKER)) {
            for (int i = 1; i < s.counter.getContainerSize(); i++)
                s.counter.setItem(i, new ItemStack(Items.STONE, 64));
            for (int i = 0; i < s.worker.inventory.getContainerSize(); i++)
                s.worker.inventory.setItem(i, new ItemStack(Items.STONE, 64));
            var supplies = s.worker.services.supplies;
            supplies.setItem(0, new ItemStack(Items.MILK_BUCKET));
            var batch = Dairy.next(s.worker, s.room);
            h.assertTrue(
                    batch != null
                            && !batch.finish(s.worker, s.room)
                            && s.counter.getItem(0).isEmpty()
                            && supplies.countItem(Items.MILK_BUCKET) == 1,
                    "Milk was lost when the counter only fit one output");
            s.counter.setItem(1, ItemStack.EMPTY);
            h.assertTrue(
                    batch.finish(s.worker, s.room)
                            && !batch.finish(s.worker, s.room)
                            && s.sales(ModItems.CHEESE.get()) == 3
                            && s.sales(Items.BUCKET) == 1,
                    "Batch failed or was duplicated");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "dairy")
    public static void millFeedAndBottledMilkUseInstalledIngredients(GameTestHelper h) {
        try (var s = new Scene(h, Profession.MILLER)) {
            boolean grains = ModList.get().isLoaded("farm_and_charm");
            s.counter.setItem(0, new ItemStack(grains ? item("farm_and_charm:oat") : Items.WHEAT));
            s.counter.setItem(
                    1, new ItemStack(grains ? item("farm_and_charm:barley") : Items.WHEAT));
            s.counter.setItem(2, new ItemStack(Items.CARROT));
            s.run(new ProfessionWorkGoal(s.worker));
            h.assertTrue(
                    s.sales(ModItems.MIXED_FEED.get()) == 4
                            && s.worker.services.supplies.isEmpty()
                            && !VillageEconomy.meal(ModItems.MIXED_FEED.toStack())
                            && s.counter.countItem(Items.CARROT) == 0,
                    "Mill did not turn two grains and one carrot into four animal rations");
        }
        if (ModList.get().isLoaded("farmersdelight")) {
            try (var s = new Scene(h, Profession.CHEESEMAKER)) {
                var bottle = item("farmersdelight:milk_bottle");
                s.counter.setItem(0, new ItemStack(bottle, 3));
                h.assertTrue(
                        !new ProfessionWorkGoal(s.worker).canUse()
                                && s.counter.countItem(bottle) == 3,
                        "Less than four bottles was treated as a full bucket");
                s.counter.setItem(0, new ItemStack(bottle, 4));
                s.run(new ProfessionWorkGoal(s.worker));
                h.assertTrue(
                        s.sales(ModItems.CHEESE.get()) == 3
                                && s.sales(Items.GLASS_BOTTLE) == 4
                                && s.sales(Items.BUCKET) == 0
                                && s.counter.countItem(bottle) == 0,
                        "Bottles did not survive dairy processing");
            }
        }
        h.succeed();
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).orElseThrow();
    }

    private static final class Scene implements AutoCloseable {
        final GameTestHelper h;
        final ServerLevel level;
        final Village village;
        final Building room;
        final Container counter;
        final TownsfolkEntity worker;
        final List<TownsfolkEntity> people = new ArrayList<>();

        Scene(GameTestHelper h, Profession job) {
            this.h = h;
            level = h.getLevel();
            level.setDayTime(25000);
            for (int x = 1; x <= 11; x++)
                for (int z = 2; z <= 7; z++)
                    for (int y = 1; y <= 4; y++)
                        h.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
            village = new Village(UUID.randomUUID(), "Dairy", at(1, 2));
            VillageSavedData.get(level).villages.put(village.id, village);
            level.setBlockAndUpdate(
                    at(6, 5),
                    (job == Profession.MILLER ? ModBlocks.MILLSTONE.get() : Blocks.CAULDRON)
                            .defaultBlockState());
            if (job == Profession.MILLER)
                level.setBlockAndUpdate(at(5, 5), Blocks.FURNACE.defaultBlockState());
            room = room(job.workplace, 2, 6, 5);
            counter = StorageAccess.container(level, at(5, 4));
            worker = person(job, 6, 4);
            village.farms.assignHire(worker.getUUID(), room.framePos.asLong());
        }

        BlockPos at(int x, int z) {
            return h.absolutePos(new BlockPos(x, 2, z));
        }

        Building room(BuildingType type, int from, int to, int shelf) {
            BlockPos anchor = at(shelf, 4);
            level.setBlockAndUpdate(anchor, Blocks.BARREL.defaultBlockState());
            var room =
                    new Building(
                            type,
                            anchor,
                            at(from, 3),
                            Direction.NORTH,
                            BoundingBox.fromCorners(at(from, 2).below(), at(to, 7).above(2)),
                            true);
            village.buildings.put(anchor.asLong(), room);
            village.invalidateCaches();
            BuildingScanner.refreshFully(level, room);
            return room;
        }

        TownsfolkEntity person(Profession job, int x, int z) {
            var person = ModEntities.TOWNSFOLK.get().create(level);
            var p = at(x, z);
            person.moveTo(p.getX() + .5, p.getY(), p.getZ() + .5, 0, 0);
            person.setOnGround(true);
            person.setNoAi(true);
            person.setProfession(job);
            person.setVillageId(village.id);
            person.clearPurse();
            person.credit(2000);
            level.addFreshEntity(person);
            people.add(person);
            village.residentsCache = List.copyOf(people);
            return person;
        }

        int sales(Item item) {
            return Shops.count(level, room, s -> s.is(item));
        }

        void run(Goal goal) {
            h.assertTrue(
                    goal.canUse(),
                    "Cannot start " + goal.getClass().getSimpleName() + " at " + room.type);
            goal.start();
            for (int i = 0; i < 100 && goal.canContinueToUse(); i++) goal.tick();
            goal.stop();
        }

        @Override
        public void close() {
            people.forEach(TownsfolkEntity::discard);
            VillageSavedData.get(level).villages.remove(village.id);
        }
    }
}
