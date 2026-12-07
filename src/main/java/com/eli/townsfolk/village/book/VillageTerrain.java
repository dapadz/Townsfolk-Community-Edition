package com.eli.townsfolk.village.book;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

/**
 * 32-block tiles. A close-up patrol map resolves individual blocks. Never requests a chunk load.
 */
public final class VillageTerrain {
    private record Tile(int x, int z, boolean detailed) {}

    private record Sample(long at, int[] colours) {}

    private static final Map<ServerLevel, Map<Tile, Sample>> CACHE = new WeakHashMap<>();

    public static int[] sample(ServerLevel level, int x, int z) {
        return sample(level, x, z, false);
    }

    public static int[] sample(ServerLevel level, int x, int z, boolean detailed) {
        var cache = CACHE.computeIfAbsent(level, k -> new LinkedHashMap<>());
        Tile tile = new Tile(x, z, detailed);
        Sample old = cache.get(tile);
        long now = level.getGameTime();
        if (old != null && now - old.at < 200) return old.colours;
        int[] colours = old == null ? new int[detailed ? 1024 : 256] : old.colours.clone();
        sampleLoaded(level, x, z, colours);
        if (cache.size() >= 1024 && !cache.containsKey(tile))
            cache.remove(cache.keySet().iterator().next());
        cache.put(tile, new Sample(now, colours));
        return colours;
    }

    public static void sampleLoaded(Level level, int x, int z, int[] colours) {
        // The server does not send MOTION_BLOCKING_NO_LEAVES to clients. On the client
        // that heightmap only has entries for columns changed since the chunk arrived.
        var surface =
                level.isClientSide
                        ? Heightmap.Types.MOTION_BLOCKING
                        : Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
        var p = new BlockPos.MutableBlockPos();
        int side = colours.length == 1024 ? 32 : 16, step = 32 / side;
        for (int i = 0; i < side * side; i++) {
            int wx = x * 32 + (i % side) * step, wz = z * 32 + (i / side) * step;
            if (!level.hasChunk(wx >> 4, wz >> 4)) continue;
            int y = level.getHeight(surface, wx, wz) - 1;
            // Look through colourless blocks (e.g. glass roofs) as vanilla maps do.
            MapColor colour = MapColor.NONE;
            for (int h = y; h >= level.getMinBuildHeight() && colour == MapColor.NONE; h--) {
                p.set(wx, h, wz);
                colour = level.getBlockState(p).getMapColor(level, p);
            }
            if (colour == MapColor.NONE) {
                colours[i] = 0;
                continue;
            }
            int rgb = colour.col;
            int north =
                    level.hasChunk(wx >> 4, (wz - step) >> 4)
                            ? level.getHeight(surface, wx, wz - step) - 1
                            : y;
            double shade = Math.max(.55, Math.min(1.25, .92 + (y - north) * .07));
            int r = (int) Math.min(255, ((rgb >> 16) & 255) * shade),
                    g = (int) Math.min(255, ((rgb >> 8) & 255) * shade),
                    b = (int) Math.min(255, (rgb & 255) * shade);
            colours[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
    }
}
