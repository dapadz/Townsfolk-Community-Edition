package com.eli.townsfolk.village.hospitality;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.SeatEntity;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.venue.VenueBehavior;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.book.BookAccounts;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.community.ResidentHabits;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.TavernAccount;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.food.KitchenRecipes;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** The same live menu drives prospective guests, table service and paid catering. */
public final class Hospitality {
    private Hospitality() {}

    private static final String PENDING = "townsfolk:bar_waiting";
    private static final String PLACE = "townsfolk:bar_place", VISIT = "townsfolk:bar_visit";
    private static final String SERVED = "townsfolk:served_until",
            SIP = "townsfolk:sip_until",
            ORDER = "townsfolk:drink_order";
    private static final String MEAL = "townsfolk:table_meal", SOFT = "townsfolk:table_soft";

    public enum Kind {
        BEER,
        WINE,
        SOFT,
        FOOD;

        public boolean accepts(ItemStack stack) {
            return kind(stack) == this;
        }

        public boolean supplier(Building producer) {
            return switch (this) {
                case BEER -> producer.type == BuildingType.BREWERY;
                case WINE ->
                        producer.type == BuildingType.WINERY
                                || producer.type == BuildingType.VINEYARD;
                case SOFT, FOOD -> !producer.type.isVenue();
            };
        }
    }

    public static @Nullable Kind kind(ItemStack stack) {
        if (stack.isEmpty() || HouseholdStorage.forRestock(stack)) return null;
        if (DrinkProduction.beer(stack)) return Kind.BEER;
        if (DrinkProduction.wine(stack)) return Kind.WINE;
        if (DrinkProduction.softDrink(stack)) return Kind.SOFT;
        return VillageEconomy.meal(stack) ? Kind.FOOD : null;
    }

    public static boolean permitted(Building venue, @Nullable Kind kind) {
        return kind != null
                && (kind == Kind.FOOD
                        || kind == Kind.SOFT
                        || venue.type != BuildingType.FAMILY_INN && venue.venuePolicy.alcohol());
    }

    public static List<Kind> priorities(Building venue) {
        var list = new ArrayList<Kind>(4);
        if (venue.type == BuildingType.WINE_HOUSE) list.add(Kind.WINE);
        if (venue.type == BuildingType.FAMILY_INN || venue.type == BuildingType.INN)
            list.add(Kind.FOOD);
        if (venue.type == BuildingType.FAMILY_INN) list.add(Kind.SOFT);
        for (var k : Kind.values()) if (!list.contains(k)) list.add(k);
        list.removeIf(k -> !permitted(venue, k));
        return list;
    }

    public static int price(Building venue, ItemStack stack) {
        if (stack.isEmpty()) return 0;
        long cost =
                Math.ceilDiv(
                        WorkSupplies.cost(stack),
                        (long) WorkSupplies.COST_SCALE * stack.getCount());
        long basis = Math.max(Economy.worth(stack), cost);
        return Math.clamp(
                (basis * (100L + venue.venuePolicy.markup()) + 50) / 100, 1, Integer.MAX_VALUE);
    }

    public static BlockPos place(TownsfolkEntity guest) {
        return guest.getVehicle() instanceof SeatEntity && guest.getClaimedSeat() != null
                ? guest.getClaimedSeat()
                : guest.blockPosition();
    }

    public static void arrive(ServerLevel level, Building venue, TownsfolkEntity guest) {
        var data = guest.getPersistentData();
        if (data.getLong(VISIT) <= level.getGameTime()
                || data.getLong(PLACE) != venue.framePos.asLong()) {
            data.remove(MEAL);
            data.remove(SOFT);
            venue.tavern.visit(level);
            data.remove(PENDING);
            if (!Celebrations.sponsored(guest, venue)
                    && TavernAccount.rate(guest.getProfession()) == 0) {
                var payer = payer(level, venue, guest, true);
                boolean funded = payer != null && payer.spendable() > 0;
                venue.tavern.requested(level, funded);
                if (funded) data.putBoolean(PENDING, true);
            }
        }
        data.putLong(PLACE, venue.framePos.asLong());
        data.putLong(VISIT, level.getGameTime() + 120);
    }

    public static void leave(TownsfolkEntity guest) {
        var data = guest.getPersistentData();
        if (data.getBoolean(PENDING)
                && guest.level() instanceof ServerLevel level
                && guest.getVillage() != null) {
            var venue = guest.getVillage().buildings.get(data.getLong(PLACE));
            if (venue != null && venue.type.isVenue()) venue.tavern.leftWaiting(level);
        }
        data.remove(PENDING);
        data.remove(VISIT);
        data.remove(PLACE);
        data.remove(MEAL);
        data.remove(SOFT);
    }

    private static @Nullable TownsfolkEntity payer(
            ServerLevel level, Building venue, TownsfolkEntity guest, boolean inside) {
        if (!guest.isChild()) return guest;
        if (venue.type != BuildingType.FAMILY_INN) return null;
        TownsfolkEntity chosen = null;
        for (UUID id : new UUID[] {guest.getMotherId(), guest.getFatherId()}) {
            if (id == null
                    || !(level.getEntity(id) instanceof TownsfolkEntity parent)
                    || !parent.isAlive()
                    || parent.isJailed()
                    || parent.isUnderArrest()
                    || parent.isSleeping()
                    || parent.isChild()
                    || inside && !VenueInterior.floor(level, venue).contains(place(parent)))
                continue;
            if (chosen == null || parent.spendable() > chosen.spendable()) chosen = parent;
        }
        return chosen;
    }

    public static boolean waiting(ServerLevel level, Building venue, TownsfolkEntity guest) {
        if (!guest.isAlive()
                || guest.isSleeping()
                || guest.isJailed()
                || guest.isUnderArrest()
                || TavernAccount.rate(guest.getProfession()) > 0
                || !VenueBehavior.canServe(guest, venue)) return false;
        long now = level.getGameTime();
        var data = guest.getPersistentData();
        if (data.getLong(SERVED) > now || data.contains(ORDER) && data.getLong(SIP) > now)
            return false;
        boolean arrived =
                data.getLong(VISIT) > now && data.getLong(PLACE) == venue.framePos.asLong();
        if (!arrived && !(guest.getVehicle() instanceof SeatEntity)) return false;
        if (!VenueInterior.floor(level, venue).contains(place(guest))) return false;
        if (Celebrations.sponsored(guest, venue)) return true;
        var payer = payer(level, venue, guest, true);
        return payer != null && payer.spendable() > 0;
    }

    private record Source(
            @Nullable TownsfolkEntity keeper, @Nullable BlockPos chest, Container stock) {}

    private static List<Source> sources(
            ServerLevel level, Village village, Building venue, @Nullable TownsfolkEntity server) {
        List<Source> sources = new ArrayList<>();
        for (var keeper : server == null ? Shops.keepers(village, venue) : List.of(server)) {
            sources.add(new Source(keeper, null, keeper.services.supplies));
            sources.add(new Source(keeper, null, keeper.inventory));
        }
        if (!venue.shopBusy)
            for (var pos : StorageAccess.positions(level, venue.containers)) {
                var c = StorageAccess.container(level, pos);
                if (c != null) sources.add(new Source(null, pos, c));
            }
        return sources;
    }

    public static int[] stock(ServerLevel level, Village village, Building venue) {
        int[] stock = new int[4];
        for (var source : sources(level, village, venue, null)) {
            for (int i = 0; i < source.stock.getContainerSize(); i++) {
                var stack = source.stock.getItem(i);
                var kind = kind(stack);
                if (kind != null) stock[kind.ordinal()] += stack.getCount();
            }
        }
        return stock;
    }

    public static int target(ServerLevel level, Village village, Building venue, Kind kind) {
        int rooms = (int) venue.beds.stream().filter(village.guestBeds::containsKey).count();
        return Math.max(
                0,
                venue.tavern.target(level, kind, priorities(venue).getFirst() == kind, rooms)
                        - village.deliveries.committed(venue.framePos, kind::accepts));
    }

    public static int[] counts(ServerLevel level, Village village, Building venue) {
        return stock(level, village, venue);
    }

    /** The caller cannot forge a price, or claim the same portion twice after a sale. */
    public static final class Offer {
        private final Building venue;
        private final Source source;
        private final int slot, price;
        private final ItemStack sample;
        private boolean used;

        private Offer(Building venue, Source source, int slot) {
            this.venue = venue;
            this.source = source;
            this.slot = slot;
            this.sample = source.stock.getItem(slot).copyWithCount(1);
            this.price = Hospitality.price(venue, sample);
        }

        public ItemStack item() {
            return sample.copy();
        }

        public int price() {
            return price;
        }

        public Building venue() {
            return venue;
        }

        public @Nullable BlockPos chest() {
            return source.chest;
        }

        private boolean valid(ServerLevel level, Village village) {
            if (used
                    || village.buildings.get(venue.framePos.asLong()) != venue
                    || !permitted(venue, kind(sample))
                    || Hospitality.price(venue, sample) != price) return false;
            if (source.chest != null) {
                if (venue.shopBusy
                        || !StorageAccess.positions(level, venue.containers).contains(source.chest)
                        || village.economy.unreserved(level, source.chest, sample) == 0)
                    return false;
            } else if (source.keeper == null || !Shops.isKeeperOf(village, venue, source.keeper))
                return false;
            var c = container(level);
            return c != null
                    && slot < c.getContainerSize()
                    && ItemStack.isSameItemSameComponents(c.getItem(slot), sample);
        }

        private Container container(ServerLevel level) {
            return source.chest == null
                    ? source.stock
                    : StorageAccess.container(level, source.chest);
        }

        private ItemStack remove(ServerLevel level, Village village) {
            used = true;
            var c = container(level);
            ItemStack result = c.removeItem(slot, 1);
            c.setChanged();
            village.contentsChanged();
            return result;
        }
    }

    private static @Nullable Offer best(
            ServerLevel level,
            Village village,
            Building venue,
            @Nullable TownsfolkEntity server,
            Predicate<ItemStack> filter,
            List<Kind> preference,
            boolean heldOnly) {
        Offer best = null;
        int rank = Integer.MAX_VALUE;
        for (var source : sources(level, village, venue, server)) {
            if (heldOnly && source.chest != null) continue;
            for (int i = 0; i < source.stock.getContainerSize(); i++) {
                ItemStack stack = source.stock.getItem(i);
                if (stack.isEmpty()) continue;
                Kind category = kind(stack);
                if (category == null) continue;
                int score = preference.indexOf(category);
                if (score < 0
                        || score > rank
                        || !filter.test(stack)
                        || source.chest != null
                                && village.economy.unreserved(level, source.chest, stack) == 0)
                    continue;
                if (best == null
                        || score < rank
                        || score == rank && price(venue, stack) < best.price) {
                    best = new Offer(venue, source, i);
                    rank = score;
                }
            }
        }
        return best;
    }

    public static @Nullable Offer offer(
            ServerLevel level, Village village, Building venue, Predicate<ItemStack> filter) {
        if (!venue.type.isVenue() || !venue.enclosed || Shops.keeper(village, venue) == null)
            return null;
        return best(level, village, venue, null, filter, priorities(venue), false);
    }

    private static ItemStack checkout(
            ServerLevel level, Village village, Offer offer, @Nullable TownsfolkEntity payer) {
        if (!offer.valid(level, village)) return ItemStack.EMPTY;
        var account = offer.venue.tavern;
        var owner = account.owner(level, village, offer.venue);
        if (owner == null
                || payer == owner
                || (payer == null ? village.economy.discretionaryCash(level) : payer.spendable())
                        < offer.price) return ItemStack.EMPTY;
        int paid =
                payer == null
                        ? village.withdraw(level, offer.price, BookAccounts.Flow.EVENT, false)
                        : payer.spend(offer.price);
        if (paid != offer.price) {
            if (payer != null) payer.credit(paid);
            else if (paid > 0) village.earn(level, paid);
            return ItemStack.EMPTY;
        }
        ItemStack actual = offer.remove(level, village);
        if (actual.isEmpty()) {
            if (payer == null) village.earn(level, paid);
            else payer.credit(paid);
            return ItemStack.EMPTY;
        }
        account.merchandise(level, village, owner, actual, paid);
        village.economy.record(
                level,
                payer == null ? village.name : payer.getFolkName(),
                owner.getFolkName(),
                actual,
                paid,
                payer == null ? VillageEconomy.Purpose.PUBLIC : VillageEconomy.Purpose.PERSONAL);
        ModComponents.unmark(actual);
        return actual;
    }

    public static ItemStack buy(
            ServerLevel level, Village village, Offer offer, @Nullable TownsfolkEntity payer) {
        ItemStack actual = checkout(level, village, offer, payer);
        if (!actual.isEmpty()) offer.venue.tavern.order(level);
        return actual;
    }

    private static @Nullable Offer choice(
            ServerLevel level,
            Village village,
            Building venue,
            @Nullable TownsfolkEntity server,
            TownsfolkEntity guest,
            boolean inside,
            boolean heldOnly,
            boolean foodOnly) {
        var payer = payer(level, venue, guest, inside);
        if (payer == null || !VenueBehavior.canServe(guest, venue)) return null;
        var order = priorities(venue);
        if (foodOnly) order = List.of(Kind.FOOD);
        else if (guest.getHunger() < 55) {
            order.remove(Kind.FOOD);
            order.addFirst(Kind.FOOD);
        } else if (venue.type == BuildingType.TAVERN
                && (guest.getUUID().getLeastSignificantBits() & 1) != 0
                && order.contains(Kind.WINE)) {
            order.remove(Kind.WINE);
            order.addFirst(Kind.WINE);
        }
        boolean alcohol = !guest.isChild() && VenueBehavior.wantsAlcohol(guest);
        var data = guest.getPersistentData();
        return best(
                level,
                village,
                venue,
                server,
                stack -> {
                    if (price(venue, stack) > payer.spendable()) return false;
                    if (kind(stack) == Kind.FOOD)
                        return !inside || guest.getHunger() < 45 || !data.getBoolean(MEAL);
                    if (inside && kind(stack) == Kind.SOFT && data.getBoolean(SOFT)) return false;
                    if (!alcohol && DrinkProduction.alcohol(stack)) return false;
                    return WorkSupplies.room(guest.inventory, KitchenRecipes.material(stack));
                },
                order,
                heldOnly);
    }

    public static boolean available(
            ServerLevel level, Village village, Building venue, TownsfolkEntity guest) {
        return venue.type.isVenue()
                && venue.enclosed
                && ResidentRoutine.venueOpen(level.getDayTime(), village, venue.type)
                && Shops.keeper(village, venue) != null
                && (VenueBehavior.canServe(guest, venue) && Celebrations.sponsored(guest, venue)
                        || choice(level, village, venue, null, guest, false, false, false) != null);
    }

    public static int attraction(
            ServerLevel level, Village village, Building venue, TownsfolkEntity guest) {
        int family = guest.isChild() || !guest.getChildren().isEmpty() ? 15 : 0;
        int attraction =
                venue.tavern.reputation()
                        + switch (venue.type) {
                            case FAMILY_INN -> family;
                            case PUB ->
                                    (guest.getUUID().getLeastSignificantBits() & 1) == 0 ? 10 : 0;
                            case WINE_HOUSE ->
                                    (guest.getUUID().getLeastSignificantBits() & 1) != 0 ? 10 : 0;
                            case INN -> guest.getHomeBed() == null ? 10 : 0;
                            default -> 0;
                        };
        return Math.clamp(attraction + 10 - venue.venuePolicy.markup() / 4, 0, 100);
    }

    public static @Nullable Offer request(
            ServerLevel level,
            Village village,
            Building venue,
            TownsfolkEntity server,
            TownsfolkEntity guest) {
        if (!waiting(level, venue, guest) || Celebrations.sponsored(guest, venue)) return null;
        return choice(level, village, venue, server, guest, true, false, false);
    }

    public static void fillTray(
            ServerLevel level,
            Village village,
            TownsfolkEntity server,
            TownsfolkEntity guest,
            Offer offer) {
        if (offer.chest() == null
                || !offer.valid(level, village)
                || !waiting(level, offer.venue, guest)
                || !Shops.isKeeperOf(village, offer.venue, server)
                || !WorkSupplies.room(server.services.supplies, offer.sample)) return;
        WorkSupplies.keep(server, offer.remove(level, village));
        if (guest.getHunger() >= 70 || kind(offer.sample) == Kind.FOOD) return;
        var payer = payer(level, offer.venue, guest, true);
        if (payer == null) return;
        var side = choice(level, village, offer.venue, server, guest, true, false, true);
        if (side != null
                && offer.chest().equals(side.chest())
                && side.price <= payer.spendable() - offer.price
                && WorkSupplies.room(server.services.supplies, side.sample)
                && side.valid(level, village))
            WorkSupplies.keep(server, side.remove(level, village));
    }

    public static boolean serve(
            ServerLevel level,
            Village village,
            Building venue,
            TownsfolkEntity server,
            TownsfolkEntity guest) {
        if (!waiting(level, venue, guest)
                || !ResidentRoutine.venueOpen(level.getDayTime(), village, venue.type)
                || !VenueInterior.floor(level, venue).contains(server.blockPosition())
                || !Shops.isKeeperOf(village, venue, server)) return false;
        if (Celebrations.sponsored(guest, venue)) {
            // A failed banquet purchase must neither bill the guest nor block other tables.
            boolean served = Celebrations.serve(level, village, venue, guest);
            if (served && !guest.getPersistentData().contains(ORDER))
                guest.getPersistentData().putBoolean(MEAL, true);
            guest.getPersistentData().putLong(SERVED, level.getGameTime() + (served ? 500 : 160));
            return served;
        }
        var customer = payer(level, venue, guest, true);
        if (customer == null) return false;
        var order = choice(level, village, venue, server, guest, true, true, false);
        if (order == null) return false;
        var result = checkout(level, village, order, customer);
        if (result.isEmpty()) return false;
        venue.tavern.order(level);
        guest.getPersistentData().remove(PENDING);
        var data = guest.getPersistentData();
        data.putLong(SERVED, level.getGameTime() + 500);
        boolean drink = kind(result) != Kind.FOOD;
        int bill = order.price;
        ItemStack food = result;
        if (drink) {
            deliverDrink(level, guest, result);
            food = ItemStack.EMPTY;
            if (guest.getHunger() < 70) {
                var side = choice(level, village, venue, server, guest, true, true, true);
                if (side != null) {
                    food = checkout(level, village, side, customer);
                    if (!food.isEmpty()) bill += side.price;
                }
            }
        }
        if (!food.isEmpty()) {
            data.putBoolean(MEAL, true);
            ResidentHabits.ate(guest, food);
            var nutrition = food.get(net.minecraft.core.component.DataComponents.FOOD);
            guest.feed(nutrition == null ? 4 : Math.max(1, nutrition.nutrition()));
            VenueBehavior.servedMeal(guest, venue);
            var vessel = DrinkProduction.emptyVessel(food);
            if (!vessel.isEmpty()) WorkSupplies.product(server, venue, vessel);
        }
        guest.addHappiness(drink ? 10 : 6);
        if (guest == customer && guest.getRandom().nextFloat() < .35F)
            venue.tavern.tip(level, guest, server, bill / 10);
        return true;
    }

    public static void deliverDrink(ServerLevel level, TownsfolkEntity guest, ItemStack result) {
        var data = guest.getPersistentData();
        if (DrinkProduction.softDrink(result)) data.putBoolean(SOFT, true);
        data.put(ORDER, result.save(level.registryAccess()));
        data.putLong(SIP, level.getGameTime() + 1000);
        ItemStack rest = guest.addToInventory(result);
        if (!rest.isEmpty()) guest.spawnAtLocation(rest);
    }

    public static ItemStack takeOrder(TownsfolkEntity guest) {
        var data = guest.getPersistentData();
        if (!data.contains(ORDER)) return ItemStack.EMPTY;
        var ordered =
                ItemStack.parseOptional(guest.level().registryAccess(), data.getCompound(ORDER));
        data.remove(ORDER);
        if (data.getLong(SIP) < guest.level().getGameTime()
                || ordered.isEmpty()
                || guest.isChild() && DrinkProduction.alcohol(ordered)) return ItemStack.EMPTY;
        return guest.takeFromInventory(s -> ItemStack.isSameItemSameComponents(s, ordered), 1);
    }
}
