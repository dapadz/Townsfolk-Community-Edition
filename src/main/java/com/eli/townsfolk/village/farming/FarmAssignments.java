package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.work.WorkState;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;

/** General workplace assignments; class and NBT name retained for ru3 save compatibility. */
public final class FarmAssignments {
    private record Route(UUID resident, long building) {}

    private record Access(boolean reachable, BlockPos from, Building building, long until) {}

    private final Map<Route, Access> access = new HashMap<>();

    private boolean accessible(Village village, TownsfolkEntity folk, Building b) {
        if (b.contains(folk.blockPosition())) return true;
        // Service doors are opened by the jailer after the workplace has been selected.
        if (b.type == BuildingType.JAIL
                && folk.getProfession() == Profession.JAILER
                && folk.blockPosition().closerThan(b.doorPos, 4)) return true;
        long now = folk.level().getGameTime();
        Route key = new Route(folk.getUUID(), b.framePos.asLong());
        Access cached = access.get(key);
        if (cached != null
                && cached.building == b
                && cached.until > now
                && (cached.reachable || cached.from.closerThan(folk.blockPosition(), 2)))
            return cached.reachable;
        boolean result = NavigationTargets.buildingPath(folk, b) != null;
        if (!result && NavigationTargets.deferred(folk)) return false;
        if (!result && b.type == BuildingType.FARM) {
            // A single marked layer can be all dirt. An outdoor farmer can work from the path
            // beside it.
            BlockPos nearest =
                    b.workstations.stream()
                            .filter(
                                    p ->
                                            LoadedChunks.contains(folk.level(), p)
                                                    && b.ownsFarmBed(village, p)
                                                    && (FarmPlots.bed((ServerLevel) folk.level(), p)
                                                            || AgriculturalFields.paddy(
                                                                    (ServerLevel) folk.level(),
                                                                    b,
                                                                    p)))
                            .min(Comparator.comparingDouble(p -> p.distSqr(folk.blockPosition())))
                            .orElse(null);
            if (nearest != null) {
                result = NavigationTargets.reachable(folk, nearest.above(), null);
                if (!result && NavigationTargets.deferred(folk)) return false;
            }
        }
        if (access.size() > 2048) access.entrySet().removeIf(e -> e.getValue().until <= now);
        access.put(key, new Access(result, folk.blockPosition(), b, now + (result ? 200 : 40)));
        return result;
    }

    public record Assignment(long building, boolean pinned, boolean hired) {}

    public record Selection(Building building, WorkState state) {}

    private record Claim(UUID owner, long until) {}

    private final Map<UUID, Assignment> assignments = new LinkedHashMap<>();
    private final Map<Long, Claim> claims = new HashMap<>();

    private record Helper(long site, long until) {}

    private final Map<UUID, Helper> helpers = new HashMap<>();

    public boolean helperRoom(Building farm, UUID worker, long now) {
        helpers.values().removeIf(h -> h.until < now);
        return helpers.entrySet().stream()
                        .filter(
                                e ->
                                        !e.getKey().equals(worker)
                                                && e.getValue().site == farm.framePos.asLong())
                        .count()
                < 2;
    }

    public void startHarvest(Building farm, UUID worker, long now) {
        helpers.put(worker, new Helper(farm.framePos.asLong(), now + 460));
    }

    private final Map<Long, Integer> demand = new HashMap<>();
    private long demandAt = Long.MIN_VALUE;

    public Assignment get(UUID id) {
        return assignments.get(id);
    }

    public void remove(UUID id) {
        assignments.remove(id);
        release(id);
    }

    public void removeBuilding(long building) {
        access.keySet().removeIf(route -> route.building == building);
        var workers =
                assignments.entrySet().stream()
                        .filter(entry -> entry.getValue().building == building)
                        .map(Map.Entry::getKey)
                        .toList();
        workers.forEach(this::remove);
    }

    public void assign(UUID id, Long building) {
        if (building == null) assignments.remove(id);
        else assignments.put(id, new Assignment(building, true, false));
        release(id);
    }

    public void assignHire(UUID id, long building) {
        assignments.put(id, new Assignment(building, false, true));
        release(id);
    }

    public boolean pinned(UUID id) {
        Assignment a = get(id);
        return a != null && a.pinned;
    }

    public boolean fixed(UUID id) {
        Assignment a = get(id);
        return a != null && (a.pinned || a.hired);
    }

    private void updateDemand(Village village, ServerLevel level) {
        if (level.getGameTime() - demandAt >= 0 && level.getGameTime() - demandAt < 60) return;
        demandAt = level.getGameTime();
        demand.clear();
        for (Building b : village.buildingsOf(BuildingType.FARM)) {
            int priority = 2;
            for (BlockPos p : b.farmBeds(level))
                if (LoadedChunks.contains(level, p) && b.ownsFarmBed(village, p)) {
                    var rule = AgriculturalFields.rule(b, p);
                    if (rule.mode() == AgriculturalFields.Mode.PAUSE) continue;
                    var crop = level.getBlockState(p.above());
                    boolean paddy = AgriculturalFields.paddy(level, b, p);
                    if (!FarmPlots.bed(level, p) && !paddy) continue;
                    if (FarmPlots.ripePart(level, village, b, p, crop) != null) {
                        priority = 0;
                        break;
                    }
                    if (rule.sow()
                            && (crop.isAir() || paddy)
                            && !FarmPlots.fruitSpace(level, p.above())) priority = 1;
                }
            demand.put(b.framePos.asLong(), priority);
        }
    }

    public Building select(Village village, TownsfolkEntity folk, Long exclude) {
        return resolve(village, folk, exclude).building();
    }

    public Selection resolve(Village village, TownsfolkEntity folk, Long exclude) {
        BuildingType type = folk.getProfession().workplace;
        if (type == null) {
            remove(folk.getUUID());
            return new Selection(null, WorkState.NO_WORKPLACE);
        }
        ServerLevel level = (ServerLevel) folk.level();
        Assignment old = get(folk.getUUID());
        if (old != null
                && village.buildings.containsKey(old.building)
                && village.buildings.get(old.building).animalTypePending)
            return new Selection(null, WorkState.BUSY);
        if (old != null
                && (!village.buildings.containsKey(old.building)
                        || !folk.getProfession()
                                .worksAt(village.buildings.get(old.building).type))) {
            assignments.remove(folk.getUUID());
            village.record(
                    Calendar.day(folk.level()),
                    VillageEvent.Kind.NOTE,
                    com.eli.townsfolk.text.Text.t(
                            "village.upgrade.assignment_removed", folk.getFullName()));
            old = null;
        }
        if (old != null && (old.pinned || old.hired)) {
            Building pinned = village.buildings.get(old.building);
            return new Selection(pinned, availability(village, folk, level, pinned));
        }
        List<Building> known = village.workplaces(folk.getProfession());
        if (known.isEmpty()) return new Selection(null, WorkState.NO_WORKPLACE);
        if (type == BuildingType.FARM) updateDemand(village, level);
        Map<Long, Integer> workers = new HashMap<>();
        assignments.forEach(
                (id, a) -> {
                    if (!id.equals(folk.getUUID())) workers.merge(a.building, 1, Integer::sum);
                });
        Long preferred = old == null ? null : old.building;
        List<Building> candidates =
                known.stream()
                        .filter(b -> exclude == null || b.framePos.asLong() != exclude)
                        .sorted(
                                Comparator.comparingInt(
                                                (Building b) ->
                                                        type == BuildingType.FARM
                                                                ? demand.getOrDefault(
                                                                        b.framePos.asLong(), 2)
                                                                : 0)
                                        .thenComparing(
                                                b ->
                                                        preferred == null
                                                                || b.framePos.asLong() != preferred)
                                        .thenComparing(
                                                b -> type == BuildingType.WINERY && b.type != type)
                                        .thenComparingDouble(
                                                b ->
                                                        (double)
                                                                        workers.getOrDefault(
                                                                                b.framePos.asLong(),
                                                                                0)
                                                                / Math.max(
                                                                        1, b.workstations.size()))
                                        .thenComparingDouble(
                                                b -> b.center().distSqr(folk.blockPosition()))
                                        .thenComparingLong(b -> b.framePos.asLong()))
                        .toList();
        WorkState reason = WorkState.UNLOADED;
        for (Building candidate : candidates) {
            WorkState state = availability(village, folk, level, candidate);
            if (state == WorkState.IDLE) {
                if (type == BuildingType.GENERAL_STORE) {
                    village.shopOwners
                            .entrySet()
                            .removeIf(
                                    e ->
                                            e.getValue().equals(folk.getUUID())
                                                    && !e.getKey().equals(candidate.framePos));
                    village.shopOwners.put(candidate.framePos, folk.getUUID());
                }
                assignments.put(
                        folk.getUUID(), new Assignment(candidate.framePos.asLong(), false, false));
                return new Selection(candidate, state);
            }
            if (state == WorkState.SEARCH) return new Selection(null, state);
            if (state == WorkState.BLOCKED || reason == WorkState.UNLOADED) reason = state;
        }
        return new Selection(null, reason);
    }

    private WorkState availability(
            Village village, TownsfolkEntity folk, ServerLevel level, Building building) {
        if (!BuildingScanner.contentsLoaded(level, building)) return WorkState.UNLOADED;
        if (building.animalTypePending) return WorkState.BUSY;
        if (building.type == BuildingType.FARM) building.farmBeds(level);
        if (building.type == BuildingType.GENERAL_STORE
                        && village.shopOwners.containsKey(building.framePos)
                        && !folk.getUUID().equals(village.shopOwners.get(building.framePos))
                || building.type == BuildingType.MINE
                        && village.shaftHeldByOther(
                                building.framePos.asLong(), folk.getUUID(), level.getGameTime())) {
            return WorkState.BUSY;
        }
        ((com.eli.townsfolk.entity.ai.nav.RoadPathNavigation) folk.getNavigation())
                .clearSearchDeferred();
        if (accessible(village, folk, building)) return WorkState.IDLE;
        return NavigationTargets.deferred(folk) ? WorkState.SEARCH : WorkState.BLOCKED;
    }

    public boolean available(BlockPos pos, UUID id, long now) {
        Claim c = claims.get(pos.asLong());
        return c == null || c.until < now || c.owner.equals(id);
    }

    public boolean claim(BlockPos pos, UUID id, long now) {
        claims.entrySet().removeIf(e -> e.getValue().until < now);
        if (!available(pos, id, now)) return false;
        claims.put(pos.asLong(), new Claim(id, now + 200));
        return true;
    }

    public void release(UUID id) {
        helpers.remove(id);
        claims.values().removeIf(c -> c.owner.equals(id));
    }

    public ListTag save() {
        ListTag list = new ListTag();
        assignments.forEach(
                (id, a) -> {
                    CompoundTag t = new CompoundTag();
                    t.putUUID("id", id);
                    t.putLong("building", a.building);
                    t.putBoolean("pinned", a.pinned);
                    t.putBoolean("hired", a.hired);
                    list.add(t);
                });
        return list;
    }

    public void load(ListTag list) {
        assignments.clear();
        for (Tag raw : list) {
            CompoundTag t = (CompoundTag) raw;
            if (t.hasUUID("id"))
                assignments.put(
                        t.getUUID("id"),
                        new Assignment(
                                t.getLong("building"),
                                t.getBoolean("pinned"),
                                t.getBoolean("hired")));
        }
    }
}
