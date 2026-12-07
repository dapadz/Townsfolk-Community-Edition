package com.eli.townsfolk.client;

import com.eli.townsfolk.village.VillageTerritory;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

/**
 * Outline the union, not the overlapping rings of each anchor. Rasterize only the camera
 * neighbourhood.
 */
final class VillageBoundary {
    private static final int RADIUS = 192;
    private static final int WIDTH = RADIUS * 2 + 1;
    private final BlockPos hall;
    private final List<BoundingBox> claims;
    private final List<AABB> edges = new ArrayList<>();
    private boolean ready;
    private int x0, z0, y;

    VillageBoundary(BlockPos hall, List<BoundingBox> claims) {
        this.hall = hall;
        this.claims = claims;
    }

    void draw(SurveyOverlay.Outline view) {
        var camera = view.camera();
        int x = Mth.floor(camera.x), z = Mth.floor(camera.z), height = Mth.floor(camera.y);
        if (!ready
                || y != height
                || Math.abs(x - x0 - RADIUS) > 32
                || Math.abs(z - z0 - RADIUS) > 32) {
            x0 = x - RADIUS;
            z0 = z - RADIUS;
            y = height;
            rebuild();
        }
        for (var edge : edges) view.box(edge, 0xff87d588);
    }

    private void rebuild() {
        ready = true;
        edges.clear();
        // One guard cell on each side prevents false boundaries where the sample ends.
        BitSet previous = null;
        for (int z = z0; z < z0 + WIDTH; z++) {
            var row = new BitSet(WIDTH);
            fill(row, z, new BoundingBox(hall), 96);
            for (var b : claims) fill(row, z, b, VillageTerritory.EXPANSION);
            for (int i = 1; i < WIDTH; i = row.get(i) ? row.nextClearBit(i) : row.nextSetBit(i)) {
                if (i < 0) break;
                if (row.get(i) != row.get(i - 1))
                    edges.add(new AABB(x0 + i, y - 2, z, x0 + i, y + 2, z + 1));
            }
            if (previous != null) {
                previous.xor(row);
                for (int i = previous.nextSetBit(0);
                        i >= 0;
                        i = previous.nextSetBit(previous.nextClearBit(i)))
                    edges.add(new AABB(x0 + i, y - 2, z, x0 + previous.nextClearBit(i), y + 2, z));
            }
            previous = row;
        }
    }

    private void fill(BitSet row, int z, BoundingBox b, int radius) {
        int dz = Math.max(0, Math.max(b.minZ() - z, z - b.maxZ()));
        if (dz > radius) return;
        int dx = (int) Math.sqrt(radius * radius - dz * dz);
        int start = Math.max(0, b.minX() - dx - x0), end = Math.min(WIDTH, b.maxX() + dx - x0 + 1);
        if (end > start) row.set(start, end);
    }
}
