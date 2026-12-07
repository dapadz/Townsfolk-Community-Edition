package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.village.security.WatchOrders;
import com.eli.townsfolk.village.security.WatchOrders.Shift;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.core.BlockPos;

/** Immutable draft snapshots keep undone edits separate from the last server acknowledgement. */
record PatrolDraft(int id, long version, String name, Shift shift, List<BlockPos> points) {
    PatrolDraft {
        points = List.copyOf(points);
    }

    static PatrolDraft empty(String name) {
        return new PatrolDraft(0, 0, name, Shift.ALL, List.of());
    }

    static PatrolDraft from(JsonObject row) {
        boolean personal = row.has("watchPoints");
        List<BlockPos> stops = new ArrayList<>();
        for (var item : array(row, personal ? "watchPoints" : "points")) {
            var p = item.getAsJsonArray();
            stops.add(new BlockPos(p.get(0).getAsInt(), p.get(1).getAsInt(), p.get(2).getAsInt()));
        }
        var watch =
                Shift.valueOf(str(row, personal ? "watchShift" : "shift").toUpperCase(Locale.ROOT));
        String title = str(row, "name");
        return new PatrolDraft(
                personal ? 0 : n(row, "id"),
                personal ? 0 : row.get("version").getAsLong(),
                title.substring(0, Math.min(title.length(), 32)),
                watch,
                stops);
    }

    PatrolDraft rename(String title) {
        return new PatrolDraft(id, version, title, shift, points);
    }

    PatrolDraft cycle() {
        return new PatrolDraft(
                id,
                version,
                name,
                Shift.values()[(shift.ordinal() + 1) % Shift.values().length],
                points);
    }

    PatrolDraft replace(List<BlockPos> stops) {
        return new PatrolDraft(id, version, name, shift, stops);
    }

    PatrolDraft place(int index, BlockPos position) {
        if (index < 0 || index > points.size() || index >= WatchOrders.LIMIT) return this;
        for (int i = 0; i < points.size(); i++) {
            var p = points.get(i);
            if (i != index && p.getX() == position.getX() && p.getZ() == position.getZ())
                return this;
        }
        var stops = new ArrayList<>(points);
        if (index == stops.size()) stops.add(position);
        else stops.set(index, position);
        return replace(stops);
    }

    PatrolDraft reorder(int index, int offset) {
        var stops = new ArrayList<>(points);
        if (offset == 0) stops.remove(index);
        else Collections.swap(stops, index, index + offset);
        return replace(stops);
    }
}
