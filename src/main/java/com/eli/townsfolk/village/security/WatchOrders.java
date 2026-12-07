package com.eli.townsfolk.village.security;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.jspecify.annotations.Nullable;

/**
 * Standing orders belong to the officer, independently of their rotating shift. Outside the
 * selected watch the guard falls back to the town's automatic route. Orders are replaced atomically
 * so an active patrol can notice an edit by identity.
 */
public record WatchOrders(
        Role role,
        Shift shift,
        int seconds,
        boolean ride,
        boolean train,
        @Nullable BlockPos district,
        List<BlockPos> points) {
    public static final int LIMIT = 16;
    public static final WatchOrders DEFAULT =
            new WatchOrders(Role.GENERAL, Shift.ALL, 3, true, true, null, List.of());

    public enum Role {
        GENERAL,
        SWORD,
        SPEAR,
        ARCHER,
        RIDER,
        HANDLER
    }

    public enum Shift {
        ALL,
        DAY,
        NIGHT,
        RELIEF
    }

    public WatchOrders {
        points = points.stream().map(BlockPos::immutable).toList();
        if (district != null) district = district.immutable();
        if (seconds < 1 || seconds > 30 || points.size() > LIMIT)
            throw new IllegalArgumentException("Invalid patrol");
    }

    public boolean applies(ResidentRoutine.GuardShift watch) {
        return shift == Shift.ALL || watch.name().equals(shift.name());
    }

    /** Return null for malformed commands rather than partially applying an order. */
    @Nullable WatchOrders edit(String action, long value, @Nullable BlockPos point) {
        switch (action) {
            case "watch_role" -> {
                if (value < 0 || value >= Role.values().length) return null;
                Role next = Role.values()[(int) value];
                return new WatchOrders(
                        next,
                        shift,
                        seconds,
                        next == Role.RIDER || next == Role.GENERAL,
                        train,
                        district,
                        points);
            }
            case "watch_shift" -> {
                if (value < 0 || value >= Shift.values().length) return null;
                return new WatchOrders(
                        role, Shift.values()[(int) value], seconds, ride, train, district, points);
            }
            case "watch_wait" -> {
                if (value < 1 || value > 30) return null;
                return new WatchOrders(role, shift, (int) value, ride, train, district, points);
            }
            case "watch_ride", "watch_train" -> {
                if (value != 0 && value != 1) return null;
                return new WatchOrders(
                        role,
                        shift,
                        seconds,
                        action.equals("watch_ride") ? value == 1 : ride,
                        action.equals("watch_train") ? value == 1 : train,
                        district,
                        points);
            }
            case "watch_focus" -> {
                if (point == null) return null;
                return new WatchOrders(role, shift, seconds, ride, train, point, List.of());
            }
            case "watch_clear" -> {
                return new WatchOrders(role, shift, seconds, ride, train, null, List.of());
            }
            case "watch_remove" -> {
                if (value < 0 || value >= points.size()) return null;
                var copy = new ArrayList<>(points);
                copy.remove((int) value);
                return new WatchOrders(role, shift, seconds, ride, train, null, copy);
            }
            case "watch_add" -> {
                if (point == null || points.size() >= LIMIT || points.contains(point)) return null;
                var copy = new ArrayList<>(points);
                copy.add(point);
                return new WatchOrders(role, shift, seconds, ride, train, null, copy);
            }
            default -> {
                return null;
            }
        }
    }

    public void describe(JsonObject row) {
        row.addProperty("watchRole", role.name().toLowerCase(Locale.ROOT));
        row.addProperty("watchShift", shift.name().toLowerCase(Locale.ROOT));
        row.addProperty("watchWait", seconds);
        row.addProperty("watchRide", ride);
        row.addProperty("watchTrain", train);
        if (district != null)
            row.add("watchFocus", Text.row(district.getX(), district.getY(), district.getZ()));
        JsonArray route = new JsonArray();
        for (var point : points) route.add(Text.row(point.getX(), point.getY(), point.getZ()));
        row.add("watchPoints", route);
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putString("role", role.name());
        tag.putString("shift", shift.name());
        tag.putInt("wait", seconds);
        tag.putBoolean("ride", ride);
        tag.putBoolean("train", train);
        if (district != null) tag.putLong("district", district.asLong());
        tag.putLongArray("points", points.stream().mapToLong(BlockPos::asLong).toArray());
        return tag;
    }

    /** Preserve old personal routes even if a newer field was absent or an enum was renamed. */
    static WatchOrders load(CompoundTag tag) {
        var points =
                java.util.Arrays.stream(tag.getLongArray("points"))
                        .limit(LIMIT)
                        .mapToObj(BlockPos::of)
                        .distinct()
                        .toList();
        BlockPos district =
                points.isEmpty() && tag.contains("district")
                        ? BlockPos.of(tag.getLong("district"))
                        : null;
        return new WatchOrders(
                readEnum(tag.getString("role"), DEFAULT.role),
                readEnum(tag.getString("shift"), DEFAULT.shift),
                tag.contains("wait") ? Math.clamp(tag.getInt("wait"), 1, 30) : DEFAULT.seconds,
                tag.contains("ride") ? tag.getBoolean("ride") : DEFAULT.ride,
                tag.contains("train") ? tag.getBoolean("train") : DEFAULT.train,
                district,
                points);
    }

    private static <E extends Enum<E>> E readEnum(String name, E fallback) {
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), name);
        } catch (IllegalArgumentException unknown) {
            return fallback;
        }
    }
}
