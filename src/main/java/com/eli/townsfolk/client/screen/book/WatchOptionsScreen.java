package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.client.VillageDebugOverlay;
import com.eli.townsfolk.client.WatchDisplay;
import com.eli.townsfolk.client.screen.PanelButtons;
import com.eli.townsfolk.client.screen.PanelUi;
import com.eli.townsfolk.village.book.VillageDebugData;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Display settings are local. The server independently checks access on every debug refresh. */
public final class WatchOptionsScreen extends Screen {
    private final VillageOverviewScreen book;
    private final Screen parent;
    private final List<JsonObject> guards;
    private final PanelButtons buttons = new PanelButtons(this::addWidget);
    private float scale;
    private int index;

    public WatchOptionsScreen(VillageOverviewScreen book, String guardId) {
        this(book, book, guardId);
    }

    public WatchOptionsScreen(Screen parent, VillageOverviewScreen book, String guardId) {
        super(Component.translatable("village.patrol.display"));
        this.parent = parent;
        this.book = book;
        guards =
                book.rows("residents").stream()
                        .filter(p -> p.has("watchRole") && yes(p, "present"))
                        .toList();
        for (int i = 0; i < guards.size(); i++)
            if (str(guards.get(i), "id").equals(guardId)) index = i + 1;
    }

    @Override
    protected void init() {
        scale = (float) Math.min(1, Math.min(width / 410d, height / 320d));
        buttons.reset();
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
    public boolean mouseClicked(double x, double y, int button) {
        return super.mouseClicked(x / scale, y / scale, button);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return super.mouseReleased(x / scale, y / scale, button);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0x99031017);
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
        int x = (int) (width / scale) / 2 - 183, y = (int) (height / scale) / 2 - 141;
        u.panel(new Box(x - 10, y - 10, 386, 302));
        u.item("minecraft:spyglass", x, y, 17);
        u.text(title.getString(), x + 23, y + 5, 220, GOLD);
        u.button(
                new Box(x + 260, y, 106, 18),
                tr("village.patrol.reset"),
                false,
                WatchDisplay::reset);
        y += 24;
        u.button(
                new Box(x, y, 20, 20),
                "<",
                false,
                guards.isEmpty()
                        ? null
                        : () -> index = Math.floorMod(index - 1, guards.size() + 1));
        u.center(
                index == 0 ? tr("village.patrol.nearest") : str(guards.get(index - 1), "name"),
                new Box(x + 23, y, 320, 20),
                INK);
        u.button(
                new Box(x + 346, y, 20, 20),
                ">",
                false,
                guards.isEmpty() ? null : () -> index = (index + 1) % (guards.size() + 1));
        y += 26;
        for (var option : WatchDisplay.values()) {
            var box = new Box(x, y, 366, 23);
            u.fill(box, u.hover(box) ? HOVER : DARK);
            String label = tr("village.patrol." + option.name().toLowerCase(Locale.ROOT));
            u.text(
                    label,
                    x + 8,
                    y + 7,
                    280,
                    option == WatchDisplay.PATH
                            ? CYAN
                            : option == WatchDisplay.PLAN
                                    ? GOLD
                                    : option == WatchDisplay.PROBLEM ? RED : INK);
            var state = new Box(x + 300, y + 2, 63, 19);
            u.fill(state, option.enabled() ? LIGHT : LINE);
            u.center(
                    tr(option.enabled() ? "village.debug.on" : "village.debug.off"),
                    state,
                    option.enabled() ? DARK : INK);
            buttons.control(box, label, option::toggle);
            y += 25;
        }
        y += 9;
        u.button(new Box(x, y, 94, 21), tr("gui.back"), false, this::onClose);
        u.button(
                new Box(x + 99, y, 103, 21),
                tr("village.patrol.disable"),
                false,
                VillageDebugOverlay.active(book.village, VillageDebugData.PATROLS)
                        ? () -> {
                            VillageDebugOverlay.toggle(book.village, VillageDebugData.PATROLS);
                            onClose();
                        }
                        : null);
        u.button(
                new Box(x + 207, y, 159, 21),
                tr("village.debug.world"),
                true,
                () -> {
                    UUID id =
                            index == 0
                                    ? new UUID(0, 0)
                                    : UUID.fromString(str(guards.get(index - 1), "id"));
                    VillageDebugOverlay.observe(book.village, id);
                    minecraft.setScreen(null);
                });
        u.text(tr("village.debug.patrolLegend"), x, y + 29, 366, MUTED);
        buttons.finish();
        g.pose().popPose();
        if (!u.tooltip.isBlank()) g.renderTooltip(font, Component.literal(u.tooltip), mx, my);
    }
}
