package com.eli.townsfolk.village;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.VillageAnnouncements;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.community.VillageMeetingPlace;
import com.eli.townsfolk.village.family.FamilyHousing;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/** Coordinates proposals, wedding ceremonies and births with the family housing ledger. */
final class VillageFamilyEvents {
    private final VillageManager manager;
    private final ServerLevel level;
    private final VillageSavedData data;

    VillageFamilyEvents(VillageManager manager, ServerLevel level, VillageSavedData data) {
        this.manager = manager;
        this.level = level;
        this.data = data;
    }

    /**
     * One new engagement per day. Previously engaged residents keep their place even without
     * housing.
     */
    void tryMarriage(Village village) {
        FamilyHousing.Couple pair = village.meetings.proposal(level, Calendar.day(level));
        if (!village.weddingHeld
                && village.weddingGroom != null
                && !village.families.engaged(village.weddingGroom)) {
            clearBanns(village);
        }
        if (pair != null) village.families.engage(pair.father().getUUID(), pair.mother().getUUID());
    }

    void reviewFamilies(Village village, long day) {
        if (Math.floorMod(this.level.getDayTime(), 24000L) >= Schedule.SLEEP_START
                || !LoadedChunks.contains(this.level, village.townHallFrame)) return;
        var pair = village.families.review(this.level, manager, day, village.weddingDay < day);
        if (pair == null) return;
        village.weddingDay = day + 2L + this.level.getRandom().nextInt(3);
        village.weddingGroom = pair.father().getUUID();
        village.weddingBride = pair.mother().getUUID();
        village.weddingGroomName = pair.father().getFullName();
        village.weddingBrideName = pair.mother().getFullName();
        village.weddingHeld = false;
        village.record(
                day,
                VillageEvent.Kind.NOTE,
                Text.t(
                        "text.townsfolk.villagemanager.banns_read_for_s_and_s.c58175",
                        village.weddingGroomName,
                        village.weddingBrideName));
        manager.announce(
                village,
                Text.t(
                        "text.townsfolk.villagemanager.s_and_s_are_to_be_married_s.9ebfec",
                        village.weddingGroomName,
                        village.weddingBrideName,
                        Text.t(
                                "text.townsfolk.villagemanager.in_s_days.52c0b3",
                                village.weddingDay - day)));
        Events.invalidate(village);
        this.data.setDirty();
    }

    void keepWedding(Village village, long time) {
        if (village.weddingDay >= 0
                && !village.weddingHeld
                && (!village.roster.containsKey(village.weddingGroom)
                        || !village.roster.containsKey(village.weddingBride))) {
            village.families.clearMissingEngagements();
            if (village.weddingDay < 0) data.setDirty();
        }
        if (village.weddingDay >= 0L) {
            if (time > village.weddingDay) {
                // A skipped night can advance the calendar before this booking has
                // had a daylight window. Keep the existing couple and their beds.
                if (village.weddingHeld
                        || village.weddingGroom == null
                        || village.weddingBride == null
                        || !village.weddingBride.equals(
                                village.families.partner(village.weddingGroom))) {
                    clearBanns(village);
                } else {
                    if (!yieldDate(village, time)) {
                        village.weddingDay = time;
                        Events.invalidate(village);
                    }
                }
                this.data.setDirty();
            }
            if (time == village.weddingDay) {
                long now = Math.floorMod(this.level.getDayTime(), 24000L);
                int[] window = Events.weddingWindow(village, time);
                if (!village.weddingHeld && now >= window[1]) {
                    // /time set moves daylight independently of the village calendar.
                    // If this village day began after the scheduled start, the next
                    // dawn still belongs to it. Do not mark the couple late at night.
                    if (now - VillageClock.get(level).progress() > window[0]) return;
                    if (yieldDate(village, time)) return;
                    undress(village);
                    village.weddingDay = time + 1;
                    Events.invalidate(village);
                    var message =
                            Text.t(
                                    "village.meeting.wedding_late",
                                    village.weddingGroomName,
                                    village.weddingBrideName);
                    village.record(time, VillageEvent.Kind.NOTE, message);
                    manager.announce(village, message);
                    this.data.setDirty();
                    return;
                }
                TownsfolkEntity resident = weddingResident(village, village.weddingGroom);
                TownsfolkEntity currentResident = weddingResident(village, village.weddingBride);
                if (resident != null && currentResident != null) {
                    if (village.weddingHeld
                            || FamilyHousing.eligible(resident)
                                    && FamilyHousing.eligible(currentResident)
                                    && !resident.isRelatedTo(currentResident)) {
                        resident.setWeddingDress(true);
                        currentResident.setWeddingDress(true);
                        if (!village.weddingHeld) {
                            if (village.funeralDay == time && !Text.isEmpty(village.funeralFor)) {
                                if (yieldDate(village, time)) return;
                                village.weddingDay = time + 1L;
                                Events.invalidate(village);
                                undress(village);
                                manager.announce(
                                        village,
                                        Text.t(
                                                "text.townsfolk.villagemanager.the_wedding_of_s_and_s_is_put_off_until_to.e708fe",
                                                village.weddingGroomName,
                                                village.weddingBrideName));
                                this.data.setDirty();
                            } else {
                                if (now >= window[0] + Math.min(1200, (window[1] - window[0]) / 2)
                                        && VillageMeetingPlace.atWedding(
                                                this.level, village, resident, currentResident)) {
                                    village.families.engage(
                                            resident.getUUID(), currentResident.getUUID());
                                    if (!village.families.moveForWedding(
                                            this.level, manager, time, resident, currentResident)) {
                                        if (village.families.weddingBooked(resident.getUUID()))
                                            return;
                                        // Keep the engagement in the housing queue if the
                                        // reservation became unusable.
                                        village.families.yieldWedding(resident.getUUID(), time);
                                        clearBanns(village);
                                        this.data.setDirty();
                                    } else {
                                        village.weddingHeld = true;
                                        resident.marry(currentResident);

                                        village.noteResident(resident);
                                        village.noteResident(currentResident);

                                        village.record(
                                                time,
                                                VillageEvent.Kind.WEDDING,
                                                Text.t(
                                                        "text.townsfolk.villagemanager.s_married_s.e7ed7c",
                                                        resident.getFullName(),
                                                        currentResident.getFolkName()));
                                        manager.announce(
                                                village,
                                                Text.t(
                                                        "text.townsfolk.villagemanager.s_and_s_were_married_today.222e1f",
                                                        resident.getFullName(),
                                                        currentResident.getFullName()));

                                        for (TownsfolkEntity guest : village.residents()) {
                                            if (guest != resident
                                                    && guest != currentResident
                                                    && !guest.isSleeping()
                                                    && guest.distanceToSqr(resident) < 144
                                                    && guest.hasLineOfSight(resident)
                                                    && guest.hasLineOfSight(currentResident))
                                                guest.addHappiness(12);
                                        }
                                        village.meetings.remove(resident.getUUID());
                                        manager.ringBell(village);
                                        this.data.setDirty();
                                    }
                                }
                            }
                        }
                    } else {
                        manager.announce(
                                village,
                                Text.t(
                                        "text.townsfolk.villagemanager.the_wedding_of_s_and_s_will_not_be_held.8075a3",
                                        village.weddingGroomName,
                                        village.weddingBrideName));
                        village.record(
                                time,
                                VillageEvent.Kind.NOTE,
                                Text.t(
                                        "text.townsfolk.villagemanager.the_wedding_of_s_and_s_was_called_off.912f38",
                                        village.weddingGroomName,
                                        village.weddingBrideName));
                        clearBanns(village);
                        this.data.setDirty();
                    }
                }
            }
        }
    }

    private boolean yieldDate(Village village, long day) {
        if (village.weddingGroom == null
                || !village.families.yieldWedding(village.weddingGroom, day)) {
            data.setDirty();
            return false;
        }
        var message =
                Text.t(
                        "village.family.requeued",
                        village.weddingGroomName,
                        village.weddingBrideName);
        village.record(day, VillageEvent.Kind.NOTE, message);
        manager.announce(village, message);
        clearBanns(village);
        data.setDirty();
        return true;
    }

    private @Nullable TownsfolkEntity weddingResident(Village village, @Nullable UUID id) {
        return id != null
                        && level.getEntity(id) instanceof TownsfolkEntity person
                        && village.id.equals(person.getVillageId())
                ? person
                : null;
    }

    private static @Nullable TownsfolkEntity find(Village village, @Nullable UUID id) {
        if (id == null) {
            return null;
        }

        for (TownsfolkEntity resident : village.residents()) {
            if (resident.getUUID().equals(id)) {
                return resident;
            }
        }

        return null;
    }

    private static void undress(Village village) {
        TownsfolkEntity resident = find(village, village.weddingGroom);
        TownsfolkEntity currentResident = find(village, village.weddingBride);
        if (resident != null) {
            resident.setWeddingDress(false);
        }

        if (currentResident != null) {
            currentResident.setWeddingDress(false);
        }
    }

    static void clearBanns(Village village) {
        undress(village);
        Events.invalidate(village);
        village.weddingDay = -1L;
        village.weddingGroom = null;
        village.weddingBride = null;
        village.weddingGroomName = "";
        village.weddingBrideName = "";
        village.weddingHeld = false;
    }

    void tryBirth(Village village, long now) {
        if (now - village.lastBirth < 6000L) return;
        for (var pair : village.families.birthCandidates(level, now)) {
            var father = pair.father();
            var mother = pair.mother();
            var cradle = village.families.cradle(this.level, father, mother);
            TownsfolkEntity child = cradle == null ? null : manager.spawnChild(village, cradle);
            if (child == null) {
                village.families.blockedCradle(father.getUUID());
                continue;
            }
            child.inheritFrom(father, mother);
            village.families.welcome(father, child, cradle);
            father.setBreedCooldown(now);
            mother.setBreedCooldown(now);
            village.lastBirth = now;
            village.record(
                    Calendar.day(this.level),
                    VillageEvent.Kind.BIRTH,
                    Text.t(
                            "text.townsfolk.villagemanager.s_child_of_s_and_s.65ba4f",
                            child.getFullName(),
                            father.getFolkName(),
                            mother.getFolkName()));
            VillageAnnouncements.send(
                    this.level.players(),
                    village,
                    Text.t(
                                    "text.townsfolk.villagemanager.s_and_s_welcomed_a_child_s.393d84",
                                    father.getFolkName(),
                                    mother.getFolkName(),
                                    child.getFolkName())
                            .withStyle(ChatFormatting.GREEN),
                    false);
            this.data.setDirty();
            return;
        }
    }
}
