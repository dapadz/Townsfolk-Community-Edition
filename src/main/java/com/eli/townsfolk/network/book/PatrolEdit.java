package com.eli.townsfolk.network.book;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.security.PatrolRoutes;
import com.eli.townsfolk.village.security.StreetRoute;
import com.eli.townsfolk.village.security.WatchOrders;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** A bounded, optimistic edit. Polling, dragging and drawing never invoke the pathfinder. */
@EventBusSubscriber(modid = "townsfolk")
public record PatrolEdit(
        UUID village,
        long request,
        Operation op,
        int id,
        long version,
        String name,
        WatchOrders.Shift shift,
        List<BlockPos> points)
        implements CustomPacketPayload {
    public enum Operation {
        CHECK,
        SAVE,
        DELETE
    }

    public static final Type<PatrolEdit> TYPE = new Type<>(Townsfolk.id("patrol_edit"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PatrolEdit> CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeUUID(p.village);
                        buf.writeLong(p.request);
                        buf.writeEnum(p.op);
                        buf.writeVarInt(p.id);
                        buf.writeLong(p.version);
                        buf.writeUtf(p.name, PatrolRoutes.NAME_SIZE);
                        buf.writeEnum(p.shift);
                        buf.writeLongArray(p.points.stream().mapToLong(BlockPos::asLong).toArray());
                    },
                    buf ->
                            new PatrolEdit(
                                    buf.readUUID(),
                                    buf.readLong(),
                                    buf.readEnum(Operation.class),
                                    buf.readVarInt(),
                                    buf.readLong(),
                                    buf.readUtf(PatrolRoutes.NAME_SIZE),
                                    buf.readEnum(WatchOrders.Shift.class),
                                    Arrays.stream(buf.readLongArray(null, WatchOrders.LIMIT))
                                            .mapToObj(BlockPos::of)
                                            .toList()));

    public PatrolEdit {
        points = List.copyOf(points);
    }

    @Override
    public Type<PatrolEdit> type() {
        return TYPE;
    }

    private static final Map<ServerPlayer, Check> QUEUE = new LinkedHashMap<>();

    private Village permitted(ServerPlayer player) {
        if (player.hasDisconnected() || !player.isHolding(ModItems.VILLAGE_LEDGER.get()))
            return null;
        var v = VillageManager.get(player.serverLevel()).byId(village);
        if (v == null
                || v.territory.distanceSquared(player.blockPosition(), v.townHallFrame) > 25600)
            return null;
        if (op != Operation.CHECK && (!v.isInside(player.blockPosition()) || !v.mayGovern(player)))
            return null;
        return v;
    }

    public static void handle(PatrolEdit p, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    if (!(context.player() instanceof ServerPlayer player)) return;
                    Village v = p.permitted(player);
                    var check = new Check(p);
                    if (v == null) {
                        check.reply(player, "denied", 0);
                        return;
                    }
                    var state = player.getPersistentData();
                    long now = player.serverLevel().getGameTime();
                    long age = now - state.getLong("townsfolk_patrol_at");
                    var previous = QUEUE.get(player);
                    boolean replacingPreview =
                            previous != null
                                    && previous.edit.op == Operation.CHECK
                                    && p.op != Operation.CHECK;
                    if (!replacingPreview
                            && (previous != null
                                    || QUEUE.size() >= 16
                                    || state.contains("townsfolk_patrol_at")
                                            && age >= 0
                                            && age < 5)) {
                        check.reply(player, "busy", 0);
                        return;
                    }
                    if (replacingPreview) QUEUE.remove(player);
                    state.putLong("townsfolk_patrol_at", now);
                    if (p.op == Operation.DELETE) {
                        if (!v.watch.routes.delete(p.id, p.version)) {
                            check.reply(player, "inUse", 0);
                            return;
                        }
                        VillageSavedData.get(player.serverLevel()).setDirty();
                        check.reply(player, "deleted", 0);
                        return;
                    }
                    if (p.points.isEmpty() || p.points.size() > WatchOrders.LIMIT) {
                        check.reply(player, "invalid", 1);
                        return;
                    }
                    for (var pos : p.points) {
                        BlockPos resolved = v.watch.street(player.serverLevel(), pos);
                        if (resolved == null || check.stops.contains(resolved)) {
                            check.reply(player, "invalid", check.stops.size() + 1);
                            return;
                        }
                        check.stops.add(resolved);
                    }
                    QUEUE.put(player, check);
                });
    }

    /** Process one segment per tick across all players, in round-robin order. */
    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (QUEUE.isEmpty()) return;
        var player = QUEUE.keySet().iterator().next();
        Check check = QUEUE.remove(player);
        if (player.getServer() != event.getServer() || player.hasDisconnected()) return;
        var town = check.edit.permitted(player);
        if (town == null) {
            check.reply(player, "denied", 0);
            return;
        }
        if (!check.advance(player, town)) QUEUE.put(player, check);
    }

    @SubscribeEvent
    public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        QUEUE.clear();
    }

    private static final class Check {
        private final PatrolEdit edit;
        private final List<BlockPos> stops = new ArrayList<>();
        private final JsonArray legs = new JsonArray();

        Check(PatrolEdit edit) {
            this.edit = edit;
        }

        boolean advance(ServerPlayer player, Village v) {
            var level = player.serverLevel();
            int n = legs.size();
            if (stops.size() > 1) {
                var path =
                        StreetRoute.between(
                                level, v, stops.get(n), stops.get((n + 1) % stops.size()));
                if (path.isEmpty() || path.size() > 512) {
                    reply(player, "blocked", n + 1);
                    return true;
                }
                var leg = new JsonArray();
                for (var step : path) leg.add(step.asLong());
                legs.add(leg);
                if (legs.size() < stops.size()) return false;
            }

            for (int i = 0; i < stops.size(); i++) {
                var stop = stops.get(i);
                if (!stop.equals(v.watch.street(level, stop))) {
                    reply(player, "invalid", i + 1);
                    return true;
                }
            }
            // A street can be closed while a long route waits for its last segment.
            for (int i = 0; i < legs.size() - 1; i++) {
                for (var node : legs.get(i).getAsJsonArray()) {
                    if (!StreetRoute.walkable(level, v, BlockPos.of(node.getAsLong()))) {
                        while (legs.size() > i) legs.remove(i);
                        reply(player, "blocked", i + 1);
                        return true;
                    }
                }
            }
            if (edit.op == Operation.CHECK) {
                reply(player, "valid", edit.id);
                return true;
            }
            int id =
                    v.watch.routes.publish(
                            level, v, edit.id, edit.version, edit.name, edit.shift, stops);
            if (id == 0) {
                reply(player, "conflict", 0);
                return true;
            }
            VillageSavedData.get(level).setDirty();
            reply(player, "saved", id);
            return true;
        }

        void reply(ServerPlayer player, String status, int value) {
            var response = new JsonObject();
            response.addProperty("patrolReply", edit.request);
            response.addProperty("village", edit.village.toString());
            response.addProperty("status", status);
            response.addProperty("value", value);
            response.add("legs", legs);
            var positions = new JsonArray();
            for (var stop : stops) positions.add(stop.asLong());
            response.add("stops", positions);
            if (status.equals("saved") || status.equals("deleted")) {
                var town = edit.permitted(player);
                if (town != null) town.watch.routes.describe(response);
            }
            VillageViewPayload.send(player, response.toString(), false);
        }
    }
}
