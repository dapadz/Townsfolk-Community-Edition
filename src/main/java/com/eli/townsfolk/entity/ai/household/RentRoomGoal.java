package com.eli.townsfolk.entity.ai.household;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.hospitality.InnBookings;
import com.eli.townsfolk.village.hospitality.RentalLedger;
import com.eli.townsfolk.village.hospitality.VenueInterior;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.pathfinder.Path;

/** Seeks temporary lodging for a resident who needs a bed. */
public final class RentRoomGoal extends TownsfolkGoal {
    private Village innVillage;
    private Building inn;
    private BlockPos booking;
    private Path route;
    private long retryAt;
    private boolean finished;

    public RentRoomGoal(TownsfolkEntity folk) {
        super(folk);
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override
    public boolean canUse() {
        long now = this.level().getGameTime();
        if (now < this.retryAt
                || !InnBookings.checkInOpen(this.level().getDayTime())
                || this.folk.isLeaving()
                || this.folk.isSleeping()
                || this.folk.services.onDelivery
                || this.folk.isJailed()
                || this.folk.isUnderArrest()
                || this.folk.getProfession().isResidentRole() && this.folk.getHomeBed() != null
                || this.folk.getTradingPlayer() != null) return false;
        this.retryAt = now + 160;
        if (folk.getProfession().isResidentRole() && phase() == Schedule.Activity.WORK)
            return false;
        VillageManager manager = VillageManager.get(this.level());
        Village village =
                this.folk.getProfession().isResidentRole()
                        ? this.village()
                        : manager.byId(this.folk.getVisitVillageId());
        if (village == null) village = manager.nearestVillage(this.folk.blockPosition(), 96);
        if (village == null || !InnBookings.canLodge(village, this.folk)) return false;
        // A home may have opened since this resident's last daytime housing review.
        if (folk.getProfession().isResidentRole() && !isNighttime() && village.freeBeds() > 0) {
            folk.refreshHome();
            if (!InnBookings.canLodge(village, folk)) return false;
        }
        InnBookings.prune(this.level(), village);
        return choose(village);
    }

    private record Room(Building inn, BlockPos bed, int priority, int cost, double distance) {}

    private boolean choose(Village village) {
        var id = folk.getUUID();
        boolean resident = folk.getProfession().isResidentRole();
        long today = Calendar.day(level());
        BlockPos usual = village.rentals.bed(id);
        BlockPos held =
                village.guestBeds.entrySet().stream()
                        .filter(e -> id.equals(e.getValue()))
                        .map(java.util.Map.Entry::getKey)
                        .findFirst()
                        .orElse(null);
        Building bill = usual == null ? null : InnBookings.innOf(village, usual);
        boolean paid =
                folk.getLastRoomDay() == today
                        || bill != null && village.rentals.paid(id, bill, today);
        // Registration is an errand. Leave the guest free for supper, a meeting or their shift
        // until bedtime.
        if (paid
                && (!ResidentRoutine.goHome(folk)
                        || !isNighttime()
                                && held != null
                                && held.distSqr(folk.blockPosition()) <= 6.25)) return false;
        if (!paid && resident && ResidentRoutine.essentialDuty(folk)) return false;
        var options = new ArrayList<Room>();
        var failure = RentalLedger.Failure.FULL;
        for (Building candidate : village.buildings.values()) {
            if (!candidate.type.hasLodging()
                    || !candidate.enclosed
                    || candidate.beds.isEmpty()
                    || !(paid
                            ? InnBookings.paidAt(level(), candidate, folk)
                            : InnBookings.available(candidate))) continue;
            var interior = VenueInterior.floor(level(), candidate);
            for (BlockPos bed : candidate.beds) {
                if (held != null && !held.equals(bed)
                        || village.bedOwners.containsKey(bed.asLong())
                        || village.cellOwners.containsKey(bed)
                        || village.medicalBeds.containsKey(bed)
                        || village.guestBeds.containsKey(bed)
                                && !id.equals(village.guestBeds.get(bed))
                        || !interior.contains(bed)
                        || !HomeBeds.isPresent(level(), bed)
                        || InnBookings.innOf(village, bed) != candidate) continue;
                if (!(paid && bed.equals(held)) && !village.rentals.admits(folk, candidate, bed)) {
                    if (folk.isChild()) failure = RentalLedger.Failure.GUARDIAN;
                    continue;
                }
                if (!paid && !village.rentals.canAfford(level(), folk, candidate, bed)) {
                    failure = RentalLedger.Failure.MONEY;
                    continue;
                }
                int cost = village.rentals.quote(level(), folk, candidate, bed);
                int priority =
                        bed.equals(usual) || cost == 0
                                ? 0
                                : !resident && candidate.venuePolicy.rooms.visitorsOnly(bed)
                                        ? 1
                                        : 2;
                if (resident
                        && candidate.venuePolicy.rooms.grade(bed)
                                == com.eli.townsfolk.village.hospitality.InnRooms.Grade.FAMILY
                        && (folk.isMarried() || !folk.getChildren().isEmpty()))
                    priority = Math.min(priority, 1);
                options.add(
                        new Room(
                                candidate, bed, priority, cost, bed.distSqr(folk.blockPosition())));
            }
        }
        options.sort(
                Comparator.comparingInt(Room::priority)
                        .thenComparingInt(Room::cost)
                        .thenComparingDouble(Room::distance));
        for (var room : options) {
            BlockPos bed = room.bed;
            if (HomeBeds.occupiedByAnother(level(), folk, bed)) continue;
            var interior = VenueInterior.floor(level(), room.inn);
            boolean there =
                    folk.getSleepingPos().filter(bed::equals).isPresent()
                            || interior.contains(folk.blockPosition())
                                    && NavigationTargets.atInteraction(
                                            folk, bed, room.inn, HomeBeds.REACH);
            Path path =
                    there
                            ? null
                            : NavigationTargets.interactionPath(
                                    folk, bed, room.inn, HomeBeds.REACH, interior::contains);
            if (!there && path == null) {
                if (NavigationTargets.deferred(folk)) {
                    retryAt = level().getGameTime() + 12 + Math.floorMod(folk.getId(), 11);
                    return false;
                }
                failure = RentalLedger.Failure.ROUTE;
                continue;
            }
            this.innVillage = village;
            this.inn = room.inn;
            this.booking = bed;
            this.route = path;
            return true;
        }
        if (resident && !paid) village.rentals.refused(id, failure);
        return false;
    }

    @Override
    public void start() {
        this.finished =
                !InnBookings.reserve(this.level(), this.innVillage, this.booking, this.folk);
        if (this.finished) return;
        this.resetStuck();
        SitGoal.standUp(this.folk);
        this.folk.setWorkStatus(
                Text.t(
                        "village.evening.checkIn",
                        inn.customName().isBlank()
                                ? inn.type.displayName
                                : Component.literal(inn.customName())));
        if (this.route != null) navigation().followInteraction(this.route, .6);
    }

    @Override
    public boolean canContinueToUse() {
        return !this.finished
                && (!folk.getProfession().isResidentRole() || phase() != Schedule.Activity.WORK)
                && this.booking != null
                && InnBookings.checkInOpen(this.level().getDayTime())
                && InnBookings.canLodge(this.innVillage, this.folk)
                && !this.folk.isJailed()
                && !this.folk.isUnderArrest()
                && InnBookings.innOf(this.innVillage, this.booking) == this.inn
                && (InnBookings.available(inn) || InnBookings.paidAt(level(), inn, folk))
                && this.folk.getUUID().equals(this.innVillage.guestBeds.get(this.booking))
                && !this.innVillage.bedOwners.containsKey(this.booking.asLong())
                && HomeBeds.isPresent(this.level(), this.booking);
    }

    @Override
    public void tick() {
        if (this.finished || this.booking == null || this.folk.isSleeping()) return;
        if (VenueInterior.floor(this.level(), inn).contains(folk.blockPosition())
                && NavigationTargets.atInteraction(
                        this.folk, this.booking, this.inn, HomeBeds.REACH)
                && !HomeBeds.occupiedByAnother(this.level(), this.folk, this.booking)) {
            navigation().stop();
            if (!innVillage.rentals.checkIn(level(), folk, inn, booking)) {
                this.folk.setWorkStatus(
                        Text.t("text.townsfolk.rentroomgoal.cannot_afford_a_room.83213d"));
                this.retryAt = this.level().getGameTime() + 1200;
                this.finished = true;
                return;
            }
            if (!this.isNighttime()) {
                finished = true;
                retryAt = level().getGameTime() + 40;
                return;
            }
            this.folk.setWorkStatus(
                    Text.t(
                            "village.evening.sleeping",
                            inn.customName().isBlank()
                                    ? inn.type.displayName
                                    : Component.literal(inn.customName())));
            this.folk.startSleeping(this.booking);
            this.folk.addHappiness(6);
        } else if (this.checkStuck(120)
                || navigation().isDone() && !navigation().finishInteractionApproach()) {
            this.finished = true;
        }
    }

    private RoadPathNavigation navigation() {
        return (RoadPathNavigation) this.folk.getNavigation();
    }

    @Override
    public void stop() {
        if (this.booking != null) {
            if (this.folk.getSleepingPos().filter(this.booking::equals).isPresent())
                this.folk.stopSleeping();
            if (!InnBookings.checkInOpen(level().getDayTime())
                    || !InnBookings.paidAt(level(), inn, folk)
                    || !InnBookings.canLodge(innVillage, folk)
                    || folk.isJailed()
                    || !HomeBeds.isPresent(level(), booking))
                InnBookings.release(level(), innVillage, booking, folk);
            if (this.booking.equals(this.folk.getHomeBed())) this.folk.setHomeBed(null);
        }
        navigation().stop();
        this.booking = null;
        this.inn = null;
        this.innVillage = null;
        this.route = null;
        this.folk.setWorkStatus(Component.empty());
    }
}
