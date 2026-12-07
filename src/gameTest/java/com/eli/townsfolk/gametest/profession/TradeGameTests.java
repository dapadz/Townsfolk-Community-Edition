package com.eli.townsfolk.gametest.profession;

import static com.eli.townsfolk.gametest.profession.Fixture.TEMPLATE;
import static com.eli.townsfolk.gametest.profession.Fixture.fixture;
import static com.eli.townsfolk.gametest.profession.Fixture.run;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.social.DancerWorkGoal;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.Bank;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks deposits, loans, shop ownership and payments for entertainment. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class TradeGameTests {
    @GameTest(template = TEMPLATE)
    public static void bankKeepsDepositsSeparateAndRequiresARealVisit(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.BANK);
        try {
            f.block(5, 2, 4, Blocks.LECTERN.defaultBlockState());
            f.scan();
            var banker = f.folk(Profession.BANKER, 4, 2, 4);
            var folk = f.folk(Profession.MILLER, 6, 2, 4);
            var desk = Bank.visitDesk(folk, false, 2.5);
            h.assertTrue(
                    desk != null && Bank.visitCounter(folk, false, desk, 2.5),
                    "Savings visit failed");
            int savings = f.village.bankAccounts.savings(folk.getUUID());
            h.assertTrue(
                    savings > 0 && savings + folk.getPurse() == 2000 && f.chest.isEmpty(),
                    "Deposit created money or funded a loan");
            h.assertTrue(
                    Village.load(f.village.save()).bankAccounts.savings(folk.getUUID()) == savings,
                    "Deposit lost on reload");
            folk.clearPurse();
            var away = f.at(10, 2, 10);
            folk.teleportTo(away.getX() + .5, away.getY(), away.getZ() + .5);
            f.chest.setItem(0, new ItemStack(Items.WHEAT, 10));
            h.assertTrue(
                    !Bank.visitCounter(folk, false, desk, 2.5)
                            && !Bank.lend(folk, s -> s.is(Items.WHEAT), 3)
                            && f.chest.countItem(Items.WHEAT) == 10
                            && folk.getPurse() == 0,
                    "A remote customer received cash or stock");
            var near = f.at(6, 2, 4);
            folk.teleportTo(near.getX() + .5, near.getY(), near.getZ() + .5);
            h.assertTrue(
                    Bank.visitCounter(folk, false, desk, 2.5)
                            && folk.getPurse() > 0
                            && f.village.bankAccounts.savings(folk.getUUID()) + folk.getPurse()
                                    == savings
                            && !f.village.resourceLoans.containsKey(folk.getUUID()),
                    "Withdrawing savings changed personal wealth or opened a loan");
            h.assertTrue(
                    banker.getPurse() == 2000, "The cashier took a deposit as personal income");
        } finally {
            f.cleanup();
        }
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void replacementBankerCollectsOnlyTheFeeAndProtectsFood(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.BANK);
        try {
            f.block(5, 2, 4, Blocks.LECTERN.defaultBlockState());
            f.scan();
            var cashier = f.folk(Profession.BANKER, 4, 2, 4);
            var borrower = f.folk(Profession.MILLER, 6, 2, 4);
            var owner = f.building.framePos.asLong();
            h.assertTrue(
                    f.village.bankAccounts.configure(owner, "bank_term", 12)
                            && !f.village.bankAccounts.configure(owner, "bank_fee", 21)
                            && !f.village.bankAccounts.configure(owner, "bank_limit", -1)
                            && !f.village.bankAccounts.configure(
                                    f.village.townHallFrame.asLong(), "bank_limit", 8),
                    "Invalid loan terms accepted");
            var loan =
                    new ResourceLoan(
                            borrower.getUUID(),
                            "minecraft:wheat",
                            3,
                            100,
                            Calendar.day(f.level) - 1);
            loan.priceService(UUID.randomUUID(), owner);
            f.village.resourceLoans.put(borrower.getUUID(), loan);
            borrower.clearPurse();
            borrower.credit(VillageEconomy.FOOD_RESERVE);
            Bank.collect(f.level, f.village, f.building);
            h.assertTrue(
                    loan.balance == 315 && borrower.getPurse() == VillageEconomy.FOOD_RESERVE,
                    "Repayment spent the food reserve");
            borrower.credit(315);
            Bank.collect(f.level, f.village, f.building);
            Bank.collect(f.level, f.village, f.building);
            h.assertTrue(
                    loan.balance == 0
                            && borrower.getPurse() == VillageEconomy.FOOD_RESERVE
                            && f.chest.countItem(Items.EMERALD) == 3
                            && cashier.getPurse() == 2015,
                    "Repayment lost, doubled, or given to the retired banker");
        } finally {
            f.cleanup();
        }
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void bankLendsOnceAndPreservesDebt(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.BANK);
        f.block(5, 2, 4, Blocks.LECTERN.defaultBlockState());
        f.scan();
        TownsfolkEntity banker = f.folk(Profession.BANKER, 4, 2, 4),
                borrower = f.folk(Profession.MILLER, 6, 2, 4);
        borrower.clearPurse();
        f.chest.setItem(0, new ItemStack(Items.WHEAT, 10));
        h.assertTrue(
                Bank.lend(borrower, s -> s.is(Items.WHEAT), 3), "Bank refused valid resource loan");
        h.assertTrue(!Bank.lend(borrower, s -> s.is(Items.WHEAT), 3), "Second open loan allowed");
        h.assertTrue(
                f.chest.getItem(0).getCount() == 7
                        && borrower.services.supplies.countItem(Items.WHEAT) == 3,
                "Resources duplicated or lost");
        ResourceLoan loan = f.village.resourceLoans.get(borrower.getUUID());
        Village restored = Village.load(f.village.save());
        h.assertTrue(
                restored.resourceLoans.get(borrower.getUUID()).balance == loan.balance,
                "Debt lost on reload");
        h.assertTrue(loan.overdue(loan.dueDay), "Overdue debt not recognized");
        loan.sentenced = true;
        h.assertTrue(!loan.overdue(loan.dueDay + 10), "Repeated arrest for same loan");
        h.assertTrue(loan.payMoney(99999) > 0 && loan.balance == 0, "Debt repayment failed");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void dancerEntertainsAndEarnsRealTips(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.TAVERN);
        f.level.setDayTime(35500);
        TownsfolkEntity dancer = f.folk(Profession.DANCER, 4, 2, 4),
                guest = f.folk(Profession.FARMER, 5, 2, 4);
        int purse = dancer.getPurse(), other = guest.getPurse(), happy = guest.getHappiness();
        run(h, new DancerWorkGoal(dancer), 210);
        h.assertTrue(
                dancer.getPurse() == purse + 2 && guest.getPurse() == other - 2,
                "Tips did not transfer money");
        h.assertTrue(guest.getHappiness() >= happy, "Performance lowered happiness");
        f.level.setDayTime(25000);
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void generalStoresHavePersistentIndividualOwners(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.GENERAL_STORE);
        f.block(5, 2, 4, ModBlocks.MARKET_STALL.get().defaultBlockState());
        f.scan();
        TownsfolkEntity first = f.folk(Profession.SHOPKEEPER, 4, 2, 4),
                second = f.folk(Profession.SHOPKEEPER, 6, 2, 4);
        h.assertTrue(
                ProfessionBuildings.workplace(first) == f.building,
                "First shopkeeper did not claim shop");
        h.assertTrue(
                ProfessionBuildings.workplace(second) == null, "Two owners share the same shop");
        h.assertTrue(
                !Shops.isKeeperOf(f.village, f.building, second),
                "Unassigned shopkeeper can take another owner’s goods for free");
        Village loaded = Village.load(f.village.save());
        h.assertTrue(
                first.getUUID().equals(loaded.shopOwners.get(f.building.framePos)),
                "Shop ownership lost on reload");
        first.setProfession(Profession.FARMER);
        h.assertTrue(
                ProfessionBuildings.workplace(second) == f.building,
                "Changing profession did not release shop");
        f.cleanup();
        h.succeed();
    }
}
