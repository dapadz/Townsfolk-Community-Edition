package com.eli.townsfolk.network.book;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.util.Set;

/**
 * The client retains sections for instant back navigation. For a given page we compare only with
 * its acknowledged version. Changed rows send just their edited fields. A different row order or
 * count always sends the whole table, so indices can never target another person or building.
 */
public final class BookPatch {
    private static final Set<String> TABLES = Set.of("residents", "buildings", "stores");

    private BookPatch() {}

    public static JsonObject changes(JsonObject previous, JsonObject next) {
        if (previous == null) return next;
        JsonObject patch = new JsonObject();
        next.entrySet()
                .forEach(
                        e -> {
                            String key = e.getKey();
                            JsonElement value = e.getValue(), old = previous.get(key);
                            if ("overview".equals(key) && old != null) {
                                JsonObject details =
                                        changes(old.getAsJsonObject(), value.getAsJsonObject());
                                if (details.size() != 0) patch.add(key, details);
                            } else if (TABLES.contains(key) && old != null) {
                                JsonElement rows =
                                        rows(old.getAsJsonArray(), value.getAsJsonArray());
                                if (rows != null) patch.add(key, rows);
                            } else if (!value.equals(old)) patch.add(key, value);
                        });
        for (String key : previous.keySet()) if (!next.has(key)) patch.add(key, JsonNull.INSTANCE);
        return patch;
    }

    private static JsonElement rows(JsonArray previous, JsonArray next) {
        if (previous.size() != next.size()) return next;
        JsonObject rows = new JsonObject();
        for (int i = 0; i < next.size(); i++) {
            JsonObject row = next.get(i).getAsJsonObject(), old = previous.get(i).getAsJsonObject();
            if (!row.get("id").equals(old.get("id"))) return next;
            if (!row.equals(old)) rows.add(Integer.toString(i), changes(old, row));
        }
        return rows.size() == 0 ? null : rows;
    }

    /** Detach a container before decorating it or changing its fields. Children are read only. */
    public static JsonObject copy(JsonObject current) {
        JsonObject result = new JsonObject();
        current.entrySet().forEach(e -> result.add(e.getKey(), e.getValue()));
        return result;
    }

    /**
     * Apply on a copy of the changed containers. UI state and listeners rely on a new root
     * identity.
     */
    public static JsonObject apply(JsonObject current, JsonObject patch) {
        JsonObject result = copy(current);
        patch.entrySet()
                .forEach(
                        e -> {
                            String key = e.getKey();
                            JsonElement value = e.getValue();
                            if (value.isJsonNull()) result.remove(key);
                            else if ("overview".equals(key) && current.has(key))
                                result.add(
                                        key,
                                        apply(
                                                current.getAsJsonObject(key),
                                                value.getAsJsonObject()));
                            else if (TABLES.contains(key) && value.isJsonObject()) {
                                JsonArray rows = new JsonArray();
                                rows.addAll(current.getAsJsonArray(key));
                                value.getAsJsonObject()
                                        .entrySet()
                                        .forEach(
                                                row -> {
                                                    int index = Integer.parseInt(row.getKey());
                                                    rows.set(
                                                            index,
                                                            apply(
                                                                    rows.get(index)
                                                                            .getAsJsonObject(),
                                                                    row.getValue()
                                                                            .getAsJsonObject()));
                                                });
                                result.add(key, rows);
                            } else result.add(key, value);
                        });
        return result;
    }
}
