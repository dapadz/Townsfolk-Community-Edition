package com.eli.townsfolk.item;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.network.survey.SurveySnapshot;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** A probe is never added to the world. Spread expensive validations over server ticks. */
@EventBusSubscriber(modid = "townsfolk")
public final class SurveyRoutes {
    private static final String PREFIX = "village.survey.";
    private static final Map<UUID, Check> CHECKS = new LinkedHashMap<>();

    private SurveyRoutes() {}

    static String pick(SurveySelection s, UseOnContext click) {
        var tag = s.draft();
        var player = s.player();
        var point = click.getClickedPos().relative(click.getClickedFace());
        switch (tag.getString("mode")) {
            case "auto_room" -> {
                return detectRoom(s, click);
            }
            case "hint" -> {
                if (s.areas().stream().noneMatch(a -> a.isInside(point))
                        || Passages.stand(player.serverLevel(), point, .6, 1.95) == null)
                    return PREFIX + "bad_hint";
                long[] before = tag.getLongArray("routeHints");
                if (before.length >= 32) return "townsfolk.survey.limit";
                if (java.util.Arrays.stream(before).anyMatch(p -> p == point.asLong()))
                    return PREFIX + "bad_hint";
                SurveyDrafts.checkpoint(player, tag);
                long[] after = java.util.Arrays.copyOf(before, before.length + 1);
                after[before.length] = point.asLong();
                tag.putLongArray("routeHints", after);
                SurveyDrafts.finish(tag);
            }
            case "route" -> {
                if (!tag.contains("routeFrom")) {
                    if (Passages.stand(player.serverLevel(), point, .6, 1.95) == null)
                        return PREFIX + "bad_hint";
                    tag.putLong("routeFrom", point.asLong());
                } else {
                    BlockPos from = BlockPos.of(tag.getLong("routeFrom"));
                    SurveyDrafts.finish(tag);
                    queue(
                            player,
                            s.village(),
                            List.of(new Target(List.of(from), click.getClickedPos(), null, null)));
                }
            }
        }
        return "";
    }

    /**
     * Preview one bounded room from the corridor side of its door. Never overwrite an existing
     * zone.
     */
    private static String detectRoom(SurveySelection s, UseOnContext ctx) {
        var world = s.player().serverLevel();
        var pos = ctx.getClickedPos();
        if (!(world.getBlockState(pos).getBlock() instanceof DoorBlock) || !s.areas().isEmpty())
            return PREFIX + "bad_room";
        var face = ctx.getClickedFace();
        if (!face.getAxis().isHorizontal()) return PREFIX + "bad_room";
        var door =
                SurveyToolItem.candidateEntrance(world, pos, face, face.getOpposite(), List.of());
        var shell =
                s.village().buildingsAt(door.inside()).stream()
                        .filter(
                                b ->
                                        b.type == BuildingType.APARTMENT_BLOCK
                                                && b.contains(door.inside()))
                        .findFirst()
                        .orElse(null);
        if (shell == null) return PREFIX + "bad_room";
        var wait = new ArrayDeque<BlockPos>();
        var seen = new HashSet<BlockPos>();
        wait.add(door.inside());
        var included = new java.util.ArrayList<BlockPos>();
        included.add(door.inside());
        while (!wait.isEmpty()) {
            var p = wait.removeFirst();
            if (!seen.add(p)) continue;
            if (seen.size() > 512 || !LoadedChunks.contains(world, p)) return PREFIX + "bad_room";
            if (world.getBlockState(p).getBlock() instanceof DoorBlock
                    || Passages.stand(world, p, .6, 1.95) == null) continue;
            if (!shell.contains(p) || !shell.ownsPointsAt(p)) return PREFIX + "bad_room";
            included.add(p);
            for (var dir : Direction.Plane.HORIZONTAL) wait.add(p.relative(dir));
        }
        // Include beds and furniture immediately along walls, even when they are not standable.
        for (var p : shell.beds)
            if (p.getY() == door.inside().getY() && seen.contains(p)) included.add(p);
        for (var p : seen)
            if (shell.ownsPointsAt(p)
                    && world.getBlockEntity(p) instanceof net.minecraft.world.Container
                    && world.getBlockState(p).is(com.eli.townsfolk.TownsfolkTags.VILLAGE_STORAGE))
                included.add(p);
        included.add(door.inside().above());
        var bounds = BoundingBox.encapsulatingPositions(included).orElseThrow();
        if (s.village().buildings.values().stream()
                .anyMatch(
                        other ->
                                other != shell
                                        && other.manual()
                                        && other.areas().stream().anyMatch(bounds::intersects)
                                        && BuildingZones.strictlyInside(
                                                other.areas(), shell.areas())))
            return PREFIX + "bad_room";
        if (!BuildingZones.strictlyInside(List.of(bounds), shell.areas())
                || bounds.getXSpan() * bounds.getZSpan() < 3
                || !SurveyToolItem.allowedArea(s.village(), bounds)) return PREFIX + "bad_room";
        var draft = s.draft();
        SurveyDrafts.checkpoint(s.player(), draft);
        draft.put("areas", BuildingZones.saveAreas(List.of(bounds)));
        draft.put("entrances", BuildingZones.saveEntrances(List.of(door)));
        draft.putString("type", BuildingType.HOUSE_MEDIUM.key());
        SurveyDrafts.finish(draft);
        return "";
    }

    static String check(SurveySelection s) {
        var id = SurveyDrafts.edit(s.draft());
        var v = s.village();
        String error = SurveySession.validate(s, false);
        if (!error.isEmpty()) return error;
        var type = BuildingType.byKey(s.draft().getString("type"));
        var areas = s.areas();
        var root =
                BuildingZones.inspect(s.player().serverLevel(), v, type, id, areas, s.entrances());
        root.waypoints =
                java.util.Arrays.stream(s.draft().getLongArray("routeHints"))
                        .mapToObj(BlockPos::of)
                        .toList();
        List<Building> rooms = new ArrayList<>();
        rooms.add(root);
        for (var b : v.buildings.values()) {
            if (!b.manual() || id != null && b.framePos.asLong() == id) continue;
            if (type == BuildingType.APARTMENT_BLOCK
                    && BuildingZones.strictlyInside(b.areas(), areas)) rooms.add(b);
            if (b.type == BuildingType.APARTMENT_BLOCK
                    && BuildingZones.strictlyInside(areas, b.areas())) root.complex = b;
        }
        List<Target> targets = new ArrayList<>();
        var doors = root.structure().entrances().stream().map(Building.Entrance::outside).toList();
        if (doors.isEmpty()) return PREFIX + "bad_hint";
        for (Building room : rooms) {
            var points = new java.util.LinkedHashSet<>(room.beds);
            points.addAll(room.containers);
            points.addAll(room.domesticContainers);
            points.addAll(room.workstations);
            points.addAll(room.seats);
            if (room != root && points.isEmpty()) points.add(room.insidePos());
            for (BlockPos p : points) targets.add(new Target(doors, p, room, root.structure()));
        }
        if (targets.isEmpty()) return PREFIX + "no_points";
        queue(s.player(), v, targets);
        return "";
    }

    private record Target(List<BlockPos> starts, BlockPos end, Building room, Building structure) {}

    private record Check(
            Village village,
            long revision,
            TownsfolkEntity probe,
            ArrayDeque<Target> todo,
            int total,
            int[] counts,
            long expires) {}

    private static void queue(ServerPlayer player, Village v, List<Target> targets) {
        var level = player.serverLevel();
        var probe = ModEntities.TOWNSFOLK.get().create(level);
        if (probe == null) return;
        probe.setVillageId(v.id);
        CHECKS.put(
                player.getUUID(),
                new Check(
                        v,
                        v.layoutRevision,
                        probe,
                        new ArrayDeque<>(targets),
                        targets.size(),
                        new int[2],
                        level.getGameTime() + Math.max(300, targets.size() * 20L)));
        packet(player, new long[0], null, true);
    }

    private static void packet(ServerPlayer p, long[] path, BlockPos problem, boolean clear) {
        var tag = new CompoundTag();
        tag.putLongArray("surveyWalk", path);
        tag.putBoolean("resetWalk", clear);
        if (problem != null) tag.putLong("problem", problem.asLong());
        PacketDistributor.sendToPlayer(p, new SurveySnapshot(tag));
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var iterator = CHECKS.entrySet().iterator();
        while (iterator.hasNext()) {
            var current = iterator.next();
            Check job = current.getValue();
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(current.getKey());
            if (player == null
                    || job.probe.level() != player.level()
                    || job.revision != job.village.layoutRevision
                    || player.level().getGameTime() > job.expires
                    || !SurveyDrafts.current(player).hasUUID("village")
                    || !job.village.id.equals(SurveyDrafts.current(player).getUUID("village"))
                    || BuildingZones.editRestriction(job.village, player, player.blockPosition())
                            != null) {
                iterator.remove();
                continue;
            }
            Target t = job.todo.getFirst();
            boolean passed = false;
            BlockPos start = t.starts.get(job.counts[0]);
            var level = player.serverLevel();
            if (LoadedChunks.contains(level, start) && LoadedChunks.contains(level, t.end)) {
                var stand = Passages.stand(level, start, .6, 1.95);
                if (stand != null) {
                    job.probe.setPos(stand.x, stand.y, stand.z);
                    job.probe.setOnGround(true);
                    var nav =
                            (com.eli.townsfolk.entity.ai.nav.RoadPathNavigation)
                                    job.probe.getNavigation();
                    nav.preview(t.structure, t.room);
                    var path = NavigationTargets.interactionPath(job.probe, t.end, t.room, 2.2);
                    if (NavigationTargets.deferred(job.probe)) continue;
                    if (path != null) {
                        long[] points = new long[path.getNodeCount()];
                        for (int i = 0; i < points.length; i++)
                            points[i] = path.getNode(i).asBlockPos().asLong();
                        packet(player, points, null, false);
                        passed = true;
                    }
                }
            }
            if (!passed && ++job.counts[0] < t.starts.size()) continue;
            if (!passed) {
                job.counts[1]++;
                packet(player, new long[0], t.end, false);
                if (job.counts[1] <= 4)
                    player.displayClientMessage(
                            Text.t(PREFIX + "route_failed", t.end.toShortString()), false);
            }
            job.counts[0] = 0;
            job.todo.removeFirst();
            if (job.todo.isEmpty()) {
                player.displayClientMessage(
                        Text.t(PREFIX + "route_result", job.total - job.counts[1], job.total),
                        false);
                iterator.remove();
            }
        }
    }

    @SubscribeEvent
    public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        CHECKS.clear();
    }
}
