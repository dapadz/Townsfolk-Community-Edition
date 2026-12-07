package com.eli.townsfolk.server;

import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;

/**
 * Bounded, allocation-free writes. All times are monotonic nanoseconds, read only on the server
 * thread.
 */
final class TickHistory {
    static final long SECOND = 1_000_000_000L;
    static final long MINUTE = 60 * SECOND;
    private static final int CAPACITY = 2400;
    private final long[] ends = new long[CAPACITY], durations = new long[CAPACITY];
    private final long[][] parts = new long[CAPACITY][TickMonitor.KEYS.length];
    private int cursor, count;

    void push(long end, long duration, long[] times) {
        ends[cursor] = end;
        durations[cursor] = duration;
        System.arraycopy(times, 0, parts[cursor], 0, times.length);
        cursor = (cursor + 1) % CAPACITY;
        count = Math.min(CAPACITY, count + 1);
    }

    /**
     * A slow final tick can finish well past the deadline. Keep the start of the recording fixed,
     * include that tick in the last bin and charge its full time.
     */
    CompoundTag recorded(long deadline) {
        var result = summary(deadline, MINUTE);
        if (count > 0) {
            long end = ends[(cursor + CAPACITY - 1) % CAPACITY];
            long spent = end - (deadline - MINUTE);
            if (spent > 0)
                result.putDouble("tps", result.getInt("samples") * (double) SECOND / spent);
        }
        return result;
    }

    CompoundTag summary(long now, long window) {
        var tag = new CompoundTag();
        long[] totals = new long[TickMonitor.KEYS.length], sorted = new long[count];
        int[] graph = new int[60];
        int n = 0, peak = -1;
        long first = now, last = now, total = 0;
        for (int i = 0; i < count; i++) {
            int k = (cursor + CAPACITY - 1 - i) % CAPACITY;
            long age = Math.max(0, now - ends[k]);
            if (age >= MINUTE) break;
            int bin = 59 - (int) (age / SECOND);
            graph[bin] =
                    Math.max(graph[bin], (int) Math.min(Integer.MAX_VALUE, durations[k] / 1000));
            if (age >= window) continue;
            if (n == 0) last = ends[k];
            first = ends[k];
            total += durations[k];
            sorted[n++] = durations[k];
            if (peak == -1 || durations[k] > durations[peak]) peak = k;
            for (int j = 0; j < totals.length; j++) totals[j] += parts[k][j];
        }
        tag.putIntArray("graph", graph);
        tag.putInt("samples", n);
        if (n == 0) return tag;
        Arrays.sort(sorted, 0, n);
        tag.putDouble("tps", last > first ? (n - 1d) * SECOND / (last - first) : 0);
        tag.putDouble("mean", total / (n * 1_000_000d));
        tag.putDouble("p95", sorted[(int) Math.ceil(n * .95) - 1] / 1_000_000d);
        tag.putDouble("peak", durations[peak] / 1_000_000d);
        for (int j = 0; j < totals.length; j++) {
            tag.putDouble(TickMonitor.KEYS[j], totals[j] / (n * 1_000_000d));
            tag.putDouble("peak_" + TickMonitor.KEYS[j], parts[peak][j] / 1_000_000d);
        }
        return tag;
    }
}
