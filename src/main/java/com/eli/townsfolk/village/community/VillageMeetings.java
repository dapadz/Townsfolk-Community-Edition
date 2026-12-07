package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.family.FamilyHousing;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
 * Persistent invitations and courtships. Both guests see the same invitation. Attendance is
 * deliberately transient and cannot be earned by unloading the chunk.
 */
public final class VillageMeetings {
    private static final String LAST = "townsfolk:last_outing", COOLDOWN = "townsfolk:next_date";
    private final Village village;
    private long proposedDay = Long.MIN_VALUE;
    private final Map<UUID, Plan> plans = new HashMap<>();
    private final Map<UUID, Bond> bonds = new LinkedHashMap<>();

    public VillageMeetings(Village village) {
        this.village = village;
    }

    public enum Kind {
        DATE,
        DINNER,
        VISIT,
        WALK
    }

    public record Plan(
            UUID host,
            UUID guest,
            long day,
            int start,
            Kind kind,
            @Nullable Long room,
            BlockPos place) {
        public UUID other(UUID id) {
            return host.equals(id) ? guest : host;
        }

        public Component title(String name) {
            return Text.t(
                    "village.meeting." + kind.name().toLowerCase(java.util.Locale.ROOT), name);
        }
    }

    private static final class Bond {
        final UUID a, b;
        int dates, strained;
        long last;
        long reviewed = Long.MIN_VALUE;

        Bond(UUID a, UUID b, long day) {
            this.a = a;
            this.b = b;
            this.last = day;
        }

        UUID other(UUID id) {
            return a.equals(id) ? b : a;
        }
    }

    private void index(Bond bond) {
        bonds.put(bond.a, bond);
        bonds.put(bond.b, bond);
    }

    private void forget(Bond bond) {
        bonds.remove(bond.a, bond);
        bonds.remove(bond.b, bond);
    }

    private void schedule(Plan p) {
        plans.put(p.host, p);
        plans.put(p.guest, p);
    }

    public void cancel(Plan p) {
        plans.remove(p.host, p);
        plans.remove(p.guest, p);
    }

    public void remove(UUID id) {
        if (plans.containsKey(id)) cancel(plans.get(id));
        if (bonds.containsKey(id)) forget(bonds.get(id));
    }

    public @Nullable Plan planned(UUID person) {
        return plans.get(person);
    }

    public @Nullable Component description(UUID person, long day) {
        Plan p = plans.get(person);
        Bond bond = bonds.get(person);
        if (p != null && p.day < day) p = null;
        if (p == null && bond == null) return null;
        var peer = village.roster.get(p != null ? p.other(person) : bond.other(person));
        if (peer == null) return null;
        if (p != null)
            return Text.t(
                    p.day > day ? "village.meeting.tomorrow" : "village.meeting.plan",
                    p.title(peer.name),
                    Events.clock(p.start));
        return Text.t("village.meeting.dates", peer.name, bond.dates);
    }

    private static boolean eligibleToday(TownsfolkEntity person, long day) {
        var data = person.getPersistentData();
        return !data.contains(LAST) || data.getLong(LAST) < day;
    }

    private boolean single(TownsfolkEntity a, TownsfolkEntity b, long day) {
        return a.isFemale() != b.isFemale()
                && !village.families.engaged(a.getUUID())
                && !village.families.engaged(b.getUUID())
                && village.families.canCourt(a, b)
                && a.getPersistentData().getLong(COOLDOWN) <= day
                && b.getPersistentData().getLong(COOLDOWN) <= day;
    }

    private static final String GREETED = "townsfolk:next_introduction";

    private boolean available(TownsfolkEntity person, long now, long day) {
        return !plans.containsKey(person.getUUID())
                && person.getPersistentData().getLong(GREETED) <= now
                && eligibleToday(person, day)
                && !person.isSleeping()
                && !person.isIll()
                && !person.isJailed()
                && !person.isUnderArrest()
                && !person.isWanted()
                && !person.isAttending()
                && !person.isChatting()
                && !person.isWorking()
                && person.getTradingPlayer() == null
                && !person.isHungry()
                && !person.services.onDelivery
                && !person.isSworn()
                && FamilyHousing.eligible(person)
                && !village.families.engaged(person.getUUID())
                && ResidentRoutine.phase(person).isSocial()
                && !ResidentRoutine.essentialDuty(person);
    }

    /**
     * A passing introduction during free time. Only neighbours who can see each other on the same
     * floor gain friendship. This never awards a date or an engagement.
     */
    public boolean introduce(ServerLevel level, TownsfolkEntity host) {
        long now = level.getGameTime(), day = Calendar.day(level);
        if (host.getVillage() != village
                || !available(host, now, day)
                || Math.floorMod(level.getDayTime(), 24000L) > Schedule.SLEEP_START - 700)
            return false;
        Bond bond = bonds.get(host.getUUID());
        TownsfolkEntity guest = null;
        int best = -1;
        for (var peer :
                level.getEntitiesOfClass(
                        TownsfolkEntity.class, host.getBoundingBox().inflate(5, 1.5, 5))) {
            if (peer == host
                    || host.isFemale() == peer.isFemale()
                    || peer.getVillage() != village
                    || Math.abs(host.getY() - peer.getY()) > 1.5
                    || host.distanceToSqr(peer) > 25
                    || bonds.get(peer.getUUID()) != bond
                    || !available(peer, now, day)
                    || !single(host, peer, day)
                    || village.historyFamily.sameHousehold(host.getUUID(), peer.getUUID())
                    || host.grudge(peer.getUUID()) > 0
                    || peer.grudge(host.getUUID()) > 0
                    || !host.hasLineOfSight(peer)
                    || !peer.hasLineOfSight(host)) continue;
            int affinity =
                    Math.min(host.friendship(peer.getUUID()), peer.friendship(host.getUUID()));
            if (affinity > best) {
                best = affinity;
                guest = peer;
            }
        }
        if (guest == null) return false;
        for (var person : new TownsfolkEntity[] {host, guest}) {
            var other = person == host ? guest : host;
            person.getPersistentData().putLong(GREETED, now + 900);
            person.addFriendship(other.getUUID(), 3);
            person.getLookControl().setLookAt(other, 30, 20);
            person.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        if (host.friendship(guest.getUUID()) >= 12) invite(level, host, guest);
        return true;
    }

    /** Called only by an encounter, never by a remote scan of the population. */
    public boolean invite(ServerLevel level, TownsfolkEntity a, TownsfolkEntity b) {
        UUID host = a.getUUID(), guest = b.getUUID();
        if (a == b
                || a.getVillage() != village
                || b.getVillage() != village
                || !a.isResident()
                || !b.isResident()
                || plans.containsKey(host)
                || plans.containsKey(guest)
                || !a.isAlive()
                || !b.isAlive()
                || a.distanceToSqr(b) > 25
                || Math.abs(a.getY() - b.getY()) > 1.5
                || !a.hasLineOfSight(b)
                || !b.hasLineOfSight(a)
                || a.isIll()
                || b.isIll()
                || a.isSleeping()
                || b.isSleeping()
                || a.isJailed()
                || b.isJailed()
                || a.isUnderArrest()
                || b.isUnderArrest()) return false;
        long day = Calendar.day(level);
        int now = (int) Math.floorMod(level.getDayTime(), 24000L);
        if (now > Schedule.SLEEP_START - 700 || !eligibleToday(a, day) || !eligibleToday(b, day))
            return false;
        boolean family =
                guest.equals(a.getSpouse())
                        || a.isRelatedTo(b)
                        || village.historyFamily.sameHousehold(host, guest);
        boolean engaged =
                village.families.engaged(host) && guest.equals(village.families.partner(host));
        var existing = bonds.get(host);
        boolean dating = existing != null && existing == bonds.get(guest);
        int interest = a.friendship(guest), returned = b.friendship(host);
        int grudge = Math.max(a.grudge(guest), b.grudge(host));
        boolean available = existing == null && !bonds.containsKey(guest);
        boolean date =
                !family
                        && (engaged
                                || (dating || available && interest >= 12) && single(a, b, day));
        // A courtship takes precedence over a casual walk with another neighbour.
        if (!family && !date && (existing != null || bonds.containsKey(guest))) return false;
        if (!family && !date && (Math.min(interest, returned) < 8 || grudge > 0)) return false;
        if (date && !engaged && (returned < 8 || b.getHappiness() < 22 || grudge >= 8)) {
            a.getPersistentData().putLong(LAST, day);
            a.getPersistentData().putLong(COOLDOWN, day + 2);
            a.remember(Text.t("village.meeting.refused", b.getFullName()));
            b.remember(Text.t("village.meeting.declined", a.getFullName()));
            a.addHappiness(-2);
            return false;
        }
        // Either host may invite someone into their own home. Children only visit with relatives.
        Building home = village.homeOf(host);
        Kind kind = date ? Kind.DATE : Kind.WALK;
        Building site = village.nearest(BuildingType.PARK, a.blockPosition());
        BlockPos at = null;
        if (home != null
                && !date
                && (family || !a.isChild() && !b.isChild() && Math.min(interest, returned) >= 25)
                && (site == null || a.getRandom().nextBoolean())) {
            at =
                    VillageMeetingPlace.nearby(
                            level,
                            a.getHomeBed() == null ? home.insidePos() : a.getHomeBed(),
                            home);
            if (at != null) {
                kind = family && village.homeOf(guest) == home ? Kind.DINNER : Kind.VISIT;
                site = home;
            }
        }
        if (at == null && site != null && BuildingScanner.contentsLoaded(level, site))
            at = VillageMeetingPlace.nearby(level, site.center(), site);
        if (at == null) {
            site = null;
            BlockPos square = village.square(level);
            if (square != null) at = VillageMeetingPlace.nearby(level, square, null);
        }
        if (site == null && (at == null || !publicSpace(at))) {
            // A bell may be mounted inside a home, even when the street outside is usable.
            var hall = village.townHall();
            at =
                    VillageMeetingPlace.nearby(
                            level, hall != null ? hall.outsidePos() : a.blockPosition(), null);
            if (at == null || !publicSpace(at)) return false;
        }
        int start = Math.max(now + 60, village.workEnd + Math.floorMod(host.hashCode(), 280));
        Plan plan =
                new Plan(
                        host,
                        guest,
                        day,
                        start,
                        kind,
                        site == null ? null : site.framePos.asLong(),
                        at);
        schedule(plan);
        for (var person : new TownsfolkEntity[] {a, b}) {
            person.getPersistentData().putLong(LAST, day);
            person.remember(
                    Text.t(
                            "village.meeting.plan",
                            plan.title(person == a ? b.getFullName() : a.getFullName()),
                            Events.clock(start)));
        }
        VillageSavedData.get(level).setDirty();
        return true;
    }

    private boolean publicSpace(BlockPos pos) {
        Building owner = village.buildingAt(pos);
        return owner == null || !Village.isFamilyHome(owner.type);
    }

    public boolean valid(Plan p, TownsfolkEntity a, TownsfolkEntity b) {
        if (plans.get(a.getUUID()) != p
                || plans.get(b.getUUID()) != p
                || !p.other(a.getUUID()).equals(b.getUUID())
                || a.getVillage() != village
                || b.getVillage() != village
                || p.day != Calendar.day(a.level())) return false;
        if (p.room == null && !publicSpace(p.place)) return false;
        if (p.room != null) {
            Building room = village.buildings.get(p.room);
            if (room == null || !room.ownsPointsAt(p.place)) return false;
            if ((p.kind == Kind.DINNER || p.kind == Kind.VISIT) && village.homeOf(p.host) != room)
                return false;
            if (p.kind == Kind.DINNER && village.homeOf(p.guest) != room) return false;
            if ((p.kind == Kind.WALK || p.kind == Kind.DATE) && room.type != BuildingType.PARK)
                return false;
        }
        return true;
    }

    public boolean here(Plan p, TownsfolkEntity person) {
        if (Math.abs(person.getY() - p.place.getY()) > 1.25
                || !person.blockPosition().closerThan(p.place, 2.5)
                || VillageMeetingPlace.inPassage(person)) return false;
        return p.room == null
                || village.buildings.containsKey(p.room)
                        && village.buildings.get(p.room).ownsPointsAt(person.blockPosition());
    }

    /** Consume the invitation exactly once, and only with both guests at the agreed location. */
    public boolean complete(ServerLevel level, Plan p, TownsfolkEntity a, TownsfolkEntity b) {
        if (!p.host.equals(a.getUUID())
                || !valid(p, a, b)
                || !here(p, a)
                || !here(p, b)
                || Math.floorMod(level.getDayTime(), 24000L) < p.start
                || !a.hasLineOfSight(b)
                || !b.hasLineOfSight(a)
                || a.isIll()
                || b.isIll()
                || a.isJailed()
                || b.isJailed()
                || a.isUnderArrest()
                || b.isUnderArrest()
                || a.distanceToSqr(b) > 12.25
                || a.isSleeping()
                || b.isSleeping()
                || !a.isAlive()
                || !b.isAlive()) return false;
        cancel(p);
        if (p.kind == Kind.DATE
                && village.families.engaged(p.host)
                && !p.guest.equals(village.families.partner(p.host))) return false;
        if (p.kind == Kind.DATE && !village.families.engaged(p.host)) {
            if (!single(a, b, p.day) || bonds.get(p.host) != bonds.get(p.guest)) return false;
            Bond bond = bonds.get(p.host);
            if (bond == null) {
                bond = new Bond(p.host, p.guest, p.day);
                index(bond);
            }
            bond.dates++;
            bond.last = p.day;
            // A second meeting can be agreed while both are still together. They take turns
            // hosting.
            if (bond.dates == 1) {
                var tomorrow =
                        new Plan(
                                p.guest,
                                p.host,
                                p.day + 1,
                                village.workEnd + 120,
                                Kind.DATE,
                                p.room,
                                p.place);
                schedule(tomorrow);
            }
        }
        // The follow-up date was booked yesterday, but it uses today's outing.
        a.getPersistentData().putLong(LAST, p.day);
        b.getPersistentData().putLong(LAST, p.day);
        a.addFriendship(p.guest, p.kind == Kind.DATE ? 6 : 3);
        b.addFriendship(p.host, p.kind == Kind.DATE ? 6 : 3);
        a.remember(p.title(b.getFullName()));
        b.remember(p.title(a.getFullName()));
        village.historyFamily.assistParent(a, b);
        village.historyFamily.assistParent(b, a);
        a.addHappiness(5);
        b.addHappiness(5);
        VillageSavedData.get(level).setDirty();
        return true;
    }

    /** Only loaded pairs are evaluated. A housing wait never counts as estrangement. */
    FamilyHousing.@Nullable Couple morning(ServerLevel level, long day) {
        plans.values().removeIf(plan -> plan.day < day);
        FamilyHousing.Couple best = null;
        int bestScore = -1;
        for (Bond bond : bonds.values().stream().distinct().toList()) {
            if (!(level.getEntity(bond.a) instanceof TownsfolkEntity a)
                    || !(level.getEntity(bond.b) instanceof TownsfolkEntity b)) continue;
            if (a.isMarried() || b.isMarried() || !village.families.canCourt(a, b)) {
                forget(bond);
                continue;
            }
            int mutual = Math.min(a.friendship(bond.b), b.friendship(bond.a));
            int grudge = Math.max(a.grudge(bond.b), b.grudge(bond.a));
            boolean engaged = village.families.engaged(bond.a);
            boolean sour = grudge >= 15 || mutual < 6 || !engaged && day - bond.last > 12;
            boolean firstReview = day > bond.reviewed;
            if (firstReview) {
                bond.strained = sour ? bond.strained + 1 : 0;
                bond.reviewed = day;
            }
            if (bond.strained >= 3) {
                if (engaged) village.families.endEngagement(bond.a);
                forget(bond);
                a.getPersistentData().putLong(COOLDOWN, day + 5);
                b.getPersistentData().putLong(COOLDOWN, day + 5);
                village.record(
                        day,
                        VillageEvent.Kind.NOTE,
                        Text.t("village.meeting.separated", a.getFullName(), b.getFullName()));
                continue;
            }
            if (firstReview
                    && !engaged
                    && !sour
                    && (bond.dates < 2 || mutual < 20)
                    && day > bond.last
                    && day == Calendar.day(level)
                    && !plans.containsKey(bond.a)
                    && !plans.containsKey(bond.b)
                    && !a.isIll()
                    && !b.isIll()
                    && !a.isJailed()
                    && !b.isJailed()
                    && single(a, b, day)) {
                // Both already agreed to a second meeting. If a shift, meal or unload interrupted
                // it, keep their appointment alive without granting credit for time apart.
                var square = village.square(level);
                BlockPos spot =
                        square == null ? null : VillageMeetingPlace.nearby(level, square, null);
                if (spot != null && publicSpace(spot))
                    schedule(
                            new Plan(
                                    bond.b,
                                    bond.a,
                                    day,
                                    village.workEnd + 120,
                                    Kind.DATE,
                                    null,
                                    spot));
            }
            if (!engaged
                    && bond.dates >= 2
                    && mutual >= 20
                    && grudge == 0
                    && mutual > bestScore
                    && !a.isJailed()
                    && !b.isJailed()
                    && !a.isUnderArrest()
                    && !b.isUnderArrest()) {
                best =
                        a.isFemale()
                                ? new FamilyHousing.Couple(b, a)
                                : new FamilyHousing.Couple(a, b);
                bestScore = mutual;
            }
        }
        return best;
    }

    /**
     * Recheck after a district is loaded during the day without creating a second daily engagement.
     */
    public FamilyHousing.@Nullable Couple proposal(ServerLevel level, long day) {
        if (proposedDay == day || bonds.isEmpty() && plans.isEmpty()) return null;
        var couple = morning(level, day);
        if (couple != null) {
            proposedDay = day;
            VillageSavedData.get(level).setDirty();
        }
        return couple;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("proposedDay", proposedDay);
        var couples = new ListTag();
        var bookings = new ListTag();
        bonds.forEach(
                (id, bond) -> {
                    if (!id.equals(bond.a)) return;
                    CompoundTag t = pair(bond.a, bond.b);
                    t.putInt("dates", bond.dates);
                    t.putInt("strain", bond.strained);
                    t.putLong("last", bond.last);
                    t.putLong("reviewed", bond.reviewed);
                    couples.add(t);
                });
        plans.forEach(
                (id, p) -> {
                    if (!id.equals(p.host)) return;
                    CompoundTag t = pair(p.host, p.guest);
                    t.putString("kind", p.kind.name());
                    t.putLong("day", p.day);
                    t.putInt("start", p.start);
                    t.putLong("place", p.place.asLong());
                    if (p.room != null) t.putLong("room", p.room);
                    bookings.add(t);
                });
        tag.put("couples", couples);
        tag.put("bookings", bookings);
        return tag;
    }

    private static CompoundTag pair(UUID host, UUID guest) {
        var t = new CompoundTag();
        t.putUUID("host", host);
        t.putUUID("guest", guest);
        return t;
    }

    public void load(CompoundTag tag) {
        bonds.clear();
        plans.clear();
        proposedDay = tag.contains("proposedDay") ? tag.getLong("proposedDay") : Long.MIN_VALUE;
        for (Tag row : tag.getList("couples", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) row;
            if (!t.hasUUID("host") || !t.hasUUID("guest")) continue;
            Bond bond = new Bond(t.getUUID("host"), t.getUUID("guest"), t.getLong("last"));
            bond.dates = t.getInt("dates");
            if (t.contains("reviewed")) bond.reviewed = t.getLong("reviewed");
            bond.strained = t.getInt("strain");
            if (!bond.a.equals(bond.b) && !bonds.containsKey(bond.a) && !bonds.containsKey(bond.b))
                index(bond);
        }
        for (Tag row : tag.getList("bookings", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) row;
            if (!t.hasUUID("host") || !t.hasUUID("guest")) continue;
            Kind kind;
            try {
                kind = Kind.valueOf(t.getString("kind"));
            } catch (IllegalArgumentException ex) {
                continue;
            }
            UUID a = t.getUUID("host"), b = t.getUUID("guest");
            if (!a.equals(b) && !plans.containsKey(a) && !plans.containsKey(b))
                schedule(
                        new Plan(
                                a,
                                b,
                                t.getLong("day"),
                                t.getInt("start"),
                                kind,
                                t.contains("room") ? t.getLong("room") : null,
                                BlockPos.of(t.getLong("place"))));
        }
    }
}
