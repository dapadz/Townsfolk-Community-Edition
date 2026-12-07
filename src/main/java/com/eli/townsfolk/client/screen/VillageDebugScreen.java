package com.eli.townsfolk.client.screen;

import static com.eli.townsfolk.client.screen.PanelUi.*;

import com.eli.townsfolk.client.VillageDebugOverlay;
import com.eli.townsfolk.client.screen.book.VillageOverviewScreen;
import java.util.HashMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Configures the world overlays and diagnostic tools available to the player. */
public final class VillageDebugScreen extends Screen {
    private static final String[] KEYS = {
        "bounds",
        "routes",
        "doors",
        "beds",
        "jobs",
        "storage",
        "hints",
        "territory",
        "graves",
        "patrols"
    };
    private static final String[] ICONS = {
        "filled_map",
        "compass",
        "oak_door",
        "red_bed",
        "crafting_table",
        "chest",
        "glowstone_dust",
        "bell",
        "poppy",
        "shield"
    };
    private static final int[] COLORS = {
        0xffffcf65,
        GREEN,
        0xff9affdd,
        0xffff8890,
        0xff82ddff,
        0xffffac68,
        0xffcbadff,
        0xff87d588,
        0xff64e4ca,
        GOLD
    };
    private final VillageOverviewScreen book;
    private final PanelButtons buttons = new PanelButtons(this::addWidget);
    private float scale;
    private Box box;

    public VillageDebugScreen(VillageOverviewScreen book) {
        super(Component.translatable("village.debug.title"));
        this.book = book;
    }

    private static String t(String key) {
        return tr("village.debug." + key);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(book);
    }

    @Override
    protected void init() {
        scale = (float) Math.min(1, Math.min(width / 480d, height / 412d));
        box = new Box((int) (width / scale) / 2 - 225, (int) (height / scale) / 2 - 198, 450, 396);
        buttons.reset();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xbb021316);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        buttons.begin();
        var u =
                new PanelUi(
                        g,
                        font,
                        (int) (mx / scale),
                        (int) (my / scale),
                        new HashMap<>(),
                        scale,
                        buttons::control);
        u.panel(box);
        int x = box.x() + 12, y = box.y() + 11;
        u.item("minecraft:spyglass", x, y, 20);
        u.text(title.getString() + "   ·   " + t("layers"), x + 28, y, 240, GOLD);
        u.text(t("scope"), x + 28, y + 14, 274, MUTED);
        u.button(
                new Box(box.right() - 148, y, 136, 21),
                t("performance"),
                false,
                () -> minecraft.setScreen(new PerformanceScreen(this, book.village)));
        y += 34;
        for (int i = 0; i < KEYS.length; i++, y += 29) {
            int flag = 1 << i;
            boolean active = VillageDebugOverlay.active(book.village, flag);
            var row = new Box(x, y, box.w() - 24, 27);
            u.fill(row, u.hover(row) ? HOVER : active ? SELECT : DARK);
            u.fill(new Box(x, y, 3, 27), COLORS[i]);
            u.item("minecraft:" + ICONS[i], x + 9, y + 5, 17);
            String name = t(KEYS[i]);
            u.text(name, x + 35, y + 9, 248, active ? INK : MUTED);
            if (active)
                u.text(
                        Integer.toString(VillageDebugOverlay.count(i)),
                        x + 293,
                        y + 9,
                        45,
                        COLORS[i]);
            var state = new Box(row.right() - 78, y + 4, 72, 19);
            u.fill(state, active ? LIGHT : LINE);
            u.center(t(active ? "on" : "off"), state, active ? DARK : INK);
            if (i == KEYS.length - 1) {
                var settings = new Box(x + 204, y + 4, 84, 19);
                u.fill(settings, LINE);
                u.center(tr("village.patrol.settings"), settings, CYAN);
                buttons.control(
                        settings,
                        tr("village.patrol.settings"),
                        () ->
                                minecraft.setScreen(
                                        new com.eli.townsfolk.client.screen.book.WatchOptionsScreen(
                                                this, book, "")));
                buttons.control(state, name, () -> VillageDebugOverlay.toggle(book.village, flag));
                buttons.control(
                        new Box(x, y, 200, 27),
                        name,
                        () -> VillageDebugOverlay.toggle(book.village, flag));
            } else buttons.control(row, name, () -> VillageDebugOverlay.toggle(book.village, flag));
        }
        boolean limited = VillageDebugOverlay.limited();
        boolean patrols =
                VillageDebugOverlay.active(
                        book.village, com.eli.townsfolk.village.book.VillageDebugData.PATROLS);
        u.text(
                t(limited ? "limited" : patrols ? "patrolLegend" : "legend"),
                x,
                y + 7,
                box.w() - 24,
                limited ? RED : CYAN);
        u.button(new Box(x, y + 24, 94, 19), tr("gui.back"), false, this::onClose);
        u.button(
                new Box(x + 100, y + 24, 159, 19),
                t("clear"),
                false,
                VillageDebugOverlay.enabled() ? VillageDebugOverlay::clear : null);
        u.button(
                new Box(x + 265, y + 24, 161, 19),
                t("world"),
                true,
                () -> minecraft.setScreen(null));
        buttons.finish();
        g.pose().popPose();
        if (!u.tooltip.isBlank()) g.renderTooltip(font, Component.literal(u.tooltip), mx, my);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return super.mouseClicked(x / scale, y / scale, button);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return super.mouseReleased(x / scale, y / scale, button);
    }
}
