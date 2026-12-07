package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.client.screen.PanelButtons;
import com.eli.townsfolk.client.screen.PanelUi;
import com.eli.townsfolk.client.screen.TownsfolkInfoScreen;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.book.VillageTerrain;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/**
 * Local terrain around the resident being inspected, including visitors without a village ledger.
 */
public final class ResidentMapScreen extends Screen {
    private final TownsfolkInfoScreen parent;
    private final TownsfolkEntity resident;
    private final Terrain terrain = new Terrain();
    private final PanelButtons buttons = new PanelButtons(this::addWidget);
    private int zoom = 2;
    private int offsetX, offsetZ;
    private Box card, map;
    private PanelUi ui;

    public ResidentMapScreen(TownsfolkInfoScreen parent, TownsfolkEntity resident) {
        super(Component.literal(resident.getFullName()));
        this.parent = parent;
        this.resident = resident;
    }

    public void updateProfile(JsonObject row) {
        parent.updateProfile(row);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void tick() {
        parent.tick();
    }

    @Override
    protected void init() {
        int w = Math.min(width - 12, 632), h = Math.min(height - 12, 378);
        card = new Box((width - w) / 2, (height - h) / 2, w, h);
        map = new Box(card.x() + 5, card.y() + 28, card.w() - 10, card.h() - 56);
        buttons.reset();
        ui = null;
        controls();
    }

    private void button(Box rect, String label, Runnable action) {
        if (ui == null) buttons.control(rect, label, action);
        else ui.button(rect, label, false, action);
    }

    private void controls() {
        buttons.begin();
        int y = card.bottom() - 23;
        button(new Box(card.x() + 5, y, 76, 18), tr("gui.back"), this::onClose);
        button(new Box(card.right() - 45, y, 18, 18), "−", zoom > 1 ? () -> zoom-- : null);
        button(new Box(card.right() - 24, y, 18, 18), "+", zoom < 8 ? () -> zoom++ : null);
        button(
                new Box(card.right() - 130, y, 82, 18),
                tr("village.book.center"),
                () -> {
                    offsetX = 0;
                    offsetZ = 0;
                });
        buttons.finish();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        zoom = Math.clamp(zoom + (int) Math.signum(vertical), 1, 8);
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button != 0 || !map.has(x, y)) return false;
        offsetX = Math.clamp(offsetX + (int) Math.round(dx), -map.w(), map.w());
        offsetZ = Math.clamp(offsetZ + (int) Math.round(dy), -map.h(), map.h());
        return true;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0x99040e13);
        ui = new PanelUi(g, font, mx, my, new HashMap<>(), 1, buttons::control);
        ui.panel(card);
        String location = resident.blockPosition().toShortString();
        ui.item("minecraft:map", card.x() + 7, card.y() + 6, 16);
        ui.text(
                title.getString(),
                card.x() + 28,
                card.y() + 10,
                card.w() - font.width(location) - 46,
                INK);
        ui.text(
                location,
                card.right() - font.width(location) - 9,
                card.y() + 10,
                font.width(location),
                GOLD);
        terrain.draw(ui, map, resident, parent.profileData(), zoom, offsetX, offsetZ);
        int x = card.x() + 92, y = card.bottom() - 19;
        String[] legend = {
            tr("village.profile.you"),
            tr("village.book.people.home"),
            tr(resident.isChild() ? "village.book.people.school" : "village.book.people.work")
        };
        for (int i = 0; i < legend.length; i++) {
            String label = legend[i];
            if (x + font.width(label) + 16 > card.right() - 132) break;
            int color = i == 0 ? CYAN : i == 1 ? GREEN : GOLD;
            ui.fill(new Box(x, y + 2, 5, 5), color);
            ui.text(label, x + 8, y, font.width(label), MUTED);
            x += font.width(label) + 16;
        }
        controls();
        if (!ui.tooltip.isEmpty())
            g.renderTooltip(
                    font,
                    font.split(Component.literal(ui.tooltip), Math.min(260, width - 20)),
                    mx,
                    my);
    }

    /** Inset and full view share marker positions and only sample already loaded chunks. */
    public static final class Terrain {
        private record Tile(int loaded, int[] colours) {}

        private final Map<ChunkPos, Tile> tiles = new HashMap<>();
        private long lastRefresh, lastChunkCheck;

        // A map tile covers four chunks, which can arrive separately while the card is open.
        private static int loadedChunks(Level level, ChunkPos tile) {
            int loaded = 0;
            for (int i = 0; i < 4; i++) {
                if (level.hasChunk(tile.x * 2 + i % 2, tile.z * 2 + i / 2)) loaded |= 1 << i;
            }
            return loaded;
        }

        public void draw(PanelUi u, Box frame, TownsfolkEntity resident, JsonObject row, int zoom) {
            draw(u, frame, resident, row, zoom, 0, 0);
        }

        void draw(
                PanelUi u,
                Box frame,
                TownsfolkEntity resident,
                JsonObject row,
                int zoom,
                int offsetX,
                int offsetZ) {
            Level level = resident.level();
            long tick = level.getGameTime();
            if (tick - lastRefresh > 200 || tiles.size() > 512) {
                lastRefresh = tick;
                tiles.clear();
            } else if (tick - lastChunkCheck >= 10) {
                lastChunkCheck = tick;
                tiles.entrySet()
                        .removeIf(e -> e.getValue().loaded() != loadedChunks(level, e.getKey()));
            }
            BlockPos at = resident.blockPosition();
            int originX = frame.x() + frame.w() / 2 + offsetX - at.getX() * zoom;
            int originY = frame.y() + frame.h() / 2 + offsetZ - at.getZ() * zoom;
            u.fill(frame, DARK);
            u.clip(frame);
            int size = zoom * 2;
            for (int z = Math.floorDiv(frame.y() - originY, 32 * zoom);
                    z <= Math.floorDiv(frame.bottom() - originY, 32 * zoom);
                    z++) {
                for (int x = Math.floorDiv(frame.x() - originX, 32 * zoom);
                        x <= Math.floorDiv(frame.right() - originX, 32 * zoom);
                        x++) {
                    var tile =
                            tiles.computeIfAbsent(
                                    new ChunkPos(x, z),
                                    pos -> {
                                        int loaded = loadedChunks(level, pos);
                                        if (loaded == 0) return new Tile(0, new int[0]);
                                        int[] sample = new int[256];
                                        VillageTerrain.sampleLoaded(level, pos.x, pos.z, sample);
                                        return new Tile(loaded, sample);
                                    });
                    int[] colours = tile.colours();
                    for (int i = 0; i < colours.length; i++) {
                        if (colours[i] == 0) continue;
                        int px = originX + (32 * x + i % 16 * 2) * zoom;
                        int py = originY + (32 * z + i / 16 * 2) * zoom;
                        if (px + size <= frame.x()
                                || py + size <= frame.y()
                                || px >= frame.right()
                                || py >= frame.bottom()) continue;
                        u.g.fill(px, py, px + size, py + size, colours[i]);
                    }
                }
            }
            int cx = originX + at.getX() * zoom, cy = originY + at.getZ() * zoom;
            int lastX = cx, lastY = cy;
            for (var entry : array(row, "path")) {
                var point = entry.getAsJsonArray();
                int x = originX + point.get(0).getAsInt() * zoom,
                        y = originY + point.get(1).getAsInt() * zoom;
                int length = Math.min(128, Math.max(Math.abs(x - lastX), Math.abs(y - lastY)));
                for (int i = 0; i < length; i += 2) {
                    int px = lastX + (x - lastX) * i / length,
                            py = lastY + (y - lastY) * i / length;
                    u.g.fill(px, py, px + 2, py + 2, LIGHT);
                }
                lastX = x;
                lastY = y;
            }
            if (row.has("bedX"))
                marker(
                        u,
                        originX,
                        originY,
                        zoom,
                        new BlockPos(n(row, "bedX"), n(row, "bedY"), n(row, "bedZ")),
                        GREEN,
                        "minecraft:red_bed",
                        tr("village.book.people.home")
                                + " "
                                + TownsfolkInfoScreen.buildingTitle(row, "home"));
            boolean child = resident.isChild();
            String key = child ? "school" : "work";
            if (row.has(key))
                marker(
                        u,
                        originX,
                        originY,
                        zoom,
                        TownsfolkInfoScreen.workPosition(row, key),
                        GOLD,
                        child ? "minecraft:book" : "minecraft:crafting_table",
                        tr("village.book.people." + key)
                                + " "
                                + TownsfolkInfoScreen.buildingTitle(row, key));
            var player = Minecraft.getInstance().player;
            if (player != null)
                marker(
                        u,
                        originX,
                        originY,
                        zoom,
                        player.blockPosition(),
                        CYAN,
                        "",
                        tr("village.profile.you"));
            u.g.fill(cx - 4, cy - 4, cx + 5, cy + 5, DARK);
            u.g.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xffffbf3a);
            u.tip(
                    new Box(cx - 4, cy - 4, 9, 9),
                    resident.getFullName() + " · " + at.toShortString());
            u.fill(new Box(frame.x() + 2, frame.y() + 2, 19, 12), 0xba0a1a21);
            u.text("N ↑", frame.x() + 4, frame.y() + 4, 18, INK);
            u.unclip();
        }

        private static void marker(
                PanelUi u,
                int ox,
                int oy,
                int scale,
                BlockPos pos,
                int color,
                String icon,
                String label) {
            int x = ox + pos.getX() * scale, y = oy + pos.getZ() * scale;
            int radius = icon.isEmpty() ? 3 : 7;
            Box box = new Box(x - radius, y - radius, radius * 2 + 1, radius * 2 + 1);
            u.fill(box, icon.isEmpty() ? DARK : color);
            u.fill(box.inset(1), icon.isEmpty() ? color : DARK);
            if (!icon.isEmpty()) u.item(icon, x - 6, y - 6, 12);
            u.tip(box, label.trim() + " · " + pos.toShortString());
        }
    }
}
