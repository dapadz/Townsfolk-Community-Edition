package com.eli.townsfolk.client;

import static com.eli.townsfolk.village.book.VillageDebugData.*;

import com.eli.townsfolk.network.book.VillageActionPayload;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingZones;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * One transient view per player. Debug routes remain independent of single-resident and survey
 * previews.
 */
@EventBusSubscriber(modid = "townsfolk", value = Dist.CLIENT)
public final class VillageDebugOverlay {
    private static final UUID NONE = new UUID(0, 0);
    private static UUID village = NONE;
    private static UUID guard = NONE;
    private static ClientLevel world;
    private static int mask, next, full, age;
    private static boolean limited;
    private static VillageBoundary boundary;
    private static final List<long[]> paths = new ArrayList<>();
    private static final List<Building.Entrance> doors = new ArrayList<>();

    private record Marker(int layer, AABB box, int color) {}

    private static final Set<Marker> markers = new LinkedHashSet<>();

    private VillageDebugOverlay() {}

    public static boolean enabled() {
        return mask != 0;
    }

    public static boolean active(UUID id, int flag) {
        return village.equals(id) && (mask & flag) != 0;
    }

    public static boolean limited() {
        return limited;
    }

    public static int count(int layer) {
        int flag = 1 << layer;
        if ((mask & flag) == 0) return 0;
        if (flag == ROUTES) return paths.size();
        if (flag == PATROLS) return WatchOverlay.count(guard);
        if (flag == DOORS) return doors.size();
        if (flag == GRAVES) return GraveOverlay.count();
        if (flag == TERRITORY) return boundary == null ? 0 : 1;
        return (int) markers.stream().filter(m -> m.layer == flag).count();
    }

    public static void clear() {
        mask = next = full = age = 0;
        limited = false;
        boundary = null;
        GraveOverlay.clear();
        WatchOverlay.clear();
        guard = NONE;
        village = NONE;
        world = null;
        paths.clear();
        doors.clear();
        markers.clear();
    }

    public static void toggle(UUID id, int flag) {
        if (!id.equals(village)) clear();
        village = id;
        world = Minecraft.getInstance().level;
        mask ^= flag;
        if ((mask & PATROLS) == 0) {
            WatchOverlay.clear();
            guard = NONE;
        }
        if ((mask & GRAVES) == 0) GraveOverlay.clear();
        next = full = 0;
        if (mask == 0) clear();
    }

    public static boolean focused(UUID id, UUID resident) {
        return active(id, PATROLS) && guard.equals(resident);
    }

    /** Select a single guard or the nearest active patrol, without changing unrelated layers. */
    public static void observe(UUID id, UUID resident) {
        if (!active(id, PATROLS)) toggle(id, PATROLS);
        guard = resident;
        next = full = 0;
    }

    static void labels(
            SurveyOverlay.Outline view,
            net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers) {
        if ((mask & PATROLS) != 0
                && world == Minecraft.getInstance().level
                && !Minecraft.getInstance().options.hideGui)
            WatchOverlay.labels(view, guard, buffers);
    }

    public static void focus(UUID id, UUID resident) {
        if (focused(id, resident)) {
            toggle(id, PATROLS);
            return;
        }
        observe(id, resident);
    }

    public static void gravePreview(UUID id, long yard, JsonObject report) {
        if (!active(id, GRAVES)) {
            if (report == null) return;
            toggle(id, GRAVES);
        }
        GraveOverlay.pin(yard, report);
        next = full = 0;
    }

    public static JsonObject gravePreview(UUID id, long yard) {
        return active(id, GRAVES) ? GraveOverlay.preview(yard) : null;
    }

    @SubscribeEvent
    public static void hover(RenderGuiEvent.Post event) {
        if ((mask & GRAVES) != 0) GraveOverlay.hover(event.getGuiGraphics());
        if ((mask & PATROLS) != 0) WatchOverlay.hud(event.getGuiGraphics(), guard);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!enabled()) return;
        var mc = Minecraft.getInstance();
        if (world == null || world != mc.level || mc.player == null || ++age > 160) {
            clear();
            return;
        }
        if (--next > 0) return;
        boolean all = --full <= 0;
        int layers = all ? mask : mask & (ROUTES | PATROLS);
        if (layers != 0)
            PacketDistributor.sendToServer(
                    new VillageActionPayload(
                            village,
                            "debug",
                            guard,
                            layers
                                    | ((layers & PATROLS) != 0 && WatchDisplay.PLAN.enabled()
                                            ? PLAN
                                            : 0)));
        next = 20;
        // Repeat static requests until acknowledged. Multiple quick toggles can hit the server
        // limiter.
        if (all) full = 1;
    }

    static void receive(CompoundTag data) {
        if (!enabled()
                || !data.getUUID("debugVillage").equals(village)
                || world != Minecraft.getInstance().level
                || !world.dimension().location().toString().equals(data.getString("world"))) return;
        age = 0;
        if (data.getInt("layers") == mask) {
            full = 5;
            limited = data.getBoolean("truncated");
        }
        if (data.contains("claims")) {
            boundary =
                    new VillageBoundary(
                            BlockPos.of(data.getLong("hall")),
                            BuildingZones.loadAreas(data.getList("claims", Tag.TAG_INT_ARRAY)));
        }
        if (data.contains("paths")) {
            paths.clear();
            var routes = data.getList("paths", Tag.TAG_LONG_ARRAY);
            for (int i = 0; i < routes.size(); i++) paths.add(routes.getLongArray(i));
        }
        if ((mask & PATROLS) != 0 && data.contains("patrols")) WatchOverlay.receive(data);
        if (!data.contains("sites")) {
            limited |= data.getBoolean("truncated");
            return;
        }
        limited = data.getBoolean("truncated");
        markers.clear();
        doors.clear();
        GraveOverlay.resetSites();
        for (Tag site : data.getList("sites", Tag.TAG_COMPOUND)) {
            var b = (CompoundTag) site;
            int color = b.getBoolean("inner") ? 0xffe6a3ff : 0xffffcf65;
            for (var area : BuildingZones.loadAreas(b.getList("areas", Tag.TAG_INT_ARRAY)))
                markers.add(new Marker(BOUNDS, AABB.of(area).inflate(.02), color));
            doors.addAll(BuildingZones.loadEntrances(b.getList("entries", Tag.TAG_COMPOUND)));
            points(BEDS, b.getLongArray("beds"), 0xffff8890);
            points(JOBS, b.getLongArray("jobs"), 0xff82ddff);
            points(STORAGE, b.getLongArray("storage"), 0xffffac68);
            points(HINTS, b.getLongArray("hints"), 0xffcbadff);
            if ((mask & GRAVES) != 0 && b.contains("yard"))
                GraveOverlay.site(b.getLong("yardId"), b.getString("yard"));
        }
        GraveOverlay.rebuild();
    }

    private static void points(int flag, long[] points, int color) {
        for (long pos : points)
            markers.add(
                    new Marker(
                            flag,
                            new AABB(BlockPos.of(pos)).inflate(flag == HINTS ? -.27 : .025),
                            color));
    }

    static void draw(SurveyOverlay.Outline view) {
        if (!enabled()
                || world != Minecraft.getInstance().level
                || Minecraft.getInstance().options.hideGui) return;
        if ((mask & TERRITORY) != 0 && boundary != null) boundary.draw(view);
        if ((mask & GRAVES) != 0) GraveOverlay.draw(view);
        for (var m : markers) if ((mask & m.layer) != 0) view.box(m.box, m.color);
        if ((mask & DOORS) != 0) for (var door : doors) view.entrance(door, 0xff9affdd);
        if ((mask & ROUTES) != 0) for (var path : paths) view.path(path);
        if ((mask & PATROLS) != 0) WatchOverlay.draw(view, guard);
    }
}
