package com.eli.townsfolk.village.hospitality;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.book.BookDates;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.logistics.LocalDeliveries;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class HospitalityGameTests {
    private static final class Scene {
        final ServerLevel level;
        final Village village;
        final Building venue;
        final TownsfolkEntity owner;
        final BlockPos entry;

        Scene(GameTestHelper h, BuildingType type) {
            level = h.getLevel();
            level.setDayTime(35500);
            entry = h.absolutePos(new BlockPos(5, 2, 1));
            village = new Village(UUID.randomUUID(), "Test", entry.west(4));
            village.residentsCache = new ArrayList<>();
            VillageSavedData.get(level).villages.put(village.id, village);
            for (int x = -3; x <= 3; x++)
                for (int z = 0; z < 9; z++) {
                    level.setBlockAndUpdate(
                            entry.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                    for (int y = 0; y < 3; y++)
                        level.setBlockAndUpdate(
                                entry.offset(x, y, z), Blocks.AIR.defaultBlockState());
                }
            venue = building(type, entry);
            owner = person(Profession.TAVERN_KEEPER, venue);
            owner.credit(1800);
        }

        Building building(BuildingType type, BlockPos anchor) {
            var b =
                    new Building(
                            type,
                            anchor,
                            anchor,
                            Direction.NORTH,
                            BoundingBox.fromCorners(
                                    anchor.offset(-2, -1, 0), anchor.offset(2, 2, 6)),
                            true);
            village.buildings.put(anchor.asLong(), b);
            return b;
        }

        TownsfolkEntity person(Profession role, Building b) {
            var f = ModEntities.TOWNSFOLK.get().create(level);
            f.setNoAi(true);
            f.setProfession(role);
            f.setVillageId(village.id);
            var p = entry.south(2);
            f.moveTo(p.getX() + .5, p.getY(), p.getZ() + .5, 0, 0);
            level.addFreshEntity(f);
            village.residentsCache.add(f);
            if (b != null) village.farms.assignHire(f.getUUID(), b.framePos.asLong());
            return f;
        }

        JsonObject report() {
            var json = new JsonObject();
            venue.tavern.describe(level, village, venue, json);
            return json.getAsJsonObject("tavern");
        }

        void done(GameTestHelper h) {
            for (var f : java.util.List.copyOf(village.residents())) f.discard();
            VillageSavedData.get(level).villages.remove(village.id);
            h.succeed();
        }
    }

    @GameTest(template = "service_test")
    public static void guestsOrderOnlyAtTablesAndPayOnce(GameTestHelper h) {
        var s = new Scene(h, BuildingType.PUB);
        var guest = s.person(Profession.FARMER, null);
        guest.credit(1000);
        s.owner.inventory.addItem(new ItemStack(ModItems.WINE.get()));
        s.owner.inventory.addItem(new ItemStack(ModItems.MUG_OF_BEER.get()));
        int before = guest.getPurse() + s.owner.getPurse();
        h.assertTrue(
                !Hospitality.serve(s.level, s.village, s.venue, s.owner, guest),
                "A passerby was charged");
        Hospitality.arrive(s.level, s.venue, guest);
        Hospitality.arrive(s.level, s.venue, guest);
        h.assertTrue(
                Hospitality.serve(s.level, s.village, s.venue, s.owner, guest),
                "Seated order failed");
        h.assertTrue(
                Hospitality.takeOrder(guest).is(ModItems.MUG_OF_BEER.get())
                        && Hospitality.takeOrder(guest).isEmpty()
                        && !Hospitality.serve(s.level, s.village, s.venue, s.owner, guest),
                "Wrong specialization or duplicate sale");
        var cash = s.report();
        h.assertTrue(
                cash.get("visits").getAsInt() == 1
                        && cash.get("orders").getAsInt() == 1
                        && cash.get("income").getAsInt() == 63
                        && guest.getPurse() + s.owner.getPurse() + s.venue.tavern.balance()
                                == before,
                "Sale, tip or purse conservation failed: " + cash);
        s.done(h);
    }

    @GameTest(template = "service_test")
    public static void familyInnAndCateringUseTheSameLiveStock(GameTestHelper h) {
        var s = new Scene(h, BuildingType.FAMILY_INN);
        var guest = s.person(Profession.FARMER, null);
        guest.credit(1000);
        s.owner.inventory.addItem(new ItemStack(ModItems.WINE.get()));
        s.owner.inventory.addItem(new ItemStack(Items.BREAD, 2));
        h.assertTrue(
                Hospitality.offer(s.level, s.village, s.venue, DrinkProduction::wine) == null,
                "Alcohol in a family menu");
        var quote = Hospitality.offer(s.level, s.village, s.venue, VillageEconomy::meal);
        int before = guest.getPurse();
        h.assertTrue(
                quote != null
                        && Hospitality.buy(s.level, s.village, quote, guest).is(Items.BREAD)
                        && Hospitality.buy(s.level, s.village, quote, guest).isEmpty()
                        && guest.getPurse() == before - quote.price(),
                "Duplicate banquet charge");
        var stale = Hospitality.offer(s.level, s.village, s.venue, VillageEconomy::meal);
        s.venue.venuePolicy.configure("markup", 90);
        h.assertTrue(
                stale != null
                        && Hospitality.buy(s.level, s.village, stale, guest).isEmpty()
                        && s.owner.inventory.countItem(Items.BREAD) == 1,
                "Changed quote consumed a portion");
        s.owner.inventory.addItem(new ItemStack(Items.BREAD));
        guest.feed(25);
        Hospitality.arrive(s.level, s.venue, guest);
        h.assertTrue(
                Hospitality.serve(s.level, s.village, s.venue, s.owner, guest),
                "Table service failed");
        guest.getPersistentData().remove("townsfolk:served_until");
        h.assertTrue(
                Hospitality.request(s.level, s.village, s.venue, s.owner, guest) == null,
                "A full guest ordered another meal during the same visit");
        Hospitality.leave(guest);
        h.assertTrue(
                Hospitality.available(s.level, s.village, s.venue, guest),
                "Previous meal blocked future visits");
        int target = Hospitality.target(s.level, s.village, s.venue, Hospitality.Kind.SOFT);
        s.venue.tavern.planBanquet(Calendar.day(s.level) + 1, 9);
        s.venue.tavern.planBanquet(Calendar.day(s.level) + 1, 9);
        h.assertTrue(
                Hospitality.target(s.level, s.village, s.venue, Hospitality.Kind.SOFT) == target + 9
                        && Building.load(s.venue.save()).tavern.banquetTomorrow(),
                "Duplicated or lost catering reservation");
        s.done(h);
    }

    @GameTest(template = "service_test", batch = "ru16_public_banquet")
    public static void publicFeastIsBookedAutomaticallyAndPaidOnceWithAnExactCalendarLink(
            GameTestHelper h) {
        var s = new Scene(h, BuildingType.PUB);
        var clock = VillageClock.get(s.level);
        long day = clock.day();
        int progress = clock.progress();
        try {
            clock.setDay(60);
            var first = s.person(Profession.FARMER, null);
            s.person(Profession.MINER, null);
            s.village.coffers = 2500;
            var cellar = s.entry.south(4);
            var counter = cellar.east();
            s.level.setBlockAndUpdate(cellar, Blocks.BARREL.defaultBlockState());
            s.level.setBlockAndUpdate(counter, Blocks.CRAFTING_TABLE.defaultBlockState());
            s.venue.containers.add(cellar);
            s.venue.workstations.add(counter);
            s.owner.inventory.addItem(new ItemStack(Items.BREAD, 2));
            s.venue.tavern.operates(s.level, s.village, s.venue, s.owner);
            s.village.celebrations.tick(s.level);
            var plan = s.village.celebrations.on(61);
            h.assertTrue(
                    plan != null
                            && plan.kind.equals("beer")
                            && plan.invited(first.getUUID())
                            && s.venue.tavern.banquetTomorrow(),
                    "Missing automatic booking, seats=" + LeisurePlaces.capacity(s.level, s.venue));
            JsonObject report = new JsonObject();
            BookDates.describe(s.level, s.village, report);
            h.assertTrue(
                    report.getAsJsonArray("datePlans").asList().stream()
                            .map(e -> e.getAsJsonObject())
                            .anyMatch(
                                    e ->
                                            e.has("site")
                                                    && e.get("site").getAsLong()
                                                            == s.venue.framePos.asLong()
                                                    && e.get("kind")
                                                            .getAsString()
                                                            .equals("BANQUET")),
                    "Calendar lost the actual venue");
            clock.setDay(61);
            s.village.celebrations.tick(s.level);
            var before = first.getPurse();
            int price = Hospitality.price(s.venue, new ItemStack(Items.BREAD));
            h.assertTrue(
                    Celebrations.serve(s.level, s.village, s.venue, first)
                            && !Celebrations.serve(s.level, s.village, s.venue, first)
                            && s.village.coffers == 2500 - price
                            && before == first.getPurse()
                            && s.report().get("income").getAsInt() == price,
                    "The public banquet did not pay the right till from the treasury");
            s.level.setDayTime(41500);
            s.village.celebrations.tick(s.level);
            h.assertTrue(
                    s.report().get("banquetGuests").getAsInt() == 0,
                    "Expired booking inflated the next order");
        } finally {
            clock.setDay(day);
            clock.advance(progress);
            s.level.setDayTime(35500);
        }
        s.done(h);
    }

    @GameTest(template = "service_test")
    public static void oneSponsoredPortionSurvivesReloadWithoutChargingGuests(GameTestHelper h) {
        var s = new Scene(h, BuildingType.FAMILY_INN);
        var sponsor = s.person(Profession.FARMER, null);
        var guest = s.person(Profession.FARMER, null);
        var second = s.person(Profession.FARMER, null);
        guest.spend(guest.getPurse());
        sponsor.credit(1000);
        second.credit(1000);
        var bread = new ItemStack(Items.BREAD, 2);
        int price = Hospitality.price(s.venue, bread);
        s.owner.inventory.addItem(bread);
        var booking = new CompoundTag();
        booking.putLong("day", Calendar.day(s.level));
        booking.putLong("site", s.venue.framePos.asLong());
        booking.putString("kind", "birthday");
        booking.putUUID("payer", sponsor.getUUID());
        var guests = new ListTag();
        for (var invited : java.util.List.of(guest, second)) {
            var row = new CompoundTag();
            row.putUUID("id", invited.getUUID());
            guests.add(row);
        }
        booking.put("guests", guests);
        var dates = new ListTag();
        dates.add(booking);
        s.village.celebrations.load(dates);
        int before = sponsor.getPurse(), owner = s.owner.getPurse(), other = second.getPurse();
        h.assertTrue(
                Hospitality.available(s.level, s.village, s.venue, guest),
                "A penniless invited guest was refused");
        Hospitality.arrive(s.level, s.venue, guest);
        h.assertTrue(
                Hospitality.serve(s.level, s.village, s.venue, s.owner, guest)
                        && guest.getPurse() == 0
                        && sponsor.getPurse() == before - price
                        && s.owner.getPurse() + s.venue.tavern.balance() == owner + price,
                "Host or guest paid the wrong bill");
        s.village.celebrations.load(s.village.celebrations.save());
        s.venue.tavern.load(s.venue.tavern.save());
        h.assertTrue(
                !Celebrations.sponsored(guest, s.venue)
                        && Celebrations.sponsored(second, s.venue)
                        && !Celebrations.serve(s.level, s.village, s.venue, guest),
                "A banquet was billed twice after reload");
        sponsor.spend(sponsor.getPurse());
        Hospitality.arrive(s.level, s.venue, second);
        h.assertTrue(
                !Hospitality.serve(s.level, s.village, s.venue, s.owner, second)
                        && second.getPurse() == other
                        && s.owner.inventory.countItem(Items.BREAD) == 1
                        && s.report().get("income").getAsInt() == price
                        && s.report().get("orders").getAsInt() == 1,
                "Failed catering was billed personally or consumed stock");
        s.done(h);
    }

    @GameTest(template = "service_test")
    public static void legacyTavernLoadsWithoutTillOrPolicy(GameTestHelper h) {
        var s = new Scene(h, BuildingType.TAVERN);
        s.venue.beds.add(s.entry.south(2));
        s.venue.containers.add(s.entry.south(3));
        var tag = s.venue.save();
        tag.remove("Tavern");
        tag.remove("VenuePolicy");
        var restored = Building.load(tag);
        h.assertTrue(
                restored != null
                        && restored.type == BuildingType.TAVERN
                        && restored.beds.equals(s.venue.beds)
                        && restored.containers.equals(s.venue.containers)
                        && restored.venuePolicy.markup() == 40
                        && restored.venuePolicy.alcohol()
                        && restored.venuePolicy.lodging()
                        && restored.tavern.balance() == 0
                        && restored.tavern.reputation() == 50
                        && restored.tavern.arrears() == 0,
                "An old tavern lost its rooms, inventory locations or default settings");
        int money = s.owner.getPurse();
        s.village.buildings.put(restored.framePos.asLong(), restored);
        h.assertTrue(
                restored.tavern.operates(s.level, s.village, restored, s.owner)
                        && restored.tavern.balance() + s.owner.getPurse() == money,
                "Migration created new capital");
        int initial = restored.tavern.balance();
        restored.tavern.load(restored.tavern.save());
        h.assertTrue(
                initial > 0
                        && restored.tavern.operates(s.level, s.village, restored, s.owner)
                        && restored.tavern.balance() == initial
                        && s.owner.getPurse() == money - initial,
                "Old owner was charged twice after the first save");
        s.done(h);
    }

    @GameTest(template = "service_test")
    public static void venueWagesAndRoomsSurviveReloadWithoutMintingCoins(GameTestHelper h) {
        var s = new Scene(h, BuildingType.INN);
        var employee = s.person(Profession.BOUNCER, s.venue);
        var other = s.building(BuildingType.TAVERN, s.entry.east(4));
        var neighbor = s.person(Profession.BOUNCER, other);
        int before = s.owner.getPurse(), first = employee.getPurse(), second = neighbor.getPurse();
        h.assertTrue(
                InnBookings.price(s.venue) == 500
                        && InnBookings.price(other) == 300
                        && s.venue.tavern.operates(s.level, s.village, s.venue, s.owner),
                "Wrong rates or assigned owner");
        s.venue.tavern.tick(s.level, s.village, s.venue);
        s.venue.tavern.load(s.venue.tavern.save());
        s.venue.tavern.tick(s.level, s.village, s.venue);
        h.assertTrue(
                employee.getPurse() == first + 200
                        && neighbor.getPurse() == second
                        && s.report().get("wages").getAsInt() == 200
                        && s.venue.tavern.balance() + s.owner.getPurse() == before - 200,
                "Incorrect or repeated wages");
        s.venue.venuePolicy.configure("lodging", 0);
        h.assertTrue(
                !InnBookings.available(s.venue) && InnBookings.available(other),
                "Lodging toggle leaked between inns");
        s.venue.tavern.close(s.level, s.village, s.venue);
        h.assertTrue(
                s.owner.getPurse() == before - 200 && s.venue.tavern.balance() == 0,
                "Deletion lost cash");
        s.done(h);
    }

    @GameTest(template = "service_test", batch = "local_delivery")
    public static void remoteDeliveryWaitsForTravelAndPaysOnlyOnceAfterReload(GameTestHelper h) {
        var s = new Scene(h, BuildingType.PUB);
        s.level.setDayTime(26200);
        var brewery = s.building(BuildingType.BREWERY, s.entry.east(4));
        s.person(Profession.BREWER, brewery);
        var yard = s.building(BuildingType.COURIER_YARD, s.entry.west(4));
        var courier = s.person(Profession.COURIER, yard);
        courier.setNoAi(false);
        var chest = s.entry.south(2).east();
        var cellar = s.entry.south(2).west();
        for (var pos : java.util.List.of(chest, cellar))
            s.level.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
        brewery.containers.add(chest);
        s.venue.containers.add(cellar);
        var stock = (Container) s.level.getBlockEntity(chest);
        var target = (Container) s.level.getBlockEntity(cellar);
        stock.setItem(0, ModComponents.mark(new ItemStack(ModItems.MUG_OF_BEER.get(), 6)));
        s.venue.tavern.operates(s.level, s.village, s.venue, s.owner);
        int purse = courier.getPurse();
        var board = s.village.deliveries;
        board.setRange(1);
        h.assertTrue(
                board.offer(
                        s.owner,
                        s.venue,
                        DrinkProduction::beer,
                        2,
                        Hospitality.Kind.BEER::supplier),
                "No courier from the yard");
        int cash = s.owner.getPurse() + s.venue.tavern.balance();
        var pending = board.save();
        var unavailable = stock.removeItem(0, 6);
        board.load(pending);
        board.background(s.level);
        h.assertTrue(
                board.order(s.level, s.owner.getUUID()) == null
                        && courier.services.parcels.isEmpty()
                        && !board.inTransit(s.owner)
                        && s.owner.getPurse() + s.venue.tavern.balance() == cash,
                "An unavailable seller was paid from a restored reservation");
        stock.setItem(0, unavailable);
        s.village.contentsChanged();
        board.load(pending);
        board.background(s.level);
        var order = board.order(s.level, s.owner.getUUID());
        h.assertTrue(
                order != null
                        && s.owner.getPurse() + s.venue.tavern.balance() == cash
                        && board.collect(courier, order),
                "Restored order charged early or failed fresh checkout");
        courier.moveTo(s.entry.south(7), 0, 0);
        // Recreate the saved state of a trip crossing a non-ticking chunk. No chunk tickets are
        // added.
        var tag = board.save();
        var leg = tag.getList("Legs", 10).getCompound(0);
        leg.putBoolean("Remote", true);
        board.load(tag);
        s.owner.services.deliveryCarrier =
                null; // Simulate the village loading ahead of the buyer's current state.
        board.background(s.level);
        h.assertTrue(
                target.isEmpty() && courier.getPurse() == purse && board.inTransit(s.owner),
                "The timer released the order early");
        leg.putLong("ETA", s.level.getGameTime());
        board.load(tag);
        board.background(s.level);
        board.load(board.save());
        board.background(s.level);
        h.assertTrue(
                target.countItem(ModItems.MUG_OF_BEER.get()) == 2
                        && stock.countItem(ModItems.MUG_OF_BEER.get()) == 4
                        && courier.getPurse() == purse + LocalDeliveries.fee(order.price())
                        && courier.services.parcels.isEmpty()
                        && board.manifest().isEmpty()
                        && !board.inTransit(s.owner),
                "Remote travel lost goods or double-charged the buyer after a restart");
        s.done(h);
    }

    @GameTest(template = "service_test", batch = "local_delivery")
    public static void courierReturnsOnlyMarkedBottlesWithoutAnotherFee(GameTestHelper h) {
        var s = new Scene(h, BuildingType.TAVERN);
        s.level.setDayTime(26200);
        var winery = s.building(BuildingType.WINERY, s.entry.east(4));
        s.person(Profession.WINEMAKER, winery);
        var yard = s.building(BuildingType.COURIER_YARD, s.entry.west(4));
        var courier = s.person(Profession.COURIER, yard);
        courier.setNoAi(false);
        var chest = s.entry.south(2).east();
        var cellar = s.entry.south(2).west();
        for (var pos : java.util.List.of(chest, cellar))
            s.level.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
        winery.containers.add(chest);
        s.venue.containers.add(cellar);
        var stock = (Container) s.level.getBlockEntity(chest);
        var target = (Container) s.level.getBlockEntity(cellar);
        stock.setItem(0, ModComponents.mark(new ItemStack(ModItems.WINE.get(), 6)));
        target.setItem(0, ModComponents.mark(new ItemStack(Items.GLASS_BOTTLE, 3)));
        target.setItem(1, new ItemStack(Items.GLASS_BOTTLE, 2));
        s.venue.tavern.operates(s.level, s.village, s.venue, s.owner);
        int purse = courier.getPurse();
        var board = s.village.deliveries;
        board.setRange(1);
        h.assertTrue(
                board.offer(
                        s.owner,
                        s.venue,
                        DrinkProduction::wine,
                        2,
                        Hospitality.Kind.WINE::supplier),
                "No order at the winery");
        var order = board.order(s.level, s.owner.getUUID());
        h.assertTrue(order != null && board.collect(courier, order), "No wine loaded");
        h.assertTrue(
                board.deliver(courier, courier.services.parcels.getFirst(), cellar)
                        && !courier.services.parcels.isEmpty()
                        && courier.services.parcels.getFirst().returning()
                        && target.countItem(Items.GLASS_BOTTLE) == 2
                        && !board.inTransit(s.owner),
                "Courier did not separate the tavern's empty bottles from private property");
        h.assertTrue(
                board.deliver(courier, courier.services.parcels.getFirst(), chest)
                        && stock.countItem(Items.GLASS_BOTTLE) == 3
                        && courier.getPurse() == purse + LocalDeliveries.fee(order.price())
                        && courier.services.parcels.isEmpty(),
                "Empty bottles earned a second fee or disappeared");
        s.done(h);
    }

    @GameTest(template = "service_test")
    public static void barUsesItsTillForDeliveredBeer(GameTestHelper h) {
        var s = new Scene(h, BuildingType.PUB);
        s.level.setDayTime(26200);
        var brewery = s.building(BuildingType.BREWERY, s.entry.east(4));
        var brewer = s.person(Profession.BREWER, brewery);
        var stable = s.building(BuildingType.STABLE, s.entry.west(4));
        s.village.deliveries.setRange(1); // Compact test structure, distant purchase policy.
        var carrier = s.person(Profession.COURIER, stable);
        carrier.setNoAi(false);
        var chest = s.entry.south(2).east();
        var cellar = s.entry.south(2).west();
        for (var pos : java.util.List.of(chest, cellar))
            s.level.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
        brewery.containers.add(chest);
        s.venue.containers.add(cellar);
        var stock = (Container) s.level.getBlockEntity(chest);
        stock.setItem(0, ModComponents.mark(new ItemStack(ModItems.MUG_OF_BEER.get(), 6)));
        s.venue.tavern.operates(s.level, s.village, s.venue, s.owner);
        int vendor = brewer.getPurse(),
                transport = carrier.getPurse(),
                till = s.venue.tavern.balance();
        h.assertTrue(
                s.village.deliveries.offer(
                        s.owner,
                        s.venue,
                        DrinkProduction::beer,
                        2,
                        Hospitality.Kind.BEER::supplier),
                "No carrier accepted the bar order");
        var order = s.village.deliveries.order(s.level, s.owner.getUUID());
        h.assertTrue(
                order != null && s.village.deliveries.collect(carrier, order),
                "Carrier failed to pick up the lot");
        var parcel = carrier.services.parcels.getFirst();
        h.assertTrue(s.village.deliveries.deliver(carrier, parcel, cellar), "Delivery failed");
        int cost = order.price() + LocalDeliveries.fee(order.price());
        h.assertTrue(
                till - s.venue.tavern.balance() == cost
                        && s.report().get("purchases").getAsInt() == cost
                        && brewer.getPurse() - vendor + carrier.getPurse() - transport == cost
                        && stock.countItem(ModItems.MUG_OF_BEER.get()) == 4,
                "Duplicate charges or missing money: " + s.report());
        s.done(h);
    }
}
