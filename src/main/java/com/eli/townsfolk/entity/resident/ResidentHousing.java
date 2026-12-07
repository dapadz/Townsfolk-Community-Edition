package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.hospitality.InnBookings;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import com.eli.townsfolk.world.LoadedChunks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/** Reconciles the resident's bed with village ownership, temporary stays and the sleep schedule. */
public final class ResidentHousing {
    private ResidentHousing() {}

    /** Review permanent housing during daylight and leave valid hospital or guest beds alone. */
    public static void checkHome(TownsfolkEntity resident, @Nullable Village village) {
        long time = resident.level().getDayTime();
        if (!resident.getProfession().isResidentRole()) {
            if (resident.isSleeping() && !InnBookings.checkInOpen(time)) {
                resident.stopSleeping();
                resident.setHomeBed(null);
            }
            return;
        }
        if (village == null) {
            resident.setHomeBed(null);
            return;
        }
        var id = resident.getUUID();
        BlockPos previous = resident.getHomeBed();
        if (previous == null || !id.equals(village.bedOwners.get(previous.asLong()))) {
            resident.setHomeBed(village.bedOf(id));
        }
        var sleeping = resident.getSleepingPos().orElse(null);
        if (sleeping != null && !resident.isJailed() && !resident.isUnderArrest()) {
            if (sleeping.equals(resident.getHomeBed())) {
                if (ResidentRoutine.phase(resident) != Schedule.Activity.SLEEP
                        && !Hospital.needsCare(resident)) resident.stopSleeping();
            } else if (!id.equals(village.medicalBeds.get(sleeping))
                    && !id.equals(village.guestBeds.get(sleeping))) {
                resident.stopSleeping();
            }
        }
        boolean daylight =
                Schedule.at(time, village.workStart, village.workEnd) != Schedule.Activity.SLEEP;
        if (daylight && !resident.isSleeping() && village.needsHomeReview(resident)) {
            resident.setHomeBed(village.claimBed(resident));
        }
        if (hasBed(resident, village, resident.getHomeBed())) clearWarning(resident);
    }

    /** Clear stale housing warnings after an assignment or a rental without triggering a move. */
    public static void refreshBedStatus(TownsfolkEntity resident) {
        if (WorkState.message(resident.getWorkStatus()) != WorkState.NO_BED
                && resident.getThought() != Thought.NO_BED) return;
        Village village = resident.getVillage();
        if (village == null || !(resident.level() instanceof ServerLevel)) return;
        BlockPos bed = village.bedOf(resident.getUUID());
        if (hasBed(resident, village, bed)) resident.setHomeBed(bed);
        else if (!village.rentals.rents(resident.getUUID())) return;
        clearWarning(resident);
    }

    private static boolean hasBed(
            TownsfolkEntity resident, Village village, @Nullable BlockPos bed) {
        return bed != null
                && resident.level() instanceof ServerLevel level
                && LoadedChunks.contains(level, bed)
                && village.homeForBed(resident.getUUID(), bed) != null
                && HomeBeds.isPresent(level, bed);
    }

    private static void clearWarning(TownsfolkEntity resident) {
        resident.clearThought(Thought.NO_BED);
        if (WorkState.message(resident.getWorkStatus()) == WorkState.NO_BED) {
            resident.setWorkStatus(Component.empty());
        }
    }
}
