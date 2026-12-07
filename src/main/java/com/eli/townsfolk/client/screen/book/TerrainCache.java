package com.eli.townsfolk.client.screen.book;

import com.eli.townsfolk.network.book.VillageTerrainPayload;
import java.util.*;

/** Retains downloaded terrain for the map between frames. */
public final class TerrainCache {
    public record Key(UUID village, int x, int z) {}

    public static final Map<Key, int[]> tiles = new LinkedHashMap<>();
    private static Object connection;

    public static void session() {
        Object next = net.minecraft.client.Minecraft.getInstance().getConnection();
        if (next != connection) {
            tiles.clear();
            connection = next;
        }
    }

    public static void receive(VillageTerrainPayload p) {
        session();
        if (p.colours().length == 256 || p.colours().length == 1024) {
            if (tiles.size() > 2048) tiles.remove(tiles.keySet().iterator().next());
            tiles.put(new Key(p.village(), p.x(), p.z()), p.colours());
        }
    }
}
