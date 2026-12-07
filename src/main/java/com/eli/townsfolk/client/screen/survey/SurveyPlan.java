package com.eli.townsfolk.client.screen.survey;

import static com.eli.townsfolk.client.screen.PanelUi.*;

import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import java.util.ArrayList;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * North-up projection of a survey. New geometry, Y coordinates and entrances always come from the
 * world.
 */
final class SurveyPlan {
    interface Listener {
        void selectArea(int index);

        void selectDoor(int index);

        void adjust(int index, int minDx, int minDz, int maxDx, int maxDz);
    }

    private record Neighbour(List<BoundingBox> areas, String name) {}

    private record Handle(int x, int z, int edges) {}

    private enum Marker {
        BED,
        STORAGE,
        WORK,
        CROP
    }

    private static final int WEST = 1, EAST = 2, NORTH = 4, SOUTH = 8, MOVE = 15;
    private static final int MINT = 0xff79ffda, DOOR = 0xff93ff99;
    private final Listener listener;
    private final List<Neighbour> neighbours = new ArrayList<>();
    private final Terrain terrain = new Terrain();
    private List<BoundingBox> areas = List.of();
    private List<Building.Entrance> doors = List.of();
    private ListTag areaNames, doorNames;
    private long[] stalls = {};
    private long[] beds, storage, work;
    private boolean farm;
    private BlockPos corner, problem;
    boolean grid = true, nearby = true, names = true, objects = true;

    private Box view = new Box(0, 0, 0, 0);
    private Integer floor;
    private double cx, cz, scale = 5;
    private boolean fitPending = true, editing;
    private int selected = -1;
    private int button = -1, edges, hitArea, hitDoor;
    private double startX, startY, originX, originZ;
    private boolean moved;
    private BoundingBox preview;

    SurveyPlan(Listener listener) {
        this.listener = listener;
    }

    void update(CompoundTag data, boolean reset) {
        cancelDrag();
        areas = BuildingZones.loadAreas(data.getList("areas", Tag.TAG_INT_ARRAY));
        stalls = data.getLongArray("stallSpots");
        doors = BuildingZones.loadEntrances(data.getList("entrances", Tag.TAG_COMPOUND));
        areaNames = data.getList("areaNames", Tag.TAG_STRING);
        doorNames = data.getList("doorNames", Tag.TAG_STRING);
        beds = data.getLongArray("bedPositions");
        storage = data.getLongArray("storagePositions");
        work = data.getLongArray("workPositions");
        farm = data.contains("plots");
        corner = data.contains("corner") ? BlockPos.of(data.getLong("corner")) : null;
        problem = data.contains("problem") ? BlockPos.of(data.getLong("problem")) : null;
        neighbours.clear();
        for (var entry : data.getList("buildings", Tag.TAG_COMPOUND)) {
            CompoundTag b = (CompoundTag) entry;
            if (data.contains("edit") && b.getLong("id") == data.getLong("edit")) continue;
            String name = b.getString("name");
            BuildingType type = BuildingType.byKey(b.getString("type"));
            if (name.isBlank() && type != null) name = type.displayName.getString();
            neighbours.add(
                    new Neighbour(
                            BuildingZones.loadAreas(b.getList("areas", Tag.TAG_INT_ARRAY)), name));
        }
        if (reset) fit();
    }

    void fit() {
        cancelDrag();
        fitPending = true;
    }

    private void fitView() {
        var xs = new IntSummaryStatistics();
        var zs = new IntSummaryStatistics();
        for (BoundingBox b : areas) {
            xs.accept(b.minX());
            xs.accept(b.maxX());
            zs.accept(b.minZ());
            zs.accept(b.maxZ());
        }
        for (var d : doors) {
            xs.accept(d.pos().getX());
            zs.accept(d.pos().getZ());
        }
        if (corner != null) {
            xs.accept(corner.getX());
            zs.accept(corner.getZ());
        }
        if (problem != null) {
            xs.accept(problem.getX());
            zs.accept(problem.getZ());
        }
        if (xs.getCount() == 0) {
            var player = Minecraft.getInstance().player;
            center(player == null ? BlockPos.ZERO : player.blockPosition());
            scale = 5;
        } else {
            cx = (xs.getMin() + xs.getMax() + 1) / 2d;
            cz = (zs.getMin() + zs.getMax() + 1) / 2d;
            scale =
                    Math.clamp(
                            Math.min(
                                    (view.w() - 24d) / (xs.getMax() - xs.getMin() + 5),
                                    (view.h() - 24d) / (zs.getMax() - zs.getMin() + 5)),
                            .05,
                            28);
        }
        fitPending = false;
    }

    void center(BlockPos pos) {
        cancelDrag();
        cx = pos.getX() + .5;
        cz = pos.getZ() + .5;
        fitPending = false;
    }

    private double midX() {
        return view.x() + view.w() * .5;
    }

    private double midY() {
        return view.y() + view.h() * .5;
    }

    private int sx(double x) {
        return (int) Math.round(midX() + (x - cx) * scale);
    }

    private int sy(double z) {
        return (int) Math.round(midY() + (z - cz) * scale);
    }

    private int px(BlockPos p) {
        return sx(p.getX() + .5);
    }

    private int py(BlockPos p) {
        return sy(p.getZ() + .5);
    }

    private int worldX(double x) {
        return (int) Math.floor(cx + (x - midX()) / scale);
    }

    private int worldZ(double y) {
        return (int) Math.floor(cz + (y - midY()) / scale);
    }

    private boolean visible(BlockPos pos) {
        return pos != null && (floor == null || floor == pos.getY());
    }

    private boolean visible(BoundingBox b) {
        return floor == null || b.minY() <= floor && floor <= b.maxY();
    }

    // BoundingBox is inclusive. Draw the far edge one block past max, including for negative
    // coordinates.
    private Box project(BoundingBox b) {
        int x = sx(b.minX()), y = sy(b.minZ());
        return new Box(x, y, Math.max(1, sx(b.maxX() + 1) - x), Math.max(1, sy(b.maxZ() + 1) - y));
    }

    void render(
            GuiGraphics g,
            Font font,
            int x,
            int y,
            int width,
            int height,
            int mouseX,
            int mouseY,
            int selectedArea,
            int selectedDoor,
            boolean editing,
            Integer floor) {
        if (width <= 0 || height <= 0) return;
        Box next = new Box(x, y, width, height);
        if (!view.equals(next)
                || !Objects.equals(this.floor, floor)
                || selected != selectedArea
                || this.editing != editing) cancelDrag();
        view = next;
        this.floor = floor;
        this.editing = editing;
        selected = selectedArea;
        if (fitPending) fitView();
        var pose = g.pose().last().pose();
        g.enableScissor(
                Math.round(x * pose.m00() + pose.m30()),
                Math.round(y * pose.m11() + pose.m31()),
                Math.round(view.right() * pose.m00() + pose.m30()),
                Math.round(view.bottom() * pose.m11() + pose.m31()));
        try {
            g.fill(x, y, view.right(), view.bottom(), 0xff20363f);
            terrain.paint(g);
            if (grid && scale >= 5) {
                for (int i = worldX(x); sx(i) < view.right(); i++)
                    g.fill(sx(i), y, sx(i) + 1, view.bottom(), 0x33091b1e);
                for (int j = worldZ(y); sy(j) < view.bottom(); j++)
                    g.fill(x, sy(j), view.right(), sy(j) + 1, 0x33091b1e);
            }
            if (nearby)
                for (var building : neighbours) {
                    boolean labelled = false;
                    for (var b : building.areas)
                        if (visible(b)) {
                            Box r = project(b);
                            if (r.intersect(view).w() <= 0 || r.intersect(view).h() <= 0) continue;
                            outline(g, r, 0xb5e0e5d7);
                            if (!labelled
                                    && names
                                    && !building.name.isBlank()
                                    && r.h() >= 16
                                    && r.w() > 25) {
                                label(
                                        g,
                                        font,
                                        font.plainSubstrByWidth(building.name, r.w() - 6),
                                        r.x() + r.w() / 2,
                                        r.y() + 9,
                                        MUTED);
                                labelled = true;
                            }
                        }
                }
            if (objects) {
                markers(g, work, farm ? Marker.CROP : Marker.WORK);
                markers(g, beds, Marker.BED);
                markers(g, storage, Marker.STORAGE);
            }
            int hover = areaAt(mouseX, mouseY);
            for (int i = 0; i < areas.size(); i++)
                if (i != selected) drawArea(g, font, i, hover == i);
            if (selected >= 0 && selected < areas.size()) drawArea(g, font, selected, true);
            var player = Minecraft.getInstance().player;
            if (player != null && visible(player.blockPosition())) {
                int mx = sx(player.getX()), my = sy(player.getZ());
                g.fill(mx - 3, my - 3, mx + 4, my + 4, DARK);
                g.fill(mx - 2, my - 2, mx + 3, my + 3, 0xfffefefe);
            }
            int over = doorAt(mouseX, mouseY);
            for (int i = 0; i < doors.size(); i++)
                if (i != selectedDoor) drawDoor(g, font, i, over == i);
            if (selectedDoor >= 0 && selectedDoor < doors.size())
                drawDoor(g, font, selectedDoor, true);
            for (int i = 0; i < stalls.length; i++) {
                BlockPos spot = BlockPos.of(stalls[i]);
                if (visible(spot)) label(g, font, "" + (i + 1), px(spot), py(spot), GOLD);
            }
            if (visible(corner)) label(g, font, "A", px(corner), py(corner), GOLD);
            if (visible(problem)) {
                int mx = px(problem), my = py(problem);
                outline(g, new Box(mx - 7, my - 7, 15, 15), RED);
                label(g, font, "!", mx, my, RED);
            }
            label(g, font, tr("village.survey.north") + " ↑", x + 16, y + 10, LIGHT);
            scaleBar(g, font);
            if (view.has(mouseX, mouseY)) {
                String s = "X " + worldX(mouseX) + "   Z " + worldZ(mouseY);
                label(g, font, s, x + 7 + font.width(s) / 2, view.bottom() - 10, LIGHT);
            }
        } finally {
            g.disableScissor();
        }
    }

    private void scaleBar(GuiGraphics g, Font font) {
        int blocks = 2;
        while (blocks * scale < 20) blocks *= 2;
        int w = (int) Math.round(scale * blocks);
        String s = tr("village.survey.map_scale", blocks);
        int x = view.right() - font.width(s) - 7, y = view.bottom() - 10;
        if (x - w < view.x() + 120) return;
        g.fill(x - w - 9, y - 6, view.right() - 4, y + 6, 0xe509191e);
        g.fill(x - w - 6, y, x - 5, y + 1, LIGHT);
        g.fill(x - w - 6, y - 3, x - w - 5, y, LIGHT);
        g.fill(x - 6, y - 3, x - 5, y, LIGHT);
        g.drawString(font, s, x, y - 4, LIGHT, false);
    }

    private static void outline(GuiGraphics g, Box r, int color) {
        g.renderOutline(r.x(), r.y(), r.w(), r.h(), color);
    }

    private static void label(GuiGraphics g, Font font, String s, int x, int y, int color) {
        int left = x - font.width(s) / 2;
        g.fill(left - 3, y - 6, left + font.width(s) + 3, y + 6, 0xe509191e);
        g.drawString(font, s, left, y - 4, color, false);
    }

    private void drawArea(GuiGraphics g, Font font, int i, boolean focused) {
        boolean active = selected == i;
        BoundingBox b = active && preview != null ? preview : areas.get(i);
        if (!visible(b)) return;
        Box r = project(b);
        int color = active ? MINT : focused ? GOLD : LIGHT;
        g.fill(
                r.x(),
                r.y(),
                r.right(),
                r.bottom(),
                active ? 0x4325d4bd : focused ? 0x3cfff399 : 0x2294cfe6);
        outline(g, r.inset(-1), DARK);
        outline(g, r, color);
        if (active && r.w() > 5 && r.h() > 5) outline(g, r.inset(1), color);
        if (names && (active || r.w() >= 13 && r.h() >= 14)) {
            String name = areaNames.getString(i);
            String s = name.isBlank() ? tr("village.survey.area_num", i + 1) : (i + 1) + " " + name;
            if (font.width(s) > r.w() - 10) s = Integer.toString(i + 1);
            int labelY = r.y() + r.h() / 2;
            var player = Minecraft.getInstance().player;
            if (player != null
                    && r.h() >= 48
                    && r.has(sx(player.getX()), sy(player.getZ()))
                    && Math.abs(labelY - sy(player.getZ())) < 12) labelY -= 14;
            label(g, font, s, r.x() + r.w() / 2, labelY, color);
        }
        if (editing && active)
            for (Handle h : handles(r)) {
                g.fill(h.x - 3, h.z - 3, h.x + 4, h.z + 4, DARK);
                g.fill(h.x - 2, h.z - 2, h.x + 3, h.z + 3, edges == h.edges ? GOLD : INK);
            }
    }

    private void drawDoor(GuiGraphics g, Font font, int i, boolean focused) {
        var door = doors.get(i);
        if (!visible(door.pos())) return;
        int x = px(door.pos()), y = py(door.pos());
        int dx = -door.facing().getStepX(), dz = -door.facing().getStepZ();
        g.fill(x - 6, y - 6, x + 7, y + 7, DARK);
        if (focused) outline(g, new Box(x - 7, y - 7, 15, 15), GOLD);
        for (int k = -4; k <= 4; k++) {
            int w = k < 0 ? 1 : 4 - k;
            int a = x + dx * k, b = y + dz * k;
            int hw = Math.abs(dz) * w, hh = Math.abs(dx) * w;
            g.fill(a - hw, b - hh, a + hw + 1, b + hh + 1, DOOR);
        }
        if (names && (focused || scale >= 6)) {
            String name = doorNames.getString(i);
            String s =
                    (i + 1)
                            + (name.isBlank()
                                    ? ""
                                    : " " + font.plainSubstrByWidth(name, view.w() / 3));
            label(g, font, s, x, y < view.y() + 24 ? y + 16 : y - 16, DOOR);
        }
    }

    private void markers(GuiGraphics g, long[] positions, Marker kind) {
        int color =
                switch (kind) {
                    case BED -> 0xff77bcff;
                    case STORAGE -> 0xffec9c37;
                    case WORK -> LIGHT;
                    case CROP -> 0xffffe580;
                };
        for (long packed : positions) {
            BlockPos p = BlockPos.of(packed);
            if (!visible(p)) continue;
            int x = px(p), y = py(p);
            if (!view.has(x, y)) continue;
            if (scale < 11) {
                if (kind == Marker.CROP && scale < 5) continue;
                g.fill(x - 2, y - 2, x + 3, y + 3, DARK);
                g.fill(x - 1, y - 1, x + 2, y + 2, color);
                continue;
            }
            if (kind == Marker.CROP) {
                for (int i = -3; i <= 3; i += 3) {
                    int top = i == 0 ? y - 4 : y - 2;
                    g.fill(x + i - 1, top, x + i + 2, y + 4, 0xff745e25);
                    g.fill(x + i - 1, top, x + i + 1, top + 4, color);
                }
                continue;
            }
            g.fill(x - 5, y - 4, x + 6, y + 5, DARK);
            g.fill(x - 4, y - 3, x + 5, y + 4, color);
            if (kind == Marker.STORAGE) {
                g.fill(x - 4, y - 1, x + 5, y, DARK);
                g.fill(x - 1, y - 1, x + 2, y + 2, INK);
            } else if (kind == Marker.BED) {
                g.fill(x - 4, y - 3, x - 1, y + 4, INK);
                g.fill(x - 4, y + 2, x + 5, y + 4, 0xff84522e);
            } else {
                g.fill(x - 4, y, x + 5, y + 1, LINE);
                g.fill(x, y - 3, x + 1, y + 4, LINE);
            }
        }
    }

    private static List<Handle> handles(Box r) {
        var result = new ArrayList<Handle>(8);
        for (int i = 0; i <= 2; i++)
            for (int j = 0; j <= 2; j++) {
                if (i == 1 && (j == 1 || r.w() < 22) || j == 1 && r.h() < 22) continue;
                int bits =
                        (i == 0 ? WEST : i == 2 ? EAST : 0) | (j == 0 ? NORTH : j == 2 ? SOUTH : 0);
                result.add(new Handle(r.x() + i * r.w() / 2, r.y() + j * r.h() / 2, bits));
            }
        return result;
    }

    private int areaAt(double x, double y) {
        int hit = -1;
        for (int i = areas.size() - 1; i >= 0; i--) {
            BoundingBox area = areas.get(i);
            if (visible(area) && project(area).has(x, y)) {
                if (i == selected) return i;
                if (hit < 0) hit = i;
            }
        }
        return hit;
    }

    private int doorAt(double x, double y) {
        int hit = -1;
        double best = 8;
        for (int i = 0; i < doors.size(); i++) {
            BlockPos p = doors.get(i).pos();
            if (!visible(p)) continue;
            double distance = Math.max(Math.abs(x - px(p)), Math.abs(y - py(p)));
            if (distance < best) {
                hit = i;
                best = distance;
            }
        }
        return hit;
    }

    boolean press(double x, double y, int button) {
        if (!view.has(x, y) || button != 0 && button != 2 || this.button >= 0) return false;
        this.button = button;
        startX = x;
        startY = y;
        originX = cx;
        originZ = cz;
        hitArea = areaAt(x, y);
        hitDoor = doorAt(x, y);
        if (button == 0
                && editing
                && selected >= 0
                && selected < areas.size()
                && visible(areas.get(selected))) {
            double best = 5;
            for (Handle h : handles(project(areas.get(selected)))) {
                double d = Math.max(Math.abs(x - h.x), Math.abs(y - h.z));
                if (d < best) {
                    edges = h.edges;
                    best = d;
                }
            }
            if (edges == 0 && hitArea == selected && hitDoor < 0) edges = MOVE;
        }
        return true;
    }

    boolean drag(double x, double y, int button) {
        if (this.button < 0 || this.button != button) return false;
        if (!moved && Math.abs(x - startX) < 2 && Math.abs(y - startY) < 2) return true;
        moved = true;
        if (edges == 0) {
            cx = originX - (x - startX) / scale;
            cz = originZ - (y - startY) / scale;
        } else {
            BoundingBox b = areas.get(selected);
            int dx = Math.clamp(Math.round((x - startX) / scale), -255, 255);
            int dz = Math.clamp(Math.round((y - startY) / scale), -255, 255);
            if (edges != MOVE) {
                if ((edges & WEST) != 0) dx = Math.clamp(dx, b.getXSpan() - 256, b.getXSpan() - 1);
                if ((edges & EAST) != 0) dx = Math.clamp(dx, 1 - b.getXSpan(), 256 - b.getXSpan());
                if ((edges & NORTH) != 0) dz = Math.clamp(dz, b.getZSpan() - 256, b.getZSpan() - 1);
                if ((edges & SOUTH) != 0) dz = Math.clamp(dz, 1 - b.getZSpan(), 256 - b.getZSpan());
            }
            preview =
                    new BoundingBox(
                            b.minX() + ((edges & WEST) == 0 ? 0 : dx),
                            b.minY(),
                            b.minZ() + ((edges & NORTH) == 0 ? 0 : dz),
                            b.maxX() + ((edges & EAST) == 0 ? 0 : dx),
                            b.maxY(),
                            b.maxZ() + ((edges & SOUTH) == 0 ? 0 : dz));
        }
        return true;
    }

    boolean release(double x, double y, int button) {
        if (!drag(x, y, button)) return false;
        // Outside releases cancel corrections. Only a server snapshot replaces the original box.
        boolean click = button == 0 && !moved && view.has(x, y);
        BoundingBox change = preview;
        cancelDrag();
        if (click) {
            if (hitDoor >= 0) listener.selectDoor(hitDoor);
            else if (hitArea >= 0) listener.selectArea(hitArea);
        } else if (change != null && view.has(x, y)) {
            BoundingBox b = areas.get(selected);
            if (!change.equals(b))
                listener.adjust(
                        selected,
                        change.minX() - b.minX(),
                        change.minZ() - b.minZ(),
                        change.maxX() - b.maxX(),
                        change.maxZ() - b.maxZ());
        }
        return true;
    }

    void cancelDrag() {
        button = -1;
        moved = false;
        edges = 0;
        preview = null;
    }

    void zoom(double factor) {
        if (button < 0) scale = Math.clamp(scale * factor, .05, 40);
    }

    boolean scroll(double x, double y, double delta) {
        if (!view.has(x, y)) return false;
        double old = scale;
        zoom(Math.pow(1.25, delta));
        cx += (x - midX()) * (1 / old - 1 / scale);
        cz += (y - midY()) * (1 / old - 1 / scale);
        return true;
    }

    /**
     * Cache world-aligned samples with a margin for panning. Never request chunks outside the
     * client cache.
     */
    private final class Terrain {
        private int x0, z0, stride, w, h;
        private int[] colors;
        private long sampled;
        private Integer slice;

        void paint(GuiGraphics g) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) return;
            int step = 1;
            while (step * scale * 128 < Math.max(view.w(), view.h())) step *= 2;
            int left = worldX(view.x()),
                    top = worldZ(view.y()),
                    right = worldX(view.right()),
                    bottom = worldZ(view.bottom());
            if (colors == null
                    || stride != step
                    || !Objects.equals(slice, floor)
                    || level.getGameTime() - sampled >= 40
                    || left < x0
                    || top < z0
                    || right >= x0 + w * stride
                    || bottom >= z0 + h * stride) {
                stride = step;
                slice = floor;
                sampled = level.getGameTime();
                x0 = (Math.floorDiv(left, step) - 8) * step;
                z0 = (Math.floorDiv(top, step) - 8) * step;
                w = (right - x0) / step + 9;
                h = (bottom - z0) / step + 9;
                colors = new int[w * h];
                for (int j = 0; j < h; j++)
                    for (int i = 0; i < w; i++) {
                        colors[j * w + i] = sample(level, x0 + i * step, z0 + j * step);
                    }
            }
            for (int j = (top - z0) / stride; j <= (bottom - z0) / stride; j++) {
                int y = sy(z0 + j * stride), end = sy(z0 + (j + 1) * stride);
                int i = (left - x0) / stride, last = (right - x0) / stride;
                while (i <= last) {
                    int start = i, color = colors[j * w + i++];
                    while (i <= last && colors[j * w + i] == color) i++;
                    if (color != 0)
                        g.fill(sx(x0 + start * stride), y, sx(x0 + i * stride), end, color);
                }
            }
        }

        private int sample(ClientLevel level, int x, int z) {
            if (!level.hasChunk(x >> 4, z >> 4)) return 0;
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            if (slice != null) top = Math.min(slice, top);
            for (int y = top; y >= top - 3 && y >= level.getMinBuildHeight(); y--) {
                BlockPos p = new BlockPos(x, y, z);
                var state = level.getBlockState(p);
                int rgb = state.getMapColor(level, p).col;
                if (state.getBlock() instanceof CropBlock crop)
                    rgb = state.is(Blocks.WHEAT) && crop.isMaxAge(state) ? 0xe9c961 : 0x75b548;
                if (state.is(Blocks.DIRT_PATH)) rgb = 0xd9b378;
                if (rgb == 0) continue;
                int north =
                        slice == null && level.hasChunk(x >> 4, (z - stride) >> 4)
                                ? level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z - stride) - 1
                                : y;
                int variation = stride == 1 ? ((x * 1327 ^ z * 7651) & 31) - 15 : 0;
                int shade = Math.clamp(200 + (y - north) * 21 + variation, 136, 244);
                return 0xff000000
                        | ((rgb & 0xff00ff) * shade >>> 8 & 0xff00ff)
                        | ((rgb & 0xff00) * shade >>> 8 & 0xff00);
            }
            return 0;
        }
    }
}
