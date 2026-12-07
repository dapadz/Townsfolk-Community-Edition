package com.eli.townsfolk.gametest;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.venue.ChefWorkGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Bank;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class MealEconomyGameTests {
    private static TownsfolkEntity resident(
            GameTestHelper h, Village village, Profession job, BlockPos pos) {
        var person = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        person.setNoAi(true);
        person.setProfession(job);
        person.setVillageId(village.id);
        person.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        person.setOnGround(true);
        person.clearPurse();
        h.getLevel().addFreshEntity(person);
        return person;
    }

    @GameTest(template = "service_test", batch = "menu_rotation")
    public static void cookRotatesBetweenAvailableEggsAndFish(GameTestHelper h) {
        var level = h.getLevel();
        level.setDayTime(2200);
        for (int x = 2; x <= 8; x++)
            for (int z = 2; z <= 8; z++)
                for (int y = 1; y <= 4; y++)
                    h.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
        BlockPos at = h.absolutePos(new BlockPos(5, 2, 5));
        BlockPos shelf = at.east(), stove = at.west();
        level.setBlock(stove, Blocks.SMOKER.defaultBlockState(), 3);
        level.setBlock(shelf, Blocks.BARREL.defaultBlockState(), 3);
        Village village = new Village(UUID.randomUUID(), "Menu test", at.north(4));
        VillageSavedData.get(level).villages.put(village.id, village);
        Building kitchen =
                new Building(
                        BuildingType.KITCHEN,
                        shelf,
                        at.north(2),
                        Direction.NORTH,
                        BoundingBox.fromCorners(at.offset(-2, -1, -2), at.offset(2, 2, 2)),
                        true);
        kitchen.containers.add(shelf);
        kitchen.workstations.add(stove);
        village.buildings.put(shelf.asLong(), kitchen);
        village.invalidateCaches();
        var cook = resident(h, village, Profession.CHEF, at);
        village.residentsCache = List.of(cook);
        village.farms.assignHire(cook.getUUID(), shelf.asLong());
        cook.services.supplies.addItem(new ItemStack(Items.EGG, 8));
        cook.services.supplies.addItem(new ItemStack(Items.COD, 4));
        try {
            var goal = new ChefWorkGoal(cook);
            h.assertTrue(goal.canUse(), "Cook did not reach a stocked kitchen");
            goal.start();
            for (int i = 0; i < 600 && goal.canContinueToUse(); i++) goal.tick();
            goal.stop();
            var counter = StorageAccess.container(level, shelf);
            h.assertTrue(
                    counter.countItem(ModItems.FRIED_EGG.get()) == 4
                            && counter.countItem(Items.COOKED_COD) == 4
                            && cook.services.supplies.countItem(Items.EGG) == 4
                            && cook.services.supplies.countItem(Items.COD) == 0,
                    "The cook ignored fish while eggs were still available");
        } finally {
            cook.discard();
            VillageSavedData.get(level).villages.remove(village.id);
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "food_credit")
    public static void privateMealsAndCashLoansConserveStockAndMoney(GameTestHelper h) {
        var level = h.getLevel();
        for (int x = 1; x <= 10; x++)
            for (int z = 1; z <= 8; z++)
                for (int y = 1; y <= 4; y++)
                    h.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
        BlockPos at = h.absolutePos(new BlockPos(5, 2, 4));
        BlockPos desk = at.west(), cash = desk.west(), food = at.east();
        level.setBlock(desk, Blocks.LECTERN.defaultBlockState(), 3);
        level.setBlock(cash, Blocks.BARREL.defaultBlockState(), 3);
        level.setBlock(food, Blocks.BARREL.defaultBlockState(), 3);
        Village village = new Village(UUID.randomUUID(), "Meal test", at.north(3));
        VillageSavedData.get(level).villages.put(village.id, village);
        village.coffers = 4000;
        Building bank =
                new Building(
                        BuildingType.BANK,
                        desk,
                        desk,
                        Direction.NORTH,
                        BoundingBox.fromCorners(at.offset(-3, -1, -1), at.offset(0, 2, 2)),
                        true);
        Building kitchen =
                new Building(
                        BuildingType.KITCHEN,
                        food,
                        food,
                        Direction.NORTH,
                        BoundingBox.fromCorners(at.offset(1, -1, -1), at.offset(4, 2, 2)),
                        true);
        bank.containers.add(cash);
        bank.workstations.add(desk);
        kitchen.containers.add(food);
        village.buildings.put(desk.asLong(), bank);
        village.buildings.put(food.asLong(), kitchen);
        village.invalidateCaches();
        var banker = resident(h, village, Profession.BANKER, desk.south());
        var cook = resident(h, village, Profession.CHEF, food.south());
        var buyer = resident(h, village, Profession.UNEMPLOYED, at);
        village.residentsCache = List.of(banker, cook, buyer);
        village.farms.assignHire(banker.getUUID(), desk.asLong());
        village.farms.assignHire(cook.getUUID(), food.asLong());
        try {
            var hungry = new CompoundTag();
            buyer.addAdditionalSaveData(hungry);
            hungry.putInt("Hunger", 0);
            buyer.readAdditionalSaveData(hungry);
            var safe = StorageAccess.container(level, cash);
            var shelf = StorageAccess.container(level, food);
            shelf.setItem(0, ModComponents.mark(new ItemStack(Items.BREAD, 3)));
            safe.setItem(0, new ItemStack(Items.EMERALD, 2));
            h.assertTrue(
                    !new EatGoal(buyer).canUse()
                            && buyer.buyMealAt(village, food, kitchen).isEmpty()
                            && village.coffers == 4000,
                    "A penniless adult took a trip or charged a private meal to the town");
            safe.setItem(1, new ItemStack(Items.EMERALD, 1));
            var loanGoal = new EatGoal(buyer);
            h.assertTrue(
                    loanGoal.canUse(), "A bank with three emeralds refused an unemployed resident");
            loanGoal.start();
            loanGoal.tick();
            loanGoal.stop();
            var loan = village.resourceLoans.get(buyer.getUUID());
            h.assertTrue(
                    loan != null
                            && loan.balance == 315
                            && safe.countItem(Items.EMERALD) == 0
                            && buyer.getPurse() == 300,
                    "The bank did not transfer exactly three emeralds");
            var meal = new EatGoal(buyer);
            h.assertTrue(meal.canUse(), "The loan did not make lunch affordable");
            meal.start();
            h.assertTrue(
                    village.economy.unreserved(level, food, shelf.getItem(0)) == 0,
                    "Another buyer could claim reserved meals");
            for (int tick = 0; tick < 40 && meal.canContinueToUse(); tick++) meal.tick();
            meal.stop();
            h.assertTrue(
                    buyer.getHunger() == 20
                            && buyer.inventory.countItem(Items.BREAD) == 2
                            && shelf.isEmpty()
                            && buyer.getPurse() + cook.getPurse() == 300,
                    "Sale failed to conserve payment, carried rations or food. Hunger "
                            + buyer.getHunger()
                            + ", bread "
                            + buyer.inventory.countItem(Items.BREAD)
                            + "/"
                            + shelf.countItem(Items.BREAD)
                            + ", purses "
                            + buyer.getPurse()
                            + "/"
                            + cook.getPurse());
            h.assertTrue(meal.canUse(), "No second portion despite remaining hunger");
            meal.start();
            for (int tick = 0; tick < 40 && meal.canContinueToUse(); tick++) meal.tick();
            meal.stop();
            h.assertTrue(
                    !buyer.isHungry() && buyer.inventory.countItem(Items.BREAD) == 1,
                    "The resident ignored a carried meal");
            buyer.credit(315 + VillageEconomy.FOOD_RESERVE - buyer.getPurse());
            buyer.setProfession(Profession.FARMER);
            var due =
                    ResourceLoan.cash(
                            buyer.getUUID(),
                            banker.getUUID(),
                            desk.asLong(),
                            Calendar.day(level) - 7);
            village.resourceLoans.put(buyer.getUUID(), due);
            Bank.collect(level, village, bank);
            h.assertTrue(
                    !Bank.requiresDetention(level, village, buyer, due)
                            && due.balance == 0
                            && buyer.getPurse() == VillageEconomy.FOOD_RESERVE
                            && safe.countItem(Items.EMERALD) == 3
                            && banker.getPurse() == 15,
                    "A fully funded payment did not repay the principal and fee before sentencing");
        } finally {
            List.of(banker, cook, buyer).forEach(TownsfolkEntity::discard);
            VillageSavedData.get(level).villages.remove(village.id);
        }
        h.succeed();
    }
}
