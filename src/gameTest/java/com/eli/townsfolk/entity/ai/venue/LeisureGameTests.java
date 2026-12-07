package com.eli.townsfolk.entity.ai.venue;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Personality;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.hospitality.LeisurePlaces;
import com.eli.townsfolk.village.work.ResidentRoutine;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class LeisureGameTests {
    private static TownsfolkEntity guest(GameTestHelper h) {
        var f = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        f.setProfession(Profession.UNEMPLOYED);
        f.setNoAi(true);
        var p = h.absolutePos(new BlockPos(4, 2, 4));
        f.moveTo(p.getX() + .5, p.getY(), p.getZ() + .5, 0, 0);
        return f;
    }

    private static Building venue(GameTestHelper h, BuildingType type, int z) {
        var door = h.absolutePos(new BlockPos(2, 2, z));
        return new Building(
                type,
                door,
                door,
                Direction.WEST,
                BoundingBox.fromCorners(door.offset(0, -1, -2), door.offset(6, 2, 2)),
                true);
    }

    @GameTest(template = "service_test", batch = "group_seat_routes")
    public static void eachApproachLeadsToItsOwnFreeSeat(GameTestHelper h) {
        var hall = venue(h, BuildingType.FAMILY_INN, 4);
        for (int x = 1; x <= 8; x++)
            for (int z = 2; z <= 6; z++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                for (int y = 2; y <= 4; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
            }
        for (int x = 3; x <= 8; x++)
            for (int z : new int[] {2, 6}) {
                var chair = new BlockPos(x, 2, z);
                h.setBlock(chair, ModBlocks.CHAIR.get());
                hall.seats.add(h.absolutePos(chair));
            }
        var taken = new java.util.HashSet<BlockPos>();
        for (int i = 0; i < 12; i++) {
            var visitor = guest(h);
            var start = h.absolutePos(new BlockPos(1, 2, 4));
            visitor.moveTo(start.getX() + .5, start.getY(), start.getZ() + .5);
            visitor.setOnGround(true);
            var place = LeisurePlaces.choose(visitor, hall);
            h.assertTrue(
                    place != null && place.chair() && place.route() != null,
                    "No path for visitor " + i);
            h.assertTrue(
                    place.route().getTarget().distSqr(place.pos()) <= 2
                            && taken.add(place.pos())
                            && LeisurePlaces.reserve(visitor, hall, place),
                    "Wrong seat or duplicate claim");
        }
        h.assertTrue(
                LeisurePlaces.choose(guest(h), hall) == null, "Double booking in a full venue");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "ru16_family_venue")
    public static void childrenNeedAParentASeatAndAnEarlyTable(GameTestHelper h) {
        var level = h.getLevel();
        long time = level.getDayTime();
        try {
            level.setDayTime(11500);
            var family = venue(h, BuildingType.FAMILY_INN, 4);
            for (int x = 1; x <= 8; x++)
                for (int z = 2; z <= 6; z++) {
                    h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                    for (int y = 2; y <= 4; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            for (int z : new int[] {3, 5}) {
                var chair = new BlockPos(5, 2, z);
                h.setBlock(chair, ModBlocks.CHAIR.get());
                family.seats.add(h.absolutePos(chair));
            }
            var parent = guest(h);
            var child = guest(h);
            child.setProfession(Profession.CHILD);
            child.inheritFrom(parent, guest(h));
            h.assertTrue(!VenueBehavior.canServe(child, family), "A child booked without a parent");
            var first = new LeisurePlaces.Place(family.seats.getFirst(), true, null);
            var last = new LeisurePlaces.Place(family.seats.getLast(), true, null);
            h.assertTrue(
                    LeisurePlaces.capacity(level, family) == 2,
                    "Wrong number of actual indoor chairs");
            family.venuePolicy.configure("capacity", 1);
            h.assertTrue(
                    LeisurePlaces.reserve(parent, family, first)
                            && !LeisurePlaces.reserve(child, family, last),
                    "A guest exceeded the configured occupancy cap");
            h.assertTrue(
                    LeisurePlaces.reserve(parent, family, first),
                    "An existing guest could not renew a full hall");
            family.venuePolicy.configure("capacity", 0);
            h.assertTrue(
                    LeisurePlaces.reserve(child, family, last)
                            && VenueBehavior.canServe(child, family)
                            && LeisurePlaces.company(child, family) > 0
                            && !VenueBehavior.canDrink(child),
                    "Family could not sit together safely");
            h.assertTrue(
                    !VenueBehavior.canServe(child, venue(h, BuildingType.PUB, 9)),
                    "Child allowed into a pub");
            VenueBehavior.consume(child, new ItemStack(ModItems.WINE.get()));
            h.assertTrue(VenueBehavior.intoxication(child) == 0, "A child consumed wine");
            level.setDayTime(13000);
            h.assertTrue(
                    !VenueBehavior.canServe(child, family),
                    "Family service continued for a child past 19:00");
            level.setDayTime(12000);
            LeisurePlaces.release(parent, family, first);
            h.assertTrue(
                    !VenueBehavior.canServe(child, family), "Child stayed without either parent");
        } finally {
            level.setDayTime(time);
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "ru16_evening_effects")
    public static void lastOrdersAndMorningAfterSurviveReload(GameTestHelper h) {
        var level = h.getLevel();
        long time = level.getDayTime();
        var clock = VillageClock.get(level);
        long day = clock.day();
        int progress = clock.progress();
        try {
            level.setDayTime(11500);
            var guest = guest(h);
            var pub = venue(h, BuildingType.PUB, 4);
            var beer = new ItemStack(ModItems.MUG_OF_BEER.get());
            var wine = new ItemStack(ModItems.WINE.get());
            VenueBehavior.consume(guest, beer);
            VenueBehavior.consume(guest, beer);
            VenueBehavior.consume(guest, wine);
            h.assertTrue(
                    !VenueBehavior.canServe(guest, pub)
                            && !VenueBehavior.canDrink(guest)
                            && !VenueBehavior.needsRest(guest),
                    "Service did not stop at the right threshold");
            var heavy = guest(h);
            for (int i = 0; i < 3; i++) VenueBehavior.consume(heavy, wine);
            heavy.load(heavy.saveWithoutId(new CompoundTag()));
            h.assertTrue(
                    VenueBehavior.needsRest(heavy) && ResidentRoutine.goHome(heavy),
                    "An intoxicated guest lost the homeward plan on reload");
            clock.sleep();
            level.setDayTime(800);
            heavy.addHappiness(100);
            VenueBehavior.tick(heavy);
            int after = heavy.getHappiness();
            VenueBehavior.tick(heavy);
            h.assertTrue(
                    after < 100
                            && heavy.getHappiness() == after
                            && VenueBehavior.hangover(heavy)
                            && !VenueBehavior.canDrink(heavy),
                    "Morning penalty was missing or charged twice");
            level.setDayTime(4000);
            VenueBehavior.tick(heavy);
            h.assertTrue(
                    !VenueBehavior.hangover(heavy)
                            && VenueBehavior.canDrink(heavy)
                            && VenueBehavior.intoxication(heavy) == 0,
                    "Hangover did not wear off");
        } finally {
            clock.setDay(day);
            clock.advance(progress);
            level.setDayTime(time);
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "ru16_venue_bans")
    public static void warningsAreLocalAndOnlyRepeatDisorderGetsAWeek(GameTestHelper h) {
        var level = h.getLevel();
        var clock = VillageClock.get(level);
        long day = clock.day();
        int progress = clock.progress();
        try {
            var a = venue(h, BuildingType.PUB, 4);
            var b = venue(h, BuildingType.PUB, 9);
            var offender = guest(h);
            var peer = guest(h);
            offender.setPersonality(Personality.SHY);
            int calm = VenueDisputes.risk(offender, peer);
            offender.addGrudge(peer.getUUID(), 70);
            offender.setPersonality(Personality.GRUMPY);
            h.assertTrue(VenueDisputes.risk(offender, peer) > calm, "Grudges and temper ignored");
            h.assertTrue(
                    VenueDisputes.warn(offender, a, false) == 0
                            && VenueDisputes.warn(offender, a, false) == 1,
                    "The first argument must be a warning");
            h.assertTrue(
                    VenueDisputes.banned(offender, a) && !VenueDisputes.banned(offender, b),
                    "Ban leaked to another pub");
            clock.setDay(day + 1);
            h.assertTrue(
                    !VenueDisputes.banned(offender, a)
                            && VenueDisputes.warn(offender, a, true) == 3,
                    "Wrong first disorder penalty");
            offender.load(offender.saveWithoutId(new CompoundTag()));
            clock.setDay(day + 3);
            h.assertTrue(!VenueBehavior.canServe(offender, a), "Ban disappeared on reload");
            clock.setDay(day + 4);
            h.assertTrue(
                    VenueDisputes.warn(offender, a, true) == 7, "Repeat disorder was forgotten");
            clock.setDay(day + 11);
            h.assertTrue(VenueBehavior.canServe(offender, a), "Seven-day ban did not expire");
        } finally {
            clock.setDay(day);
            clock.advance(progress);
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "ru16_table_company")
    public static void dinnerAndGiftsUseRealMealsAndPrivateGoods(GameTestHelper h) {
        var a = guest(h);
        var b = guest(h);
        var hall = venue(h, BuildingType.FAMILY_INN, 4);
        var town = new Village(UUID.randomUUID(), "Dinner", hall.framePos);
        a.addFriendship(b.getUUID(), 45);
        a.inventory.setItem(0, ModComponents.mark(new ItemStack(Items.DANDELION)));
        h.assertTrue(TableCompany.give(a, b).isEmpty(), "Shop merchandise given away");
        a.inventory.setItem(1, new ItemStack(Items.COOKIE, 3));
        h.assertTrue(
                TableCompany.give(a, b).is(Items.COOKIE)
                        && a.inventory.countItem(Items.COOKIE) == 2
                        && b.inventory.countItem(Items.COOKIE) == 1
                        && TableCompany.give(a, b).isEmpty(),
                "Gift copied or repeated");
        a.addGrudge(b.getUUID(), 10);
        b.addGrudge(a.getUUID(), 20);
        h.assertTrue(
                TableCompany.reconcile(a, b)
                        && a.grudge(b.getUUID()) == 0
                        && b.grudge(a.getUUID()) == 8,
                "Reconciliation must ease both grudges");
        b.addGrudge(a.getUUID(), -8);
        VenueBehavior.servedMeal(a, hall);
        VenueBehavior.servedMeal(b, hall);
        int purse = a.getPurse() + b.getPurse();
        TableCompany.enjoy(h.getLevel(), town, hall, a, b);
        h.assertTrue(
                !a.getMemories().isEmpty()
                        && !b.getMemories().isEmpty()
                        && a.getPurse() + b.getPurse() == purse
                        && a.inventory.countItem(Items.COOKIE) == 2
                        && b.inventory.countItem(Items.COOKIE) == 1,
                "Dinner charged twice or consumed a private ration");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "ru16_bouncer")
    public static void bouncerRespondsOnlyOnSiteAndNeverPunishesAWarning(GameTestHelper h) {
        var level = h.getLevel();
        long time = level.getDayTime();
        var hall = venue(h, BuildingType.PUB, 4);
        var town = new Village(UUID.randomUUID(), "Bouncer", hall.framePos);
        town.buildings.put(hall.framePos.asLong(), hall);
        VillageSavedData.get(level).villages.put(town.id, town);
        var bouncer = guest(h);
        var visitor = guest(h);
        var goal = new BouncerWorkGoal(bouncer);
        try {
            for (int x = 1; x <= 8; x++)
                for (int z = 2; z <= 6; z++) {
                    h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                    for (int y = 2; y <= 4; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            level.setDayTime(11500);
            bouncer.setProfession(Profession.BOUNCER);
            bouncer.setVillageId(town.id);
            bouncer.setNoAi(false);
            bouncer.feed(25);
            town.farms.assign(bouncer.getUUID(), hall.framePos.asLong());
            h.assertTrue(
                    !BouncerWorkGoal.call(level, hall, visitor, BouncerWorkGoal.Response.WARN),
                    "A bouncer responded before starting their shift");
            h.assertTrue(goal.canUse(), "Bouncer missed an open pub");
            goal.start();
            goal.tick();
            h.assertTrue(
                    BouncerWorkGoal.call(level, hall, visitor, BouncerWorkGoal.Response.WARN)
                            && BouncerWorkGoal.approaching(hall, visitor),
                    "No bouncer responded to a local argument");
            goal.tick();
            h.assertTrue(
                    !visitor.isWanted() && !BouncerWorkGoal.approaching(hall, visitor),
                    "A verbal warning led to a charge or never ended");
        } finally {
            goal.stop();
            VillageSavedData.get(level).villages.remove(town.id);
            level.setDayTime(time);
        }
        h.assertTrue(
                !BouncerWorkGoal.call(level, hall, visitor, BouncerWorkGoal.Response.WARN),
                "Off-duty bouncer responded");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "ru16_banquet_seats")
    public static void reservationsDoNotDoubleCountGuestsOnTheWay(GameTestHelper h) {
        var level = h.getLevel();
        long time = level.getDayTime();
        var hall = venue(h, BuildingType.TAVERN, 4);
        var town = new Village(UUID.randomUUID(), "Banquet", hall.framePos);
        var first = guest(h);
        var seats = new ListTag();
        for (int i = 0; i < 3; i++) {
            var guest = new CompoundTag();
            guest.putUUID("id", i == 0 ? first.getUUID() : UUID.randomUUID());
            guest.putBoolean("served", i == 2);
            seats.add(guest);
        }
        var record = new CompoundTag();
        record.putString("kind", "birthday");
        record.putLong("day", Calendar.day(level));
        record.putLong("site", hall.framePos.asLong());
        record.put("guests", seats);
        var bookings = new ListTag();
        bookings.add(record);
        town.celebrations.load(bookings);
        try {
            level.setDayTime(11000);
            h.assertTrue(
                    Celebrations.expected(level, town, hall) == 2, "A served guest kept a place");
            var spot = new LeisurePlaces.Place(hall.insidePos(), false, null);
            h.assertTrue(
                    LeisurePlaces.reserve(first, hall, spot)
                            && Celebrations.expected(level, town, hall) == 1
                            && LeisurePlaces.occupied(level, hall) == 1,
                    "A guest counted as both reserved and unclaimed");
            level.setDayTime(11500);
            h.assertTrue(
                    Celebrations.expected(level, town, hall) == 0
                            && LeisurePlaces.occupied(level, hall) == 1,
                    "Unclaimed seats did not reopen or an existing guest got evicted");
        } finally {
            level.setDayTime(time);
        }
        h.succeed();
    }
}
