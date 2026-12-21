package com.eli.townsfolk.village.book;

import com.eli.townsfolk.network.resident.ResidentRoutePayload;
import com.eli.townsfolk.network.survey.SurveySnapshot;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.culture.GraveRenovation;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/** Read-only snapshots. Do not rescan buildings, request paths or load chunks for a debug layer. */
public final class VillageDebugData {
    public static final int BOUNDS = 1,
            ROUTES = 2,
            DOORS = 4,
            BEDS = 8,
            JOBS = 16,
            STORAGE = 32,
            HINTS = 64,
            TERRITORY = 128,
            GRAVES = 256,
            PATROLS = 512;

    public static final int PLAN = 1024;

    private VillageDebugData() {}

    public static void send(ServerPlayer player, UUID villageId, UUID focus, long requested) {
        var level = player.serverLevel();
        var village = VillageManager.get(level).byId(villageId);
        if (village == null
                || !village.mayDebug(player)
                || village.territory.distanceSquared(player.blockPosition(), village.townHallFrame)
                        > 160 * 160) return;
        long tick = level.getGameTime();
        var state = player.getPersistentData();
        long elapsed = tick - state.getLong("townsfolk_debug_at");
        if (state.contains("townsfolk_debug_at") && elapsed >= 0 && elapsed < 10) return;
        state.putLong("townsfolk_debug_at", tick);
        UUID officer = null;
        if ((requested & PATROLS) != 0) {
            var nearest =
                    village.residents().stream()
                            .filter(
                                    f ->
                                            f.getProfession()
                                                    == com.eli.townsfolk.entity.Profession.GUARD)
                            .filter(f -> focus.equals(new UUID(0, 0)) || focus.equals(f.getUUID()))
                            .min(
                                    java.util.Comparator.comparingDouble(
                                            f ->
                                                    f.distanceToSqr(player)
                                                            + (village.watch.trace(f.getUUID())
                                                                            == null
                                                                    ? 1e9
                                                                    : 0)));
            officer = nearest.isEmpty() ? new UUID(0, 0) : nearest.get().getUUID();
            if ((requested & PLAN) != 0) village.watch.requestPreview(officer, tick);
        }
        var tag =
                snapshot(level, village, (int) requested & 1023, officer, (requested & PLAN) != 0);
        tag.putString("world", level.dimension().location().toString());
        PacketDistributor.sendToPlayer(player, new SurveySnapshot(tag));
    }

    static CompoundTag snapshot(Village village, int mask) {
        return snapshot(null, village, mask);
    }

    public static CompoundTag snapshot(ServerLevel level, Village village, int mask) {
        return snapshot(level, village, mask, null, true);
    }

    private static CompoundTag snapshot(
            ServerLevel level, Village village, int mask, UUID officer, boolean includePlan) {
        var tag = new CompoundTag();
        tag.putUUID("debugVillage", village.id);
        int budget =
                600_000; // Keep well below the clientbound packet limit, including NBT framing.
        if ((mask & PATROLS) != 0) {
            var guards = new ListTag();
            for (var guard : village.residents()) {
                if (guard.getProfession() != com.eli.townsfolk.entity.Profession.GUARD) continue;
                if (officer != null && !officer.equals(guard.getUUID())) continue;
                var data = new CompoundTag();
                var orders = village.watch.orders(guard.getUUID());
                var trace = village.watch.trace(guard.getUUID());
                data.putUUID("guard", guard.getUUID());
                data.putString("name", guard.getFullName());
                data.putLong("at", guard.blockPosition().asLong());
                if (guard.getPost() != null) data.putLong("post", guard.getPost().asLong());
                if (orders.district() != null) data.putLong("zone", orders.district().asLong());
                com.eli.townsfolk.text.Text.save(data, "state", guard.getWorkStatus());
                if (trace != null) {
                    var path = guard.activeRoute();
                    if (path != null && !path.isDone()) {
                        int first = path.getNextNodeIndex();
                        int count = Math.clamp(path.getNodeCount() - first, 0, 127);
                        long[] nodes = new long[count + 1];
                        nodes[0] = guard.blockPosition().asLong();
                        for (int i = 0; i < count; i++)
                            nodes[i + 1] = path.getNode(first + i).asBlockPos().asLong();
                        data.putLongArray("path", nodes);
                    }
                    var legs = new ListTag();
                    if (includePlan)
                        for (var leg : trace.plan()) {
                            if (legs.size() >= 16) break;
                            if (leg.size() > 1)
                                legs.add(
                                        new LongArrayTag(
                                                leg.stream()
                                                        .limit(161)
                                                        .mapToLong(BlockPos::asLong)
                                                        .toArray()));
                        }
                    data.put("plan", legs);
                    data.putString("mode", trace.mode());
                    var points = trace.displayPoints(orders);
                    if (trace.mode().equals("manual"))
                        data.putString("route", village.watch.routes.assignedName(guard.getUUID()));
                    int index = trace.displayIndex(orders);
                    data.putInt("index", index + 1);
                    data.putInt("total", points.size());
                    data.putInt("blocked", trace.blockedMask(orders));
                    data.putLongArray(
                            "points",
                            points.stream().limit(256).mapToLong(BlockPos::asLong).toArray());
                    if (points.size() > 256) tag.putBoolean("truncated", true);
                    if (index >= 0 && trace.destination() != null)
                        data.putLong("goal", trace.destination().asLong());
                    if (trace.skipped() != null) {
                        data.putLong("failed", trace.skipped().asLong());
                        data.putInt("failedIndex", points.indexOf(trace.skipped()) + 1);
                        data.putString("reason", trace.reason());
                    }
                }
                if ((budget -= data.sizeInBytes()) < 0) break;
                guards.add(data);
            }
            tag.put("patrols", guards);
        }
        if ((mask & ROUTES) != 0) {
            var paths = new ListTag();
            for (var f : village.residents()) {
                var route = ResidentRoutePayload.capture(f.getUUID(), f).points();
                if (route.length < 2) continue;
                if ((budget -= 8 * route.length + 4) < 0) break;
                paths.add(new LongArrayTag(route));
            }
            tag.put("paths", paths);
        }
        tag.putInt("layers", mask);
        if ((mask & TERRITORY) != 0) {
            var anchors =
                    BuildingZones.saveAreas(
                            village.territory.anchors().stream().limit(4096).toList());
            tag.put("claims", anchors);
            tag.putLong("hall", village.townHallFrame.asLong());
            if (village.territory.anchors().size() > anchors.size())
                tag.putBoolean("truncated", true);
            budget -= anchors.sizeInBytes();
        }
        if ((mask & ~(ROUTES | TERRITORY | PATROLS)) != 0) {
            var sites = new ListTag();
            for (var b : village.buildings.values()) {
                var data = new CompoundTag();
                if ((mask & BOUNDS) != 0) {
                    data.put("areas", BuildingZones.saveAreas(b.areas()));
                    data.putBoolean("inner", b.complex != null);
                }
                if ((mask & DOORS) != 0)
                    data.put("entries", BuildingZones.saveEntrances(b.entrances()));
                if ((mask & BEDS) != 0) data.putLongArray("beds", packed(b.beds.stream()));
                if ((mask & JOBS) != 0) data.putLongArray("jobs", packed(b.workstations.stream()));
                if ((mask & STORAGE) != 0)
                    data.putLongArray(
                            "storage",
                            packed(
                                    Stream.concat(
                                            b.containers.stream(), b.domesticContainers.stream())));
                if ((mask & HINTS) != 0) data.putLongArray("hints", packed(b.waypoints.stream()));
                if ((mask & GRAVES) != 0
                        && b.type == BuildingType.GRAVEYARD
                        && level != null
                        && BuildingScanner.contentsLoaded(level, b)) {
                    String yard = GraveRenovation.debug(level, village.parish, b).toString();
                    if (yard.length() < 60000) {
                        data.putLong("yardId", b.framePos.asLong());
                        data.putString("yard", yard);
                    } else tag.putBoolean("truncated", true);
                }
                if ((budget -= data.sizeInBytes()) < 0) break;
                sites.add(data);
            }
            tag.put("sites", sites);
        }
        if (budget < 0) tag.putBoolean("truncated", true);
        return tag;
    }

    private static long[] packed(Stream<BlockPos> points) {
        return points.mapToLong(BlockPos::asLong).distinct().toArray();
    }
}
