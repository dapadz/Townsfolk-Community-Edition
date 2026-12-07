package com.eli.townsfolk.village.hospitality;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.culture.ChurchFunds;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.family.BedUse;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.health.Hospital;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/**
 * A guest bed stays separate from a permanent address. A lease gives one tenant first refusal next
 * evening.
 */
public final class RentalLedger {
    public enum Failure {
        FULL,
        MONEY,
        ROUTE,
        GUARDIAN
    }

    private record Lease(
            long venue, BlockPos bed, long day, int nights, int rate, boolean shared) {}

    private final Village village;
    private final Map<UUID, Lease> leases = new LinkedHashMap<>();
    private final Map<BlockPos, UUID> tenants = new HashMap<>();
    private final Map<UUID, Failure> failures = new HashMap<>();
    private long checkedAt = Long.MIN_VALUE;

    public RentalLedger(Village village) {
        this.village = village;
    }

    public @Nullable UUID holder(BlockPos bed) {
        return tenants.get(bed);
    }

    public boolean rents(UUID id) {
        return leases.containsKey(id);
    }

    public @Nullable BlockPos bed(UUID id) {
        Lease lease = leases.get(id);
        return lease == null ? null : lease.bed;
    }

    public boolean paid(UUID id, Building inn, long day) {
        var lease = leases.get(id);
        return lease != null && lease.day == day && lease.venue == inn.framePos.asLong();
    }

    public void refused(UUID id, Failure failure) {
        if (village.roster.containsKey(id)) failures.put(id, failure);
    }

    public void release(UUID id) {
        failures.remove(id);
        var lease = leases.remove(id);
        if (lease != null) tenants.remove(lease.bed, id);
        village.guestBeds
                .entrySet()
                .removeIf(
                        entry -> {
                            if (!entry.getValue().equals(id)) return false;
                            village.guestBedUntil.remove(entry.getKey());
                            return true;
                        });
    }

    public void close(Building inn) {
        for (var entry : List.copyOf(leases.entrySet()))
            if (entry.getValue().venue == inn.framePos.asLong()) release(entry.getKey());
    }

    public boolean reserved(Building inn, BlockPos bed) {
        if (village.guestBeds.containsKey(bed) || tenants.containsKey(bed)) return true;
        if (inn.venuePolicy.rooms.grade(bed) != InnRooms.Grade.FAMILY) return false;
        for (var place : inn.venuePolicy.rooms.suite(village, inn, bed))
            if (village.guestBeds.containsKey(place) || tenants.containsKey(place)) return true;
        return false;
    }

    /**
     * Suite billing is per household. A parent must already have checked in before a child can
     * follow.
     */
    public boolean admits(TownsfolkEntity guest, Building inn, BlockPos bed) {
        UUID id = guest.getUUID();
        var rooms = inn.venuePolicy.rooms;
        UUID holder = tenants.get(bed);
        if (holder != null && !holder.equals(id)) return false;
        if (guest.getProfession().isResidentRole() && rooms.visitorsOnly(bed)) return false;
        if (rooms.grade(bed) == InnRooms.Grade.FAMILY) {
            for (var other : rooms.suite(village, inn, bed)) {
                UUID who = village.guestBeds.getOrDefault(other, tenants.get(other));
                if (who != null && !who.equals(id) && !village.historyFamily.sameHousehold(id, who))
                    return false;
            }
        }
        if (!guest.isChild() || !guest.getProfession().isResidentRole()) return true;
        return sponsor(guest, inn, bed) != null;
    }

    private @Nullable TownsfolkEntity sponsor(TownsfolkEntity guest, Building inn, BlockPos bed) {
        if (!guest.isChild()) return guest;
        var child = village.roster.get(guest.getUUID());
        if (child == null || !(guest.level() instanceof ServerLevel level)) return null;
        for (UUID id :
                new UUID[] {village.historyFamily.guardian(child.id), child.mother, child.father}) {
            if (id == null
                    || !village.historyFamily.caredBy(child, id)
                    || !paid(id, inn, Calendar.day(level))) continue;
            if (floor(inn, bed) == floor(inn, leases.get(id).bed)
                    && level.getEntity(id) instanceof TownsfolkEntity adult
                    && adult.isAlive()
                    && !adult.isJailed()) return adult;
        }
        return null;
    }

    private int floor(Building inn, BlockPos bed) {
        return InnRooms.floor(village, inn, bed);
    }

    int due(UUID id, Building inn, BlockPos bed, long today) {
        if (paid(id, inn, today)) return 0;
        var rooms = inn.venuePolicy.rooms;
        if (rooms.grade(bed) == InnRooms.Grade.FAMILY) {
            for (var other : rooms.suite(village, inn, bed)) {
                UUID relative = tenants.get(other);
                if (relative != null
                        && paid(relative, inn, today)
                        && village.historyFamily.sameHousehold(id, relative)) return 0;
            }
        }
        return rooms.price(bed);
    }

    /** A zero quote is a covered family place or an already-paid night, not free accommodation. */
    public int quote(ServerLevel level, TownsfolkEntity guest, Building inn, BlockPos bed) {
        if (InnBookings.paidAt(level, inn, guest)) return 0;
        if (!guest.getProfession().isResidentRole()) return inn.venuePolicy.rooms.price(bed);
        return due(guest.getUUID(), inn, bed, Calendar.day(level));
    }

    /**
     * Quotes never touch a wallet. The final request revalidates the room, whole family budget and
     * any church grant.
     */
    public boolean canAfford(ServerLevel level, TownsfolkEntity guest, Building inn, BlockPos bed) {
        return afford(level, guest, inn, bed, false);
    }

    private boolean afford(
            ServerLevel level, TownsfolkEntity guest, Building inn, BlockPos bed, boolean commit) {
        int amount = quote(level, guest, inn, bed);
        if (amount == 0) return true;
        boolean resident = guest.getProfession().isResidentRole();
        var payer = resident ? sponsor(guest, inn, bed) : guest;
        if (payer == null) return false;
        int common = resident ? Math.min(amount, village.families.balance(payer.getUUID())) : 0;
        int personal = Math.min(amount - common, payer.spendable());
        int aid = amount - common - personal;
        if (aid > 0 && (!resident || !ChurchFunds.shelter(level, village, payer, aid, commit)))
            return false;
        if (!commit) return true;
        if (common > 0) village.families.payMeal(payer.getUUID(), null, common);
        if (personal > 0) payer.spend(personal);
        inn.tavern.lodging(
                level,
                village,
                inn,
                payer.getFolkName(),
                amount,
                inn.venuePolicy.rooms.municipal(bed));
        return true;
    }

    public boolean checkIn(ServerLevel level, TownsfolkEntity guest, Building inn, BlockPos bed) {
        UUID id = guest.getUUID();
        if (!id.equals(village.guestBeds.get(bed))
                || !InnBookings.canLodge(village, guest)
                || !InnBookings.checkInOpen(level.getDayTime())
                || !HomeBeds.isPresent(level, bed)
                || InnBookings.innOf(village, bed) != inn
                || HomeBeds.occupiedByAnother(level, guest, bed)
                || !VenueInterior.floor(level, inn).contains(guest.blockPosition())
                || !com.eli.townsfolk.entity.ai.nav.NavigationTargets.atInteraction(
                        guest, bed, inn, HomeBeds.REACH)) return false;
        boolean resident = guest.getProfession().isResidentRole();
        long day = Calendar.day(level);
        boolean alreadyPaid = InnBookings.paidAt(level, inn, guest);
        if (!alreadyPaid && (!InnBookings.available(inn) || !admits(guest, inn, bed))) return false;
        boolean shared = !alreadyPaid && quote(level, guest, inn, bed) == 0;
        if (!alreadyPaid && !afford(level, guest, inn, bed, true)) {
            refused(id, Failure.MONEY);
            return false;
        }
        InnBookings.confirm(level, inn, guest);
        if (resident && !paid(id, inn, day)) {
            remember(id, inn, bed, day, shared);
            guest.clearThought(Thought.NO_BED);
            if (leases.get(id).nights == 1)
                guest.remember(Text.t("village.lodging.moved", name(inn), floor(inn, bed)));
        }
        VillageSavedData.get(level).setDirty();
        return true;
    }

    private void remember(UUID id, Building inn, BlockPos bed, long day, boolean shared) {
        var previous = leases.get(id);
        int nights = 1;
        if (previous != null) {
            tenants.remove(previous.bed, id);
            if (previous.bed.equals(bed) && previous.day == day - 1) nights += previous.nights;
        }
        leases.put(
                id,
                new Lease(
                        inn.framePos.asLong(),
                        bed,
                        day,
                        nights,
                        inn.venuePolicy.rooms.price(bed),
                        shared));
        tenants.put(bed, id);
        failures.remove(id);
    }

    /**
     * An absent tenant can spend only money already held by the village, never an estimated wallet
     * or projected wages.
     */
    private boolean payAway(
            ServerLevel level, ResidentRecord person, Building inn, BlockPos bed, int amount) {
        UUID id = person.id;
        if (amount == 0) return true;
        if (Profession.byKey(person.profession) == Profession.CHILD) return false;
        int common = Math.min(amount, village.families.balance(id));
        int pension = village.pensions.funded(id, amount - common, false);
        int wages = amount - common - pension;
        var account = village.payroll.account(id);
        if (wages > account.pending) return false;
        if (common > 0) village.families.payMeal(id, null, common);
        if (pension > 0) village.pensions.funded(id, pension, true);
        if (wages > 0) {
            village.economy.closeWeek(level);
            account.pending -= wages;
            village.economy.received(id, wages, true);
        }
        inn.tavern.lodging(
                level, village, inn, person.name, amount, inn.venuePolicy.rooms.municipal(bed));
        return true;
    }

    void review(ServerLevel level) {
        if (leases.isEmpty() || checkedAt == level.getGameTime()) return;
        checkedAt = level.getGameTime();
        long today = Calendar.day(level);
        boolean evening = InnBookings.checkInOpen(level.getDayTime());
        boolean dirty = false;
        for (var pair : new ArrayList<>(leases.entrySet())) {
            UUID id = pair.getKey();
            Lease lease = pair.getValue();
            Building inn = village.buildings.get(lease.venue);
            var person = village.roster.get(id);
            if (person == null
                    || inn == null
                    || !inn.type.hasLodging()
                    || village.bedOf(id) != null
                    || village.onExpedition(id)
                    || !inn.beds.contains(lease.bed)
                    || !BedUse.owns(village, inn, lease.bed)
                    || HomeBeds.removed(level, lease.bed)
                    || Profession.byKey(person.profession) == Profession.GUARD
                    || lease.day < today - 1
                    || lease.day < today
                            && (!InnBookings.available(inn)
                                    || inn.venuePolicy.rooms.visitorsOnly(lease.bed))) {
                release(id);
                dirty = true;
                continue;
            }
            if (!evening || lease.day >= today) continue;
            // A tenant ordered to rest cannot walk to the inn desk each evening.
            if (level.getEntity(id) instanceof TownsfolkEntity sick
                    && (Hospital.needsCare(sick) || Hospital.underObservation(sick))
                    && (Hospital.ward(sick) != null
                            || sick.getSleepingPos().filter(lease.bed::equals).isPresent())) {
                boolean shared = quote(level, sick, inn, lease.bed) == 0;
                if (afford(level, sick, inn, lease.bed, true)) {
                    remember(id, inn, lease.bed, today, shared);
                    InnBookings.confirm(level, inn, sick);
                    dirty = true;
                } else refused(id, Failure.MONEY);
                continue;
            }
            if (village.guestBeds.containsKey(lease.bed)) continue;
            if (Math.floorMod(level.getDayTime(), 24000L) >= 17000 && failures.containsKey(id)) {
                var reason = failures.get(id);
                release(id);
                refused(id, reason);
                dirty = true;
                continue;
            }
            var actor = level.getEntity(id);
            if (actor != null
                    && (level.isPositionEntityTicking(actor.blockPosition()) || !actor.isAlive()))
                continue;
            int amount = due(id, inn, lease.bed, today);
            if (!payAway(level, person, inn, lease.bed, amount)) {
                refused(id, Failure.MONEY);
                continue;
            }
            remember(id, inn, lease.bed, today, amount == 0);
            village.guestBeds.put(lease.bed, id);
            village.guestBedUntil.put(lease.bed, idUntilMorning(level));
            dirty = true;
        }
        if (dirty) VillageSavedData.get(level).setDirty();
    }

    static long idUntilMorning(ServerLevel level) {
        return level.getGameTime() + 24000L - Math.floorMod(level.getDayTime(), 24000L) + 40;
    }

    public static Component name(Building inn) {
        return inn.customName().isBlank()
                ? inn.type.displayName
                : Component.literal(inn.customName());
    }

    public Component status(UUID id) {
        var failure = failures.get(id);
        if (failure != null)
            return Text.t("village.lodging." + failure.name().toLowerCase(java.util.Locale.ROOT));
        var lease = leases.get(id);
        if (lease == null) return Text.t("village.profile.no_home");
        var inn = village.buildings.get(lease.venue);
        if (inn == null) return Text.t("village.profile.no_home");
        return Text.t(
                "village.lodging.tenant",
                name(inn),
                floor(inn, lease.bed),
                InnRooms.ordered(village, inn).indexOf(lease.bed) + 1);
    }

    public void describe(UUID id, JsonObject out) {
        Lease lease = leases.get(id);
        if (lease != null && village.buildings.containsKey(lease.venue)) {
            out.addProperty("tenancy", lease.venue);
            out.add("innTitle", Text.json(name(village.buildings.get(lease.venue))));
            out.addProperty("roomX", lease.bed.getX());
            out.addProperty("roomY", lease.bed.getY());
            out.addProperty("roomZ", lease.bed.getZ());
            out.add(
                    "rentLine",
                    Text.json(
                            Text.t(
                                    lease.shared
                                            ? "village.lodging.covered"
                                            : "village.lodging.bill",
                                    Economy.format(lease.rate),
                                    lease.nights)));
        }
        if (lease != null || failures.containsKey(id)) out.add("roomStatus", Text.json(status(id)));
    }

    public ListTag save() {
        var list = new ListTag();
        leases.forEach(
                (id, lease) -> {
                    var row = new CompoundTag();
                    row.putUUID("tenant", id);
                    row.putLong("venue", lease.venue);
                    row.putLong("bed", lease.bed.asLong());
                    row.putLong("day", lease.day);
                    row.putInt("nights", lease.nights);
                    row.putInt("rate", lease.rate);
                    row.putBoolean("shared", lease.shared);
                    list.add(row);
                });
        return list;
    }

    public void load(ListTag list) {
        leases.clear();
        tenants.clear();
        failures.clear();
        for (Tag item : list) {
            var row = (CompoundTag) item;
            if (!row.hasUUID("tenant")) continue;
            UUID id = row.getUUID("tenant");
            var bed = BlockPos.of(row.getLong("bed"));
            if (tenants.containsKey(bed) || leases.containsKey(id)) continue;
            leases.put(
                    id,
                    new Lease(
                            row.getLong("venue"),
                            bed,
                            row.getLong("day"),
                            Math.max(1, row.getInt("nights")),
                            Math.clamp(row.getInt("rate"), 50, 2000),
                            row.getBoolean("shared")));
            tenants.put(bed, id);
        }
    }
}
