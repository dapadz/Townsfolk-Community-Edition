package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.world.LoadedChunks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.StairBlock;
import org.jspecify.annotations.Nullable;

/** Choose a place to talk on the right floor without standing in an entrance. */
public final class VillageMeetingPlace {
    private VillageMeetingPlace() {}

    public static boolean inPassage(TownsfolkEntity guest) {
        return guest.level() instanceof ServerLevel level && passage(level, guest.blockPosition());
    }

    /** Spontaneous chats need more room than a reserved seat in a dining room. */
    public static boolean busyApproach(TownsfolkEntity person) {
        if (!(person.level() instanceof ServerLevel level)) return false;
        BlockPos at = person.blockPosition();
        if (passage(level, at)) return true;
        for (BlockPos p : BlockPos.withinManhattan(at, 3, 0, 3)) {
            if (at.distSqr(p) > 10 || !LoadedChunks.contains(level, p)) continue;
            if (doorway(level, p)
                    || level.getBlockState(p).getBlock() instanceof StairBlock
                    || level.getBlockState(p.below()).getBlock() instanceof StairBlock) return true;
        }
        return false;
    }

    private static boolean passage(ServerLevel level, BlockPos p) {
        if (level.getBlockState(p).getBlock() instanceof StairBlock
                || level.getBlockState(p.below()).getBlock() instanceof StairBlock
                || doorway(level, p)) return true;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos neighbor = p.relative(side);
            if (LoadedChunks.contains(level, neighbor) && doorway(level, neighbor)) return true;
        }
        return false;
    }

    private static boolean doorway(ServerLevel level, BlockPos p) {
        var block = level.getBlockState(p).getBlock();
        return block instanceof DoorBlock || block instanceof FenceGateBlock;
    }

    public static BlockPos atHome(ServerLevel level, Building home, @Nullable BlockPos bed) {
        BlockPos at = bed == null ? home.insidePos() : bed;
        BlockPos free = nearby(level, at, home);
        return free != null ? free : at;
    }

    static @Nullable BlockPos nearby(ServerLevel level, BlockPos at, @Nullable Building room) {
        for (BlockPos p : BlockPos.withinManhattan(at, 4, room == null ? 2 : 1, 4)) {
            if (room != null && !room.ownsPointsAt(p)
                    || !LoadedChunks.contains(level, p)
                    || !Building.standable(level, p)
                    || passage(level, p)
                    || !level.getFluidState(p).isEmpty()) continue;
            return p.immutable();
        }
        return null;
    }

    /** The couple, guests and ceremony must use the same church and floor. */
    public static @Nullable Building weddingChurch(Village village) {
        return village.nearest(BuildingType.CHURCH, village.center());
    }

    public static boolean atAltar(@Nullable Building church, BlockPos place, BlockPos here) {
        return here.closerThan(place, 6)
                && (church == null
                        || church.ownsPointsAt(here) && Math.abs(here.getY() - place.getY()) <= 1);
    }

    public static boolean togetherAtAltar(TownsfolkEntity a, TownsfolkEntity b) {
        return a != b
                && a.distanceToSqr(b) <= 49
                && Math.abs(a.getY() - b.getY()) <= 1.5
                && a.hasLineOfSight(b);
    }

    public static boolean atWedding(
            ServerLevel level, Village village, TownsfolkEntity a, TownsfolkEntity b) {
        if (a.isSleeping()
                || b.isSleeping()
                || a.isIll()
                || b.isIll()
                || a.isJailed()
                || b.isJailed()
                || a.isUnderArrest()
                || b.isUnderArrest()
                || !togetherAtAltar(a, b)) return false;
        Building church = weddingChurch(village);
        BlockPos place =
                church != null
                        ? church.frontPos(level)
                        : village.gatheringPoint(level, Calendar.Gathering.CHURCH);
        return place != null
                && atAltar(church, place, a.blockPosition())
                && atAltar(church, place, b.blockPosition());
    }
}
