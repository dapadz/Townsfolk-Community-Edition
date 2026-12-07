package com.eli.townsfolk.gametest.village;

import static com.eli.townsfolk.gametest.village.VillageTestScene.ROOM;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.hospitality.InnBookings;
import com.eli.townsfolk.village.hospitality.InnRooms;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Exercises workshop accommodation, family room contracts, guest beds and lodging aid. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageLodgingGameTests {
    @GameTest(template = ROOM, batch = "workshop_lodging", timeoutTicks = 600)
    public static void hiredArtistMovesFromHouseToWorkshopAndSleepsThere(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        BlockPos oldBed = s.bed(3, 5);
        s.register(BuildingType.HOUSE_SMALL, List.of(s.box(2, 1, 3, 5, 5, 7)), s.entrance(2, 4));
        var artist = s.folk(Profession.ARTIST, 4, 4);
        h.assertTrue(
                oldBed.equals(s.village.claimBed(artist)), "Could not assign the initial house");
        artist.setHomeBed(oldBed);
        s.walls();
        BlockPos newBed = s.bed(10, 6);
        h.setBlock(new BlockPos(10, 2, 8), Blocks.CRAFTING_TABLE);
        Building shop =
                s.register(
                        BuildingType.WORKSHOP,
                        List.of(s.box(6, 1, 2, 12, 5, 10)),
                        s.entrance(6, 4));
        s.village.farms.assignHire(artist.getUUID(), shop.framePos.asLong());
        artist.refreshHome();
        h.assertTrue(
                newBed.equals(artist.getHomeBed())
                        && !s.village.bedOwners.containsKey(oldBed.asLong()),
                "Worker did not exchange their house bed for the assigned workshop bed");
        var stranger = s.folk(Profession.UNEMPLOYED, 3, 6);
        h.assertTrue(
                oldBed.equals(s.village.claimBed(stranger)),
                "The house did not reopen for another resident");
        Village reloaded = Village.load(s.village.save());
        h.assertTrue(
                reloaded.homeOf(artist.getUUID()) != null
                        && reloaded.homeOf(artist.getUUID()).type == BuildingType.WORKSHOP,
                "Worker housing was lost on reload");
        s.level.setDayTime(13100);
        artist.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        artist.getSleepingPos().filter(newBed::equals).isPresent(),
                                        "Artist did not sleep in the workshop"))
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "workshop_recruitment")
    public static void firstWorkshopCanRecruitAVisitorIntoItsOwnBed(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        BlockPos bed = s.bed(10, 5);
        h.setBlock(new BlockPos(10, 2, 8), Blocks.CRAFTING_TABLE);
        var shop =
                s.register(
                        BuildingType.WORKSHOP,
                        List.of(s.box(6, 1, 2, 12, 5, 10)),
                        s.entrance(6, 4));
        var visitor = s.folk(Profession.VISITOR, 5, 4);
        visitor.setVisitTarget(s.village.id, 1000);
        h.assertTrue(
                s.village.freeHouseBeds() == 0
                        && s.village.hiring.recruitWithLodging(s.level, visitor),
                "An empty workshop could not offer its own bed");
        h.assertTrue(
                visitor.getProfession() == Profession.ARTIST
                        && bed.equals(visitor.getHomeBed())
                        && s.village.homeOf(visitor.getUUID()) == shop,
                "The new worker lost their lodging");
        var second = s.folk(Profession.VISITOR, 5, 6);
        h.assertTrue(
                !s.village.hiring.recruitWithLodging(s.level, second),
                "A filled workshop recruited twice");
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "lodging_contract")
    public static void roomLeaseRenewsOnceAndEndsWithARealHome(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        BlockPos first = s.bed(10, 6), second = s.bed(8, 6);
        Building inn =
                s.register(BuildingType.INN, List.of(s.box(6, 1, 2, 12, 5, 10)), s.entrance(6, 4));
        var tenant = s.folk(Profession.UNEMPLOYED, 9, 6);
        tenant.clearPurse();
        tenant.credit(200);
        long day = Calendar.day(s.level);
        s.level.setDayTime(11100);
        h.assertTrue(
                InnRooms.edit(
                                s.village,
                                inn,
                                "room_grade",
                                first.asLong(),
                                InnRooms.Grade.SIMPLE.ordinal())
                        && InnRooms.edit(s.village, inn, "room_guests", second.asLong(), 1),
                "Could not set room policy");
        h.assertTrue(
                !InnBookings.reserve(s.level, s.village, second, tenant),
                "A local claimed the visitors' reserve");
        h.assertTrue(
                InnBookings.reserve(s.level, s.village, first, tenant)
                        && s.village.rentals.checkIn(s.level, tenant, inn, first)
                        && s.village.rentals.checkIn(s.level, tenant, inn, first)
                        && tenant.getPurse() == 100,
                "The same night was not billed exactly once");
        s.level.setDayTime(0);
        InnBookings.prune(s.level, s.village);
        var copy = Village.load(s.village.save());
        h.assertTrue(
                copy.guestBeds.isEmpty()
                        && first.equals(copy.rentals.bed(tenant.getUUID()))
                        && copy.bedOf(tenant.getUUID()) == null
                        && copy.freeTavernRooms() == 1,
                "A lease was lost, became a permanent address or occupied two rooms");
        h.assertTrue(
                copy.buildings.get(inn.framePos.asLong()).venuePolicy.rooms.visitorsOnly(second),
                "Lost visitor reserve");
        VillageClock.get(s.level).setDay(day + 1);
        s.level.setDayTime(11200);
        h.assertTrue(
                InnBookings.reserve(s.level, s.village, first, tenant)
                        && s.village.rentals.checkIn(s.level, tenant, inn, first)
                        && tenant.getPurse() == 0,
                "A second night must renew on the same bed");
        VillageClock.get(s.level).setDay(day);
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "lodging_family")
    public static void oneFamilyPaysForTwoBedsAndKeepsTheSuitePrivate(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        BlockPos first = s.bed(10, 6), second = s.bed(8, 6);
        Building inn =
                s.register(BuildingType.INN, List.of(s.box(6, 1, 2, 12, 5, 10)), s.entrance(6, 4));
        var payer = s.folk(Profession.UNEMPLOYED, 9, 6);
        var partner = s.folk(Profession.UNEMPLOYED, 8, 5);
        var outsider = s.folk(Profession.UNEMPLOYED, 9, 5);
        payer.marry(partner);
        payer.clearPurse();
        partner.clearPurse();
        payer.credit(300);
        s.level.setDayTime(11120);
        for (var bed : List.of(first, second))
            h.assertTrue(
                    InnRooms.edit(
                            s.village,
                            inn,
                            "room_grade",
                            bed.asLong(),
                            InnRooms.Grade.FAMILY.ordinal()),
                    "Missing family room");
        h.assertTrue(
                InnBookings.reserve(s.level, s.village, first, payer)
                        && s.village.rentals.checkIn(s.level, payer, inn, first),
                "Could not book the suite");
        h.assertTrue(
                !InnBookings.reserve(s.level, s.village, second, outsider),
                "Stranger admitted to a private suite");
        h.assertTrue(
                InnBookings.reserve(s.level, s.village, second, partner)
                        && s.village.rentals.checkIn(s.level, partner, inn, second)
                        && payer.getPurse() == 0
                        && partner.getPurse() == 0
                        && s.village.guestBeds.size() == 2,
                "The partner needed a second payment or occupied the same bed");
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "lodging_background")
    public static void absentTenantRenewsOnlyWithFundedWages(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        BlockPos bed = s.bed(10, 6);
        Building inn =
                s.register(BuildingType.INN, List.of(s.box(6, 1, 2, 12, 5, 10)), s.entrance(6, 4));
        var tenant = s.folk(Profession.UNEMPLOYED, 9, 6);
        tenant.clearPurse();
        tenant.credit(100);
        var id = tenant.getUUID();
        long day = Calendar.day(s.level);
        s.level.setDayTime(11100);
        h.assertTrue(
                InnRooms.edit(
                                s.village,
                                inn,
                                "room_grade",
                                bed.asLong(),
                                InnRooms.Grade.SIMPLE.ordinal())
                        && InnBookings.reserve(s.level, s.village, bed, tenant)
                        && s.village.rentals.checkIn(s.level, tenant, inn, bed),
                "Could not start tenancy");
        s.level.setDayTime(0);
        InnBookings.prune(s.level, s.village);
        var copy = Village.load(s.village.save());
        tenant.discard();
        VillageClock.get(s.level).setDay(day + 1);
        s.level.setDayTime(11200);
        var account = copy.payroll.account(id);
        account.pending = 150;
        InnBookings.prune(s.level, copy);
        var reloaded = Village.load(copy.save());
        InnBookings.prune(s.level, reloaded);
        h.assertTrue(
                reloaded.payroll.account(id).pending == 50
                        && reloaded.rentals.paid(id, inn, day + 1)
                        && id.equals(reloaded.guestBeds.get(bed)),
                "Absent tenant lost their reservation or paid the bill twice");
        s.level.setDayTime(0);
        InnBookings.prune(s.level, reloaded);
        VillageClock.get(s.level).setDay(day + 2);
        s.level.setDayTime(11200);
        var poor = Village.load(reloaded.save());
        poor.payroll.account(id).debt = 100;
        InnBookings.prune(s.level, poor);
        h.assertTrue(
                poor.payroll.account(id).pending == 50
                        && !poor.rentals.paid(id, inn, day + 2)
                        && poor.guestBeds.isEmpty(),
                "An unfunded salary paid for a room");
        VillageClock.get(s.level).setDay(day);
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "lodging_aid")
    public static void oneChurchGrantBuysShelterFromTheRealChest(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        BlockPos bed = s.bed(10, 6);
        Building inn =
                s.register(BuildingType.INN, List.of(s.box(6, 1, 2, 12, 5, 10)), s.entrance(6, 4));
        h.setBlock(new BlockPos(3, 2, 5), Blocks.BARREL);
        Building church =
                s.register(BuildingType.CHURCH, List.of(s.box(2, 1, 3, 5, 5, 7)), s.entrance(2, 4));
        BlockPos storage = s.at(3, 2, 5);
        var purse = StorageAccess.container(s.level, storage);
        purse.setItem(0, new ItemStack(Items.EMERALD, 2));
        var tenant = s.folk(Profession.UNEMPLOYED, 9, 6);
        tenant.clearPurse();
        s.level.setDayTime(11200);
        h.assertTrue(
                church.containers.contains(storage)
                        && InnRooms.edit(
                                s.village,
                                inn,
                                "room_grade",
                                bed.asLong(),
                                InnRooms.Grade.SIMPLE.ordinal()),
                "Missing room or parish donations");
        h.assertTrue(
                InnBookings.reserve(s.level, s.village, bed, tenant)
                        && s.village.rentals.checkIn(s.level, tenant, inn, bed)
                        && s.village.rentals.checkIn(s.level, tenant, inn, bed),
                "Shelter denied");
        h.assertTrue(
                purse.countItem(Items.EMERALD) == 1
                        && tenant.getPurse() == 0
                        && tenant.receivedAlmsToday(),
                "Relief did not consume exactly one donated emerald");
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "homeless_inn", timeoutTicks = 600)
    public static void residentWithoutAHomeRentsAnActualInnBed(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        BlockPos bed = s.bed(10, 6);
        BlockPos yardBed = s.bed(4, 3);
        Building inn =
                s.register(
                        BuildingType.TAVERN, List.of(s.box(4, 1, 1, 12, 5, 11)), s.entrance(6, 4));
        h.assertTrue(
                inn.beds.contains(bed) && !inn.beds.contains(yardBed),
                "The inn counted a bed in its yard");
        var guest = s.folk(Profession.UNEMPLOYED, 4, 6);
        guest.credit(300);
        s.level.setDayTime(13100);
        guest.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        guest.getSleepingPos().filter(bed::equals).isPresent(),
                                        "Resident remained in the inn yard instead of sleeping"))
                .thenExecuteFor(
                        110,
                        () ->
                                h.assertTrue(
                                        guest.getSleepingPos().filter(bed::equals).isPresent()
                                                && guest.getHomeBed() == null
                                                && s.village.guestBeds.size() == 1,
                                        "The guest lost their temporary lodging"))
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "strict_bed_roles")
    public static void oldDomesticClaimCannotUseAGuestBed(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        BlockPos guestBed = s.bed(10, 4), barracksBed = s.bed(10, 9);
        s.register(BuildingType.TAVERN, List.of(s.box(7, 1, 2, 12, 5, 6)), s.entrance(7, 4));
        s.register(BuildingType.BARRACKS, List.of(s.box(7, 1, 7, 12, 5, 12)), s.entrance(7, 9));
        var civilian = s.folk(Profession.UNEMPLOYED, 4, 4);
        var guard = s.folk(Profession.GUARD, 4, 9);
        s.village.bedOwners.put(guestBed.asLong(), civilian.getUUID());
        civilian.setHomeBed(guestBed);
        s.village.validateBeds(
                s.level,
                java.util.Set.of(civilian.getUUID(), guard.getUUID()),
                Calendar.day(s.level));
        h.assertTrue(
                s.village.bedOf(civilian.getUUID()) == null
                        && s.village.claimBed(civilian) == null
                        && s.village.claimBedFor(civilian.getUUID(), null) == null,
                "A home claim leaked into guest or guard beds");
        h.assertTrue(
                barracksBed.equals(s.village.claimBed(guard)) && s.village.freeTavernRooms() == 1,
                "The guard's assigned bed or guest capacity was wrong");
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "tavern_guest_room", timeoutTicks = 950)
    public static void tavernRoomHasOnePayingGuestAndReopensInTheMorning(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.village.lastTaxDay = Calendar.day(s.level);
        BlockPos bed = s.bed(10, 6);
        var tavern =
                s.register(
                        BuildingType.TAVERN, List.of(s.box(6, 1, 2, 12, 5, 10)), s.entrance(6, 4));
        BlockPos privateBed = s.bed(3, 5);
        Building home =
                s.register(
                        BuildingType.HOUSE_SMALL,
                        List.of(s.box(2, 1, 3, 5, 5, 7)),
                        s.entrance(2, 4));
        var resident = s.folk(Profession.UNEMPLOYED, 7, 4);
        h.assertTrue(
                privateBed.equals(s.village.claimBed(resident))
                        && s.village.homeOf(resident.getUUID()) == home,
                "Could not assign the private house");
        resident.setHomeBed(privateBed);
        resident.setNoAi(false);
        TownsfolkEntity first = s.folk(Profession.VISITOR, 5, 5),
                second = s.folk(Profession.MERCHANT, 5, 7);
        s.level.setDayTime(12800);
        for (TownsfolkEntity guest : List.of(first, second)) {
            guest.credit(1000);
            guest.setVisitTarget(s.village.id, 100);
            guest.setNoAi(false);
        }
        int initialPurses = first.getPurse() + second.getPurse();
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        (first.isSleeping() || second.isSleeping())
                                                && resident.getSleepingPos()
                                                        .filter(privateBed::equals)
                                                        .isPresent(),
                                        "Guest or resident did not reach their designated room"))
                .thenExecute(
                        () -> {
                            tavern.venuePolicy.configure("lodging", 0);
                            com.eli.townsfolk.village.hospitality.InnBookings.prune(
                                    s.level, s.village);
                        })
                .thenExecuteFor(
                        60,
                        () -> {
                            h.assertTrue(
                                    first.isSleeping() != second.isSleeping()
                                            && s.village.guestBeds.size() == 1
                                            && s.village.guestBeds.containsKey(bed),
                                    "Two guests shared one bed reservation");
                            int paid = initialPurses - first.getPurse() - second.getPurse();
                            h.assertTrue(
                                    paid == 300,
                                    "Expected one 300-coin room charge, observed " + paid);
                            h.assertTrue(
                                    s.village.freeTavernRooms() == 0
                                            && !tavern.contains(resident.blockPosition()),
                                    "Tavern occupancy counted a local resident");
                        })
                .thenExecute(() -> s.level.setDayTime(0))
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        !first.isSleeping()
                                                && !second.isSleeping()
                                                && s.village.guestBeds.isEmpty(),
                                        "The guest reservation outlived the night"))
                .thenExecute(
                        () -> {
                            h.assertTrue(
                                    s.village.freeTavernRooms() == 0,
                                    "Closed lodging was advertised");
                            tavern.venuePolicy.configure("lodging", 1);
                            h.assertTrue(
                                    s.village.freeTavernRooms() == 1, "The room did not reopen");
                            s.cleanUp();
                        })
                .thenSucceed();
    }
}
