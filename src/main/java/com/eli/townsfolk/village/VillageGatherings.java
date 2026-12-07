package com.eli.townsfolk.village;

import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager.Occupancy;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

/** Selects the assembly point for each event and finds loaded bells near the town centre. */
final class VillageGatherings {
    private final Village village;

    VillageGatherings(Village village) {
        this.village = village;
    }

    private BlockPos bellCache;
    private long bellMissAt = -4611686018427387904L;

    void invalidate() {
        bellCache = null;
    }

    @Nullable BlockPos square(ServerLevel level) {
        return gatheringPoint(level, Calendar.Gathering.BELL);
    }

    @Nullable BlockPos gatheringPoint(ServerLevel level, Calendar.Gathering gathering) {
        if (gathering == Calendar.Gathering.BELL) {
            var squares = new ArrayList<>(village.buildingsOf(BuildingType.TOWN_SQUARE));
            squares.sort(java.util.Comparator.comparing(b -> b.stallSpots.isEmpty()));
            for (Building square : squares) {
                if (!BuildingScanner.contentsLoaded(level, square)) continue;
                for (BlockPos p : BlockPos.withinManhattan(square.center(), 6, 5, 6)) {
                    if (square.containsStall(p) && Building.standable(level, p))
                        return p.immutable();
                }
            }
        }
        if (gathering == Calendar.Gathering.CHURCH) {
            Building church = village.nearest(BuildingType.CHURCH, village.center());
            if (church != null) {
                return church.insidePos();
            }
        }

        if (gathering == Calendar.Gathering.GRAVEYARD) {
            Building graveyard = village.nearest(BuildingType.GRAVEYARD, village.center());
            if (graveyard != null) {
                return graveyard.center();
            }

            Building church = village.nearest(BuildingType.CHURCH, village.center());
            if (church != null) {
                return church.outsidePos();
            }
        }

        BlockPos pos = this.bellPos(level);
        if (pos != null) {
            return pos;
        }

        Building fallbackChurch = village.nearest(BuildingType.CHURCH, village.center());
        if (fallbackChurch != null) {
            return fallbackChurch.outsidePos();
        }

        Building building = village.townHall();
        return building != null ? building.outsidePos() : village.center();
    }

    /** Recheck a cached bell on each use and throttle repeated unsuccessful world scans. */
    @Nullable BlockPos bellPos(ServerLevel level) {
        if (this.bellCache != null
                && level.isLoaded(this.bellCache)
                && level.getBlockState(this.bellCache).getBlock() instanceof BellBlock) {
            return this.bellCache;
        }

        this.bellCache = null;
        long now = level.getGameTime();
        if (now - bellMissAt < 6000L && now >= bellMissAt) {
            return null;
        }

        var findClosest =
                level.getPoiManager()
                        .findClosest(
                                holder -> holder.is(PoiTypes.MEETING),
                                pos ->
                                        pos.distSqr(village.center()) <= 9216.0
                                                && level.isLoaded(pos)
                                                && level.getBlockState(pos).getBlock()
                                                        instanceof BellBlock,
                                village.center(),
                                96,
                                Occupancy.ANY);
        if (findClosest.isPresent()) {
            this.bellCache = findClosest.get().immutable();
            return this.bellCache;
        }

        for (Building building : village.buildings.values()) {
            if (building.type.enclosed || building.type == BuildingType.GUARD_POST) {
                BoundingBox bounds = building.bounds;
                if (bounds != null) {
                    for (BlockPos position :
                            BlockPos.betweenClosed(
                                    new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ()),
                                    new BlockPos(bounds.maxX(), bounds.maxY(), bounds.maxZ()))) {
                        if (level.isLoaded(position)
                                && level.getBlockState(position).getBlock() instanceof BellBlock) {
                            this.bellCache = position.immutable();
                            return this.bellCache;
                        }
                    }
                }
            }
        }

        BlockPos anchor =
                village.townHall() != null ? village.townHall().center() : village.center();

        for (int dx = -16; dx <= 16; dx++) {
            for (int dz = -16; dz <= 16; dz++) {
                for (int dy = 6; dy >= -6; dy--) {
                    BlockPos candidate =
                            new BlockPos(
                                    anchor.getX() + dx, anchor.getY() + dy, anchor.getZ() + dz);
                    if (level.isLoaded(candidate)
                            && level.getBlockState(candidate).getBlock() instanceof BellBlock) {
                        this.bellCache = candidate.immutable();
                        return this.bellCache;
                    }
                }
            }
        }

        bellMissAt = now;
        return null;
    }
}
