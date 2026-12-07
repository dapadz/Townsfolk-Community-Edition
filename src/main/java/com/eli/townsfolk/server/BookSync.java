package com.eli.townsfolk.server;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.network.book.BookPage;
import com.eli.townsfolk.network.book.BookPatch;
import com.eli.townsfolk.network.book.BookRefresh;
import com.eli.townsfolk.network.book.VillageViewPayload;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.book.LedgerReport;
import com.eli.townsfolk.village.building.BuildingZones;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.*;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Player-scoped baselines are never shared. All access to SESSIONS and the world is on the server
 * thread.
 */
@EventBusSubscriber(modid = "townsfolk")
public final class BookSync {
    private BookSync() {}

    private static final Map<ServerPlayer, Session> SESSIONS = new WeakHashMap<>();
    private static final ThreadPoolExecutor ENCODER =
            new ThreadPoolExecutor(
                    0,
                    1,
                    15,
                    TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(8),
                    Thread.ofPlatform()
                            .daemon()
                            .inheritInheritableThreadLocals(false)
                            .name("Townsfolk book encoder")
                            .factory());

    private static final class Session {
        final UUID village;
        BookRefresh pending;
        BookPage requested, delivered;
        long tick, lastSeen, revision;
        boolean busy;
        JsonObject snapshot;

        Session(UUID village) {
            this.village = village;
        }
    }

    /**
     * Opening and edits supersede any older background result, including one already queued for
     * delivery.
     */
    public static void sendNow(ServerPlayer player, Village village, boolean open) {
        long start = System.nanoTime();
        var level = player.serverLevel();
        SESSIONS.remove(player);
        try {
            var report =
                    LedgerReport.snapshot(
                            level, village, player, open ? BookPage.OVERVIEW : BookPage.ALL);
            VillageViewPayload.send(player, report.toString(), open);
        } finally {
            TickMonitor.add(level, "book", start);
        }
    }

    private static boolean canRead(ServerPlayer player, Village village) {
        return village != null
                && player.isHolding(ModItems.VILLAGE_LEDGER.get())
                && village.territory.distanceSquared(player.blockPosition(), village.townHallFrame)
                        <= 160.0 * 160;
    }

    public static void refresh(ServerPlayer player, BookRefresh request) {
        var level = player.serverLevel();
        var village = VillageManager.get(level).byId(request.village());
        if (!canRead(player, village)) return;
        var session = SESSIONS.computeIfAbsent(player, k -> new Session(request.village()));
        if (!session.village.equals(request.village())) return;
        // Keep only the most recent selection, even if an earlier job is still running.
        session.pending = request;
        session.lastSeen = level.getGameTime();
    }

    private static void dispatch(ServerPlayer player, Session session, long now) {
        var request = session.pending;
        boolean same = request.page().equals(session.requested);
        if (session.requested != null
                && now >= session.tick
                && now - session.tick < (same ? 16 : 3)) return;
        if (ENCODER.getQueue().remainingCapacity() == 0) return;
        session.pending = null;
        var level = player.serverLevel();
        var village = VillageManager.get(level).byId(request.village());
        if (!canRead(player, village)) return;
        long start = System.nanoTime();
        try {
            // This fresh tree has no live data references. Ownership is handed to the encoder:
            // neither this tree nor its predecessor is ever mutated after publication.
            var snapshot = LedgerReport.snapshot(level, village, player, request.page());
            var previous =
                    request.base() != 0
                                    && request.base() == session.revision
                                    && session.delivered != null
                                    && request.page().tab() == session.delivered.tab()
                            ? session.snapshot
                            : null;
            session.busy = true;
            session.tick = now;
            session.requested = request.page();
            CompletableFuture.supplyAsync(() -> encode(request, previous, snapshot), ENCODER)
                    .whenCompleteAsync(
                            (parts, error) -> {
                                if (session != SESSIONS.get(player)) return;
                                session.busy = false;
                                if (error != null) {
                                    Townsfolk.LOGGER.warn(
                                            "Could not encode village book update", error);
                                    return;
                                }
                                if (player.isRemoved()
                                        || player.serverLevel() != level
                                        || level.getServer()
                                                        .getPlayerList()
                                                        .getPlayer(player.getUUID())
                                                != player
                                        || VillageManager.get(level).byId(request.village())
                                                != village
                                        || !canRead(player, village)) return;
                                if (session.pending != null
                                        && !session.pending.page().equals(request.page())) return;
                                if (!stillAuthorized(snapshot, player, village)) {
                                    // The player may have left Creative while this snapshot was
                                    // being encoded.
                                    // Re-read permissions on the server thread without waiting for
                                    // a client timeout.
                                    if (session.pending == null) session.pending = request;
                                    session.requested = null;
                                    return;
                                }
                                if (!VillageViewPayload.sendParts(player, parts, false)) return;
                                session.delivered = request.page();
                                session.revision = request.request();
                                session.snapshot = snapshot;
                            },
                            level.getServer());
        } catch (RejectedExecutionException full) {
            session.busy = false;
            session.pending = request;
        } finally {
            TickMonitor.add(level, "book", start);
        }
    }

    private static boolean stillAuthorized(JsonObject snapshot, ServerPlayer player, Village v) {
        JsonObject data = snapshot.getAsJsonObject("overview");
        return snapshot.getAsJsonArray("header").get(12).getAsBoolean() == v.mayGovern(player)
                && data.get("mayDebug").getAsBoolean() == v.mayDebug(player)
                && data.get("canEditZones").getAsBoolean()
                        == (BuildingZones.editRestriction(v, player, player.blockPosition())
                                == null);
    }

    /**
     * Worker entry point. No entities, world access, permissions, registries or network calls here.
     */
    private static List<String> encode(
            BookRefresh request, JsonObject previous, JsonObject snapshot) {
        JsonObject envelope = new JsonObject();
        envelope.addProperty("bookUpdate", request.request());
        envelope.addProperty("village", request.village().toString());
        envelope.addProperty("base", previous == null ? 0 : request.base());
        envelope.add("patch", BookPatch.changes(previous, snapshot));
        return VillageViewPayload.split(envelope.toString());
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var entries = SESSIONS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            var player = entry.getKey();
            var session = entry.getValue();
            if (player == null
                    || player.isRemoved()
                    || player.serverLevel().getServer() != event.getServer()) {
                entries.remove();
                continue;
            }
            long now = player.serverLevel().getGameTime();
            if (now - session.lastSeen > 200) entries.remove();
            else if (!session.busy && session.pending != null) dispatch(player, session, now);
        }
    }
}
