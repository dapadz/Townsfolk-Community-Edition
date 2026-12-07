package com.eli.townsfolk.village;

import com.eli.townsfolk.village.building.Building;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

/** Persisted local claims. Demolition never silently removes an annexed district. */
public final class VillageTerritory {
    public static final int EXPANSION = 64;
    private final Map<Long, BoundingBox> anchors = new LinkedHashMap<>();
    private List<ChunkPos> chunks = List.of();
    private int cursor;
    private boolean dirty = true;

    public Collection<BoundingBox> anchors() {
        return Collections.unmodifiableCollection(anchors.values());
    }

    public void accept(Building building) {
        BoundingBox b = building.bounds;
        BoundingBox retained = anchors.get(building.framePos.asLong());
        if (retained != null)
            b =
                    new BoundingBox(
                            Math.min(b.minX(), retained.minX()),
                            Math.min(b.minY(), retained.minY()),
                            Math.min(b.minZ(), retained.minZ()),
                            Math.max(b.maxX(), retained.maxX()),
                            Math.max(b.maxY(), retained.maxY()),
                            Math.max(b.maxZ(), retained.maxZ()));
        BoundingBox previous =
                anchors.put(
                        building.framePos.asLong(),
                        new BoundingBox(
                                b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()));
        if (!b.equals(previous)) dirty = true;
    }

    public void rebuild(Collection<Building> buildings) {
        anchors.clear();
        buildings.forEach(this::accept);
        dirty = true;
    }

    public static double distanceSquared(BoundingBox a, BoundingBox b) {
        double x =
                Math.max(0, Math.max((double) a.minX() - b.maxX(), (double) b.minX() - a.maxX()));
        double z =
                Math.max(0, Math.max((double) a.minZ() - b.maxZ(), (double) b.minZ() - a.maxZ()));
        return x * x + z * z;
    }

    public double distanceSquared(BlockPos p, BlockPos hall) {
        double starter =
                Math.max(
                        0,
                        Math.hypot((double) p.getX() - hall.getX(), (double) p.getZ() - hall.getZ())
                                - 96);
        double best = starter * starter;
        BoundingBox point = new BoundingBox(p);
        for (BoundingBox b : anchors.values()) {
            double d = Math.max(0, Math.sqrt(distanceSquared(point, b)) - EXPANSION);
            best = Math.min(best, d * d);
        }
        return best;
    }

    public double attachmentDistance(Building building, BlockPos hall) {
        double best = Double.POSITIVE_INFINITY;
        for (BoundingBox b : anchors.values())
            best = Math.min(best, distanceSquared(building.bounds, b));
        if (distanceSquared(building.framePos, hall) == 0)
            return Math.min(best, EXPANSION * EXPANSION);
        return best;
    }

    public boolean contains(BlockPos p, BlockPos hall) {
        return distanceSquared(p, hall) == 0;
    }

    public List<AABB> areas(BlockPos hall, int minY, int maxY) {
        List<AABB> result = new ArrayList<>();
        result.add(
                new AABB(
                        hall.getX() - 96,
                        minY,
                        hall.getZ() - 96,
                        hall.getX() + 97,
                        maxY,
                        hall.getZ() + 97));
        for (BoundingBox b : anchors.values())
            result.add(
                    new AABB(
                            b.minX() - EXPANSION,
                            minY,
                            b.minZ() - EXPANSION,
                            b.maxX() + EXPANSION + 1,
                            maxY,
                            b.maxZ() + EXPANSION + 1));
        return result;
    }

    /** Bounded round-robin discovery; no chunk is loaded by this queue. */
    public List<ChunkPos> nextChunks(BlockPos hall, int budget) {
        if (dirty) {
            Set<Long> unique = new LinkedHashSet<>();
            for (AABB a : areas(hall, 0, 1)) {
                // Halo permits an emblem on the far wall of a qualifying building.
                for (int x = ((int) a.minX - 32) >> 4; x <= ((int) a.maxX + 32) >> 4; x++)
                    for (int z = ((int) a.minZ - 32) >> 4; z <= ((int) a.maxZ + 32) >> 4; z++)
                        unique.add(ChunkPos.asLong(x, z));
            }
            chunks = unique.stream().map(ChunkPos::new).toList();
            dirty = false;
        }
        List<ChunkPos> result = new ArrayList<>();
        for (int i = 0; i < Math.min(budget, chunks.size()); i++) {
            if (cursor >= chunks.size()) cursor = 0;
            result.add(chunks.get(cursor++));
        }
        return result;
    }

    public ListTag save() {
        ListTag list = new ListTag();
        anchors.forEach(
                (key, b) -> {
                    CompoundTag t = new CompoundTag();
                    t.putLong("anchor", key);
                    t.putIntArray(
                            "bounds",
                            new int[] {b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()});
                    list.add(t);
                });
        return list;
    }

    public void load(ListTag list) {
        anchors.clear();
        for (Tag raw : list) {
            CompoundTag t = (CompoundTag) raw;
            int[] b = t.getIntArray("bounds");
            if (b.length == 6)
                anchors.put(
                        t.getLong("anchor"), new BoundingBox(b[0], b[1], b[2], b[3], b[4], b[5]));
        }
        dirty = true;
    }
}
