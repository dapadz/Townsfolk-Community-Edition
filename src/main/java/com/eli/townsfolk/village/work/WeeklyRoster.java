package com.eli.townsfolk.village.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.work.ResidentRoutine.GuardShift;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Weekly rest and emergency cover. The regular rotation uses the full register, so loading a chunk
 * does not reshuffle days off. Only fit, present coworkers can provide emergency cover.
 */
public final class WeeklyRoster {
    private final Village village;
    private final Map<UUID, Integer> rest = new HashMap<>();
    private final Map<UUID, GuardShift> cover = new HashMap<>();
    private final Map<UUID, Profession> serviceRoles = new HashMap<>();
    private final Map<Long, List<UUID>> services = new HashMap<>();
    private final Set<UUID> substitutes = new HashSet<>(), coveredLeave = new HashSet<>();
    private final List<UUID> guards = new ArrayList<>();
    private long checked = Long.MIN_VALUE, activeDay = Long.MIN_VALUE;
    private final Set<UUID> unavailable = new HashSet<>();

    public WeeklyRoster(Village village) {
        this.village = village;
    }

    public void invalidate() {
        checked = Long.MIN_VALUE;
    }

    private long workplace(UUID id) {
        var job = village.farms.get(id);
        return job == null ? Long.MAX_VALUE : job.building();
    }

    private void rebuild() {
        rest.clear();
        guards.clear();
        serviceRoles.clear();
        var groups = new EnumMap<Profession, List<UUID>>(Profession.class);
        for (ResidentRecord resident : village.roster.values()) {
            Profession role = Profession.byKey(resident.profession);
            if (Hospital.clinician(role)
                    || role == Profession.FIREFIGHTER
                    || role == Profession.JAILER) serviceRoles.put(resident.id, role);
            if (role == Profession.GUARD) guards.add(resident.id);
            else if (role.isWorker() || role == Profession.TRADER || role == Profession.MAYOR)
                groups.computeIfAbsent(role, unused -> new ArrayList<>()).add(resident.id);
        }
        guards.sort(UUID::compareTo);
        for (var entry : groups.entrySet()) {
            var colleagues = entry.getValue();
            // Neighbours in the sorted list share a site. A stride of two avoids consecutive
            // absences.
            colleagues.sort(
                    Comparator.comparingLong(this::workplace).thenComparing(UUID::compareTo));
            int first = 1 + entry.getKey().ordinal() % 6;
            for (int i = 0; i < colleagues.size(); i++)
                rest.put(colleagues.get(i), Math.floorMod(first + i * 2, Calendar.WEEK));
        }
    }

    static int guardRestDay(int rank, int count, long day) {
        if (rank < 0 || count < 3) return -1;
        if (count >= 7) return (rank + 1) % Calendar.WEEK; // Each watch has at least two people.
        long weekStart = day - Calendar.dayOfWeek(day);
        // Match the guard's day -> night -> relief cycle. Only replace evening reinforcement.
        return Math.floorMod(2 - rank - weekStart, 3) + 3 * (rank / 3);
    }

    private boolean scheduledOff(UUID id, long day) {
        if (Events.ownWedding(village, id, day)) return true;
        ResidentRecord member = village.roster.get(id);
        if (member == null || member.roleSince >= day)
            return false; // First shift before the first day off.
        if (member.reliefRestDay == day
                && (rest.containsKey(id)
                        || guards.size() >= 3 && village.guardShift(id, day) == GuardShift.RELIEF))
            return true;
        int weekday = Calendar.dayOfWeek(day);
        Integer standard = rest.get(id);
        if (standard != null) return weekday == standard;
        return weekday == guardRestDay(guards.indexOf(id), guards.size(), day);
    }

    private static boolean fit(TownsfolkEntity person) {
        return person.isAlive()
                && !Hospital.onLeave(person)
                && !person.isJailed()
                && !person.isUnderArrest()
                && !person.isSworn()
                && !person.isNoAi();
    }

    private void indexServices() {
        services.clear();
        for (var entry : serviceRoles.entrySet()) {
            long key = workplace(entry.getKey());
            Building site = village.buildings.get(key);
            if (site == null || site.type != entry.getValue().workplace) continue;
            services.computeIfAbsent(key, unused -> new ArrayList<>()).add(entry.getKey());
            unavailable.add(entry.getKey());
        }
    }

    private void coverServices(long day) {
        substitutes.clear();
        coveredLeave.clear();
        for (var team : services.values()) {
            // A lone worker still gets regular leave, but can respond to emergencies.
            if (team.size() < 2) continue;
            if (team.stream()
                    .noneMatch(id -> !unavailable.contains(id) && !scheduledOff(id, day))) {
                var replacement =
                        team.stream()
                                .filter(
                                        id ->
                                                !unavailable.contains(id)
                                                        && scheduledOff(id, day)
                                                        && !Events.ownWedding(village, id, day))
                                .min(UUID::compareTo);
                if (replacement.isEmpty()) continue; // Nobody can cover emergencies for the couple.
                substitutes.add(replacement.get());
            }
            for (UUID id : team) {
                if (!unavailable.contains(id) && scheduledOff(id, day) && !substitutes.contains(id))
                    coveredLeave.add(id);
            }
        }
    }

    boolean coveredLeave(UUID id) {
        return coveredLeave.contains(id);
    }

    public void refresh(long day, long now) {
        if (activeDay == day && checked != Long.MIN_VALUE && now >= checked && now - checked < 20)
            return;
        if (activeDay != day || checked == Long.MIN_VALUE) rebuild();
        activeDay = day;
        checked = now;
        cover.clear();
        unavailable.clear();
        unavailable.addAll(guards);
        indexServices();
        var ready = new ArrayList<UUID>();
        for (var f : village.residents()) {
            if (!unavailable.contains(f.getUUID()) || !fit(f)) continue;
            if (f.getProfession() == Profession.GUARD) {
                if (unavailable.remove(f.getUUID())) ready.add(f.getUUID());
            } else if (Hospital.clinician(f.getProfession())
                    ? !Hospital.onLeave(f) && !f.isHungry()
                    : f.getHunger() >= 8) {
                unavailable.remove(f.getUUID());
            }
        }
        coverServices(day);
        if (ready.isEmpty() || ready.size() == guards.size()) return;
        ready.sort(UUID::compareTo);
        // With only two people fit for service, keep the relief guard recovering from
        // last night's watch off the morning shift. Move the rested colleague to mornings.
        if (ready.size() >= 2
                && ready.stream().noneMatch(id -> village.guardShift(id, day) == GuardShift.DAY)) {
            UUID rested =
                    ready.stream()
                            .filter(id -> village.guardShift(id, day) == GuardShift.NIGHT)
                            .findFirst()
                            .orElse(null);
            if (rested != null) cover.put(rested, GuardShift.DAY);
        }
        for (GuardShift vacancy : List.of(GuardShift.DAY, GuardShift.NIGHT)) {
            if (ready.stream().anyMatch(id -> !off(id, day) && watch(id, day) == vacancy)) continue;
            UUID replacement =
                    ready.stream()
                            .filter(id -> !cover.containsKey(id))
                            .filter(
                                    id ->
                                            scheduledOff(id, day)
                                                    || village.guardShift(id, day)
                                                            == GuardShift.RELIEF)
                            .min(Comparator.comparingInt(id -> scheduledOff(id, day) ? 1 : 0))
                            .orElse(null);
            if (replacement == null && ready.size() >= 2) {
                // All remaining guards share the other watch. Leave at least one of them on it.
                replacement =
                        ready.stream()
                                .filter(id -> !cover.containsKey(id))
                                .findFirst()
                                .orElse(null);
            }
            if (replacement != null) cover.put(replacement, vacancy);
        }
    }

    /**
     * Commit cover only from the server tick. Opening the calendar never modifies the duty ledger.
     */
    public boolean postponeRest(long day, long now) {
        refresh(day, now);
        boolean changed = false;
        for (UUID id : substitutes) {
            ResidentRecord member = village.roster.get(id);
            List<UUID> team = services.get(workplace(id));
            if (member == null || member.reliefRestDay > day || team == null) continue;
            for (long d = day + 1; d <= day + Calendar.WEEK; d++) {
                if (scheduledOff(id, d)) continue;
                long candidate = d;
                if (team.stream()
                        .noneMatch(other -> !other.equals(id) && !scheduledOff(other, candidate)))
                    continue;
                member.reliefRestDay = d;
                changed = true;
                break;
            }
        }
        for (UUID id : cover.keySet()) {
            ResidentRecord member = village.roster.get(id);
            if (member == null || !scheduledOff(id, day) || member.reliefRestDay > day) continue;
            // Choose a future relief watch. Trading the optional evening shift never removes
            // the minimum day or night watch, even when the week starts halfway through a rotation.
            int least = Integer.MAX_VALUE;
            long substitute = -1;
            for (long d = day + 1; d <= day + 21; d++) {
                if (scheduledOff(id, d) || village.guardShift(id, d) != GuardShift.RELIEF) continue;
                int off = 0;
                for (UUID other : guards) if (scheduledOff(other, d)) off++;
                if (off < least) {
                    least = off;
                    substitute = d;
                    if (off == 0) break;
                }
            }
            if (substitute >= 0) {
                member.reliefRestDay = substitute;
                changed = true;
            }
        }
        return changed;
    }

    public int missingGuards() {
        return Math.max(0, 3 - guards.size());
    }

    /** Stable order for the daily watch, after applying absences and emergency cover. */
    public List<UUID> availableGuards(long day) {
        return guards.stream().filter(id -> !unavailable.contains(id) && !off(id, day)).toList();
    }

    public int watchShortage() {
        return Math.max(
                0, 2 - (int) guards.stream().filter(id -> !unavailable.contains(id)).count());
    }

    public boolean off(UUID id, long day) {
        if (activeDay == day && (cover.containsKey(id) || substitutes.contains(id))) return false;
        return scheduledOff(id, day);
    }

    public GuardShift watch(UUID id, long day) {
        if (day == activeDay && cover.containsKey(id)) return cover.get(id);
        return village.guardShift(id, day);
    }

    /** Today plus a complete cycle of seven weekdays and three watches. */
    public String preview(UUID id, long today) {
        boolean guard = guards.contains(id);
        if (!guard && !rest.containsKey(id)) return "";
        StringBuilder result = new StringBuilder(22);
        for (int i = 0; i < 22; i++) {
            long day = today + i;
            if (day == activeDay && unavailable.contains(id)) {
                result.append('u');
                continue;
            }
            if (day == activeDay && substitutes.contains(id)) {
                result.append('s');
                continue;
            }
            boolean onLeave = off(id, day);
            var member = village.roster.get(id);
            if (i > 0 && member.reliefRestDay == day && onLeave) {
                result.append(
                        guard
                                ? 'c'
                                : 'm'); // A postponed rest day occurs once, not every three weeks.
                continue;
            }
            result.append(
                    onLeave
                            ? 'o'
                            : !guard
                                    ? '-'
                                    : switch (watch(id, day)) {
                                        case DAY -> 'd';
                                        case NIGHT -> 'n';
                                        case RELIEF -> 'r';
                                    });
        }
        return result.toString();
    }
}
