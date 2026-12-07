package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.venue.VenueBehavior;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.hospitality.Hospitality;
import com.eli.townsfolk.village.hospitality.LeisurePlaces;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.VillageAgenda;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/**
 * Book a table a day ahead. Invitations affect the normal seat and order goals. A reservation never
 * creates food, debits a purse or suspends an essential shift.
 */
public final class Celebrations {
    private final Village village;
    private final List<Booking> dates = new ArrayList<>(2);
    private long nextReview;

    public Celebrations(Village village) {
        this.village = village;
    }

    public static final class Booking {
        public final long day, site;
        public final String kind;
        public final @Nullable UUID payer;
        private final Set<UUID> guests = new LinkedHashSet<>(), served = new LinkedHashSet<>();
        private int spent;
        private boolean announced;

        private Booking(long day, long site, String kind, @Nullable UUID payer) {
            this.day = day;
            this.site = site;
            this.kind = kind;
            this.payer = payer;
        }

        public Component title() {
            return Text.t("village.evening.party_" + kind);
        }

        public int size() {
            return guests.size();
        }

        public boolean invited(UUID id) {
            return guests.contains(id);
        }
    }

    public @Nullable Booking on(long day) {
        for (var b : dates) if (b.day == day) return b;
        return null;
    }

    public static String occasion(long day) {
        return switch (Calendar.dayOfYear(day)) {
            case 12 -> "founding";
            case 32 -> "ball";
            case 45 -> "music";
            case 61 -> "beer";
            case 68 -> "harvest";
            case 74 -> "wine";
            case 87 -> "watch";
            default -> "";
        };
    }

    private static boolean eligible(TownsfolkEntity f) {
        if (!f.isAlive()
                || !f.isResident()
                || f.isWanted()
                || f.isJailed()
                || f.isUnderArrest()
                || f.isIll()) return false;
        return switch (f.getProfession()) {
            case GUARD, BARD, DANCER, BOUNCER, TAVERN_KEEPER, BATH_ATTENDANT -> false;
            default -> true;
        };
    }

    private @Nullable Booking plan(ServerLevel level, long day) {
        String kind = occasion(day);
        TownsfolkEntity host = null;
        if (village.weddingDay == day
                && village.weddingGroom != null
                && village.weddingBride != null) {
            host =
                    village.residents().stream()
                            .filter(Celebrations::eligible)
                            .filter(
                                    f ->
                                            f.getUUID().equals(village.weddingGroom)
                                                    || f.getUUID().equals(village.weddingBride))
                            .max(Comparator.comparingInt(TownsfolkEntity::spendable))
                            .orElse(null);
            if (host != null) kind = "wedding";
        }
        if (kind.isEmpty()) {
            for (var f : village.residents()) {
                long born = f.getBirthDay();
                if (born == TownsfolkEntity.UNKNOWN_BIRTH
                        || day <= born
                        || (day - born) % 96 != 0
                        || f.isChild()
                        || !eligible(f)) continue;
                host = f;
                kind = "birthday";
                break;
            }
        }
        if (kind.isEmpty()) return null;
        int budget = host == null ? publicBudget(level, village) : host.spendable() - 150;
        if (budget < 60) return null;
        var preferred =
                switch (kind) {
                    case "beer" -> BuildingType.PUB;
                    case "wine" -> BuildingType.WINE_HOUSE;
                    case "wedding", "birthday", "harvest" -> BuildingType.FAMILY_INN;
                    default -> BuildingType.TAVERN;
                };
        var venues =
                village.buildings.values().stream()
                        .filter(
                                b ->
                                        b.type.isVenue()
                                                && b.venuePolicy.events()
                                                && b.enclosed
                                                && BuildingScanner.contentsLoaded(level, b)
                                                && Shops.keeper(village, b) != null)
                        .filter(
                                b ->
                                        preferred != BuildingType.PUB
                                                        && preferred != BuildingType.WINE_HOUSE
                                                || b.venuePolicy.alcohol())
                        .sorted(
                                Comparator.comparingInt(
                                                (Building b) ->
                                                        (b.type == preferred ? 101 : 0)
                                                                + b.tavern.reputation())
                                        .reversed()
                                        .thenComparingLong(b -> b.framePos.asLong()))
                        .toList();
        var people = new ArrayList<>(village.residents());
        people.removeIf(f -> !eligible(f));
        if (host != null) {
            var owner = host;
            UUID other =
                    kind.equals("wedding")
                            ? owner.getUUID().equals(village.weddingGroom)
                                    ? village.weddingBride
                                    : village.weddingGroom
                            : owner.getSpouse();
            var partner =
                    people.stream().filter(f -> f.getUUID().equals(other)).findFirst().orElse(null);
            if (kind.equals("wedding") && partner == null) return null;
            people.removeIf(
                    f ->
                            f != owner
                                    && f != partner
                                    && !Events.close(village, f, owner)
                                    && (partner == null || !Events.close(village, f, partner)));
            people.sort(Comparator.comparingInt(f -> f == owner ? -2 : f == partner ? -1 : 0));
        } else
            people.sort(
                    Comparator.comparingLong(
                            f -> f.getUUID().getLeastSignificantBits() * (2 * day + 1)));
        for (Building venue : venues) {
            int seats = Math.min(Math.min(budget / 30, 12), LeisurePlaces.capacity(level, venue));
            if (seats < 2) continue;
            var b =
                    new Booking(
                            day,
                            venue.framePos.asLong(),
                            kind,
                            host == null ? null : host.getUUID());
            for (var f : people) {
                if (f.isChild()
                        && (venue.type != BuildingType.FAMILY_INN
                                || !b.guests.contains(f.getMotherId())
                                        && !b.guests.contains(f.getFatherId())
                                        && !b.guests.contains(
                                                village.historyFamily.guardian(f.getUUID()))))
                    continue;
                b.guests.add(f.getUUID());
                if (b.size() >= seats) break;
            }
            if (b.size() >= 2) return b;
        }
        return null;
    }

    private static int publicBudget(ServerLevel level, Village v) {
        return v.economy.discretionaryCash(level);
    }

    public void tick(ServerLevel level) {
        long today = Calendar.day(level);
        int tick = (int) Math.floorMod(level.getDayTime(), 24000L);
        var window = VillageAgenda.hours(village, VillageAgenda.Slot.TAVERN);
        boolean changed =
                dates.removeIf(
                        b -> {
                            var site = village.buildings.get(b.site);
                            if (b.kind.equals("wedding")
                                    && (b.day != village.weddingDay
                                            || b.payer == null
                                            || !b.payer.equals(village.weddingGroom)
                                                    && !b.payer.equals(village.weddingBride)))
                                return true;
                            return b.day < today
                                    || b.day > today + 1
                                    || site == null
                                    || !site.type.isVenue()
                                    || !site.venuePolicy.events();
                        });
        if (level.getGameTime() >= nextReview && village.hasVenue()) {
            nextReview = level.getGameTime() + 1200;
            for (long day = today; day <= today + 1; day++) {
                if (day == today && tick >= window.end() || on(day) != null) continue;
                Booking plan = plan(level, day);
                if (plan != null) {
                    dates.add(plan);
                    changed = true;
                }
            }
        }
        // The diary remains visible for the rest of the day. Supply targets only include future
        // guests.
        for (Building site : village.buildings.values())
            if (site.type.isVenue()) site.tavern.planBanquet(-1, 0);
        for (long day = today; day <= today + 1; day++) {
            Booking plan = on(day);
            if (plan == null) continue;
            Building venue = village.buildings.get(plan.site);
            var active = on(today);
            if (day == today && tick >= window.end()) continue;
            if (day == today || active == null || active.site != plan.site || tick >= window.end())
                venue.tavern.planBanquet(day, plan.size());
            if (day == today
                    && window.contains(tick)
                    && !plan.announced
                    && (!plan.kind.equals("wedding") || village.weddingHeld)) {
                plan.announced = true;
                var name =
                        venue.customName().isBlank()
                                ? venue.type.displayName
                                : Component.literal(venue.customName());
                village.record(
                        today,
                        VillageEvent.Kind.FESTIVAL,
                        Text.t("village.evening.started", plan.title(), name, plan.size()));
                changed = true;
            }
        }
        if (changed) VillageSavedData.get(level).setDirty();
    }

    public static @Nullable Building invitation(TownsfolkEntity guest) {
        Village town = guest.getVillage();
        if (town == null
                || !(guest.level() instanceof ServerLevel level)
                || !ResidentRoutine.tavernOpen(level.getDayTime(), town)) return null;
        var plan = town.celebrations.on(Calendar.day(level));
        if (plan == null
                || plan.kind.equals("wedding") && (!town.weddingHeld || town.weddingDay != plan.day)
                || !plan.guests.contains(guest.getUUID())
                || plan.served.contains(guest.getUUID())) return null;
        Building site = town.buildings.get(plan.site);
        return site != null && site.type.isVenue() && site.venuePolicy.events() ? site : null;
    }

    public static boolean sponsored(TownsfolkEntity guest, Building venue) {
        return invitation(guest) == venue;
    }

    /**
     * For the first half-hour reserve only the unclaimed portion of the banquet. A guest already on
     * the way counts in occupied(), never in both totals.
     */
    public static int expected(ServerLevel level, Village village, Building venue) {
        var hours = VillageAgenda.hours(village, VillageAgenda.Slot.TAVERN);
        long time = Math.floorMod(level.getDayTime(), 24000L);
        if (!venue.venuePolicy.events() || !hours.contains(time) || time - hours.start() >= 500)
            return 0;
        var plan = village.celebrations.on(Calendar.day(level));
        if (plan == null
                || plan.site != venue.framePos.asLong()
                || plan.kind.equals("wedding")
                        && (!village.weddingHeld || village.weddingDay != plan.day)) return 0;
        int waiting = 0;
        for (UUID id : plan.guests) {
            if (!plan.served.contains(id) && !LeisurePlaces.booked(level, venue, id)) waiting++;
        }
        return waiting;
    }

    public static boolean serve(
            ServerLevel level, Village village, Building venue, TownsfolkEntity guest) {
        if (guest.getVillage() != village
                || !sponsored(guest, venue)
                || !venue.contains(Hospitality.place(guest))) return false;
        var booking = village.celebrations.on(Calendar.day(level));
        if (booking == null) return false;
        TownsfolkEntity payer = null;
        if (booking.payer != null) {
            if (!(level.getEntity(booking.payer) instanceof TownsfolkEntity resident)
                    || !resident.isAlive()
                    || resident.getVillage() != village
                    || resident.isJailed()) return false;
            payer = resident;
        }
        int funds =
                payer == null
                        ? Math.min(800 - booking.spent, publicBudget(level, village))
                        : payer.spendable() - 150;
        if (funds <= 0) return false;
        var offer =
                Hospitality.offer(
                        level,
                        village,
                        venue,
                        s -> {
                            var k = Hospitality.kind(s);
                            return (k == Hospitality.Kind.FOOD || k == Hospitality.Kind.SOFT)
                                    && Hospitality.price(venue, s) <= funds
                                    && (k != Hospitality.Kind.SOFT
                                            || WorkSupplies.room(
                                                    guest.inventory, s.copyWithCount(1)));
                        });
        if (offer == null) return false;
        var meal = Hospitality.buy(level, village, offer, payer);
        if (meal.isEmpty()) return false;
        booking.served.add(guest.getUUID());
        booking.spent += offer.price();
        if (DrinkProduction.softDrink(meal)) Hospitality.deliverDrink(level, guest, meal);
        else {
            var food = meal.get(DataComponents.FOOD);
            guest.feed(food == null ? 1 : food.nutrition());
            VenueBehavior.servedMeal(guest, venue);
            var empty = DrinkProduction.emptyVessel(meal);
            if (!empty.isEmpty()) {
                var rest = guest.addToInventory(empty);
                if (!rest.isEmpty()) guest.spawnAtLocation(rest);
            }
        }
        guest.addHappiness(4);
        VillageSavedData.get(level).setDirty();
        return true;
    }

    public ListTag save() {
        var list = new ListTag();
        for (Booking b : dates) {
            var tag = new CompoundTag();
            tag.putLong("day", b.day);
            tag.putLong("site", b.site);
            tag.putString("kind", b.kind);
            tag.putInt("spent", b.spent);
            tag.putBoolean("announced", b.announced);
            if (b.payer != null) tag.putUUID("payer", b.payer);
            var guests = new ListTag();
            for (var id : b.guests) {
                var row = new CompoundTag();
                row.putUUID("id", id);
                row.putBoolean("served", b.served.contains(id));
                guests.add(row);
            }
            tag.put("guests", guests);
            list.add(tag);
        }
        return list;
    }

    public void load(ListTag list) {
        dates.clear();
        for (int i = 0; i < Math.min(2, list.size()); i++) {
            var tag = list.getCompound(i);
            var b =
                    new Booking(
                            tag.getLong("day"),
                            tag.getLong("site"),
                            tag.getString("kind"),
                            tag.hasUUID("payer") ? tag.getUUID("payer") : null);
            b.spent = Math.max(0, tag.getInt("spent"));
            b.announced = tag.getBoolean("announced");
            var guests = tag.getList("guests", 10);
            for (int j = 0; j < Math.min(12, guests.size()); j++) {
                var row = guests.getCompound(j);
                if (!row.hasUUID("id")) continue;
                var id = row.getUUID("id");
                b.guests.add(id);
                if (row.getBoolean("served")) b.served.add(id);
            }
            if (on(b.day) == null) dates.add(b);
        }
    }
}
