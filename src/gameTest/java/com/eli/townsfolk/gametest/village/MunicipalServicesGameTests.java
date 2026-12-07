package com.eli.townsfolk.gametest.village;

import static com.eli.townsfolk.gametest.village.VillageTestScene.ROOM;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks guard shifts, town-funded supplies, meals and tax settlement. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class MunicipalServicesGameTests {
    @GameTest(template = ROOM, batch = "guard_kitchen", timeoutTicks = 1400)
    public static void townBuysIngredientsAndGuardEatsInsideOnceOnBreak(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        h.setBlock(new BlockPos(3, 2, 4), Blocks.BARREL);
        h.setBlock(new BlockPos(9, 2, 5), Blocks.SMOKER);
        h.setBlock(new BlockPos(10, 2, 5), Blocks.BARREL);
        var coop =
                s.register(
                        BuildingType.CHICKEN_COOP,
                        List.of(s.box(2, 1, 2, 5, 4, 8)),
                        s.entrance(2, 5));
        var kitchen =
                s.register(
                        BuildingType.GUARD_KITCHEN,
                        List.of(s.box(6, 1, 2, 12, 4, 10)),
                        s.entrance(6, 4));
        var seller = s.folk(Profession.POULTRY_KEEPER, 3, 5);
        var cook = s.folk(Profession.GUARD_COOK, 8, 5);
        var guard = s.folk(Profession.GUARD, 4, 6);
        s.village.farms.assignHire(seller.getUUID(), coop.framePos.asLong());
        s.village.farms.assignHire(cook.getUUID(), kitchen.framePos.asLong());
        StorageAccess.container(s.level, s.at(3, 2, 4))
                .setItem(0, ModComponents.mark(new ItemStack(Items.EGG, 4)));
        s.village.coffers = 2000;
        h.assertTrue(
                com.eli.townsfolk.village.economy.MunicipalSupply.missing(
                                        s.level, s.village, kitchen, new ItemStack(Items.EGG))
                                >= 4
                        && ProfessionBuildings.equipped(s.level, kitchen),
                "No initial order or equipment for the guard kitchen");
        seller.setNoAi(false);
        cook.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () -> {
                            h.assertTrue(
                                    Shops.count(
                                                    s.level,
                                                    kitchen,
                                                    stack -> stack.is(ModItems.FRIED_EGG.get()))
                                            == 4,
                                    "Guard cook did not stock the cooked egg delivery. "
                                            + cook.getWorkStatus().getString()
                                            + ", kitchen raw eggs "
                                            + Shops.count(
                                                    s.level, kitchen, stack -> stack.is(Items.EGG))
                                            + ", coop "
                                            + Shops.count(
                                                    s.level, coop, stack -> stack.is(Items.EGG))
                                            + ", cargo "
                                            + seller.services.publicCargo
                                            + ", seller "
                                            + seller.blockPosition()
                                            + " coins "
                                            + seller.getPurse()
                                            + ", seller position "
                                            + seller.position()
                                            + ", path "
                                            + seller.getNavigation().getTargetPos()
                                            + ", room "
                                            + seller.services.publicDestination
                                            + ", chest "
                                            + kitchen.containers
                                            + ", seller active "
                                            + seller.goalSelector.getAvailableGoals().stream()
                                                    .filter(g -> g.isRunning())
                                                    .map(
                                                            g ->
                                                                    g.getGoal()
                                                                            .getClass()
                                                                            .getSimpleName())
                                                    .toList()
                                            + ", kitchen at "
                                            + kitchen.doorPos
                                            + ", cook "
                                            + cook.blockPosition()
                                            + ", supplies "
                                            + cook.services.supplies.countItem(Items.EGG)
                                            + ", orders "
                                            + com.eli.townsfolk.village.economy.MunicipalSupply
                                                    .missing(
                                                            s.level,
                                                            s.village,
                                                            kitchen,
                                                            new ItemStack(Items.EGG)));
                            h.assertTrue(
                                    seller.getPurse() > 0
                                            && s.village.coffers < 2000
                                            && guard.services.lastGuardLunch < 0,
                                    "Unexpected supplier payment or an early lunch");
                        })
                .thenExecute(
                        () -> {
                            cook.setNoAi(true);
                            seller.setNoAi(true);
                            s.level.setDayTime(
                                    Schedule.breakStart(s.village.workStart, s.village.workEnd)
                                            + 10);
                            guard.setNoAi(false);
                        })
                .thenWaitUntil(
                        () -> {
                            h.assertTrue(
                                    guard.services.lastGuardLunch >= 0
                                            && kitchen.ownsPointsAt(guard.blockPosition())
                                            && guard.getPurse() == 0
                                            && Shops.count(
                                                            s.level,
                                                            kitchen,
                                                            stack ->
                                                                    stack.is(
                                                                            ModItems.FRIED_EGG
                                                                                    .get()))
                                                    == 3,
                                    "Guard did not eat a public ration inside the mess. "
                                            + guard.getWorkStatus().getString()
                                            + " at "
                                            + guard.position()
                                            + ", cook "
                                            + cook.position()
                                            + ", supplier "
                                            + seller.position()
                                            + ", route "
                                            + guard.getNavigation().getTargetPos()
                                            + ", door "
                                            + s.level.getBlockState(s.at(6, 2, 4))
                                            + ", stock "
                                            + Shops.count(
                                                    s.level,
                                                    kitchen,
                                                    com.eli.townsfolk.village.economy.VillageEconomy
                                                            ::meal)
                                            + ", purse "
                                            + guard.getPurse()
                                            + ", lunch "
                                            + guard.services.lastGuardLunch);
                        })
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    !new com.eli.townsfolk.entity.ai.guard.GuardLunchGoal(guard)
                                            .canUse(),
                                    "Guard claimed a second scheduled lunch");
                            s.cleanUp();
                        })
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "municipal_economy")
    public static void armorerSuppliesTreasuryFundedEquipment(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        h.setBlock(new BlockPos(3, 2, 4), Blocks.BARREL);
        h.setBlock(new BlockPos(9, 2, 5), Blocks.BARREL);
        var workshop =
                s.register(
                        BuildingType.ARMORER_SHOP,
                        List.of(s.box(2, 1, 2, 5, 4, 7)),
                        s.entrance(2, 5));
        var armory =
                s.register(
                        BuildingType.ARMOURY, List.of(s.box(7, 1, 2, 11, 4, 8)), s.entrance(7, 5));
        var maker = s.folk(Profession.ARMORER, 3, 5);
        var guard = s.folk(Profession.GUARD, 9, 6);
        s.village.farms.assignHire(maker.getUUID(), workshop.framePos.asLong());
        guard.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        StorageAccess.container(s.level, s.at(3, 2, 4))
                .setItem(0, ModComponents.mark(new ItemStack(Items.IRON_SWORD)));
        s.village.coffers = 800;
        var delivery = new com.eli.townsfolk.entity.ai.trade.PublicDeliveryGoal(maker);
        h.assertTrue(delivery.canUse(), "Armorer found no funded order");
        delivery.start();
        delivery.tick();
        h.assertTrue(
                maker.services.publicCargo.is(Items.IRON_SWORD) && s.village.coffers == 800,
                "Picking up the parcel paid the armorer too early or lost the cargo");
        BlockPos destination = s.at(9, 2, 6);
        maker.moveTo(destination.getX() + .5, destination.getY(), destination.getZ() + .5, 0, 0);
        delivery.tick();
        delivery.tick();
        h.assertTrue(
                maker.services.publicCargo.isEmpty()
                        && maker.getPurse() > 0
                        && maker.getPurse() + s.village.coffers == 800
                        && StorageAccess.container(s.level, s.at(9, 2, 5))
                                        .countItem(Items.IRON_SWORD)
                                == 1,
                "Paid delivery did not settle once");
        var issue = new com.eli.townsfolk.entity.ai.guard.ArmorySupplyGoal(guard);
        h.assertTrue(issue.canUse(), "Guard did not find the armory");
        issue.start();
        issue.tick();
        h.assertTrue(
                guard.getMainHandItem().is(Items.IRON_SWORD)
                        && guard.getPurse() == 0
                        && StorageAccess.container(s.level, s.at(9, 2, 5))
                                        .countItem(Items.IRON_SWORD)
                                == 0,
                "Guard did not receive a treasury-funded sword");
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "economy_tax")
    public static void weeklyTaxUsesPaidWagesAndBusinessMarginOnce(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        var worker = s.folk(Profession.FARMER, 3, 3);
        var teacher = s.folk(Profession.TEACHER, 4, 3);
        s.village.coffers = 500;
        var clock = com.eli.townsfolk.village.VillageClock.get(s.level);
        long day = clock.day();
        int progress = clock.progress();
        try {
            worker.earn(1000);
            s.village.economy.workingExpense(worker, 400);
            h.assertTrue(
                    s.village.payroll.invoice(teacher, 300) == 300, "The teacher was not paid");
            clock.advance(7 * 24000L);
            s.village.economy.collectTaxes(s.level);
            s.village.economy.collectTaxes(s.level);
            h.assertTrue(
                    worker.getPurse() == 940
                            && teacher.getPurse() == 270
                            && s.village.coffers == 290,
                    "Tax did not charge 10% of the realised margin and paid wages exactly once");
            Village reload = Village.load(s.village.save());
            reload.economy.collectTaxes(s.level);
            h.assertTrue(
                    reload.economy.account(worker.getUUID()).taxPaid == 60
                            && reload.economy.account(teacher.getUUID()).taxPaid == 30
                            && reload.coffers == 290,
                    "Reload duplicated or lost the tax payment");
        } finally {
            clock.setDay(day);
            clock.advance(progress);
            s.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "guard_shifts")
    public static void twoGuardsHandOverAtDuskAndDawnWithoutDoubleShifts(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        TownsfolkEntity first = s.folk(Profession.GUARD, 3, 5),
                second = s.folk(Profession.GUARD, 4, 5);
        s.village.noteResident(first);
        s.village.noteResident(second);
        long day = Calendar.day(s.level);
        var shift = s.village.guardShift(first.getUUID(), day);
        h.assertTrue(
                shift != s.village.guardShift(second.getUUID(), day)
                        && shift == s.village.guardShift(first.getUUID(), day + 1),
                "Without a relief crew a guard must not work two successive watches");
        s.level.setDayTime(11999);
        boolean firstDay = ResidentRoutine.guardOnDuty(first);
        s.level.setDayTime(12000);
        h.assertTrue(
                ResidentRoutine.guardOnDuty(first) != firstDay
                        && ResidentRoutine.guardOnDuty(second) == firstDay,
                "Dusk handover failed");
        s.level.setDayTime(23999);
        h.assertTrue(
                ResidentRoutine.guardOnDuty(first) != firstDay
                        && ResidentRoutine.guardOnDuty(second) == firstDay,
                "No watch before dawn");
        s.level.setDayTime(14000);
        h.assertTrue(
                ResidentRoutine.guardOnDuty(first) != ResidentRoutine.guardOnDuty(second),
                "Both guards work the same night");
        h.assertTrue(
                (ResidentRoutine.phase(first) == Schedule.Activity.SLEEP)
                        != (ResidentRoutine.phase(second) == Schedule.Activity.SLEEP),
                "The night watch and sleeping shift were not separated");
        s.level.setDayTime(18000);
        TownsfolkEntity nightGuard =
                ResidentRoutine.guardShift(first) == ResidentRoutine.GuardShift.NIGHT
                        ? first
                        : second;
        h.assertTrue(
                ResidentRoutine.phase(nightGuard) == Schedule.Activity.BREAK
                        && !ResidentRoutine.guardOnDuty(nightGuard),
                "Night watch did not stop for its scheduled meal");
        s.level.setDayTime(20000);
        h.assertTrue(
                ResidentRoutine.guardOnDuty(nightGuard),
                "Night watch did not resume after its meal");
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "barracks_night_rations", timeoutTicks = 900)
    public static void hungrySleepingGuardGetsBarracksRationsAndReturnsToTheSameBed(
            GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        BlockPos bed = s.bed(10, 6);
        BlockPos rationChest = s.at(8, 2, 4);
        s.level.setBlock(rationChest, Blocks.BARREL.defaultBlockState(), 3);
        StorageAccess.container(s.level, rationChest).setItem(0, new ItemStack(Items.BREAD, 2));
        Building barracks =
                s.register(
                        BuildingType.BARRACKS,
                        List.of(s.box(6, 1, 2, 12, 5, 10)),
                        s.entrance(6, 4));
        TownsfolkEntity guard = s.folk(Profession.GUARD, 9, 6);
        h.assertTrue(
                bed.equals(s.village.claimBed(guard))
                        && s.village.homeOf(guard.getUUID()) == barracks,
                "Could not assign the guard's bed");
        guard.setHomeBed(bed);
        guard.feed(-(guard.getHunger() - 6) / 4);
        guard.startSleeping(bed);
        s.level.setDayTime(13500);
        guard.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        guard.getHunger() >= 20
                                                && guard.getSleepingPos()
                                                        .filter(bed::equals)
                                                        .isPresent(),
                                        "Guard never ate or failed to return to the same bed"))
                .thenExecute(
                        () ->
                                h.assertTrue(
                                        StorageAccess.container(s.level, rationChest)
                                                        .getItem(0)
                                                        .getCount()
                                                == 1,
                                        "Guard did not eat from their barracks rations"))
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }
}
