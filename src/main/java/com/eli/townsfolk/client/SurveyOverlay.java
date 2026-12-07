package com.eli.townsfolk.client;

import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.item.SurveyToolItem;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.world.LoadedChunks;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jspecify.annotations.Nullable;

/** Shows building boundaries and points selected with the survey tool. */
@EventBusSubscriber(modid = "townsfolk", value = Dist.CLIENT)
public final class SurveyOverlay {
    private static final int GOLD = 0xffffd340,
            CYAN = 0xff70f5fb,
            GREEN = 0xff59ff94,
            RED = 0xffff6048;
    private static Zone draft, pin;
    public static Integer floor;
    public static boolean borders = true, entries = true, routes = true, hints = true;
    private static long[] routeHints = {}, stalls = {};
    private static final java.util.Deque<long[]> trails = new java.util.ArrayDeque<>();
    private static final java.util.Set<BlockPos> blocked = new java.util.LinkedHashSet<>();
    private static String context = "";
    private static boolean secondPoint;

    public static void clearPaths() {
        trails.clear();
        blocked.clear();
    }

    private SurveyOverlay() {}

    // Decode the server snapshot once, without retaining its map or building catalogue.
    private record Zone(
            String dimension,
            long building,
            @Nullable BuildingType type,
            Component title,
            ItemStack icon,
            List<BoundingBox> areas,
            List<Building.Entrance> entrances,
            String mode,
            int index,
            @Nullable BlockPos corner,
            @Nullable BlockPos problem) {
        static Zone read(CompoundTag data) {
            var type = BuildingType.byKey(data.getString("type"));
            var emblem = type == null ? null : ModItems.EMBLEMS.get(type);
            Component title =
                    type == null ? Text.t("item.townsfolk.survey_tool") : type.displayName;
            if (!data.getString("name").isBlank())
                title = Text.join(data.getString("name"), " · ", title);
            return new Zone(
                    data.getString("dimension"),
                    data.getLong("building"),
                    type,
                    title,
                    emblem == null ? ModItems.SURVEY_TOOL.toStack() : emblem.toStack(),
                    BuildingZones.loadAreas(data.getList("areas", Tag.TAG_INT_ARRAY)),
                    BuildingZones.loadEntrances(data.getList("entrances", Tag.TAG_COMPOUND)),
                    data.getString("mode"),
                    data.getInt("index"),
                    data.contains("corner") ? BlockPos.of(data.getLong("corner")) : null,
                    data.contains("problem") ? BlockPos.of(data.getLong("problem")) : null);
        }

        boolean editingArea() {
            return mode.equals("replace") || mode.equals("top") || mode.equals("bottom");
        }

        Component instruction() {
            return switch (mode) {
                case "route" ->
                        Text.t(
                                secondPoint
                                        ? "village.survey.route_to"
                                        : "village.survey.route_from");
                case "stall" ->
                        Text.t(
                                type == BuildingType.GRAVEYARD
                                        ? "village.parish.pick"
                                        : "village.survey.pick_stall",
                                stalls.length);
                case "hint" -> Text.t("village.survey.pick_hint");
                case "auto_room" -> Text.t("village.survey.pick_room");
                case "corners" ->
                        Text.t(
                                corner == null
                                        ? "village.survey.hud.first"
                                        : "village.survey.hud.second");
                case "replace" ->
                        corner == null
                                ? Text.t("village.survey.hud.replace", index + 1)
                                : Text.t("village.survey.hud.second");
                case "top" -> Text.t("village.survey.hud.top", index + 1);
                case "bottom" -> Text.t("village.survey.hud.bottom", index + 1);
                case "entrances" -> Text.t("village.survey.hud.door");
                case "move" -> Text.t("village.survey.hud.move", index + 1);
                default -> Component.empty();
            };
        }
    }

    public static void receive(CompoundTag data) {
        if (data.contains("surveyWalk")) {
            if (data.getBoolean("resetWalk")) {
                clearPaths();
                routes = true;
            }
            long[] points = data.getLongArray("surveyWalk");
            if (points.length > 0) {
                if (trails.size() >= 128) trails.removeFirst();
                trails.addLast(points);
            }
            if (data.contains("problem") && blocked.size() < 256)
                blocked.add(BlockPos.of(data.getLong("problem")));
            return;
        }
        if (data.getBoolean("pin")) {
            pin =
                    pin != null
                                    && pin.building == data.getLong("building")
                                    && pin.dimension.equals(data.getString("dimension"))
                            ? null
                            : Zone.read(data);
        } else if (data.getBoolean("clear")) {
            if (pin != null && data.contains("refreshPin")) {
                CompoundTag update = data.getCompound("refreshPin");
                if (pin.building == update.getLong("building")
                        && pin.dimension.equals(update.getString("dimension")))
                    pin = update.contains("areas") ? Zone.read(update) : null;
            }
            clearPaths();
            draft = null;
            floor = null;
        } else {
            if (data.getBoolean("open")) floor = null;
            String key =
                    data.getString("dimension")
                            + "/"
                            + data.get("village")
                            + "/"
                            + data.get("edit");
            if (!key.equals(context)) clearPaths();
            context = key;
            stalls = data.getLongArray("stallSpots");
            routeHints = data.getLongArray("routeHints");
            secondPoint = data.contains("routeFrom");
            draft = Zone.read(data);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        draft = null;
        pin = null;
        VillageDebugOverlay.clear();
        clearPaths();
        floor = null;
    }

    private static boolean holdingTool(Minecraft client) {
        return client.screen == null
                && !client.options.hideGui
                && client.player != null
                && client.level != null
                && client.player.isHolding(ModItems.SURVEY_TOOL.get());
    }

    private record Aim(
            BlockPos target,
            @Nullable BoundingBox area,
            Building.@Nullable Entrance entrance,
            boolean invalid) {
        static Aim area(BlockPos target, BoundingBox box) {
            return new Aim(target, box, null, !SurveyToolItem.withinLimit(box));
        }
    }

    /**
     * A transient prediction under the crosshair. Only a new server snapshot advances the current
     * step.
     */
    private static @Nullable Aim aim(Minecraft client, Zone zone) {
        if (!(client.hitResult instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK) return null;
        BlockPos target = hit.getBlockPos();
        switch (zone.mode) {
            case "stall" -> {
                BlockPos base = target.above();
                boolean invalid =
                        hit.getDirection() != net.minecraft.core.Direction.UP
                                || zone.areas.stream()
                                        .noneMatch(a -> a.isInside(base) || a.isInside(target));
                return new Aim(base, BoundingBox.fromCorners(base, base.above()), null, invalid);
            }
            case "corners", "replace" -> {
                if (zone.corner == null) return new Aim(target, null, null, false);
                return Aim.area(target, BoundingBox.fromCorners(zone.corner, target));
            }
            case "top", "bottom" -> {
                if (zone.index < 0 || zone.index >= zone.areas.size()) return null;
                BoundingBox area = zone.areas.get(zone.index);
                int min = zone.mode.equals("bottom") ? target.getY() : area.minY();
                int max = zone.mode.equals("top") ? target.getY() : area.maxY();
                if (min > max) return new Aim(target, null, null, true);
                return Aim.area(
                        target,
                        new BoundingBox(
                                area.minX(), min, area.minZ(), area.maxX(), max, area.maxZ()));
            }
            case "entrances", "move" -> {
                var entry =
                        SurveyToolItem.candidateEntrance(
                                client.level,
                                target,
                                hit.getDirection(),
                                client.player.getDirection(),
                                zone.areas);
                var check = zone.type != null && zone.type.enclosed ? entry.inside() : entry.pos();
                boolean invalid = zone.areas.stream().noneMatch(area -> area.isInside(check));
                for (int i = 0; i < zone.entrances.size(); i++) {
                    if (zone.mode.equals("move") && i == zone.index) continue;
                    if (zone.entrances.get(i).pos().equals(entry.pos())) invalid = true;
                }
                return new Aim(entry.pos(), null, entry, invalid);
            }
            default -> {
                return null;
            }
        }
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        var client = Minecraft.getInstance();
        if (!holdingTool(client)) return;
        var graphics = event.getGuiGraphics();
        var font = client.font;
        var menu = Text.t("village.survey.hud.menu");
        int menuWidth = font.width(menu);
        int center = graphics.guiWidth() / 2;
        if (draft == null
                || !draft.dimension.equals(client.level.dimension().location().toString())) {
            graphics.fill(
                    center - menuWidth / 2 - 6, 6, center + menuWidth / 2 + 6, 23, 0xee12262e);
            graphics.drawCenteredString(font, menu, center, 10, 0xffd5eeee);
            return;
        }

        int width = Math.min(256, graphics.guiWidth() - 12);
        int x = center - width / 2;
        var stats = Text.t("village.survey.hud.stats", draft.areas.size(), draft.entrances.size());
        int menuOffset = font.width(stats) + menuWidth + 36 > width ? 11 : 0;
        var instruction = font.split(draft.instruction(), width - 12);
        var aim = aim(client, draft);
        var details = font.split(Component.literal(detail(draft, aim)), width - 12);
        int height = 28 + menuOffset + (instruction.size() + details.size()) * 11;
        graphics.fillGradient(x, 6, x + width, 6 + height, 0xf21d343e, 0xee0e212a);
        graphics.renderOutline(x, 6, width, height, 0xff5d7d82);
        graphics.renderFakeItem(draft.icon, x + 5, 11);
        String title = draft.title.getString();
        int available = width - 31;
        if (font.width(title) > available)
            title = font.plainSubstrByWidth(title, available - font.width("…")) + "…";
        graphics.drawString(font, title, x + 25, 10, 0xfff0f3ea, false);
        graphics.drawString(font, stats, x + 25, 21, 0xffb0c5c6, false);
        graphics.drawString(
                font, menu, x + width - menuWidth - 6, 21 + menuOffset, 0xff98e1dc, false);
        int y = 33 + menuOffset;
        for (var line : instruction) {
            graphics.drawString(font, line, x + 6, y, 0xffffd681, false);
            y += 11;
        }
        int color =
                aim != null
                        ? (aim.invalid ? RED : CYAN)
                        : (draft.problem == null ? 0xffb0c5c6 : RED);
        for (var line : details) {
            graphics.drawString(font, line, x + 6, y, color, false);
            y += 11;
        }
    }

    private static String detail(Zone zone, @Nullable Aim aim) {
        if (aim == null) {
            if (zone.corner != null) return "A  " + zone.corner.toShortString();
            if (zone.problem != null) return "!  " + zone.problem.toShortString();
            return floor == null ? "" : Text.t("village.upgrade.ui.floor", floor).getString();
        }
        String point =
                zone.corner != null
                        ? "A  " + zone.corner.toShortString()
                        : aim.target.toShortString();
        if (aim.area == null) return point;
        var area = aim.area;
        return point
                + "   ·   "
                + area.getXSpan()
                + " × "
                + area.getZSpan()
                + " · Y "
                + area.minY()
                + "–"
                + area.maxY();
    }

    @SubscribeEvent
    public static void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var client = Minecraft.getInstance();
        if (client.level == null) return;
        String dimension = client.level.dimension().location().toString();
        boolean showPin = pin != null && pin.dimension.equals(dimension);
        boolean showDraft =
                draft != null && holdingTool(client) && draft.dimension.equals(dimension);
        var route = ResidentRoutePreview.worldRoute();
        if (!showPin && !showDraft && route == null && !VillageDebugOverlay.enabled()) return;
        var buffers = client.renderBuffers().bufferSource();
        var view =
                new Outline(
                        event.getPoseStack(),
                        buffers.getBuffer(RenderType.lines()),
                        event.getCamera().getPosition());
        VillageDebugOverlay.draw(view);
        if (showPin) view.zone(pin, null, true);
        if (route != null) view.path(route);
        if (showDraft) {
            view.zone(draft, floor, false);
            for (long packed : stalls) {
                BlockPos point = BlockPos.of(packed);
                if (floor == null || Math.abs(floor - point.getY()) <= 1)
                    view.box(new AABB(point).expandTowards(0, 1, 0).deflate(.04), GOLD);
            }
            if (hints)
                for (long packed : routeHints) {
                    BlockPos point = BlockPos.of(packed);
                    view.box(new AABB(point).deflate(.28), GOLD);
                }
            if (routes) {
                for (long[] path : trails) view.path(path);
                for (BlockPos point : blocked) view.box(new AABB(point).inflate(.045), RED);
            }
            Aim aim = aim(client, draft);
            if (aim != null) {
                int color = aim.invalid ? RED : CYAN;
                if (aim.area != null) view.box(AABB.of(aim.area).inflate(.035), color);
                if ((draft.mode.equals("top") || draft.mode.equals("bottom"))
                        && draft.index >= 0
                        && draft.index < draft.areas.size()) {
                    var area = draft.areas.get(draft.index);
                    double y = aim.target.getY() + (draft.mode.equals("top") ? 1 : 0);
                    view.box(
                            new AABB(
                                            area.minX(),
                                            y,
                                            area.minZ(),
                                            area.maxX() + 1,
                                            y,
                                            area.maxZ() + 1)
                                    .inflate(.03),
                            color);
                }
                if (aim.entrance != null) view.entrance(aim.entrance, color);
                else view.box(new AABB(aim.target).inflate(.04), color);
            }
        }
        buffers.endBatch(RenderType.lines());
        VillageDebugOverlay.labels(view, buffers);
    }

    record Outline(PoseStack pose, VertexConsumer lines, Vec3 camera) {
        void path(long[] points) {
            Vec3 previous = null;
            for (long packed : points) {
                var point = BlockPos.of(packed);
                Vec3 here = Vec3.atBottomCenterOf(point).add(0, .18, 0).subtract(camera);
                if (previous != null && previous.distanceToSqr(here) > .01) {
                    int color = Math.abs(here.y - previous.y) > .45 ? CYAN : GREEN;
                    line(previous, here, color);
                    var dir = here.subtract(previous).normalize();
                    chevron(here, dir, new Vec3(dir.z, 0, -dir.x).scale(.15), color);
                }
                previous = here;
            }
        }

        void zone(Zone zone, @Nullable Integer floor, boolean pinned) {
            if (pinned || borders)
                for (int i = 0; i < zone.areas.size(); i++) {
                    var area = zone.areas.get(i);
                    if (floor != null && (floor < area.minY() || floor > area.maxY())) continue;
                    var box = AABB.of(area);
                    if (floor != null)
                        box = new AABB(box.minX, floor, box.minZ, box.maxX, floor + 1, box.maxZ);
                    int color =
                            pinned
                                    ? 0xffffd1ff
                                    : zone.editingArea() && i != zone.index ? 0xff89acb7 : GOLD;
                    box(box.inflate(.015), color);
                }
            if (pinned || entries)
                for (int i = 0; i < zone.entrances.size(); i++) {
                    var entrance = zone.entrances.get(i);
                    if (floor != null && Math.abs(floor - entrance.pos().getY()) > 1) continue;
                    entrance(entrance, zone.mode.equals("move") && i == zone.index ? GOLD : GREEN);
                }
            if (zone.corner != null) box(new AABB(zone.corner).inflate(.025), GOLD);
            if (zone.problem != null) box(new AABB(zone.problem).inflate(.05), RED);
        }

        void box(AABB bounds, int color) {
            LevelRenderer.renderLineBox(
                    pose,
                    lines,
                    bounds.move(-camera.x, -camera.y, -camera.z),
                    (color >> 16 & 255) / 255f,
                    (color >> 8 & 255) / 255f,
                    (color & 255) / 255f,
                    1f);
        }

        void entrance(Building.Entrance entry, int color) {
            BlockPos pos = entry.pos();
            var level = Minecraft.getInstance().level;
            boolean door =
                    LoadedChunks.contains(level, pos)
                            && level.getBlockState(pos).getBlock() instanceof DoorBlock;
            box(new AABB(pos).expandTowards(0, door ? 1 : 0, 0).inflate(.025), color);
            Vec3 start = Vec3.atCenterOf(entry.outside()).subtract(camera);
            Vec3 tip = Vec3.atCenterOf(entry.inside()).subtract(camera);
            Vec3 direction = tip.subtract(start).normalize();
            Vec3 side = new Vec3(direction.z, 0, -direction.x).scale(.3);
            line(start, tip, color);
            // The first chevron stays visible even when looking at a closed door from outside.
            chevron(start.add(direction.scale(.45)), direction, side, color);
            chevron(tip, direction, side, color);
        }

        void chevron(Vec3 tip, Vec3 direction, Vec3 side, int color) {
            Vec3 stem = tip.subtract(direction.scale(.42));
            line(stem.add(side), tip, color);
            line(stem.subtract(side), tip, color);
        }

        void line(Vec3 from, Vec3 to, int color) {
            var normal = to.subtract(from).normalize().toVector3f();
            lines.addVertex(pose.last(), from.toVector3f())
                    .setColor(color)
                    .setNormal(pose.last(), normal.x, normal.y, normal.z);
            lines.addVertex(pose.last(), to.toVector3f())
                    .setColor(color)
                    .setNormal(pose.last(), normal.x, normal.y, normal.z);
        }
    }
}
