package com.eli.townsfolk.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Read-only chunk checks for simulation code. Queries never request chunk generation or tickets.
 */
public final class LoadedChunks {
    private LoadedChunks() {}

    /** Test the column, regardless of the candidate's height above or below the build limits. */
    public static boolean contains(LevelReader world, BlockPos position) {
        int x = SectionPos.blockToSectionCoord(position.getX());
        int z = SectionPos.blockToSectionCoord(position.getZ());
        if (world instanceof Level level) return level.getChunkSource().hasChunk(x, z);
        return world.getChunk(x, z, ChunkStatus.FULL, false) != null;
    }

    /** Test an inclusive horizontal rectangle that intersects the buildable height range. */
    public static boolean covers(Level level, BlockPos min, BlockPos max) {
        if (max.getY() < level.getMinBuildHeight() || min.getY() >= level.getMaxBuildHeight())
            return false;
        int x0 = SectionPos.blockToSectionCoord(min.getX());
        int z0 = SectionPos.blockToSectionCoord(min.getZ());
        int x1 = SectionPos.blockToSectionCoord(max.getX());
        int z1 = SectionPos.blockToSectionCoord(max.getZ());
        var chunks = level.getChunkSource();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (!chunks.hasChunk(x, z)) return false;
            }
        }
        return true;
    }
}
