package com.eli.townsfolk.server;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.network.debug.PerformanceReport;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.work.WorkState;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * One server timeline across all dimensions. The selected settlement contributes only local counts.
 */
@EventBusSubscriber(modid = Townsfolk.MODID)
public final class TickMonitor {
    static final String[] KEYS = {
        "villages", "navigation", "buildings", "economy", "book", "production"
    };
    private static final Map<MinecraftServer, TickMonitor> SERVERS = new WeakHashMap<>();
    private final Map<ServerPlayer, Long> requests = new WeakHashMap<>();
    private final long[] times = new long[KEYS.length];
    private final TickHistory history = new TickHistory();
    private TickHistory recording;
    private CompoundTag last;
    private long started, deadline, lastWarning, previous;
    private long longestInterval;

    private TickMonitor() {}

    @SubscribeEvent
    public static void onStart(ServerTickEvent.Pre e) {
        var monitor = SERVERS.computeIfAbsent(e.getServer(), ignored -> new TickMonitor());
        monitor.started = System.nanoTime();
    }

    /** Includes packet handlers between ticks in the next sample. Sections can be nested. */
    public static void add(ServerLevel level, String key, long startedNanos) {
        var monitor = SERVERS.get(level.getServer());
        if (monitor == null) return;
        for (int i = 0; i < KEYS.length; i++)
            if (KEYS[i].equals(key)) {
                monitor.times[i] += System.nanoTime() - startedNanos;
                return;
            }
    }

    @SubscribeEvent
    public static void onEnd(ServerTickEvent.Post e) {
        var monitor = SERVERS.get(e.getServer());
        if (monitor != null) monitor.finish(System.nanoTime());
    }

    private void finish(long now) {
        long elapsed = now - started;
        long interval = previous == 0 ? elapsed : now - previous;
        previous = now;
        history.push(now, elapsed, times);
        if (interval > TickHistory.SECOND
                && (lastWarning == 0 || now - lastWarning > 10 * TickHistory.SECOND)) {
            lastWarning = now;
            Townsfolk.LOGGER.warn(
                    "Slow server interval {} ms, tick {} ms. Townsfolk sections in microseconds: {} = {} (may overlap)",
                    interval / 1_000_000,
                    elapsed / 1_000_000,
                    KEYS,
                    Arrays.stream(times).map(t -> t / 1000).toArray());
        }
        if (recording != null) {
            recording.push(now, elapsed, times);
            longestInterval = Math.max(longestInterval, interval);
            if (now - deadline >= 0) {
                last = recording.recorded(deadline);
                last.putDouble("interval", longestInterval / 1_000_000d);
                recording = null;
                var text = last.copy();
                text.remove("graph");
                Townsfolk.LOGGER.info(
                        "Townsfolk 60s server profile (milliseconds, overlapping sections): {}",
                        text);
            }
        }
        Arrays.fill(times, 0);
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        SERVERS.remove(event.getServer());
    }

    public static void request(ServerPlayer player, UUID id, boolean record) {
        var level = player.serverLevel();
        var monitor = SERVERS.get(level.getServer());
        if (monitor == null) return;
        var village = VillageManager.get(level).byId(id);
        if (village == null
                || !village.mayDebug(player)
                || village.territory.distanceSquared(player.blockPosition(), village.townHallFrame)
                        > 160 * 160) return;
        long now = System.nanoTime();
        Long prior = monitor.requests.get(player);
        if (prior != null
                && now - prior < TickHistory.SECOND / 4
                && !(record && monitor.recording == null)) return;
        monitor.requests.put(player, now);
        if (record && monitor.recording == null) {
            monitor.recording = new TickHistory();
            monitor.deadline = now + TickHistory.MINUTE;
            monitor.longestInterval = 0;
        }
        var report = monitor.history.summary(now, 10 * TickHistory.SECOND);
        report.putFloat("target", level.getServer().tickRateManager().tickrate());
        if (monitor.recording != null)
            report.putInt(
                    "remaining", Math.max(1, (int) Math.ceil((monitor.deadline - now) / 1e9)));
        if (monitor.last != null) report.put("last", monitor.last.copy());
        int residents = 0, routes = 0, blocked = 0, queued = 0;
        for (var folk : village.residents()) {
            if (!folk.isAlive()) continue;
            residents++;
            if (folk.activeRoute() != null) routes++;
            if (folk.getNavigation()
                            instanceof com.eli.townsfolk.entity.ai.nav.RoadPathNavigation navigation
                    && navigation.searchDeferred()) queued++;
            if (folk.getWorkState() == WorkState.BLOCKED) blocked++;
        }
        report.putInt("residents", residents);
        report.putInt("routes", routes);
        report.putInt("blocked", blocked);
        report.putInt("queued", queued);
        PacketDistributor.sendToPlayer(player, new PerformanceReport(id, report));
    }
}
