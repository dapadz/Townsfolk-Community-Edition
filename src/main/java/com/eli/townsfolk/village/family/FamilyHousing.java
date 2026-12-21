package com.eli.townsfolk.village.family;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.family.FamilyBedPlanner.Plan;
import com.eli.townsfolk.village.work.WorkState;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/**
 * Persistent housing queue. Engagements do not occupy the wedding calendar until a home is secured.
 */
public final class FamilyHousing {
    private final Village village;
    private final FamilyBedPlanner planner;
    private final Map<UUID, Family> families = new LinkedHashMap<>();
    private final Map<UUID, Long> workshops = new HashMap<>();
    private final Map<Long, Family> reservations = new HashMap<>();
    private final Map<Long, Integer> offeredCapacity = new HashMap<>();

    private final Map<UUID, Long> protectedHomes = new HashMap<>();
    private final Set<UUID> moves = new LinkedHashSet<>();

    static final class Family {
        final UUID father, mother;
        boolean married;
        int balance, fatherTenths, motherTenths, unhappyDays;
        long checkedDay = Long.MIN_VALUE;
        int weddingDelays;
        long weddingRetry;
        long nextBirthDay = -1;
        Component birthStatus = Component.empty();
        @Nullable Long home;
        final Set<UUID> members = new LinkedHashSet<>();
        final Set<Long> held = new LinkedHashSet<>();
        final FamilyBedPlanner.Routes routes = new FamilyBedPlanner.Routes();
        Component request = Component.empty();

        Family(UUID father, UUID mother) {
            this.father = father;
            this.mother = mother;
        }

        boolean partner(UUID id) {
            return father.equals(id) || mother.equals(id);
        }
    }

    public record Couple(TownsfolkEntity father, TownsfolkEntity mother) {}

    public record Cradle(Building home, BlockPos bed) {}

    public FamilyHousing(Village village) {
        this.village = village;
        this.planner = new FamilyBedPlanner(village, reservations::get);
    }

    public List<Component> requests() {
        List<Component> result = new ArrayList<>();
        for (Family f : families.values()) if (!Text.isEmpty(f.request)) result.add(f.request);
        for (UUID id : moves)
            if (village.roster.containsKey(id))
                result.add(Text.t("village.family.seeking", village.roster.get(id).name));
        return result;
    }

    public void describe(com.google.gson.JsonArray out) {
        for (Family f : families.values()) {
            var row = new com.google.gson.JsonObject();
            row.addProperty("a", f.father.toString());
            row.addProperty("b", f.mother.toString());
            row.addProperty("married", f.married);
            row.add("familyStatus", Text.json(status(f)));
            if (f.home != null) row.addProperty("home", f.home);
            if (!Text.isEmpty(f.request)) row.add("request", Text.json(f.request));
            out.add(row);
        }
    }

    public Component status(UUID id) {
        Family f = pair(id);
        return f == null ? Component.empty() : status(f);
    }

    private Component status(Family f) {
        if (!village.roster.containsKey(f.father) || !village.roster.containsKey(f.mother))
            return Text.t("village.family.partner_missing");
        if (!Text.isEmpty(f.request)) return f.request;
        if (f.married) {
            if (f.nextBirthDay > village.lastSocialDay)
                return Text.t("village.family.resting", Calendar.describe(f.nextBirthDay));
            if (f.held.isEmpty()) return Text.t("village.family.checking");
            return Text.isEmpty(f.birthStatus) ? Text.t("village.family.reserved") : f.birthStatus;
        }
        if (f.father.equals(village.weddingGroom) && !village.weddingHeld)
            return Text.t("village.family.booked", Calendar.describe(village.weddingDay));
        if (f.held.isEmpty()) return Text.t("village.family.checking");
        return Text.t("village.family.queued");
    }

    /** Give another couple the next slot after two postponements while preserving the home. */
    public boolean yieldWedding(UUID groom, long day) {
        Family family = families.get(groom);
        if (family == null || family.married) return false;
        family.weddingRetry = day + 1;
        if (++family.weddingDelays < 2) return false;
        family.weddingDelays = 0;
        families.remove(groom);
        families.put(groom, family);
        return true;
    }

    public boolean engaged(UUID id) {
        return families.values().stream().anyMatch(f -> !f.married && f.partner(id));
    }

    public boolean weddingBooked(UUID id) {
        Family f = pair(id);
        return f != null && !f.married && !f.held.isEmpty();
    }

    boolean reservedForOthers(UUID id, BlockPos bed) {
        Family owner = reservations.get(bed.asLong());
        return owner != null && !(owner.married && owner.partner(id));
    }

    public boolean heldByOthers(Building home, Collection<UUID> members) {
        for (BlockPos bed : home.beds) {
            Family owner = reservations.get(bed.asLong());
            if (owner != null
                    && members.stream()
                            .noneMatch(id -> owner.partner(id) || owner.members.contains(id)))
                return true;
        }
        return false;
    }

    private @Nullable Family pair(UUID id) {
        Family byFather = families.get(id);
        if (byFather != null) return byFather;
        for (Family f : families.values()) if (f.mother.equals(id)) return f;
        return null;
    }

    public @Nullable UUID partner(UUID id) {
        Family f = pair(id);
        return f == null ? null : f.father.equals(id) ? f.mother : f.father;
    }

    public boolean canCourt(TownsfolkEntity a, TownsfolkEntity b) {
        return a != b
                && a.isFemale() != b.isFemale()
                && a.getVillage() == village
                && b.getVillage() == village
                && eligible(a)
                && eligible(b)
                && !a.isRelatedTo(b);
    }

    public void endEngagement(UUID id) {
        Family f = pair(id);
        if (f == null || f.married) return;
        release(f);
        families.remove(f.father);
        offeredCapacity.clear();
    }

    private boolean registered(@Nullable UUID id) {
        return id != null
                && (village.roster.containsKey(id)
                        || village.onExpedition(id)
                        || village.hiring.awaitingJoin(id));
    }

    /** The persistent roster includes residents whose chunks are currently unloaded. */
    public void clearMissingEngagements() {
        if (!village.weddingHeld
                && village.weddingDay >= 0
                && (!registered(village.weddingGroom) || !registered(village.weddingBride))) {
            VillageManager.clearBanns(village);
        }
        for (Family family : List.copyOf(families.values())) {
            if (family.married) continue;
            boolean fatherKnown = registered(family.father);
            if (fatherKnown && registered(family.mother)) continue;
            village.meetings.remove(fatherKnown ? family.mother : family.father);
            endEngagement(family.father);
        }
    }

    public void married(TownsfolkEntity father, TownsfolkEntity mother) {
        UUID a = father.getUUID(), b = mother.getUUID();
        village.fixedHomes.remove(a);
        village.fixedHomes.remove(b);
        Family existing = pair(a);
        if (existing != null && !existing.partner(b)) endEngagement(a);
        existing = pair(b);
        if (existing != null && !existing.partner(a)) endEngagement(b);
        Family f = families.computeIfAbsent(a, ignored -> new Family(a, b));
        f.married = true;
        if (village.roster.containsKey(a)) village.roster.get(a).spouse = b;
        if (village.roster.containsKey(b)) village.roster.get(b).spouse = a;
    }

    private @Nullable Family wallet(UUID id) {
        Family family = pair(id);
        if (family != null && family.married) return family;
        var child = village.roster.get(id);
        if (child != null && Profession.byKey(child.profession) == Profession.CHILD)
            for (Family f : families.values())
                if (f.married
                        && (village.historyFamily.caredBy(child, f.father)
                                || village.historyFamily.caredBy(child, f.mother))) return f;
        return null;
    }

    /**
     * Retain fractional pennies across small pay packets. Credits and gifts do not count as
     * earnings.
     */
    public int contribute(UUID id, int amount) {
        Family f = pair(id);
        if (amount <= 0 || f == null || !f.married) return 0;
        boolean first = id.equals(f.father);
        long parts = 3L * amount + (first ? f.fatherTenths : f.motherTenths);
        int share = (int) Math.min(Integer.MAX_VALUE - f.balance, parts / 10);
        if (first) f.fatherTenths = (int) (parts % 10);
        else f.motherTenths = (int) (parts % 10);
        f.balance += share;
        return share;
    }

    public int balance(UUID id) {
        Family f = wallet(id);
        return f == null ? 0 : f.balance;
    }

    /** Debit food only after the counter has rechecked the goods and both spending limits. */
    public int payMeal(UUID buyer, @Nullable TownsfolkEntity sponsor, int amount) {
        Family f = wallet(buyer);
        int shared = f == null ? 0 : Math.min(amount, f.balance);
        int personal = amount - shared;
        if (personal > 0 && (sponsor == null || !sponsor.canAfford(personal))) return 0;
        if (personal > 0) sponsor.spend(personal);
        if (shared > 0) f.balance -= shared;
        return amount;
    }

    private void protect(Family f) {
        if (f.home == null) return;
        for (UUID member : f.members)
            if (village.bedOf(member) != null) protectedHomes.put(member, f.home);
    }

    /**
     * A dependent keeps a workshop bed until a new trade has an available bed in its own workshop.
     */
    public boolean movingToWork(TownsfolkEntity resident, @Nullable Building home) {
        UUID id = resident.getUUID();
        if (home == null || !Objects.equals(protectedHomes.get(id), home.framePos.asLong()))
            return false;
        Family family = pair(id);
        if (family != null && family.married)
            return false; // plan() moves the whole household together
        var job = village.farms.get(id);
        Building target = job == null ? null : village.buildings.get(job.building());
        return target != null
                && target != home
                && resident.getProfession().worksAt(target.type)
                && BedUse.of(target.type) == BedUse.WORKER
                && target.beds.stream()
                        .anyMatch(
                                bed ->
                                        !village.bedOwners.containsKey(bed.asLong())
                                                && !reserved(bed.asLong()));
    }

    void protectSurvivors(UUID deceased) {
        Family f = pair(deceased);
        if (f == null || !f.married) return;
        protect(f);
        UUID survivor = f.father.equals(deceased) ? f.mother : f.father;
        village.historyFamily.creditLater(survivor, f.balance);
        f.balance = 0;
    }

    void reunite(UUID child) {
        moves.add(child);
    }

    void grown(UUID child) {
        moves.remove(child);
    }

    public boolean needsMove(UUID id) {
        return moves.contains(id);
    }

    /** Neither an isolated argument nor unseen days count towards divorce. */
    private boolean separate(
            VillageManager manager, Family f, TownsfolkEntity a, TownsfolkEntity b, long day) {
        if (day <= f.checkedDay) return false;
        int hostility = a.grudge(f.mother) + b.grudge(f.father);
        boolean unhappy =
                hostility >= 80
                        || hostility >= 40 && a.friendship(f.mother) + b.friendship(f.father) <= 25;
        f.unhappyDays = unhappy ? (day == f.checkedDay + 1 ? f.unhappyDays + 1 : 1) : 0;
        f.checkedDay = day;
        if (f.unhappyDays == 3)
            village.record(
                    day,
                    VillageEvent.Kind.NOTE,
                    Text.t("village.family.crisis", a.getFullName(), b.getFullName()));
        if (f.unhappyDays < 7) return false;
        protect(f);
        UUID mover = village.historyFamily.divorce(a, b, day);
        village.fixedHomes.remove(f.father);
        village.fixedHomes.remove(f.mother);
        if (boundToWorkshop(mover)) mover = mover.equals(f.father) ? f.mother : f.father;
        moves.add(mover);
        for (UUID child : village.historyFamily.dependents(mover, null)) reunite(child);
        a.credit(f.balance / 2);
        b.credit(f.balance - f.balance / 2);
        f.balance = 0;
        release(f);
        families.remove(f.father);
        village.forgetHomes();
        var message = Text.t("village.family.divorce", a.getFullName(), b.getFullName());
        village.record(day, VillageEvent.Kind.NOTE, message);
        manager.announce(village, message);
        return true;
    }

    /**
     * Find all new beds before releasing any old one. A guardian's child can move into an existing
     * home.
     */
    private void rehouse(ServerLevel level, UUID applicant) {
        if (!(level.getEntity(applicant) instanceof TownsfolkEntity leader)
                || !leader.isAlive()
                || leader.isSleeping()) return;
        if (leader.getProfession() == Profession.GUARD) {
            moves.remove(applicant);
            return;
        }
        UUID guardian = village.historyFamily.guardian(applicant);
        if (leader.isChild() && (guardian == null || moves.contains(guardian))) return;
        Family couple = pair(applicant);
        if (couple != null && couple.married) return; // the household review moves the whole family
        Building current = village.homeOf(applicant);
        Building target = guardian == null ? null : village.homeOf(guardian);
        // A surviving parent may have joined the guard after a divorce. Keep the child's
        // current address until the guardian has housing that accepts dependents.
        if (guardian != null && (target == null || BedUse.of(target.type) == BedUse.GUARD)) return;
        if (guardian != null && target == current) {
            moves.remove(applicant);
            return;
        }
        var members = new LinkedHashMap<UUID, TownsfolkEntity>();
        members.put(applicant, leader);
        if (!leader.isChild())
            for (UUID child : village.historyFamily.dependents(applicant, null)) {
                if (!(level.getEntity(child) instanceof TownsfolkEntity kid) || kid.isSleeping())
                    return;
                members.put(child, kid);
            }
        Plan relocation = planner.relocation(level, members, current, target);
        if (relocation == null) return;
        Building home = relocation.home();
        relocation
                .beds()
                .forEach(
                        (id, bed) -> {
                            moves.remove(id);
                            protectedHomes.remove(id);
                            if (BedUse.of(home.type) == BedUse.WORKER)
                                protectedHomes.put(id, home.framePos.asLong());
                            village.releaseBed(id);
                            village.assignHome(id, home, bed);
                            members.get(id).setHomeBed(bed);
                        });
    }

    public boolean reserved(long bed) {
        return reservations.containsKey(bed);
    }

    /**
     * Give the housing queue first look at a newly built or expanded home before singles fill it.
     * An unreachable home becomes available to everyone after the next review.
     */
    public boolean waitingForReview(Building home, UUID applicant) {
        if (!Village.isFamilyHome(home.type) || home.beds.size() < 3 || families.isEmpty())
            return false;
        if (Objects.equals(offeredCapacity.get(home.framePos.asLong()), home.beds.size()))
            return false;
        for (Family family : families.values()) {
            if (family.married
                    || family.partner(applicant)
                    || !family.held.isEmpty()
                    || boundToWorkshop(family.father)
                    || boundToWorkshop(family.mother)) continue;
            long places =
                    home.beds.stream()
                            .distinct()
                            .filter(
                                    bed ->
                                            !reserved(bed.asLong())
                                                    && (!village.bedOwners.containsKey(bed.asLong())
                                                            || family.partner(
                                                                    village.bedOwners.get(
                                                                            bed.asLong()))))
                            .count();
            if (places >= 3) return true;
        }
        return false;
    }

    public boolean livesAt(UUID id, @Nullable Building building) {
        if (building == null) return false;
        long key = building.framePos.asLong();
        if (Objects.equals(protectedHomes.get(id), key)
                && BedUse.of(building.type) == BedUse.WORKER) return true;
        return families.values().stream()
                .anyMatch(
                        f ->
                                f.married
                                        && Objects.equals(f.home, key)
                                        && f.members.contains(id)
                                        && (Village.isFamilyHome(building.type)
                                                || BedUse.of(building.type) == BedUse.WORKER
                                                        && (Objects.equals(
                                                                        workshops.get(f.father),
                                                                        key)
                                                                || Objects.equals(
                                                                        workshops.get(f.mother),
                                                                        key))));
    }

    public void noteHome(UUID id, Building home) {
        Long previous = protectedHomes.get(id);
        if (previous != null && previous != home.framePos.asLong()) {
            protectedHomes.remove(id);
            if (village.historyFamily.guardian(id) == null) moves.remove(id);
        }
        var job = village.farms.get(id);
        if (BedUse.of(home.type) == BedUse.WORKER
                && job != null
                && job.building() == home.framePos.asLong()) {
            workshops.put(id, job.building());
        }
    }

    public boolean boundToWorkshop(UUID id) {
        return workshops.containsKey(id);
    }

    public void professionChanged(UUID id) {
        ResidentRecord record = village.roster.get(id);
        if (record != null) {
            Profession role = Profession.byKey(record.profession);
            if (role == Profession.GUARD
                    || role.workplace != null && BedUse.of(role.workplace) == BedUse.WORKER) {
                village.automaticHousing(id);
            }
        }
        boolean retired =
                record != null && Profession.byKey(record.profession) == Profession.PENSIONER;
        if (!retired) {
            Long workshop = workshops.get(id);
            Family household = pair(id);
            if (workshop != null
                    && household != null
                    && household.married
                    && workshop.equals(household.home)) protect(household);
            workshops.remove(id);
        }
        for (Family family : families.values()) {
            if (family.partner(id)) release(family);
            else if (family.members.remove(id) && family.home != null && village.bedOf(id) != null)
                protectedHomes.put(id, family.home);
        }
        village.forgetHomes();
    }

    public void remove(UUID id) {
        professionChanged(id);
        workshops.remove(id);
        protectedHomes.remove(id);
        moves.remove(id);
        Family f = pair(id);
        if (f != null) {
            if (f.balance > 0)
                village.historyFamily.creditLater(
                        f.father.equals(id) ? f.mother : f.father, f.balance);
            families.remove(f.father);
        }
    }

    private void release(Family family) {
        family.routes.clear();
        for (long bed : family.held) reservations.remove(bed, family);
        family.held.clear();
    }

    private void reserve(Family family, BlockPos bed) {
        family.held.add(bed.asLong());
        reservations.put(bed.asLong(), family);
    }

    public static boolean eligible(TownsfolkEntity person) {
        Profession role = person.getProfession();
        return person.isAlive()
                && !person.isChild()
                && !person.isMarried()
                && role.isResidentRole()
                && role != Profession.GUARD
                && role != Profession.PRIEST
                && (person.getVillage() == null
                        || person.getVillage()
                                .historyFamily
                                .canCourt(person.getUUID(), Calendar.day(person.level())));
    }

    private static boolean spouses(TownsfolkEntity a, TownsfolkEntity b) {
        return a.getUUID().equals(b.getSpouse()) && b.getUUID().equals(a.getSpouse());
    }

    public void engage(UUID father, UUID mother) {
        if (!engaged(father) && !engaged(mother))
            families.putIfAbsent(father, new Family(father, mother));
    }

    public @Nullable Building workplace(TownsfolkEntity person) {
        UUID id = person.getUUID();
        var job = village.farms.get(id);
        Building shop = job == null ? null : village.buildings.get(job.building());
        if (shop != null
                && person.getProfession().worksAt(shop.type)
                && BedUse.of(shop.type) == BedUse.WORKER
                && (!shop.beds.isEmpty() || boundToWorkshop(id))) {
            return shop;
        }
        Building locked = village.buildings.get(workshops.get(id));
        return locked != null
                        && (person.getProfession().worksAt(locked.type)
                                || person.getProfession() == Profession.PENSIONER)
                        && BedUse.of(locked.type) == BedUse.WORKER
                ? locked
                : null;
    }

    private void request(Family family, Component message, VillageManager manager, long day) {
        if (family.request.equals(message)) return;
        family.request = message;
        if (!Text.isEmpty(message)) {
            village.record(day, VillageEvent.Kind.NOTE, message);
            manager.announce(village, message);
        }
    }

    /**
     * Rebuild existing couples from older saves, preserving the queue order across chunk unloads.
     */
    public @Nullable Couple review(
            ServerLevel level, VillageManager manager, long day, boolean calendarFree) {
        clearMissingEngagements();
        offeredCapacity.clear();
        for (Building home : village.buildings.values()) {
            if (Village.isFamilyHome(home.type))
                offeredCapacity.put(home.framePos.asLong(), home.beds.size());
        }
        if (village.weddingDay >= 0
                && !village.weddingHeld
                && village.weddingGroom != null
                && village.weddingBride != null) {
            engage(village.weddingGroom, village.weddingBride);
        }
        for (var person : village.residents()) {
            if (!person.isFemale() && person.isMarried() && person.isAlive()) {
                families.computeIfAbsent(person.getUUID(), id -> new Family(id, person.getSpouse()))
                                .married =
                        true;
            }
        }
        village.historyFamily.placeOrphans(day);
        for (UUID applicant : List.copyOf(moves))
            if (moves.contains(applicant)) rehouse(level, applicant);
        Couple next = null;
        var fullHomes = new LinkedHashMap<Family, Couple>();
        for (Family family : List.copyOf(families.values())) {
            if (!(level.getEntity(family.father) instanceof TownsfolkEntity a)
                    || !(level.getEntity(family.mother) instanceof TownsfolkEntity b)) continue;
            boolean married = spouses(a, b);
            if (!a.isAlive()
                    || !b.isAlive()
                    || a.getVillage() != village
                    || b.getVillage() != village
                    || (!married
                            && (family.married
                                    || !eligible(a)
                                    || !eligible(b)
                                    || a.isRelatedTo(b)))) {
                release(family);
                families.remove(family.father);
                village.forgetHomes();
                continue;
            }
            family.married = married;
            if (married && separate(manager, family, a, b, day)) continue;
            if (a.getProfession() == Profession.GUARD || b.getProfession() == Profession.GUARD)
                continue;
            if (a.isSleeping() || b.isSleeping() || a.isPassenger() || b.isPassenger()) continue;
            // The calendar serializes ceremonies only. Prepare the other homes now, so a late
            // couple cannot prevent the town from discovering a shortage or booking the next flat.
            if (!married && !family.held.isEmpty()) {
                boolean scheduled = family.father.equals(village.weddingGroom);
                if (!bookingIntact(level, family)) {
                    release(family);
                    if (scheduled) {
                        VillageManager.clearBanns(village);
                        yieldWedding(family.father, day);
                        calendarFree = true;
                    }
                } else if (scheduled
                        || !calendarFree
                        || next != null
                        || family.weddingRetry > day) {
                    continue;
                }
            }
            // Before granting a new date, repeat the actual route checks even for a saved booking.
            boolean mayBook = calendarFree && next == null && family.weddingRetry <= day;
            Plan plan = plan(level, manager, day, family, a, b);
            if (plan == null) continue;
            if (married) {
                settle(family, plan, level);
                if (plan.spare() == null) fullHomes.put(family, new Couple(a, b));
            } else {
                release(family);
                family.home = plan.home().framePos.asLong();
                for (BlockPos bed : plan.beds().values()) reserve(family, bed);
                reserve(family, plan.spare());
                if (mayBook) next = new Couple(a, b);
            }
        }
        // Couples and dependants have priority over a voluntary move by a grown child.
        for (var entry : fullHomes.entrySet()) {
            Family family = entry.getKey();
            var a = entry.getValue().father();
            var b = entry.getValue().mother();
            var home = village.buildings.get(family.home);
            if (home == null) continue;
            Component message =
                    moveAdultOut(level, family, home, b)
                            ? Component.empty()
                            : BedUse.of(home.type) == BedUse.WORKER
                                    ? workshopRequest(a, b, home, family.members.size() + 1)
                                    : Text.t(
                                            "village.family.child_bed",
                                            a.getFullName(),
                                            b.getFullName(),
                                            home.doorPos.toShortString());
            request(family, message, manager, day);
        }
        return next;
    }

    private boolean bookingIntact(ServerLevel level, Family family) {
        Building home = village.buildings.get(family.home);
        if (home == null) return false;
        for (long key : family.held) {
            BlockPos bed = BlockPos.of(key);
            UUID owner = village.bedOwners.get(key);
            if (owner != null
                    && !family.partner(owner)
                    && !village.historyFamily
                            .dependents(family.father, family.mother)
                            .contains(owner)) return false;
            if (reservations.get(key) != family
                    || !home.beds.contains(bed)
                    || !BedUse.owns(village, home, bed)
                    || HomeBeds.removed(level, bed)
                    || village.guestBeds.containsKey(bed)
                    || village.medicalBeds.containsKey(bed)
                    || village.cellOwners.containsKey(bed)) return false;
        }
        return true;
    }

    /** A grown child may leave a full home only once a reachable replacement is secured. */
    private boolean moveAdultOut(
            ServerLevel level, Family family, Building home, TownsfolkEntity mother) {
        if (village.homeOf(family.father) != home
                || village.homeOf(family.mother) != home
                || home.beds.stream().anyMatch(bed -> !village.bedOwners.containsKey(bed.asLong())))
            return false;
        for (BlockPos bed : home.beds) {
            UUID id = village.bedOwners.get(bed.asLong());
            if (family.partner(id)
                    || village.homeOf(id) != home
                    || reserved(bed.asLong())
                    || !bed.equals(village.bedOf(id))
                    || !BedUse.owns(village, home, bed)
                    || village.medicalBeds.containsKey(bed)
                    || village.guestBeds.containsKey(bed)
                    || village.cellOwners.containsKey(bed)) continue;
            TownsfolkEntity adult = independentChild(level, family, id);
            if (adult == null || !HomeBeds.usableCradle(mother, home, bed)) continue;
            Building target = workplace(adult);
            if (target == home) continue;
            Plan relocation = planner.relocation(level, Map.of(id, adult), home, target);
            if (relocation == null) continue;
            BlockPos replacement = relocation.beds().get(id);
            moves.remove(id);
            protectedHomes.remove(id);
            family.members.remove(id);
            village.releaseBed(id);
            reserve(family, bed);
            village.assignHome(id, relocation.home(), replacement);
            adult.setHomeBed(replacement);
            village.record(
                    Calendar.day(level),
                    VillageEvent.Kind.NOTE,
                    Text.t(
                            "village.family.moved_out",
                            adult.getFullName(),
                            relocation.home().doorPos.toShortString()));
            return true;
        }
        return false;
    }

    private @Nullable TownsfolkEntity independentChild(ServerLevel level, Family family, UUID id) {
        ResidentRecord record = village.roster.get(id);
        if (record == null
                || record.spouse != null
                || village.fixedHomes.contains(id)
                || boundToWorkshop(id)
                || pair(id) != null
                || !village.historyFamily.caredBy(record, family.father)
                        && !village.historyFamily.caredBy(record, family.mother)) return null;
        if (!(level.getEntity(id) instanceof TownsfolkEntity adult)
                || adult.getVillage() != village
                || !adult.isAlive()
                || adult.isChild()
                || adult.isMarried()
                || adult.isSleeping()
                || adult.isPassenger()
                || adult.isIll()
                || adult.isJailed()
                || adult.isUnderArrest()
                || adult.isAwaitingJudgement()
                || village.onExpedition(id)
                || !adult.getProfession().isResidentRole()
                || adult.getProfession() == Profession.GUARD
                || !village.historyFamily.dependents(id, null).isEmpty()) return null;
        return adult;
    }

    /**
     * Nothing is released until the entire household and its first child's bed have been checked.
     */
    public boolean moveForWedding(
            ServerLevel level,
            VillageManager manager,
            long day,
            TownsfolkEntity a,
            TownsfolkEntity b) {
        Family family = families.get(a.getUUID());
        if (family == null
                || !family.mother.equals(b.getUUID())
                || !eligible(a)
                || !eligible(b)
                || a.isRelatedTo(b)) return false;
        Plan plan = plan(level, manager, day, family, a, b);
        // plan releases invalid reservations itself. A deferred path check or an
        // unloaded home leaves the booking intact for the next ceremony check.
        if (plan == null) return false;
        family.married = true;
        family.weddingDelays = 0;
        family.weddingRetry = 0;
        family.nextBirthDay = day + 1;
        settle(family, plan, level);
        return true;
    }

    boolean familyUnit(Building home, UUID first, @Nullable UUID second, Set<UUID> members) {
        return planner.familyUnit(home, first, second, members);
    }

    /** Apply workshop obligations and report a shortage only once the search has finished. */
    private @Nullable Plan plan(
            ServerLevel level,
            VillageManager manager,
            long day,
            Family family,
            TownsfolkEntity a,
            TownsfolkEntity b) {
        Building first = workplace(a), second = workplace(b);
        if (first != null && second != null && first != second) {
            release(family);
            request(
                    family,
                    Text.t("village.family.conflict", a.getFullName(), b.getFullName()),
                    manager,
                    day);
            return null;
        }
        Building required = first != null ? first : second;
        if (required == null
                && (boundToWorkshop(family.father) || boundToWorkshop(family.mother))) {
            release(family);
            TownsfolkEntity master = boundToWorkshop(family.father) ? a : b;
            BuildingType type = master.getProfession().workplace;
            if (type != null) {
                request(
                        family,
                        Text.t(
                                "village.family.expand",
                                a.getFullName(),
                                b.getFullName(),
                                type.displayName,
                                BlockPos.of(workshops.get(master.getUUID())).toShortString(),
                                Math.max(3, family.members.size())),
                        manager,
                        day);
            }
            return null;
        }
        var result = planner.plan(level, family, a, b, required);
        if (result instanceof Plan plan) {
            if (plan.spare() != null) request(family, Component.empty(), manager, day);
            return plan;
        }
        if (!(result instanceof FamilyBedPlanner.Shortage shortage)) return null;
        int needed = shortage.needed();
        release(family);
        request(
                family,
                required == null
                        ? Text.t("village.family.waiting", a.getFullName(), b.getFullName(), needed)
                        : workshopRequest(a, b, required, needed),
                manager,
                day);
        return null;
    }

    private Component workshopRequest(
            TownsfolkEntity a, TownsfolkEntity b, Building home, int needed) {
        // Grown children no longer count as dependants but still occupy real staff beds.
        Set<UUID> members = village.historyFamily.dependents(a.getUUID(), b.getUUID());
        members.add(a.getUUID());
        members.add(b.getUUID());
        int occupiedByOthers = 0;
        int occupied = 0;
        for (BlockPos bed : new LinkedHashSet<>(home.beds)) {
            UUID owner = village.bedOwners.get(bed.asLong());
            if (owner == null) continue;
            occupied++;
            if (!members.contains(owner)) occupiedByOthers++;
        }
        int total = needed + occupiedByOthers;
        if (occupiedByOthers > 0 && total > home.beds.size()) {
            return Text.t(
                    "village.family.workshop_full",
                    a.getFullName(),
                    b.getFullName(),
                    home.type.displayName,
                    home.doorPos.toShortString(),
                    occupied,
                    home.beds.size(),
                    total - home.beds.size());
        }
        if (total <= home.beds.size()) {
            return Text.t(
                    "village.family.check_access",
                    a.getFullName(),
                    b.getFullName(),
                    home.type.displayName,
                    home.doorPos.toShortString());
        }
        return Text.t(
                "village.family.expand",
                a.getFullName(),
                b.getFullName(),
                home.type.displayName,
                home.doorPos.toShortString(),
                total);
    }

    /** Called only after every selected bed and route has passed the same allocation checks. */
    void moveManually(
            ServerLevel level,
            TownsfolkEntity resident,
            @Nullable TownsfolkEntity spouse,
            Building home,
            Map<UUID, BlockPos> beds,
            @Nullable BlockPos spare) {
        UUID id = resident.getUUID();
        if (spouse != null) {
            TownsfolkEntity father = resident.isFemale() ? spouse : resident;
            TownsfolkEntity mother = resident.isFemale() ? resident : spouse;
            married(father, mother);
            Family family = families.get(father.getUUID());
            family.request = Component.empty();
            settle(family, new Plan(home, beds, spare), level);
            village.fixedHomes.add(spouse.getUUID());
        } else {
            for (var entry : beds.entrySet()) {
                UUID member = entry.getKey();
                moves.remove(member);
                protectedHomes.remove(member);
                if (!member.equals(id) && BedUse.of(home.type) == BedUse.WORKER)
                    protectedHomes.put(member, home.framePos.asLong());
                village.releaseBed(member);
                village.assignHome(member, home, entry.getValue());
                if (level.getEntity(member) instanceof TownsfolkEntity person) {
                    person.setHomeBed(entry.getValue());
                    if (person.getWorkState() == WorkState.NO_BED)
                        person.setWorkStatus(Component.empty());
                }
            }
        }
        village.fixedHomes.add(id);
    }

    private void settle(Family family, Plan plan, ServerLevel level) {
        release(family);
        long frame = plan.home().framePos.asLong();
        boolean same = Objects.equals(family.home, frame);
        family.home = frame;
        family.members.clear();
        family.members.addAll(plan.beds().keySet());
        if (plan.spare() != null) reserve(family, plan.spare());
        for (var entry : plan.beds().entrySet()) {
            UUID id = entry.getKey();
            BlockPos bed = entry.getValue();
            moves.remove(id);
            protectedHomes.remove(id);
            if (same && id.equals(village.bedOwners.get(bed.asLong()))) {
                noteHome(id, plan.home());
                continue;
            }
            village.releaseBed(id);
            village.assignHome(id, plan.home(), bed);
            if (level.getEntity(id) instanceof TownsfolkEntity person) {
                person.setHomeBed(bed);
                if (person.getWorkState() == WorkState.NO_BED)
                    person.setWorkStatus(Component.empty());
            }
        }
    }

    /** Sort only real, ready couples. Shuffle equal priorities to avoid a fixed roster bias. */
    public List<Couple> birthCandidates(ServerLevel level, long now) {
        long day = Calendar.day(level);
        var candidates = new ArrayList<Couple>();
        for (Family family : families.values()) {
            if (!family.married || family.held.isEmpty()) continue;
            if (!(level.getEntity(family.father) instanceof TownsfolkEntity a)
                    || !(level.getEntity(family.mother) instanceof TownsfolkEntity b)
                    || a.getVillage() != village
                    || b.getVillage() != village
                    || !a.isAlive()
                    || !b.isAlive()
                    || a.isFemale()
                    || !b.isFemale()
                    || !spouses(a, b)) {
                family.birthStatus = Text.t("village.family.unavailable");
                continue;
            }
            if (family.nextBirthDay < 0) {
                // Legacy saves have a tick-based limit but no household calendar date.
                family.nextBirthDay = 0;
                for (UUID id : a.getChildren()) {
                    ResidentRecord child = village.historyFamily.person(id);
                    if (child != null
                            && child.birthDay != TownsfolkEntity.UNKNOWN_BIRTH
                            && family.mother.equals(child.mother))
                        family.nextBirthDay = Math.max(family.nextBirthDay, child.birthDay + 3);
                }
            }
            if (family.nextBirthDay > day) continue;
            Building home = village.buildings.get(family.home);
            if (home == null || home.type == BuildingType.CHURCH) {
                family.birthStatus = Text.t("village.family.need_home");
            } else if (a.isHungry() || b.isHungry()) {
                family.birthStatus = Text.t("village.family.hungry");
            } else if (a.getHappiness() <= 45 || b.getHappiness() <= 45) {
                family.birthStatus = Text.t("village.family.low_mood");
            } else if (!a.canBreedNow(now)
                    || !b.canBreedNow(now)
                    || a.isJailed()
                    || b.isJailed()
                    || a.isUnderArrest()
                    || b.isUnderArrest()
                    || a.isIll()
                    || b.isIll()) {
                family.birthStatus = Text.t("village.family.unavailable");
            } else if (!home.ownsPointsAt(a.blockPosition())
                    || !home.ownsPointsAt(b.blockPosition())) {
                family.birthStatus = Text.t("village.family.return_home");
            } else {
                family.birthStatus = Text.t("village.family.reserved");
                candidates.add(new Couple(a, b));
            }
        }
        if (candidates.size() > 1) {
            Collections.shuffle(candidates, new Random(level.getRandom().nextLong()));
            candidates.sort(
                    Comparator.comparingLong(
                                    (Couple c) ->
                                            c.father().getChildren().stream()
                                                    .filter(c.mother().getChildren()::contains)
                                                    .count())
                            .thenComparingLong(
                                    c -> families.get(c.father().getUUID()).nextBirthDay));
        }
        return candidates;
    }

    public void blockedCradle(UUID father) {
        Family family = families.get(father);
        if (family != null) family.birthStatus = Text.t("village.family.blocked");
    }

    public @Nullable Cradle cradle(ServerLevel level, TownsfolkEntity a, TownsfolkEntity b) {
        Family family = families.get(a.getUUID());
        if (family == null
                || !family.married
                || !family.mother.equals(b.getUUID())
                || !spouses(a, b)
                || a.isRelatedTo(b)
                || family.home == null) return null;
        Building home = village.buildings.get(family.home);
        if (home == null
                || !livesAt(family.father, home)
                || village.homeOf(family.father) != home
                || village.homeOf(family.mother) != home) return null;
        for (UUID parent : List.of(family.father, family.mother)) {
            BlockPos bed = village.bedOf(parent);
            if (bed == null || !HomeBeds.isPresent(level, bed)) return null;
        }
        for (long key : family.held) {
            BlockPos bed = BlockPos.of(key);
            if (!village.bedOwners.containsKey(key)
                    && BedUse.owns(village, home, bed)
                    && home.beds.contains(bed)
                    && !village.guestBeds.containsKey(bed)
                    && !village.medicalBeds.containsKey(bed)
                    && !village.cellOwners.containsKey(bed)
                    && HomeBeds.usableCradle(b, home, bed)) return new Cradle(home, bed);
        }
        return null;
    }

    public void welcome(TownsfolkEntity father, TownsfolkEntity child, Cradle cradle) {
        Family family = families.get(father.getUUID());
        release(family);
        family.nextBirthDay = Calendar.day(father.level()) + 3 + father.getRandom().nextInt(3);
        family.birthStatus = Component.empty();
        family.members.add(child.getUUID());
        village.noteResident(child);
        village.assignHome(child.getUUID(), cradle.home, cradle.bed);
        child.setHomeBed(cradle.bed);
    }

    public CompoundTag save() {
        var tag = HouseholdRecords.save(families.values());
        var locks = new ListTag();
        workshops.forEach(
                (id, frame) -> {
                    var row = new CompoundTag();
                    row.putUUID("Resident", id);
                    row.putLong("Workplace", frame);
                    locks.add(row);
                });
        tag.put("Workshops", locks);
        var relocations = new ListTag();
        var ids = new LinkedHashSet<>(moves);
        ids.addAll(protectedHomes.keySet());
        for (UUID id : ids) {
            var row = new CompoundTag();
            row.putUUID("Resident", id);
            if (moves.contains(id)) row.putBoolean("Waiting", true);
            if (protectedHomes.containsKey(id)) row.putLong("Address", protectedHomes.get(id));
            relocations.add(row);
        }
        tag.put("Relocations", relocations);
        return tag;
    }

    public void load(CompoundTag tag) {
        HouseholdRecords.load(tag, families, this::reserve);
        for (Tag raw : tag.getList("Relocations", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) raw;
            if (!row.hasUUID("Resident")) continue;
            UUID id = row.getUUID("Resident");
            if (row.getBoolean("Waiting")) moves.add(id);
            if (row.contains("Address")) protectedHomes.put(id, row.getLong("Address"));
        }
        for (Tag raw : tag.getList("Workshops", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) raw;
            if (row.hasUUID("Resident"))
                workshops.put(row.getUUID("Resident"), row.getLong("Workplace"));
        }
    }
}
