package com.eli.townsfolk.gametest.village;

import static com.eli.townsfolk.gametest.village.VillageTestScene.ROOM;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.BreakGoal;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.social.GatherForEventGoal;
import com.eli.townsfolk.entity.ai.social.LeisureVisitGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.VillageAgenda;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Covers social visits, celebrations, tavern service and bathhouse reservations. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageSocialGameTests {
    @GameTest(template = ROOM, batch = "mutual_walk", timeoutTicks = 600)
    public static void bothPartnersWalkToTheirDate(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        Building park = s.register(BuildingType.PARK, List.of(s.box(2, 1, 2, 7, 4, 6)));
        var a = s.folk(Profession.UNEMPLOYED, 8, 10);
        var b = s.folk(Profession.UNEMPLOYED, 10, 10);
        a.setFemale(false);
        b.setFemale(true);
        a.addFriendship(b.getUUID(), 25);
        b.addFriendship(a.getUUID(), 25);
        b.addHappiness(50);
        h.assertTrue(
                s.village.meetings.invite(s.level, a, b), "Visible pair did not agree to meet");
        var plan = s.village.meetings.planned(a.getUUID());
        h.assertTrue(
                plan != null && park.contains(plan.place()),
                "Date destination was not reserved in the local park");
        s.level.setDayTime(plan.start());
        a.setNoAi(false);
        b.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () -> {
                            var next = s.village.meetings.planned(a.getUUID());
                            h.assertTrue(
                                    next != null
                                            && next.day() == plan.day() + 1
                                            && park.contains(a.blockPosition())
                                            && park.contains(b.blockPosition()),
                                    "Planned meeting not completed "
                                            + a.blockPosition()
                                            + " / "
                                            + b.blockPosition()
                                            + ", "
                                            + a.getWorkStatus().getString()
                                            + " / "
                                            + b.getWorkStatus().getString());
                        })
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "park_conversation", timeoutTicks = 600)
    public static void residentsWalkToTheirNearbyParkAndTalk(GameTestHelper h) {
        long time = h.getLevel().getDayTime();
        VillageTestScene s = new VillageTestScene(h);
        // A new test world starts on New Year's Day. Keep this village's ordinary
        // lunch break outside the festival without changing the shared calendar.
        s.village.agendaHours.put(
                VillageAgenda.Slot.FESTIVAL, new VillageAgenda.Window(8500, 11500));
        Building near = s.register(BuildingType.PARK, List.of(s.box(2, 1, 2, 5, 4, 5)));
        s.register(BuildingType.PARK, List.of(s.box(8, 1, 2, 11, 4, 5)));
        var first = s.folk(Profession.UNEMPLOYED, 2, 9);
        var second = s.folk(Profession.UNEMPLOYED, 4, 9);
        s.level.setDayTime(6200);
        first.setNoAi(false);
        second.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        near.contains(first.blockPosition())
                                                && near.contains(second.blockPosition())
                                                && first.friendship(second.getUUID()) > 0,
                                        "Residents did not meet in their nearby park "
                                                + near.bounds
                                                + " at "
                                                + s.level.getDayTime()
                                                + " friendship "
                                                + first.friendship(second.getUUID())
                                                + " first "
                                                + parkStatus(first)
                                                + " second "
                                                + parkStatus(second)))
                .thenExecute(
                        () -> {
                            s.cleanUp();
                            s.level.setDayTime(time);
                        })
                .thenSucceed();
    }

    private static String parkStatus(TownsfolkEntity person) {
        return person.position()
                + " ticks="
                + person.tickCount
                + " hunger="
                + person.getHunger()
                + " phase="
                + ResidentRoutine.phase(person)
                + " leisure="
                + person.activeGoal(LeisureVisitGoal.class)
                + " break="
                + person.activeGoal(BreakGoal.class)
                + " chat="
                + person.isChatting()
                + " status="
                + person.getWorkStatus().getString();
    }

    @GameTest(template = ROOM, batch = "festival_meal")
    public static void festivalWaitsForTheLastPackedLunch(GameTestHelper h) {
        var clock = VillageClock.get(h.getLevel());
        long day = clock.day(), time = h.getLevel().getDayTime();
        int progress = clock.progress();
        VillageTestScene s = new VillageTestScene(h);
        try {
            clock.setDay(0);
            s.level.setDayTime(6200);
            var guest = s.folk(Profession.UNEMPLOYED, 3, 3);
            guest.feed(-14);
            guest.inventory.setItem(0, new ItemStack(Items.BREAD));
            h.assertTrue(
                    !new GatherForEventGoal(guest).canUse(),
                    "Festival took priority over the packed lunch");
            var eating = new EatGoal(guest);
            h.assertTrue(eating.canUse(), "Resident could not start lunch");
            eating.start();
            eating.tick();
            h.assertTrue(
                    guest.inventory.isEmpty() && !new GatherForEventGoal(guest).canUse(),
                    "The last portion was interrupted after leaving the inventory");
            for (int i = 1; i < 32; i++) eating.tick();
            eating.stop();
            h.assertTrue(
                    !guest.isHungry() && new GatherForEventGoal(guest).canUse(),
                    "A resident could not join the festival after eating");
        } finally {
            s.cleanUp();
            s.level.setDayTime(time);
            clock.setDay(day);
            clock.advance(progress);
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "tavern_service", timeoutTicks = 700)
    public static void tavernKeeperServesARealVisitorDuringOpeningHours(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        h.setBlock(new BlockPos(8, 2, 5), com.eli.townsfolk.block.ModBlocks.CHAIR.get());
        h.setBlock(new BlockPos(10, 2, 5), Blocks.NOTE_BLOCK);
        h.setBlock(new BlockPos(10, 2, 6), Blocks.BARREL);
        s.register(BuildingType.TAVERN, List.of(s.box(3, 1, 1, 12, 5, 11)), s.entrance(6, 4));
        var keeper = s.folk(Profession.TAVERN_KEEPER, 9, 5);
        var guest = s.folk(Profession.VISITOR, 8, 5);
        guest.credit(1000);
        guest.setVisitTarget(s.village.id, 5000);
        keeper.inventory.addItem(new ItemStack(ModItems.MUG_OF_BEER.get()));
        s.level.setDayTime(11500);
        int balance = guest.getPurse();
        keeper.setNoAi(false);
        h.assertTrue(
                com.eli.townsfolk.entity.ai.SitGoal.settle(
                        guest, s.at(8, 2, 5), TownsfolkEntity.Action.SIT),
                "Guest could not sit in the tavern");
        var passerby = s.folk(Profession.VISITOR, 5, 5);
        passerby.credit(1000);
        int outsideBalance = passerby.getPurse();
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        guest.inventoryHas(
                                                        stack ->
                                                                stack.is(
                                                                        ModItems.MUG_OF_BEER.get()))
                                                && guest.getPurse() < balance,
                                        "Tavern did not serve and charge the real visitor"))
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    passerby.getPurse() == outsideBalance,
                                    "Keeper charged a passerby outside the tavern");
                            s.cleanUp();
                        })
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "bathhouse_places", timeoutTicks = 600)
    public static void bathersReserveAnIndoorPlaceAwayFromTheDoor(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        h.setBlock(new BlockPos(9, 2, 7), Blocks.WATER_CAULDRON);
        h.setBlock(new BlockPos(10, 2, 5), com.eli.townsfolk.block.ModBlocks.CHAIR.get());
        h.setBlock(new BlockPos(4, 2, 8), com.eli.townsfolk.block.ModBlocks.CHAIR.get());
        var bath =
                s.register(
                        BuildingType.BATHHOUSE,
                        List.of(s.box(3, 1, 1, 12, 5, 11)),
                        s.entrance(6, 4));
        h.assertTrue(
                !bath.seats.contains(s.at(4, 2, 8)),
                "A chair in the yard counted as an indoor place");
        var first = s.folk(Profession.UNEMPLOYED, 4, 4);
        var second = s.folk(Profession.UNEMPLOYED, 4, 6);
        // A stationary resident in the only doorway must not repel both visitors.
        s.folk(Profession.UNEMPLOYED, 6, 4);
        s.level.setDayTime(11500);
        first.setNoAi(false);
        second.setNoAi(false);
        h.assertTrue(
                com.eli.townsfolk.village.building.ProfessionBuildings.equipped(s.level, bath),
                "Bath water was not indexed");
        var approach = com.eli.townsfolk.village.hospitality.LeisurePlaces.choose(first, bath);
        h.assertTrue(
                approach != null
                        && approach.route() != null
                        && approach.route().getTarget().distSqr(s.at(10, 2, 5)) <= 1,
                "The path stopped at maximum diagonal reach even though a closer spot was available");
        h.startSequence()
                .thenWaitUntil(
                        () -> {
                            var bathers =
                                    List.of(first, second).stream()
                                            .filter(
                                                    person ->
                                                            person.isPassenger()
                                                                    && person.activeGoal(
                                                                            com.eli.townsfolk.entity
                                                                                    .ai.social
                                                                                    .LeisureVisitGoal
                                                                                    .class))
                                            .toList();
                            if (bathers.size() != 1)
                                h.assertTrue(
                                        false,
                                        "No visitor reached the bath's single indoor seat: "
                                                + List.of(first, second).stream()
                                                        .map(
                                                                f ->
                                                                        "at="
                                                                                + f.blockPosition()
                                                                                + " seat="
                                                                                + f.getClaimedSeat()
                                                                                + " target="
                                                                                + (f.activeRoute()
                                                                                                == null
                                                                                        ? "-"
                                                                                        : f.activeRoute()
                                                                                                .getTarget())
                                                                                + " status="
                                                                                + f.getWorkStatus()
                                                                                        .getString()
                                                                                + " goals="
                                                                                + f
                                                                                        .goalSelector
                                                                                        .getAvailableGoals()
                                                                                        .stream()
                                                                                        .filter(
                                                                                                g ->
                                                                                                        g
                                                                                                                .isRunning())
                                                                                        .map(
                                                                                                g ->
                                                                                                        g.getGoal()
                                                                                                                .getClass()
                                                                                                                .getSimpleName())
                                                                                        .toList())
                                                        .toList()
                                                + " door="
                                                + s.level.getBlockState(s.at(6, 2, 4)));
                            h.assertTrue(
                                    s.at(10, 2, 5).equals(bathers.getFirst().getClaimedSeat()),
                                    "A bath visitor sat in the yard");
                        })
                .thenExecuteFor(
                        60,
                        () -> {
                            long visiting =
                                    List.of(first, second).stream()
                                            .filter(
                                                    person ->
                                                            person.activeGoal(
                                                                    com.eli.townsfolk.entity.ai
                                                                            .social.LeisureVisitGoal
                                                                            .class))
                                            .count();
                            h.assertTrue(
                                    visiting == 1,
                                    "The single seat lost its bather or was reserved twice");
                        })
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }
}
