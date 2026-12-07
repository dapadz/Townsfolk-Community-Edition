package com.eli.townsfolk.village.justice;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.justice.CommunityServiceGoal;
import com.eli.townsfolk.entity.ai.justice.CrimeGoal;
import com.eli.townsfolk.entity.ai.justice.InvestigateGoal;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.economy.Bank;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class JusticeGameTests {
    private static final String ROOM = "service_test";

    @GameTest(template = ROOM, batch = "justice")
    public static void oneOfficerOneVerdictAndCompensationBeforeFine(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var guard = f.person(Profession.GUARD);
            var judge = f.person(Profession.JUDGE);
            var victim = f.person(Profession.FARMER);
            var accused = f.person(Profession.MINER);
            accused.credit(350);
            var justice = f.village.justice;
            h.assertTrue(
                    justice.reportCrime(f.level, accused, Crime.DISORDER, victim, 125, f.desk)
                            && !justice.reportCrime(
                                    f.level, accused, Crime.DISORDER, victim, 125, f.desk),
                    "Duplicate call was accepted");
            h.assertTrue(
                    justice.dispatch(f.level, guard) == accused
                            && !justice.claim(f.level, judge, accused),
                    "A second officer was dispatched to an active incident");
            justice.caught(f.level, accused);
            h.assertTrue(
                    justice.review(f.level, judge, f.court)
                            && !justice.review(f.level, judge, f.court),
                    "Hearing duplicated");
            h.assertTrue(
                    victim.getPurse() == 125
                            && accused.getPurse() == 125
                            && f.village.coffers == 100,
                    "Restitution was mixed with court revenue");
            justice.load(justice.save());
            var row = justice.report(f.level).get(0).getAsJsonObject();
            h.assertTrue(
                    !accused.isWanted()
                            && !accused.isJailed()
                            && row.get("served").getAsInt() == 0
                            && row.get("paid").getAsInt() == 100
                            && row.get("stateId").getAsString().equals("fined")
                            && row.get("victim").getAsString().equals(victim.getUUID().toString()),
                    "Case history was lost or counted as a term");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void assaultIsNotMurderAndPardonDoesNotCountAsATerm(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var suspect = f.person(Profession.MINER);
            var victim = f.person(Profession.FARMER);
            var judge = f.person(Profession.JUDGE);
            var justice = f.village.justice;
            h.assertTrue(
                    justice.reportCrime(f.level, suspect, Crime.MURDER, victim, 0, f.desk)
                            && suspect.getWantedFor() == Crime.ASSAULT,
                    "A living victim was treated as a fatality");
            var killer = f.person(Profession.FARMER);
            for (int i = 0; i < 9; i++) killer.addConviction();
            victim.kill();
            h.assertTrue(
                    justice.reportCrime(f.level, killer, Crime.MURDER, victim, 0, f.desk),
                    "Missing charge");
            justice.caught(f.level, killer);
            h.assertTrue(justice.review(f.level, judge, f.court), "Missing judicial review");
            f.place(killer);
            h.assertTrue(
                    justice.admit(f.level, killer) && killer.isAwaitingJudgement(),
                    "Murder did not reach the owner");
            justice.load(justice.save());
            h.assertTrue(
                    justice.judge(f.level, killer.getUUID(), true)
                            && !justice.judge(f.level, killer.getUUID(), false)
                            && !killer.isJailed()
                            && justice.served(killer.getUUID()) == 0
                            && killer.getConvictions() == 9,
                    "Pardon was reversible or a legacy conviction was counted as a completed term");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void escapePausesClockAndCivilTermsNeverCountTowardsExecution(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var accused = f.person(Profession.FARMER);
            var witness = f.person(Profession.MINER);
            var justice = f.village.justice;
            justice.laws().apply(CityLaws.Preset.STRICT);
            for (int i = 1; i <= 6; i++) {
                f.place(accused);
                ResourceLoan loan =
                        ResourceLoan.cash(
                                accused.getUUID(),
                                witness.getUUID(),
                                f.bank.framePos.asLong(),
                                f.clock.day() - 7);
                loan.judged = true;
                f.village.resourceLoans.put(accused.getUUID(), loan);
                h.assertTrue(
                        justice.detainDebtor(f.level, accused, loan)
                                && !justice.detainDebtor(f.level, accused, loan),
                        "Debt admitted twice");
                if (i == 1) {
                    var second = f.person(Profession.FARMER);
                    h.assertTrue(
                            justice.reserve(f.level, second) == null,
                            "A full cell accepted another inmate");
                    accused.services.escaping = true;
                    f.advance();
                    f.advance();
                    h.assertTrue(
                            accused.isJailed() && justice.served(accused.getUUID()) == 0,
                            "Days on the run were credited");
                    accused.services.escaping = false;
                    justice.tick(f.level);
                }
                f.advance();
                h.assertTrue(
                        justice.served(accused.getUUID()) == i - 1 && accused.isJailed(),
                        "Partial term credited");
                justice.load(justice.save());
                justice.tick(f.level);
                f.advance();
                h.assertTrue(
                        justice.served(accused.getUUID()) == i
                                && loan.balance == 315
                                && loan.sentenced,
                        "Missing term or forgiven debt");
            }
            justice.load(justice.save());
            h.assertTrue(
                    !justice.publicSentence(accused.getUUID())
                            && !accused.isJailed()
                            && justice.criminalTerms(accused.getUUID()) == 0
                            && accused.isAlive(),
                    "Debt terms triggered criminal recidivism");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void strictCodeCountsOnlyCompletedCriminalTerms(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var accused = f.person(Profession.FARMER);
            var witness = f.person(Profession.MINER);
            var judge = f.person(Profession.JUDGE);
            var justice = f.village.justice;
            justice.laws().apply(CityLaws.Preset.STRICT);
            for (int i = 1; i <= 6; i++) {
                h.assertTrue(
                        justice.reportCrime(
                                f.level, accused, Crime.PICKPOCKET, witness, 20, f.desk),
                        "Missing charge");
                justice.caught(f.level, accused);
                h.assertTrue(justice.review(f.level, judge, f.court), "Missing review");
                f.place(accused);
                h.assertTrue(justice.admit(f.level, accused), "Missing admission");
                f.advance();
                h.assertTrue(
                        justice.criminalTerms(accused.getUUID()) == i,
                        "Exactly one criminal term expected");
            }
            justice.load(justice.save());
            h.assertTrue(
                    justice.publicSentence(accused.getUUID()),
                    "Missing public event for the strict code");
            var events =
                    Events.today(f.level, f.village).stream()
                            .filter(e -> e.kind == Events.Kind.JUDGEMENT)
                            .toList();
            h.assertTrue(
                    events.size() == 1 && events.getFirst().invites(witness),
                    "Wrong attendance or duplicate gathering");
            var event = events.getFirst();
            f.level.setDayTime(event.start + 1);
            justice.tick(f.level);
            int messages = f.village.history.size();
            justice.load(justice.save());
            justice.tick(f.level);
            h.assertTrue(
                    f.village.history.size() == messages && accused.isAlive(),
                    "Repeated call or premature conclusion");
            f.level.setDayTime(event.end - 100);
            justice.tick(f.level);
            justice.tick(f.level);
            h.assertTrue(
                    !accused.isAlive()
                            && !justice.publicSentence(accused.getUUID())
                            && justice.served(accused.getUUID()) == 6
                            && Events.today(f.level, f.village).stream()
                                    .noneMatch(e -> e.kind == Events.Kind.JUDGEMENT),
                    "Public judgement did not end exactly once");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void firstMurderMayBeSentencedByOwnerAndSurvivesSleep(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var accused = f.person(Profession.FARMER);
            var victim = f.person(Profession.MINER);
            var witness = f.person(Profession.FARMER);
            var justice = f.village.justice;
            victim.hurt(f.level.damageSources().mobAttack(accused), victim.getMaxHealth() * 4);
            h.assertTrue(
                    !victim.isAlive()
                            && justice.reportCrime(
                                    f.level, accused, Crime.MURDER, victim, 0, f.desk),
                    "A fatal incident was missed");
            f.village.buildings.remove(f.court.framePos.asLong());
            f.village.invalidateCaches();
            justice.caught(f.level, accused);
            var data = justice.save();
            data.getList("Cases", 10)
                    .getCompound(0)
                    .putLong("ReviewAt", f.level.getGameTime() - 70);
            justice.load(data);
            justice.tick(f.level);
            f.place(accused);
            h.assertTrue(
                    justice.admit(f.level, accused) && accused.isAwaitingJudgement(),
                    "The town hall did not cover a missing courthouse");
            f.level.setDayTime(17000);
            h.assertTrue(
                    justice.judge(f.level, accused.getUUID(), false)
                            && !justice.judge(f.level, accused.getUUID(), true),
                    "A first murder could not be decided once");
            h.assertTrue(
                    justice.gatherings(f.clock.day() + 1).size() == 1
                            && justice.served(accused.getUUID()) == 0,
                    "A verdict counted as time served");
            f.clock.sleep();
            f.level.setDayTime(0);
            justice.load(justice.save());
            justice.tick(f.level);
            var event = justice.gatherings(f.clock.day()).getFirst();
            h.assertTrue(
                    event.invites(witness) && accused.isAlive(),
                    "Sleeping skipped the public gathering");
            // If the entire gathering is skipped, move the same case to the next daytime slot.
            f.clock.sleep();
            justice.tick(f.level);
            h.assertTrue(
                    justice.gatherings(f.clock.day()).size() == 1 && accused.isAlive(),
                    "Sleep lost the scheduled verdict");
            f.level.setDayTime(justice.gatherings(f.clock.day()).getFirst().end - 100);
            justice.tick(f.level);
            h.assertTrue(
                    !accused.isAlive() && justice.served(accused.getUUID()) == 0,
                    "First murder verdict missing");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void courtNeedsASeatChestAndLecternAndJudgeActuallyWorks(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var accused = f.person(Profession.FARMER);
            var judge = f.person(Profession.JUDGE);
            var justice = f.village.justice;
            f.village.farms.assignHire(judge.getUUID(), f.court.framePos.asLong());
            h.assertTrue(
                    justice.reportCrime(f.level, accused, Crime.DISORDER, null, 0, f.desk),
                    "Missing hearing");
            justice.caught(f.level, accused);
            h.assertTrue(
                    ProfessionBuildings.equipped(f.level, f.court),
                    "Court equipment was not discovered");
            for (var point :
                    java.util.List.of(f.desk, f.desk.east(), f.court.containers.getFirst())) {
                var old = f.level.getBlockState(point);
                f.level.setBlockAndUpdate(point, Blocks.AIR.defaultBlockState());
                BuildingScanner.refreshFully(f.level, f.court);
                h.assertTrue(
                        !ProfessionBuildings.equipped(f.level, f.court)
                                && !justice.review(f.level, judge, f.court),
                        "A partially equipped court made a ruling");
                f.level.setBlockAndUpdate(point, old);
                BuildingScanner.refreshFully(f.level, f.court);
            }
            f.level.setDayTime(26000);
            var goal = new com.eli.townsfolk.entity.ai.justice.JudgeWorkGoal(judge);
            h.assertTrue(goal.canUse(), "Assigned judge could not start work");
            goal.start();
            for (int i = 0; i < 160 && goal.canContinueToUse() && justice.hasHearings(); i++)
                goal.tick();
            goal.stop();
            var row = justice.report(f.level).get(0).getAsJsonObject();
            h.assertTrue(
                    !justice.hasHearings()
                            && row.get("judgeId").getAsString().equals(judge.getUUID().toString()),
                    "Judge did not hear the case at the lectern");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void fullPrisonAndNoPrisonNeverTurnArrestsIntoTerms(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var inmate = f.person(Profession.MINER);
            var judge = f.person(Profession.JUDGE);
            var suspect = f.person(Profession.FARMER);
            var guard = f.person(Profession.GUARD);
            var justice = f.village.justice;
            f.place(inmate);
            inmate.jail(Calendar.day(f.level) + 10);
            for (int i = 0; i < 8; i++) suspect.addConviction();
            justice.reportCrime(f.level, suspect, Crime.THEFT, null, 200, f.desk);
            justice.caught(f.level, suspect);
            justice.review(f.level, judge, f.court);
            justice.noCell(f.level, suspect);
            h.assertTrue(
                    justice.dispatch(f.level, guard) == null
                            && suspect.isWanted()
                            && !suspect.isJailed()
                            && justice.served(suspect.getUUID()) == 0
                            && !justice.publicSentence(suspect.getUUID()),
                    "Arrest loop while the prison is full");
            inmate.release();
            justice.load(justice.save());
            h.assertTrue(
                    justice.dispatch(f.level, guard) == suspect, "A waiting case was not resumed");
            f.place(suspect);
            h.assertTrue(
                    justice.admit(f.level, suspect),
                    "Freed cell did not accept the waiting resident");
            suspect.kill();
            h.assertTrue(
                    !f.village.cellOwners.containsValue(suspect.getUUID())
                            && justice.served(suspect.getUUID()) == 0
                            && justice.report(f.level)
                                    .get(0)
                                    .getAsJsonObject()
                                    .get("stateId")
                                    .getAsString()
                                    .equals("cancelled"),
                    "Death credited an unfinished term or left the cell reserved");
            f.village.buildings.values().removeIf(b -> b.type == BuildingType.JAIL);
            f.village.invalidateCaches();
            for (int i = 0; i < 6; i++) {
                h.assertTrue(
                        justice.reportCrime(f.level, inmate, Crime.THEFT, null, 20, f.desk),
                        "Case could not be reported");
                justice.caught(f.level, inmate);
                justice.review(f.level, judge, f.court);
            }
            h.assertTrue(
                    !inmate.isWanted()
                            && !inmate.isJailed()
                            && justice.served(inmate.getUUID()) == 0
                            && !justice.publicSentence(inmate.getUUID()),
                    "Six fines were treated as terms served");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void restitutionThenFineFromFutureEarningsPreservesFoodAndDoesNotDuplicate(
            GameTestHelper h) {
        try (var f = new Scene(h)) {
            var judge = f.person(Profession.JUDGE);
            var victim = f.person(Profession.FARMER);
            var accused = f.person(Profession.MINER);
            var justice = f.village.justice;
            accused.credit(25);
            justice.reportCrime(f.level, accused, Crime.DISORDER, victim, 125, f.desk);
            justice.caught(f.level, accused);
            h.assertTrue(
                    justice.review(f.level, judge, f.court)
                            && victim.getPurse() == 25
                            && f.village.coffers == 0,
                    "The first partial payment did not go to the victim");
            var reloaded = new VillageJustice(f.village);
            reloaded.load(justice.save());
            accused.credit(VillageEconomy.FOOD_RESERVE + 130);
            reloaded.tick(f.level);
            h.assertTrue(
                    victim.getPurse() == 125
                            && accused.getPurse() == VillageEconomy.FOOD_RESERVE
                            && f.village.coffers == 30,
                    "Outstanding payment lost after reload or spent food money");
            var last = new VillageJustice(f.village);
            last.load(reloaded.save());
            accused.credit(200);
            last.tick(f.level);
            last.tick(f.level);
            h.assertTrue(
                    victim.getPurse() == 125
                            && f.village.coffers == 100
                            && accused.getPurse() == VillageEconomy.FOOD_RESERVE + 130
                            && last.served(accused.getUUID()) == 0,
                    "A fine was collected twice or treated as a completed term");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void debtIsReviewedOnlyAfterPersistentNonpaymentWithMeans(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var borrower = f.person(Profession.FARMER);
            var judge = f.person(Profession.JUDGE);
            var loan =
                    ResourceLoan.cash(
                            borrower.getUUID(),
                            UUID.randomUUID(),
                            f.bank.framePos.asLong(),
                            f.clock.day() - 10);
            f.village.resourceLoans.put(borrower.getUUID(), loan);
            f.village.justice.reviewDebt(f.level, borrower, loan);
            h.assertTrue(
                    !f.village.justice.reviewing(borrower.getUUID()),
                    "Poverty alone triggered a hearing");
            borrower.credit(400);
            f.village.bankAccounts.deposit(borrower, 400);
            f.village.justice.reviewDebt(f.level, borrower, loan);
            h.assertTrue(
                    f.village.justice.reviewing(borrower.getUUID())
                            && !loan.judged
                            && !Bank.requiresDetention(f.level, f.village, borrower, loan),
                    "An unreviewed claim resulted in detention");
            h.assertTrue(
                    f.village.justice.review(f.level, judge, f.court)
                            && loan.judged
                            && Bank.requiresDetention(f.level, f.village, borrower, loan),
                    "The court did not review the bank case");
            loan.payMoney(loan.balance);
            f.village.justice.tick(f.level);
            h.assertTrue(
                    !Bank.requiresDetention(f.level, f.village, borrower, loan),
                    "Payment left an active detention order");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void debtExtensionKeepsPrincipalAndDoesNotTriggerDetention(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var borrower = f.person(Profession.FARMER);
            var judge = f.person(Profession.JUDGE);
            var justice = f.village.justice;
            justice.laws().apply(CityLaws.Preset.LENIENT);
            var loan =
                    ResourceLoan.cash(
                            borrower.getUUID(),
                            UUID.randomUUID(),
                            f.bank.framePos.asLong(),
                            f.clock.day() - 10);
            int balance = loan.balance;
            f.village.resourceLoans.put(borrower.getUUID(), loan);
            borrower.credit(400);
            f.village.bankAccounts.deposit(borrower, 400);
            justice.reviewDebt(f.level, borrower, loan);
            h.assertTrue(justice.review(f.level, judge, f.court), "Missing debt hearing");
            justice.load(justice.save());
            justice.reviewDebt(f.level, borrower, loan);
            h.assertTrue(
                    loan.balance == balance
                            && loan.dueDay == f.clock.day() + 7
                            && !loan.judged
                            && !loan.sentenced
                            && !justice.busy(borrower.getUUID())
                            && !Bank.requiresDetention(f.level, f.village, borrower, loan),
                    "The extension changed principal, reopened the case immediately or ordered detention");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void crimeGoalUsesRealCashAndDoesNotNeedThreeHardshipDays(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var thief = f.person(Profession.UNEMPLOYED);
            var victim = f.person(Profession.MINER);
            victim.credit(VillageEconomy.FOOD_RESERVE + 60);
            f.level.setDayTime(6200);
            float risk = CrimeGoal.dailyRisk(thief);
            h.assertTrue(
                    risk > 0 && thief.getHardshipDays() == 0,
                    "A new resident could never roll intent");
            for (int i = 0; i < 6; i++) thief.noteHardship(true);
            h.assertTrue(
                    CrimeGoal.dailyRisk(thief) > risk, "Persistent hardship should raise risk");
            // Supply an already successful daily intent roll, as after a save before an
            // opportunity.
            thief.setLastCrimeDay(f.clock.day());
            thief.getPersistentData().putLong("townsfolk:crime_intent_day", f.clock.day());
            var goal = new CrimeGoal(thief);
            h.assertTrue(goal.canUse(), "Break-time theft was blocked behind ordinary leisure");
            goal.start();
            goal.tick();
            goal.stop();
            h.assertTrue(
                    thief.getPurse() > 0
                            && victim.getPurse() >= VillageEconomy.FOOD_RESERVE
                            && thief.getPurse() + victim.getPurse()
                                    == VillageEconomy.FOOD_RESERVE + 60,
                    "Theft created coins or consumed the victim's meal reserve");
            h.assertTrue(
                    !new CrimeGoal(thief).canUse() && f.village.justice.report(f.level).size() == 1,
                    "One daily incident started twice");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void eveningBurglaryUsesOnlyMarkedPublicCoinsAndSurvivesInterruptions(
            GameTestHelper h) {
        try (var f = new Scene(h)) {
            var thief = f.person(Profession.UNEMPLOYED);
            var victim = f.person(Profession.MINER);
            victim.credit(VillageEconomy.FOOD_RESERVE + 100);
            var pos = f.base.offset(2, 0, 3);
            f.level.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
            var store = f.register(BuildingType.STORAGE, pos.west(), pos.west(), pos.above(2));
            store.containers.add(pos);
            f.village.invalidateCaches();
            var box = StorageAccess.container(f.level, pos);
            box.setItem(0, new ItemStack(Items.EMERALD, 9));
            box.setItem(1, ModComponents.mark(new ItemStack(Items.EMERALD, 4)));
            store.domesticContainers.add(pos);
            h.assertTrue(
                    !Theft.burgle(f.level, f.village, thief, pos) && box.getItem(1).getCount() == 4,
                    "A household chest was treated as public storage");
            store.domesticContainers.remove(pos);
            f.village.contentsChanged();
            int before = f.village.wealth(f.level);
            thief.setLastCrimeDay(f.clock.day());
            thief.getPersistentData().putLong("townsfolk:crime_intent_day", f.clock.day());
            thief.getPersistentData().putBoolean("townsfolk:crime_wait_for_dusk", true);
            f.level.setDayTime(6200);
            h.assertTrue(
                    !new CrimeGoal(thief).canUse(),
                    "A planned burglary was spent on a lunch break");
            f.level.setDayTime(f.village.workEnd + 120);
            var interrupted = new CrimeGoal(thief);
            h.assertTrue(interrupted.canUse(), "The evening opportunity was lost");
            interrupted.start();
            interrupted.stop();
            var goal = new CrimeGoal(thief);
            h.assertTrue(goal.canUse(), "An interrupted approach lost the opportunity");
            goal.start();
            goal.tick();
            goal.stop();
            h.assertTrue(
                    thief.getPurse() == 4 * Economy.EMERALD
                            && box.getItem(1).isEmpty()
                            && box.getItem(0).getCount() == 9
                            && f.village.wealth(f.level) + thief.getPurse() == before
                            && f.village
                                    .justice
                                    .report(f.level)
                                    .get(0)
                                    .getAsJsonObject()
                                    .get("crimeId")
                                    .getAsString()
                                    .equals("theft"),
                    "Burglary changed private coins, skipped accounting or opened the wrong case");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void unsolvedCaseHidesIdentityAndExpiresAfterReload(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var suspect = f.person(Profession.FARMER);
            var guard = f.person(Profession.GUARD);
            var justice = f.village.justice;
            justice.unidentified(f.level, suspect, Crime.THEFT, null, 100, f.desk, 1, false);
            justice.load(justice.save());
            var row = justice.report(f.level).get(0).getAsJsonObject();
            h.assertTrue(
                    row.get("hidden").getAsBoolean()
                            && !row.toString().contains(suspect.getUUID().toString())
                            && !suspect.isWanted()
                            && justice.dispatch(f.level, guard) == null,
                    "Identity leaked before inspection");
            var scene = justice.investigate(f.level, guard);
            h.assertTrue(scene != null && scene.at().equals(f.desk), "No scene for the guard");
            justice.abandon(scene, guard);
            f.advance();
            f.advance();
            f.advance();
            row = justice.report(f.level).get(0).getAsJsonObject();
            h.assertTrue(
                    "unsolved".equals(row.get("stateId").getAsString())
                            && !justice.busy(suspect.getUUID())
                            && !suspect.isWanted(),
                    "An expired case became a conviction");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void officerAndDogMustInspectTheSceneBeforeAnyIdentification(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var suspect = f.person(Profession.FARMER);
            var guard = f.person(Profession.GUARD);
            var dog = EntityType.WOLF.create(f.level);
            dog.setNoAi(true);
            dog.moveTo(guard.getX(), guard.getY(), guard.getZ(), 0, 0);
            f.level.addFreshEntity(dog);
            try {
                var data = f.village.defense.save();
                var units = new ListTag();
                var unit = new CompoundTag();
                unit.putUUID("Id", dog.getUUID());
                unit.putString("Kind", "DOG");
                unit.putUUID("Handler", guard.getUUID());
                units.add(unit);
                data.put("Units", units);
                f.village.defense.load(data);
                var justice = f.village.justice;
                justice.unidentified(f.level, suspect, Crime.THEFT, null, 100, f.desk, 2, true);
                var goal = new InvestigateGoal(guard);
                h.assertTrue(goal.canUse(), "Officer could not inspect the nearby scene");
                goal.start();
                for (int i = 0; i < 99 && goal.canContinueToUse(); i++) goal.tick();
                h.assertTrue(
                        !suspect.isWanted()
                                && justice.report(f.level)
                                                .get(0)
                                                .getAsJsonObject()
                                                .get("searches")
                                                .getAsInt()
                                        == 0,
                        "Inspection credited before completion");
                goal.tick();
                goal.stop();
                justice.load(justice.save());
                var row = justice.report(f.level).get(0).getAsJsonObject();
                h.assertTrue(
                        row.get("dog").getAsBoolean()
                                && row.get("searches").getAsInt() == 1
                                && row.get("officer")
                                        .getAsString()
                                        .equals(guard.getUUID().toString())
                                && row.get("hidden").getAsBoolean() != suspect.isWanted()
                                && justice.investigate(f.level, guard) == null,
                        "Lost evidence, mismatched identity or duplicate search");
            } finally {
                dog.discard();
            }
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void communityServiceNeedsAttendanceAndNeverPaysWages(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var suspect = f.person(Profession.FARMER);
            var judge = f.person(Profession.JUDGE);
            var court = f.village.justice;
            court.laws().apply(CityLaws.Preset.LENIENT);
            court.reportCrime(f.level, suspect, Crime.PICKPOCKET, null, 0, f.desk);
            court.caught(f.level, suspect);
            court.review(f.level, judge, f.court);
            var square = f.village.square(f.level);
            h.assertTrue(
                    court.serviceDue(suspect) && !court.completeShift(f.level, suspect, f.desk),
                    "Service was credited away from the square");
            suspect.moveTo(square.getX() + .5, square.getY(), square.getZ() + .5, 0, 0);
            var work = new CommunityServiceGoal(suspect);
            h.assertTrue(work.canUse(), "Resident could not start community service");
            work.start();
            for (int i = 0; i < 199 && work.canContinueToUse(); i++) work.tick();
            h.assertTrue(court.serviceDue(suspect), "Partial shift credited");
            work.tick();
            work.stop();
            h.assertTrue(!court.serviceDue(suspect), "First shift was lost");
            court.load(court.save());
            h.assertTrue(
                    !court.completeShift(f.level, suspect, square),
                    "Service counted twice in one day");
            f.advance();
            h.assertTrue(
                    court.completeShift(f.level, suspect, square)
                            && !court.busy(suspect.getUUID())
                            && court.criminalTerms(suspect.getUUID()) == 0
                            && suspect.getPurse() == 0,
                    "Work was not completed, paid as a wage or treated as prison time");
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void exileReleasesTheCellAndPreventsImmediateRecruitment(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var suspect = f.person(Profession.FARMER);
            var victim = f.person(Profession.MINER);
            var judge = f.person(Profession.JUDGE);
            var court = f.village.justice;
            victim.kill();
            court.reportCrime(f.level, suspect, Crime.MURDER, victim, 0, f.desk);
            court.caught(f.level, suspect);
            court.review(f.level, judge, f.court);
            f.place(suspect);
            h.assertTrue(court.admit(f.level, suspect), "Missing owner decision");
            UUID id =
                    UUID.fromString(
                            court.report(f.level).get(0).getAsJsonObject().get("id").getAsString());
            h.assertTrue(
                    court.revise(f.level, id, VillageJustice.Decision.EXILE.ordinal())
                            && suspect.getVillage() == null
                            && suspect.isLeaving()
                            && suspect.getProfession() == Profession.VISITOR
                            && !f.village.cellOwners.containsValue(suspect.getUUID())
                            && !court.busy(suspect.getUUID()),
                    "Exile did not free the cell and start the walk away");
            var player = FakePlayerFactory.getMinecraft(f.level);
            var held = player.getMainHandItem();
            try {
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD, 8));
                suspect.interact(player, InteractionHand.MAIN_HAND);
                h.assertTrue(
                        suspect.isLeaving()
                                && suspect.getVillage() == null
                                && player.getMainHandItem().getCount() == 8,
                        "An exiled visitor was recruited before leaving");
            } finally {
                player.setItemInHand(InteractionHand.MAIN_HAND, held);
                suspect.discard();
            }
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "justice")
    public static void ownerCanCommuteLifeAndStaleCaseIdsCannotAffectAnotherCase(GameTestHelper h) {
        try (var f = new Scene(h)) {
            var suspect = f.person(Profession.FARMER);
            var victim = f.person(Profession.MINER);
            var judge = f.person(Profession.JUDGE);
            var court = f.village.justice;
            court.laws().apply(CityLaws.Preset.STRICT);
            victim.kill();
            court.reportCrime(f.level, suspect, Crime.MURDER, victim, 0, f.desk);
            court.caught(f.level, suspect);
            court.review(f.level, judge, f.court);
            f.place(suspect);
            h.assertTrue(court.admit(f.level, suspect), "Missing life sentence");
            court.load(court.save());
            f.advance();
            UUID id =
                    UUID.fromString(
                            court.report(f.level).get(0).getAsJsonObject().get("id").getAsString());
            h.assertTrue(
                    court.lifeSentence(suspect.getUUID())
                            && court.revise(f.level, id, VillageJustice.Decision.PARDON.ordinal())
                            && !suspect.isJailed()
                            && !court.busy(suspect.getUUID()),
                    "Pardon failed after reload");
            court.reportCrime(f.level, suspect, Crime.DISORDER, null, 0, f.desk);
            h.assertTrue(
                    !court.revise(f.level, id, VillageJustice.Decision.PARDON.ordinal())
                            && suspect.isWanted(),
                    "A stale verdict affected a different case");
        }
        h.succeed();
    }

    private static final class Scene implements AutoCloseable {
        final ServerLevel level;
        final VillageClock clock;
        final long day, time;
        final int progress;
        final Village village;
        final Building court, bank;
        final BlockPos base, desk;

        Scene(GameTestHelper h) {
            level = h.getLevel();
            time = level.getDayTime();
            clock = VillageClock.get(level);
            day = clock.day();
            progress = clock.progress();
            level.setDayTime(25000);
            base = h.absolutePos(new BlockPos(0, 2, 0));
            for (int x = 0; x <= 12; x++)
                for (int z = 0; z <= 12; z++)
                    for (int y = -1; y <= 3; y++) {
                        boolean wall =
                                x >= 3
                                        && x <= 9
                                        && z >= 3
                                        && z <= 9
                                        && (x == 3 || x == 9 || z == 3 || z == 9);
                        level.setBlock(
                                base.offset(x, y, z),
                                (wall || y == -1 ? Blocks.STONE : Blocks.AIR).defaultBlockState(),
                                2);
                    }
            village = new Village(UUID.randomUUID(), "Court", base);
            village.coffers = 0;
            VillageSavedData.get(level).villages.put(village.id, village);
            var gate = base.offset(6, 0, 3);
            var door =
                    ModBlocks.JAIL_DOOR
                            .get()
                            .defaultBlockState()
                            .setValue(DoorBlock.FACING, Direction.SOUTH);
            level.setBlock(gate, door, 2);
            level.setBlock(gate.above(), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 2);
            var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
            level.setBlock(base.offset(5, 0, 7), bed.setValue(BedBlock.PART, BedPart.FOOT), 2);
            level.setBlock(base.offset(5, 0, 6), bed.setValue(BedBlock.PART, BedPart.HEAD), 2);
            var jail =
                    register(BuildingType.JAIL, gate, base.offset(3, -1, 3), base.offset(9, 3, 9));
            BuildingScanner.refreshFully(level, jail);
            court = register(BuildingType.COURT, base.offset(2, 0, 0), base, base.offset(5, 2, 2));
            desk = base.offset(2, 0, 1);
            level.setBlockAndUpdate(desk, Blocks.LECTERN.defaultBlockState());
            level.setBlockAndUpdate(desk.east(), ModBlocks.CHAIR.get().defaultBlockState());
            bank =
                    register(
                            BuildingType.BANK,
                            base.offset(11, 0, 1),
                            base.offset(10, 0, 0),
                            base.offset(12, 2, 2));
            for (var building : java.util.List.of(court, bank)) {
                var chest = building.framePos.east(1).south(2);
                level.setBlockAndUpdate(chest, Blocks.BARREL.defaultBlockState());
                building.containers.add(chest);
            }
            BuildingScanner.refreshFully(level, court);
            register(
                    BuildingType.TOWN_SQUARE,
                    base.offset(1, 0, 6),
                    base.offset(0, 0, 4),
                    base.offset(2, 1, 8));
            village.invalidateCaches();
        }

        Building register(BuildingType type, BlockPos door, BlockPos lo, BlockPos hi) {
            var building =
                    new Building(
                            type,
                            door,
                            door,
                            Direction.NORTH,
                            BoundingBox.fromCorners(lo, hi),
                            true);
            village.buildings.put(door.asLong(), building);
            return building;
        }

        TownsfolkEntity person(Profession job) {
            var f = ModEntities.TOWNSFOLK.get().create(level);
            f.setNoAi(true);
            f.setVillageId(village.id);
            f.setProfession(job);
            f.moveTo(desk.getX() + .5, desk.getY(), desk.getZ() + 1.5, 0, 0);
            f.clearPurse();
            f.setOnGround(true);
            level.addFreshEntity(f);
            village.residentsCache = new ArrayList<>(village.residentsCache);
            if (!village.residentsCache.contains(f)) village.residentsCache.add(f);
            return f;
        }

        void place(TownsfolkEntity f) {
            var pos = base.offset(6, 0, 5);
            f.teleportTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
            if (village.justice.reserve(level, f) == null) throw new AssertionError("Missing cell");
        }

        void advance() {
            clock.advance(24000L);
            village.justice.tick(level);
        }

        @Override
        public void close() {
            for (var f : java.util.List.copyOf(village.residentsCache)) f.discard();
            VillageSavedData.get(level).villages.remove(village.id);
            clock.setDay(day);
            clock.advance(progress);
            level.setDayTime(time);
        }
    }
}
