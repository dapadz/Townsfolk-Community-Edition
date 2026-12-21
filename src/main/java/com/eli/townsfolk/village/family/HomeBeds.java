package com.eli.townsfolk.village.family;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.LinkedHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;

/**
 * Checks actual bed availability against ownership and the building's permitted use before a
 * resident moves.
 */
public final class HomeBeds {
    public static final double REACH = 2.2;

    private HomeBeds() {}

    /** A chunk boundary can leave one half of a valid bed temporarily unavailable. */
    public static boolean removed(Level level, BlockPos bed) {
        if (!LoadedChunks.contains(level, bed)) return false;
        var head = level.getBlockState(bed);
        if (!(head.getBlock() instanceof BedBlock) || head.getValue(BedBlock.PART) != BedPart.HEAD)
            return true;
        return LoadedChunks.contains(
                        level, bed.relative(head.getValue(BedBlock.FACING).getOpposite()))
                && !isPresent(level, bed);
    }

    public static boolean loaded(Level level, BlockPos bed) {
        if (!LoadedChunks.contains(level, bed)) return false;
        var state = level.getBlockState(bed);
        return !(state.getBlock() instanceof BedBlock)
                || LoadedChunks.contains(
                        level, bed.relative(state.getValue(BedBlock.FACING).getOpposite()));
    }

    public static boolean isPresent(Level level, BlockPos bed) {
        if (!LoadedChunks.contains(level, bed)) {
            return false;
        }
        var head = level.getBlockState(bed);
        if (!(head.getBlock() instanceof BedBlock)
                || head.getValue(BedBlock.PART) != BedPart.HEAD) {
            return false;
        }
        var direction = head.getValue(BedBlock.FACING);
        BlockPos foot = bed.relative(direction.getOpposite());
        if (!LoadedChunks.contains(level, foot)) {
            return false;
        }
        var other = level.getBlockState(foot);
        return other.is(head.getBlock())
                && other.getValue(BedBlock.PART) == BedPart.FOOT
                && other.getValue(BedBlock.FACING) == direction;
    }

    public static boolean canAssign(TownsfolkEntity resident, Building home, BlockPos bed) {
        Level level = resident.level();
        return home.contains(bed)
                && isPresent(level, bed)
                && !level.getBlockState(bed).getValue(BedBlock.OCCUPIED)
                && (NavigationTargets.atInteraction(resident, bed, home, REACH)
                        || NavigationTargets.interactionPath(resident, bed, home, REACH) != null);
    }

    /** A settled household only needs a safe approach at home regardless of current work shifts. */
    static boolean usableCradle(TownsfolkEntity parent, Building home, BlockPos bed) {
        Level level = parent.level();
        if (!home.ownsPointsAt(bed)
                || !isPresent(level, bed)
                || level.getBlockState(bed).getValue(BedBlock.OCCUPIED)) return false;
        var approaches = new LinkedHashSet<BlockPos>();
        var edges = new LinkedHashSet<BlockPos>();
        NavigationTargets.approaches(
                parent, bed, home, REACH, home::ownsPointsAt, approaches, edges);
        return !approaches.isEmpty() || !edges.isEmpty();
    }

    /** A stale occupied flag can survive an interrupted save. Never displace a living sleeper. */
    public static boolean occupiedByAnother(
            ServerLevel level, TownsfolkEntity resident, BlockPos bed) {
        var head = level.getBlockState(bed);
        BlockPos foot = bed.relative(head.getValue(BedBlock.FACING).getOpposite());
        if (head.getValue(BedBlock.OCCUPIED)
                && (!level.areEntitiesLoaded(ChunkPos.asLong(bed))
                        || !level.areEntitiesLoaded(ChunkPos.asLong(foot)))) {
            return true;
        }
        return !level.getEntitiesOfClass(
                        LivingEntity.class,
                        new AABB(bed).minmax(new AABB(foot)).inflate(0.5),
                        entity ->
                                entity != resident
                                        && entity.isAlive()
                                        && entity.getSleepingPos()
                                                .filter(pos -> pos.equals(bed) || pos.equals(foot))
                                                .isPresent())
                .isEmpty();
    }
}
