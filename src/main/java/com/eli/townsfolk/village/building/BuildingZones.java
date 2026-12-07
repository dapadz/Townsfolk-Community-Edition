package com.eli.townsfolk.village.building;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.family.BedUse;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

/** Persistent player selections and point ownership in nested rooms. */
public final class BuildingZones {
    public static final int MAX_AREAS = 16;
    public static final int MAX_ENTRANCES = 12;
    private static final long MAX_MARKED_VOLUME = 200_000;

    public enum Failure {
        TOO_LARGE,
        UNLOADED,
        OVERLAP,
        BAD_ENTRANCE,
        GONE,
        HALL,
        OCCUPIED
    }

    public record Result(@Nullable Building building, @Nullable Failure failure) {}

    private BuildingZones() {}

    public static @Nullable Component editRestriction(
            Village village, Player player, BlockPos position) {
        if (!village.mayGovern(player) && !player.hasPermissions(2)) {
            if (!village.isOwned()) return Text.t("village.upgrade.ui.zone_claim_first");
            return village.ownerName.isBlank()
                    ? Text.t("village.upgrade.ui.zone_edit_rights")
                    : Text.t("village.upgrade.ui.zone_owned_by", village.ownerName);
        }
        return village.territory.distanceSquared(position, village.townHallFrame) > 64 * 64
                ? Text.t("village.upgrade.ui.zone_nearby")
                : null;
    }

    public static boolean removeByPlayer(ServerPlayer player, Village village, long id) {
        Component restriction = editRestriction(village, player, player.blockPosition());
        if (restriction != null) {
            player.displayClientMessage(restriction, true);
            return false;
        }
        return remove(player.serverLevel(), village, village.buildings.get(id));
    }

    public static Result register(
            ServerLevel level,
            Village village,
            BuildingType type,
            @Nullable Long edit,
            List<BoundingBox> areas,
            List<Building.Entrance> entrances) {
        Failure failure = check(level, village, type, edit, areas, entrances);
        if (failure != null) return new Result(null, failure);
        Building previous = previous(village, type, edit, entrances);
        Building building = draft(village, type, previous, areas, entrances);
        BlockPos frame = building.framePos;
        BoundingBox bounds = building.bounds;
        if (previous != null && previous.type.isVenue() && previous.type != type)
            previous.tavern.close(level, village, previous);
        village.buildings.put(frame.asLong(), building);
        if (previous != null && previous.type != type)
            village.hiring.removeBuilding(frame.asLong());
        village.removedZones.remove(frame.asLong());
        refreshOwnership(village);
        // The modified rooms and their parents must agree on point ownership immediately.
        BoundingBox oldBounds = previous == null ? null : previous.bounds;
        village.buildings.values().stream()
                .filter(
                        other ->
                                surveyIntersects(other, bounds)
                                        || oldBounds != null && surveyIntersects(other, oldBounds))
                .forEach(other -> BuildingScanner.refreshFully(level, other));
        village.territory.accept(building);
        village.invalidateCaches();
        VillageSavedData.get(level).setDirty();
        return new Result(building, null);
    }

    public static @Nullable Failure check(
            ServerLevel level,
            Village village,
            BuildingType type,
            @Nullable Long edit,
            List<BoundingBox> areas,
            List<Building.Entrance> entrances) {
        if (areas.isEmpty()
                || areas.size() > MAX_AREAS
                || areas.stream().anyMatch(area -> area.getXSpan() > 256 || area.getZSpan() > 256)
                || volume(areas) > MAX_MARKED_VOLUME) {
            return Failure.TOO_LARGE;
        }
        Building previous = previous(village, type, edit, entrances);
        if (edit != null && previous == null) return Failure.GONE;
        if (previous != null
                && type == BuildingType.APARTMENT_BLOCK
                && Village.isFamilyHome(previous.type)
                && !village.householdOf(previous).isEmpty()) return Failure.OCCUPIED;
        if (type == BuildingType.TOWN_HALL
                        && (previous == null || !previous.framePos.equals(village.townHallFrame))
                || previous != null
                        && previous.type == BuildingType.TOWN_HALL
                        && type != BuildingType.TOWN_HALL) {
            return Failure.HALL;
        }

        for (BoundingBox area : areas) {
            if (area.minY() < level.getMinBuildHeight()
                    || area.maxY() >= level.getMaxBuildHeight()
                    || !BuildingScanner.contentsLoaded(level, area)) return Failure.UNLOADED;
        }
        for (Building other : village.buildings.values()) {
            if (type == BuildingType.APARTMENT_BLOCK
                    && other != previous
                    && other.type == type
                    && overlaps(areas, other.areas())) return Failure.OVERLAP;
            if (other != previous
                    && other.manual()
                    && overlaps(areas, other.areas())
                    && !strictlyInside(areas, other.areas())
                    && !strictlyInside(other.areas(), areas)) {
                return Failure.OVERLAP;
            }
        }

        List<Building.Entrance> access = entrances.stream().distinct().toList();
        if (access.size() > MAX_ENTRANCES
                || access.stream()
                        .anyMatch(
                                entry ->
                                        areas.stream()
                                                        .noneMatch(
                                                                area ->
                                                                        area.isInside(
                                                                                type.enclosed
                                                                                        ? entry
                                                                                                .inside()
                                                                                        : entry
                                                                                                .pos()))
                                                || !LoadedChunks.contains(level, entry.pos())))
            return Failure.BAD_ENTRANCE;
        if (type.enclosed && access.isEmpty()) return Failure.BAD_ENTRANCE;
        return previous == null && availableAnchor(village, areas) == null ? Failure.OVERLAP : null;
    }

    private static @Nullable Building previous(
            Village village,
            BuildingType type,
            @Nullable Long edit,
            List<Building.Entrance> entrances) {
        return edit == null
                ? village.buildingsOf(type).stream()
                        .filter(
                                building ->
                                        !building.manual()
                                                && entrances.stream()
                                                        .anyMatch(
                                                                entrance ->
                                                                        entrance.pos()
                                                                                .equals(
                                                                                        building.doorPos)))
                        .findFirst()
                        .orElse(null)
                : village.buildings.get(edit);
    }

    private static Building draft(
            Village village,
            BuildingType type,
            @Nullable Building previous,
            List<BoundingBox> areas,
            List<Building.Entrance> entrances) {
        BoundingBox bounds = envelope(areas);
        BlockPos frame = previous == null ? availableAnchor(village, areas) : previous.framePos;
        var access = entrances.stream().distinct().toList();
        var first =
                access.isEmpty()
                        ? new Building.Entrance(bounds.getCenter(), Direction.NORTH)
                        : access.getFirst();
        Building building =
                new Building(type, frame, first.pos(), first.facing(), bounds, type.enclosed);
        if (previous != null) {
            building.rename(previous.customName());
            building.copySettings(previous);
        }
        building.mark(areas, access);
        if (previous != null && previous.type == BuildingType.FARM && type == BuildingType.FARM)
            building.agriculture.remap(previous.areas(), areas);
        if (previous != null && previous.manual()) {
            building.setSurveyLabels(previous.surveyLabels(false), previous.surveyLabels(true));
        }
        return building;
    }

    public static Building inspect(
            ServerLevel level,
            Village village,
            BuildingType type,
            @Nullable Long edit,
            List<BoundingBox> areas,
            List<Building.Entrance> entrances) {
        Building previous = previous(village, type, edit, entrances);
        Building sample = draft(village, type, previous, areas, entrances);
        var nested = new ArrayList<BoundingBox>();
        for (Building other : village.buildings.values()) {
            if (other != previous
                    && other.manual()
                    && sample.bounds.intersects(other.bounds)
                    && strictlyInside(other.areas(), areas)) nested.addAll(other.areas());
            if (other != previous && other.manual()) excludeGroundBelow(sample, other, nested);
        }
        sample.excludePointsIn(nested);
        BuildingScanner.refreshFully(level, sample);
        return sample;
    }

    public static @Nullable BlockPos problemPosition(
            ServerLevel level,
            Village village,
            BuildingType type,
            @Nullable Long edit,
            List<BoundingBox> areas,
            List<Building.Entrance> entrances,
            Failure failure) {
        if (failure == Failure.UNLOADED) {
            for (var area : areas) {
                for (int x = area.minX() >> 4; x <= area.maxX() >> 4; x++) {
                    for (int z = area.minZ() >> 4; z <= area.maxZ() >> 4; z++) {
                        if (!level.hasChunk(x, z))
                            return new BlockPos(
                                    Math.max(x << 4, area.minX()),
                                    area.minY(),
                                    Math.max(z << 4, area.minZ()));
                    }
                }
            }
        } else if (failure == Failure.BAD_ENTRANCE) {
            for (var entry : entrances) {
                if (!LoadedChunks.contains(level, entry.pos())
                        || areas.stream()
                                .noneMatch(
                                        area ->
                                                area.isInside(
                                                        type.enclosed
                                                                ? entry.inside()
                                                                : entry.pos()))) {
                    return entry.pos();
                }
            }
        } else if (failure == Failure.OVERLAP) {
            Building previous = previous(village, type, edit, entrances);
            for (Building other : village.buildings.values()) {
                if (other == previous
                        || !other.manual()
                        || !overlaps(areas, other.areas())
                        || strictlyInside(areas, other.areas())
                        || strictlyInside(other.areas(), areas)) continue;
                for (var area : areas)
                    for (var conflict : other.areas()) {
                        if (area.intersects(conflict))
                            return new BlockPos(
                                    Math.max(area.minX(), conflict.minX()),
                                    Math.max(area.minY(), conflict.minY()),
                                    Math.max(area.minZ(), conflict.minZ()));
                    }
            }
        }
        return null;
    }

    public static boolean remove(ServerLevel level, Village village, @Nullable Building building) {
        if (building == null
                || building.type == BuildingType.TOWN_HALL
                || village.buildings.get(building.framePos.asLong()) != building) return false;
        for (var resident : village.householdOf(building)) {
            if (level.getEntity(resident) instanceof TownsfolkEntity folk) {
                BlockPos bed = village.bedOf(resident);
                if (bed != null && folk.getSleepingPos().filter(bed::equals).isPresent())
                    folk.stopSleeping();
                folk.setHomeBed(null);
            }
            village.releaseBed(resident);
        }
        var ownedBeds =
                building.beds.stream().filter(bed -> BedUse.owns(village, building, bed)).toList();
        if (building.type.isVenue()) building.tavern.close(level, village, building);
        if (building.type.hasLodging()) village.rentals.close(building);
        village.buildings.remove(building.framePos.asLong());
        village.removedZones.add(building.framePos.asLong());
        village.farms.removeBuilding(building.framePos.asLong());
        village.hiring.removeBuilding(building.framePos.asLong());
        village.shopOwners.remove(building.framePos);
        for (BlockPos bed : ownedBeds) {
            releaseSleeper(level, village.guestBeds.remove(bed), bed);
            releaseSleeper(level, village.medicalBeds.remove(bed), bed);
            releaseSleeper(level, village.cellOwners.remove(bed), bed);
            village.guestBedUntil.remove(bed);
            village.medicalTravelUntil.remove(bed);
        }
        refreshOwnership(village);
        village.buildings.values().stream()
                .filter(other -> surveyIntersects(other, building.bounds))
                .forEach(other -> BuildingScanner.refreshFully(level, other));
        village.invalidateCaches();
        VillageSavedData.get(level).setDirty();
        return true;
    }

    private static void releaseSleeper(ServerLevel level, @Nullable UUID id, BlockPos bed) {
        if (id != null
                && level.getEntity(id) instanceof TownsfolkEntity folk
                && folk.getSleepingPos().filter(bed::equals).isPresent()) folk.stopSleeping();
    }

    public static void refreshOwnership(Village village) {
        List<Building> marked =
                village.buildings.values().stream().filter(Building::manual).toList();
        for (Building building : village.buildings.values()) {
            building.complex =
                    marked.stream()
                            .filter(
                                    shell ->
                                            shell.type == BuildingType.APARTMENT_BLOCK
                                                    && shell != building
                                                    && building.manual()
                                                    && shell.bounds.intersects(building.bounds)
                                                    && strictlyInside(
                                                            building.areas(), shell.areas()))
                            .min(Comparator.comparingLong(shell -> volume(shell.areas())))
                            .orElse(null);
            List<BoundingBox> excluded = new ArrayList<>();
            for (Building other : marked) {
                if (other != building
                        && building.bounds.intersects(other.bounds)
                        && (!building.manual()
                                || strictlyInside(other.areas(), building.areas()))) {
                    excluded.addAll(other.areas());
                }
                if (other != building) excludeGroundBelow(building, other, excluded);
            }
            building.excludePointsIn(excluded);
        }
        village.apartments = marked.stream().filter(Building::isApartment).toList();
        // Keep existing numbers across edits, including when a new flat is inserted downstairs.
        var numbers = new java.util.HashMap<Building, java.util.Set<Integer>>();
        for (var unit : village.apartments) {
            var used = numbers.computeIfAbsent(unit.complex, k -> new java.util.HashSet<>());
            if (unit.flatNumber > 0 && !used.add(unit.flatNumber)) unit.flatNumber = 0;
        }
        for (var unit :
                village.apartments.stream()
                        .filter(b -> b.flatNumber == 0)
                        .sorted(
                                Comparator.comparing((Building b) -> b.doorPos)
                                        .thenComparing(b -> b.framePos))
                        .toList()) {
            var used = numbers.get(unit.complex);
            int next = 1;
            while (!used.add(next)) next++;
            unit.flatNumber = next;
        }
        village.layoutRevision++;
    }

    private static boolean surveyIntersects(Building building, BoundingBox changed) {
        return building.bounds.intersects(changed)
                || building.type == BuildingType.FARM
                        && building.bounds.inflatedBy(0, 1, 0).intersects(changed);
    }

    /** A crop at the very bottom of a marked field cannot annex a different zone's ground. */
    private static void excludeGroundBelow(
            Building farm, Building other, List<BoundingBox> excluded) {
        if (farm.type != BuildingType.FARM
                || !farm.manual()
                || !surveyIntersects(farm, other.bounds)) return;
        for (BoundingBox area : other.areas()) {
            if (farm.areas().stream()
                            .anyMatch(
                                    field ->
                                            area.maxY() + 1 == field.minY()
                                                    && area.intersects(
                                                            field.minX(),
                                                            field.minZ(),
                                                            field.maxX(),
                                                            field.maxZ()))
                    && farm.areas().stream().noneMatch(area::intersects)
                    && !excluded.contains(area)) {
                excluded.add(area);
            }
        }
    }

    public static @Nullable Building mostSpecific(List<Building> buildings, BlockPos pos) {
        return buildings.stream()
                .filter(b -> b.contains(pos))
                .min(
                        Comparator.comparing((Building b) -> !b.manual())
                                .thenComparing(b -> !b.ownsPointsAt(pos))
                                .thenComparingLong(b -> volume(b.areas()))
                                .thenComparingLong(b -> b.framePos.asLong()))
                .orElse(null);
    }

    public static boolean strictlyInside(List<BoundingBox> child, List<BoundingBox> parent) {
        // The survey review page is available before picking the first pair of corners.
        return !parent.isEmpty()
                && !child.isEmpty()
                && encloses(parent, child)
                && !encloses(child, parent);
    }

    private static boolean encloses(List<BoundingBox> outer, List<BoundingBox> inner) {
        BoundingBox bounds = envelope(outer);
        for (BoundingBox area : inner) {
            if (!contains(bounds, area)) return false;
            if (outer.stream().anyMatch(box -> contains(box, area))) continue;
            for (BlockPos pos :
                    BlockPos.betweenClosed(
                            new BlockPos(area.minX(), area.minY(), area.minZ()),
                            new BlockPos(area.maxX(), area.maxY(), area.maxZ()))) {
                if (outer.stream().noneMatch(box -> box.isInside(pos))) return false;
            }
        }
        return true;
    }

    private static boolean contains(BoundingBox outer, BoundingBox inner) {
        return outer.minX() <= inner.minX()
                && outer.minY() <= inner.minY()
                && outer.minZ() <= inner.minZ()
                && outer.maxX() >= inner.maxX()
                && outer.maxY() >= inner.maxY()
                && outer.maxZ() >= inner.maxZ();
    }

    private static boolean overlaps(List<BoundingBox> a, List<BoundingBox> b) {
        return a.stream().anyMatch(first -> b.stream().anyMatch(first::intersects));
    }

    private static @Nullable BlockPos availableAnchor(Village village, List<BoundingBox> areas) {
        for (BoundingBox area : areas) {
            for (BlockPos pos :
                    BlockPos.betweenClosed(
                            new BlockPos(area.minX(), area.minY(), area.minZ()),
                            new BlockPos(area.maxX(), area.maxY(), area.maxZ()))) {
                if (!village.buildings.containsKey(pos.asLong())) return pos.immutable();
            }
        }
        return null;
    }

    public static long volume(List<BoundingBox> areas) {
        return areas.stream()
                .mapToLong(area -> (long) area.getXSpan() * area.getYSpan() * area.getZSpan())
                .sum();
    }

    static BoundingBox envelope(List<BoundingBox> areas) {
        return BoundingBox.encapsulatingBoxes(areas).orElseThrow();
    }

    public static ListTag saveAreas(List<BoundingBox> areas) {
        ListTag tag = new ListTag();
        for (BoundingBox area : areas)
            tag.add(
                    new IntArrayTag(
                            new int[] {
                                area.minX(),
                                area.minY(),
                                area.minZ(),
                                area.maxX(),
                                area.maxY(),
                                area.maxZ()
                            }));
        return tag;
    }

    public static List<BoundingBox> loadAreas(ListTag tag) {
        List<BoundingBox> areas = new ArrayList<>();
        for (Tag entry : tag) {
            if (entry instanceof IntArrayTag coordinates && coordinates.size() == 6) {
                int[] a = coordinates.getAsIntArray();
                areas.add(
                        BoundingBox.fromCorners(
                                new BlockPos(a[0], a[1], a[2]), new BlockPos(a[3], a[4], a[5])));
            }
        }
        return areas;
    }

    public static ListTag saveEntrances(List<Building.Entrance> entrances) {
        ListTag tag = new ListTag();
        for (var entrance : entrances) {
            CompoundTag entry = new CompoundTag();
            entry.putLong("pos", entrance.pos().asLong());
            entry.putInt("facing", entrance.facing().get3DDataValue());
            tag.add(entry);
        }
        return tag;
    }

    public static List<Building.Entrance> loadEntrances(ListTag tag) {
        List<Building.Entrance> entries = new ArrayList<>();
        for (Tag raw : tag)
            if (raw instanceof CompoundTag entry) {
                Direction direction = Direction.from3DDataValue(entry.getInt("facing"));
                if (direction.getAxis().isHorizontal())
                    entries.add(
                            new Building.Entrance(BlockPos.of(entry.getLong("pos")), direction));
            }
        return entries;
    }
}
