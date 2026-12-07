package com.eli.townsfolk.village.security;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;

/**
 * Named patrols belong to a village. An officer also keeps a copy in their standing orders, so an
 * old save without a route catalogue continues to work. A personal map edit detaches just that
 * officer. An edit to the shared route updates every assigned officer.
 */
public final class PatrolRoutes {
    public static final int CAPACITY = 64, NAME_SIZE = 32;
    private final Map<Integer, Route> routes = new LinkedHashMap<>();
    private final Map<UUID, Integer> assignments = new LinkedHashMap<>();
    private long revision;

    private record Route(
            String name, WatchOrders.Shift shift, List<BlockPos> points, long version) {
        Route {
            points = List.copyOf(points);
        }
    }

    public int assigned(UUID officer) {
        return assignments.getOrDefault(officer, 0);
    }

    public String assignedName(UUID officer) {
        var route = routes.get(assigned(officer));
        return route == null ? "" : route.name();
    }

    public void detach(UUID officer) {
        assignments.remove(officer);
    }

    public boolean assign(ServerLevel level, Village village, UUID officer, long id) {
        if (id == 0) return village.watch.edit(level, officer, "watch_clear", 0);
        if (id < 1 || id > CAPACITY) return false;
        Route route = routes.get((int) id);
        if (route == null || !village.watch.replaceRoute(level, officer, route.points, route.shift))
            return false;
        assignments.put(officer, (int) id);
        return true;
    }

    private static boolean validName(String name) {
        return !name.isBlank()
                && name.length() <= NAME_SIZE
                && name.equals(name.strip())
                && name.chars().noneMatch(c -> Character.isISOControl(c) || c == 167);
    }

    /** The caller validates every street and leg on the server before publishing a revision. */
    public int publish(
            ServerLevel level,
            Village village,
            int id,
            long expected,
            String name,
            WatchOrders.Shift shift,
            List<BlockPos> points) {
        if (id == 0) {
            if (routes.size() >= CAPACITY || expected != 0) return 0;
            id = 1;
            while (routes.containsKey(id)) id++;
        } else if (!matches(id, expected)) return 0;
        if (!validName(name)
                || points.isEmpty()
                || points.size() > WatchOrders.LIMIT
                || new HashSet<>(points).size() != points.size()) return 0;
        for (var e : routes.entrySet())
            if (e.getKey() != id && e.getValue().name.equalsIgnoreCase(name)) return 0;
        routes.put(id, new Route(name, shift, points, ++revision));
        var it = assignments.entrySet().iterator();
        while (it.hasNext()) {
            var pair = it.next();
            if (pair.getValue() != id) continue;
            var record = village.roster.get(pair.getKey());
            if (record == null
                    || !Profession.GUARD.key().equals(record.profession)
                    || !village.watch.replaceRoute(level, pair.getKey(), points, shift))
                it.remove();
        }
        return id;
    }

    private boolean matches(int id, long version) {
        Route existing = routes.get(id);
        return existing != null && version == existing.version;
    }

    /** Never erase an officer's orders as a side effect of deleting a named route. */
    public boolean delete(int id, long version) {
        if (!matches(id, version) || assignments.containsValue(id)) return false;
        routes.remove(id);
        return true;
    }

    public void describe(JsonObject out) {
        var rows = new JsonArray();
        routes.forEach(
                (id, route) -> {
                    var row = new JsonObject();
                    row.addProperty("id", id);
                    row.addProperty("version", route.version);
                    row.addProperty("name", route.name);
                    row.addProperty("shift", route.shift.name().toLowerCase(Locale.ROOT));
                    var points = new JsonArray();
                    for (var p : route.points) points.add(Text.row(p.getX(), p.getY(), p.getZ()));
                    row.add("points", points);
                    rows.add(row);
                });
        out.add("patrolRoutes", rows);
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        var rows = new ListTag();
        routes.forEach(
                (id, route) -> {
                    var row = new CompoundTag();
                    row.putInt("id", id);
                    row.putString("name", route.name);
                    row.putString("shift", route.shift.name());
                    row.putLongArray(
                            "points", route.points.stream().mapToLong(BlockPos::asLong).toArray());
                    row.putLong("version", route.version);
                    rows.add(row);
                });
        var staff = new ListTag();
        assignments.forEach(
                (id, route) -> {
                    var row = new CompoundTag();
                    row.putUUID("guard", id);
                    row.putInt("route", route);
                    staff.add(row);
                });
        tag.putLong("revision", revision);
        tag.put("items", rows);
        tag.put("staff", staff);
        return tag;
    }

    void load(CompoundTag tag) {
        assignments.clear();
        routes.clear();
        revision = tag.getLong("revision");
        for (Tag item : tag.getList("items", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) item;
            int id = row.getInt("id");
            String name = row.getString("name");
            var points =
                    Arrays.stream(row.getLongArray("points"))
                            .limit(WatchOrders.LIMIT)
                            .distinct()
                            .mapToObj(BlockPos::of)
                            .toList();
            if (id < 1 || id > CAPACITY || !validName(name) || points.isEmpty()) continue;
            try {
                var shift = WatchOrders.Shift.valueOf(row.getString("shift"));
                long version = row.getLong("version");
                revision = Math.max(revision, version);
                routes.put(id, new Route(name, shift, points, version));
            } catch (IllegalArgumentException unknownShift) {
                // An unsupported route must not discard the rest of the town's orders.
            }
        }
        for (Tag item : tag.getList("staff", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) item;
            if (row.hasUUID("guard") && routes.containsKey(row.getInt("route")))
                assignments.put(row.getUUID("guard"), row.getInt("route"));
        }
    }
}
