package com.eli.townsfolk.village.hospitality;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.family.BedUse;
import com.eli.townsfolk.village.family.HomeBeds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/** Tracks beds promised to guests and the dates covered by their bookings. */
public final class InnBookings {
    private static final String ROOM = "townsfolk:paid_inn";

    private InnBookings() {}

    public static boolean paidAt(ServerLevel level, Building building, TownsfolkEntity guest) {
        var village = guest.getProfession().isResidentRole() ? guest.getVillage() : null;
        if (village != null && village.rentals.paid(guest.getUUID(), building, Calendar.day(level)))
            return true;
        return guest.getLastRoomDay() == Calendar.day(level)
                && guest.getPersistentData().contains(ROOM)
                && guest.getPersistentData().getLong(ROOM) == building.framePos.asLong();
    }

    public static void confirm(ServerLevel level, Building building, TownsfolkEntity guest) {
        guest.setLastRoomDay(Calendar.day(level));
        guest.getPersistentData().putLong(ROOM, building.framePos.asLong());
    }

    public static boolean checkInOpen(long dayTime) {
        return Math.floorMod(dayTime, 24000L) >= 11000;
    }

    public static int price(Building inn) {
        return inn.venuePolicy.rooms.defaultPrice();
    }

    public static boolean available(Building building) {
        return building.type.hasLodging() && building.venuePolicy.lodging();
    }

    public static boolean canLodge(Village village, TownsfolkEntity guest) {
        if (!guest.getProfession().isResidentRole()) return true;
        return guest.getVillage() == village
                && guest.getProfession() != com.eli.townsfolk.entity.Profession.GUARD
                && guest.getHomeBed() == null
                && village.bedOf(guest.getUUID()) == null;
    }

    public static @Nullable Building innOf(Village village, BlockPos bed) {
        // A room still belongs to the building after new check-ins are disabled.
        return village.buildings.values().stream()
                .filter(inn -> inn.type.hasLodging())
                .filter(inn -> inn.beds.contains(bed) && BedUse.owns(village, inn, bed))
                .findFirst()
                .orElse(null);
    }

    public static void prune(ServerLevel level, Village village) {
        boolean changed =
                village.guestBeds
                        .entrySet()
                        .removeIf(
                                entry -> {
                                    if (!checkInOpen(level.getDayTime())
                                            || village.guestBedUntil.getOrDefault(
                                                            entry.getKey(), 0L)
                                                    < level.getGameTime()) return true;
                                    Building inn = innOf(village, entry.getKey());
                                    if (inn == null) return true;
                                    return level.getEntity(entry.getValue())
                                                    instanceof TownsfolkEntity guest
                                            && (!guest.isAlive()
                                                    || !canLodge(village, guest)
                                                    || guest.isJailed()
                                                    || !available(inn)
                                                            && !paidAt(level, inn, guest));
                                });
        if (changed) {
            village.guestBedUntil.keySet().retainAll(village.guestBeds.keySet());
            VillageSavedData.get(level).setDirty();
        }
        village.rentals.review(level);
    }

    public static boolean reserve(
            ServerLevel level, Village village, BlockPos bed, TownsfolkEntity guest) {
        Building inn = innOf(village, bed);
        if (!canLodge(village, guest)
                || inn == null
                || !inn.enclosed
                || !available(inn) && !paidAt(level, inn, guest)
                || !VenueInterior.floor(level, inn).contains(bed)
                || !checkInOpen(level.getDayTime())
                || village.bedOwners.containsKey(bed.asLong())
                || village.medicalBeds.containsKey(bed)
                || village.cellOwners.containsKey(bed)) return false;
        if (village.rentals.paid(guest.getUUID(), inn, Calendar.day(level))
                && !bed.equals(village.rentals.bed(guest.getUUID()))) return false;
        if (!HomeBeds.isPresent(level, bed) || HomeBeds.occupiedByAnother(level, guest, bed))
            return false;
        if (!guest.getUUID().equals(village.guestBeds.get(bed))
                && !village.rentals.admits(guest, inn, bed)) return false;
        if (village.guestBeds.containsValue(guest.getUUID())
                && !guest.getUUID().equals(village.guestBeds.get(bed))) return false;
        var previous = village.guestBeds.putIfAbsent(bed, guest.getUUID());
        if (previous != null && !previous.equals(guest.getUUID())) return false;
        village.guestBedUntil.put(bed, RentalLedger.idUntilMorning(level));
        VillageSavedData.get(level).setDirty();
        return true;
    }

    public static void release(
            ServerLevel level, Village village, BlockPos bed, TownsfolkEntity guest) {
        if (village.guestBeds.remove(bed, guest.getUUID())) {
            village.guestBedUntil.remove(bed);
            VillageSavedData.get(level).setDirty();
        }
    }

    public static boolean holds(ServerLevel level, TownsfolkEntity guest) {
        Village village =
                guest.getProfession().isResidentRole()
                        ? guest.getVillage()
                        : VillageManager.get(level).byId(guest.getVisitVillageId());
        return village != null
                && checkInOpen(level.getDayTime())
                && village.guestBeds.containsValue(guest.getUUID());
    }
}
