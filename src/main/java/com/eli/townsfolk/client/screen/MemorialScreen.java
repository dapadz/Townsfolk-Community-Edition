package com.eli.townsfolk.client.screen;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.screen.book.VillageOverviewScreen;
import com.eli.townsfolk.network.book.VillageActionPayload;
import com.eli.townsfolk.village.Calendar;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * A read-only family page at the stone. Moving an inscription requires the ledger and a second
 * click.
 */
public final class MemorialScreen extends Screen {
    private final PanelButtons buttons = new PanelButtons(this::addWidget);
    private final Map<String, Integer> offsets = new HashMap<>();
    private final Screen parent;
    private final JsonObject data;
    private float scale;
    private int destination, style;
    private boolean confirm;
    private PanelUi ui;

    private static String t(String key, Object... args) {
        return tr("village.parish." + key, args);
    }

    private MemorialScreen(Screen parent, JsonObject data) {
        super(Component.literal(str(data, "name")));
        this.parent = parent;
        this.data = data;
        style = n(data, "style");
        var yards = array(data, "yards");
        for (int i = 0; i < yards.size(); i++)
            if (data.has("yard")
                    && data.get("yard").equals(yards.get(i).getAsJsonObject().get("yard")))
                destination = i;
    }

    public static void show(JsonObject data) {
        var client = Minecraft.getInstance();
        var parent = client.screen instanceof MemorialScreen old ? old.parent : client.screen;
        if (!yes(data, "fromLedger") && parent != null
                || yes(data, "fromLedger") && !(parent instanceof VillageOverviewScreen)) return;
        client.setScreen(new MemorialScreen(parent, data));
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
    protected void init() {
        scale = Math.min(1f, Math.min(width / 430f, height / 284f));
        buttons.reset();
    }

    private void send(String action, long building) {
        if (minecraft.getConnection() != null && yes(data, "fromLedger"))
            PacketDistributor.sendToServer(
                    new VillageActionPayload(
                            UUID.fromString(str(data, "treeVillage")),
                            action,
                            UUID.fromString(str(data, "person")),
                            building));
    }

    private String date(long day) {
        return day < 0
                ? tr("village.book.people.treeBefore", -day)
                : Calendar.describe(day).getString();
    }

    private record Line(String text, int color) {}

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xab0a1217);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        var b =
                new Box(
                        ((int) (width / scale) - 410) / 2,
                        ((int) (height / scale) - 272) / 2,
                        410,
                        272);
        buttons.begin();
        var u =
                ui =
                        new PanelUi(
                                g,
                                font,
                                (int) (mx / scale),
                                (int) (my / scale),
                                offsets,
                                scale,
                                buttons::control);
        u.fill(b, 0xff79633d);
        u.fill(b.inset(1), 0xff192c30);
        u.fill(b.inset(4), 0xff405551);
        u.fill(b.inset(5), DARK);
        int x = b.x() + 16, y = b.y() + 16;
        JsonObject self = null;
        var lines = new ArrayList<Line>();
        for (var item : array(data, "cards"))
            if ("self".equals(str(item.getAsJsonObject(), "role"))) self = item.getAsJsonObject();
        u.fill(new Box(x, y, 47, 47), GOLD);
        u.fill(new Box(x + 1, y + 1, 45, 45), SELECT);
        if (self != null) {
            var skin =
                    Townsfolk.id(
                            "textures/entity/townsfolk/base_"
                                    + (yes(self, "female") ? "female" : "male")
                                    + "_"
                                    + Math.floorMod(n(self, "skin"), 4)
                                    + ".png");
            g.blit(skin, x + 7, y + 3, 32, 40, 8f, 8f, 8, 10, 64, 64);
            g.blit(skin, x + 19, y + 31, 8, 12, 2f, 22f, 2, 3, 64, 64);
        } else u.item("townsfolk:gravestone", x + 5, y + 5, 37);
        u.text(t("memoryTitle"), x + 58, y + 1, 275, GOLD);
        u.text(str(data, "name"), x + 58, y + 17, 275, INK);
        if (self != null) {
            u.text(
                    component(self.get("label")) + "  ·  " + t("level", n(data, "level")),
                    x + 58,
                    y + 31,
                    308,
                    CYAN);
            if (self.has("born"))
                lines.add(new Line(t("birth", date(self.get("born").getAsLong())), LIGHT));
        }
        u.button(new Box(b.right() - 35, y, 19, 18), "×", false, this::onClose);
        if (data.has("day") && data.get("day").getAsLong() >= 0)
            lines.add(new Line(t("death", date(data.get("day").getAsLong())), LIGHT));
        if (data.has("age") && n(data, "age") >= 0)
            lines.add(new Line(tr("text.townsfolk.grave.age", n(data, "age")), MUTED));
        if (data.has("epitaph")) lines.add(new Line(component(data.get("epitaph")), GOLD));
        for (var item : array(data, "cards")) {
            var person = item.getAsJsonObject();
            String role = str(person, "role");
            if (role.equals("self")) continue;
            if (role.equals("bereaved") && person.has("female"))
                role = yes(person, "female") ? "wife" : "husband";
            String relation =
                    role.equals("bereaved") ? t("spouse") : tr("village.book.people." + role);
            lines.add(
                    new Line(
                            relation
                                    + "  ·  "
                                    + str(person, "name")
                                    + (person.has("died") ? "  †" : ""),
                            MUTED));
        }
        if (data.has("cared"))
            lines.add(new Line(t("lastVisit", date(data.get("cared").getAsLong())), GREEN));
        if (yes(data, "legacy")) lines.add(new Line(t("legacy"), MUTED));
        if (data.has("care"))
            lines.add(
                    new Line(
                            t(
                                    switch (n(data, "care")) {
                                        case 0 -> "wilted";
                                        case 1 -> "fresh";
                                        case 2 -> "lit";
                                        default -> "moss";
                                    }),
                            GREEN));
        for (var story : array(data, "memories"))
            lines.add(new Line(t("lastMemory", component(story)), CYAN));
        boolean actions = yes(data, "fromLedger");
        boolean canStyle = actions && data.has("style");
        var area = new Box(x, y + 58, b.w() - 32, canStyle ? 102 : actions ? 125 : 175);
        var width = area.w() - 8;
        int height = 0;
        for (var line : lines)
            height += font.split(Component.literal(line.text), width).size() * 11 + 5;
        int top = area.y() - u.scroll("memory", area, height);
        u.clip(area);
        for (var line : lines) {
            for (var part : font.split(Component.literal(line.text), width)) {
                g.drawString(font, part, x, top, line.color, false);
                top += 11;
            }
            top += 5;
        }
        u.unclip();
        if (actions) {
            y = b.bottom() - (canStyle ? 87 : 63);
            if (data.has("grave")) {
                var pos = BlockPos.of(data.get("grave").getAsLong());
                u.button(
                        new Box(x, y, area.w(), 19),
                        t(yes(data, "pendingGrave") ? "reserved" : "pin", pos.toShortString()),
                        false,
                        () -> send("grave_pin", 0));
            } else u.center(t("unplaced"), new Box(x, y, area.w(), 19), MUTED);
            var yards = array(data, "yards");
            if (!yards.isEmpty() && !yes(data, "pendingGrave")) {
                var yard = yards.get(destination).getAsJsonObject();
                u.button(
                        new Box(x, y + 24, 174, 19),
                        t("yard", str(yard, "name")),
                        false,
                        yards.size() < 2
                                ? null
                                : () -> {
                                    destination = (destination + 1) % yards.size();
                                    confirm = false;
                                });
                u.button(
                        new Box(x + 179, y + 24, area.w() - 179, 19),
                        t(confirm ? "confirm" : data.has("grave") ? "move" : "place"),
                        confirm,
                        () -> {
                            if (confirm) send("grave_move", yard.get("yard").getAsLong());
                            confirm = !confirm;
                        });
            }
            if (canStyle) {
                u.button(
                        new Box(x, y + 48, 174, 19),
                        t("style", t("style" + style)),
                        false,
                        () -> {
                            style = (style + 1) % 6;
                            confirm = false;
                        });
                boolean custom = style != n(data, "style"), personal = yes(data, "personalStyle");
                u.button(
                        new Box(x + 179, y + 48, area.w() - 179, 19),
                        t(custom ? "applyStyle" : personal ? "unlockStyle" : "lockStyle"),
                        false,
                        () -> send(!custom && personal ? "grave_unlock" : "grave_style", style));
            }
        }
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

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return ui != null && ui.wheel(x / scale, y / scale, vertical);
    }
}
