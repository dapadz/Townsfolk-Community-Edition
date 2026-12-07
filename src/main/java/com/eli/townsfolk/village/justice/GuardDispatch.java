package com.eli.townsfolk.village.justice;

import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.justice.JusticeCase.Stage;
import com.eli.townsfolk.village.justice.VillageJustice.Placement;
import com.eli.townsfolk.village.justice.VillageJustice.Scene;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/**
 * Coordinates investigations, arrests and debt escorts. One transient lease per suspect prevents
 * competing goals from sending multiple officers to the same person. Leases use game ticks and are
 * discarded on reload. Search history belongs to the persistent case.
 */
final class GuardDispatch {
    private static final long SEARCH_TICKS = 1000;
    private static final long ESCORT_TICKS = 120;
    private static final long CELL_RETRY_TICKS = 100;
    private final Map<UUID, Lease> officers = new HashMap<>();
    private final Village village;
    private final Collection<JusticeCase> pending;

    private record Lease(UUID officer, long expires) {}

    /** A completed search is recorded even if the court's identification roll fails. */
    record Search(JusticeCase file, TownsfolkEntity suspect, int chance) {}

    /** The docket supplies a live view of its open cases in filing order. */
    GuardDispatch(Village village, Collection<JusticeCase> pending) {
        this.village = village;
        this.pending = pending;
    }

    void clear() {
        officers.clear();
    }

    void expire(long tick) {
        officers.values().removeIf(lease -> lease.expires < tick);
    }

    /** A departing resident may be a suspect, an assigned officer or both. */
    void forget(UUID resident) {
        release(resident);
        officers.values().removeIf(lease -> lease.officer.equals(resident));
    }

    void release(UUID suspect) {
        officers.remove(suspect);
    }

    static @Nullable TownsfolkEntity loaded(ServerLevel level, UUID id) {
        return level.getEntity(id) instanceof TownsfolkEntity resident && resident.isAlive()
                ? resident
                : null;
    }

    @Nullable TownsfolkEntity assignedOfficer(ServerLevel level, UUID accused) {
        var lease = officers.get(accused);
        return lease == null ? null : loaded(level, lease.officer);
    }

    void rememberOfficer(ServerLevel level, JusticeCase file) {
        var officer = assignedOfficer(level, file.accused);
        if (officer == null) return;
        file.officerId = officer.getUUID();
        file.officerName = officer.getFullName();
    }

    private @Nullable JusticeCase investigation(Scene scene) {
        for (JusticeCase file : pending)
            if (file.state == Stage.INVESTIGATING
                    && file.id.equals(scene.id())
                    && file.at.equals(scene.at())) return file;
        return null;
    }

    /** Earlier reports retain priority when several loaded scenes qualify. */
    @Nullable Scene investigate(ServerLevel level, TownsfolkEntity guard) {
        long today = Calendar.day(level);
        if (guard.getVillage() != village
                || !ResidentRoutine.guardOnDuty(guard)
                || guard.isSworn()
                || guard.getTarget() != null
                || guard.isJailed()
                || guard.isIll()) return null;
        for (JusticeCase file : pending) {
            if (file.state != Stage.INVESTIGATING
                    || file.searched >= today
                    || today >= file.until
                    || !LoadedChunks.contains(level, file.at)
                    || !guard.blockPosition().closerThan(file.at, 96)
                    || loaded(level, file.accused) == null) continue;
            var lease = officers.get(file.accused);
            if (lease != null
                    && lease.expires > level.getGameTime()
                    && !lease.officer.equals(guard.getUUID())) continue;
            officers.put(
                    file.accused, new Lease(guard.getUUID(), level.getGameTime() + SEARCH_TICKS));
            return new Scene(file.id, file.at);
        }
        return null;
    }

    void abandon(Scene scene, TownsfolkEntity officer) {
        var file = investigation(scene);
        if (file != null) unclaim(officer, file.accused);
    }

    /**
     * Verify the original scene and the officer's lease before consuming the daily search. A dog
     * contributes only when it has reached the scene alongside its handler.
     */
    @Nullable Search inspect(ServerLevel level, Scene scene, TownsfolkEntity officer) {
        var file = investigation(scene);
        if (file == null
                || officer.getVillage() != village
                || !ResidentRoutine.guardOnDuty(officer)
                || !NavigationTargets.atInteraction(officer, scene.at(), null, 2.8)) return null;
        Lease lease = officers.get(file.accused);
        long day = Calendar.day(level);
        if (lease == null
                || !lease.officer.equals(officer.getUUID())
                || lease.expires < level.getGameTime()
                || file.searched >= day
                || day >= file.until) return null;
        var thief = loaded(level, file.accused);
        if (thief == null || thief.getVillage() != village) return null;
        rememberOfficer(level, file);
        release(file.accused);
        file.searched = day;
        var dog = village.defense.dogFor(officer);
        boolean helped =
                dog != null && dog.isAlive() && dog.distanceToSqr(scene.at().getCenter()) <= 36;
        file.dog |= helped;
        int chance =
                Math.min(
                        95,
                        22
                                + Math.min(3, file.witnesses) * 10
                                + (file.patrol ? 15 : 0)
                                + (helped ? 28 : 0)
                                + file.searches * 10
                                - (int) (day - file.day) * 5);
        file.searches++;
        return new Search(file, thief, chance);
    }

    /** Both police and debt escorts must acquire the same claim before starting a trip. */
    boolean claim(ServerLevel level, TownsfolkEntity officer, TownsfolkEntity suspect) {
        var previous = officers.get(suspect.getUUID());
        if (previous != null
                && previous.expires >= level.getGameTime()
                && !previous.officer.equals(officer.getUUID())
                && loaded(level, previous.officer) != null) return false;
        officers.put(
                suspect.getUUID(),
                new Lease(officer.getUUID(), level.getGameTime() + ESCORT_TICKS));
        return true;
    }

    void unclaim(TownsfolkEntity officer, TownsfolkEntity suspect) {
        unclaim(officer, suspect.getUUID());
    }

    private void unclaim(TownsfolkEntity officer, UUID suspect) {
        Lease lease = officers.get(suspect);
        if (lease != null && lease.officer.equals(officer.getUUID())) release(suspect);
    }

    /** Rank warrants by severity, filing day and distance from the responding guard. */
    @Nullable TownsfolkEntity nextSuspect(ServerLevel level, TownsfolkEntity guard) {
        if (!ResidentRoutine.guardOnDuty(guard)
                || guard.isSworn()
                || guard.isIll()
                || guard.isJailed()
                || guard.isUnderArrest()
                || guard.getTarget() != null) return null;
        if (pending.isEmpty()) return null;
        var cases =
                pending.stream()
                        .filter(
                                file ->
                                        file.state == Stage.WANTED
                                                || file.state == Stage.WAIT_CELL
                                                        && file.crime != Crime.DEBT)
                        .sorted(
                                Comparator.comparingInt((JusticeCase file) -> -file.crime.severity)
                                        .thenComparingLong(file -> file.day)
                                        .thenComparingDouble(
                                                file -> file.at.distSqr(guard.blockPosition())))
                        .toList();
        for (JusticeCase file : cases) {
            if (file.retryCell > level.getGameTime()) continue;
            var folk = loaded(level, file.accused);
            if (folk == null
                    || !folk.isWanted()
                    || folk.isJailed()
                    || folk.isUnderArrest()
                    || !claim(level, guard, folk)) continue;
            if (file.state == Stage.WAIT_CELL && reserve(level, folk) == null) {
                unclaim(guard, folk);
                file.retryCell = level.getGameTime() + CELL_RETRY_TICKS;
                continue;
            }
            return folk;
        }
        return null;
    }

    /** Prefer an existing cell, then choose a loaded jail with a bed and room to stand. */
    @Nullable Placement reserve(ServerLevel level, TownsfolkEntity suspect) {
        var jails =
                village.buildingsOf(BuildingType.JAIL).stream()
                        .filter(b -> BuildingScanner.contentsLoaded(level, b))
                        .sorted(
                                Comparator.comparing(
                                                (Building b) ->
                                                        suspect.services.cellBed == null
                                                                || !b.beds.contains(
                                                                        suspect.services.cellBed))
                                        .thenComparingDouble(
                                                b -> b.center().distSqr(suspect.blockPosition())))
                        .toList();
        for (var jail : jails) {
            var cell = JailCells.assign(level, village, jail, suspect);
            if (cell != null && JailCells.standingPlace(level, cell, suspect) != null)
                return new Placement(jail, cell);
        }
        if (!suspect.isJailed()) JailCells.release(suspect);
        return null;
    }
}
