package com.eli.townsfolk.client.screen;

import static com.eli.townsfolk.client.screen.PanelUi.*;

import com.eli.townsfolk.network.debug.PerformanceReport;
import com.eli.townsfolk.network.debug.PerformanceRequest;
import java.util.HashMap;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Displays the latest server timing report in the debugging interface. */
public final class PerformanceScreen extends Screen {
    private static final String[] PARTS = {
        "navigation", "book", "production", "villages", "buildings", "economy"
    };
    private final PanelButtons controls = new PanelButtons(this::addWidget);
    private final Screen parent;
    private final UUID village;
    private float scale;
    private Box box;
    private CompoundTag live;
    private boolean saved;
    private int age;
    private int sinceUpdate;

    PerformanceScreen(Screen parent, UUID village) {
        super(Component.translatable("village.debug.performance"));
        this.parent = parent;
        this.village = village;
    }

    private static String label(String key, Object... values) {
        return tr("village.perf." + key, values);
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String ms(double value) {
        return label("ms", number(value));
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
        scale = (float) Math.min(1, Math.min(width / 522d, height / 380d));
        box = new Box((int) (width / scale) / 2 - 251, (int) (height / scale) / 2 - 182, 502, 364);
        controls.reset();
        request(false);
    }

    private void request(boolean record) {
        PacketDistributor.sendToServer(new PerformanceRequest(village, record));
    }

    @Override
    public void tick() {
        if (++age % 20 == 0) request(false);
        if (++sinceUpdate > 100) live = null;
    }

    public static void receive(PerformanceReport packet) {
        if (Minecraft.getInstance().screen instanceof PerformanceScreen screen
                && screen.village.equals(packet.village())) {
            screen.live = packet.data();
            screen.sinceUpdate = 0;
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xbb021316);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        controls.begin();
        var u =
                new PanelUi(
                        g,
                        font,
                        (int) (mx / scale),
                        (int) (my / scale),
                        new HashMap<>(),
                        scale,
                        controls::control);
        u.panel(box);
        int x = box.x() + 12, y = box.y() + 11;
        u.item("minecraft:clock", x, y, 18);
        u.text(title.getString(), x + 24, y + 5, 208, GOLD);
        boolean has = live != null && live.contains("last");
        if (!has) saved = false;
        u.button(new Box(x + 238, y, 112, 19), label("live"), !saved, () -> saved = false);
        u.button(
                new Box(x + 354, y, 124, 19),
                label("last"),
                saved,
                has ? () -> saved = true : null);
        int remaining = live == null ? 0 : live.getInt("remaining");
        if (live == null)
            u.center(label(sinceUpdate > 100 ? "unavailable" : "loading"), box, MUTED);
        else drawStats(u, x, y + 27, saved ? live.getCompound("last") : live);
        u.button(new Box(x, y + 320, 83, 20), tr("gui.back"), false, this::onClose);
        u.text(label("log"), x + 93, y + 326, 210, MUTED);
        u.button(
                new Box(x + 310, y + 320, 168, 20),
                remaining > 0 ? label("remaining", remaining) : label("record"),
                remaining > 0,
                remaining > 0 || live == null
                        ? null
                        : () -> {
                            saved = false;
                            request(true);
                        });
        controls.finish();
        g.pose().popPose();
        if (!u.tooltip.isBlank()) g.renderTooltip(font, Component.literal(u.tooltip), mx, my);
    }

    private void drawStats(PanelUi u, int x, int y, CompoundTag data) {
        double budget = 1000d / Math.max(1, live.getFloat("target"));
        String[] fields = {"tps", "mean", "p95", "peak"};
        for (int i = 0; i < fields.length; i++) {
            Box b = new Box(x + i * 120, y, 117, 33);
            u.fill(b, DARK);
            double value = data.getDouble(fields[i]);
            u.text(label(fields[i]), b.x() + 6, y + 5, 106, MUTED);
            u.text(
                    i == 0 ? number(value) : ms(value),
                    b.x() + 6,
                    y + 18,
                    106,
                    i == 0 ? CYAN : value > budget ? RED : GREEN);
        }
        u.text(label("graph", ms(budget)), x, y + 41, 478, MUTED);
        Box chart = new Box(x, y + 54, 478, 54);
        u.fill(chart, DARK);
        int[] graph = data.getIntArray("graph");
        for (int i = 0; i < Math.min(60, graph.length); i++) {
            double value = graph[i] / 1000d;
            int h = Math.clamp(Math.round(value / budget * 26), 0, 52);
            int left = x + i * 8;
            u.fill(new Box(left, chart.bottom() - 1 - h, 6, h), value > budget ? RED : CYAN);
            u.tip(new Box(left, chart.y(), 7, chart.h()), label("bin", 60 - i, ms(value)));
        }
        u.fill(new Box(x, y + 81, 478, 1), 0x99ffce68);
        u.text(label("sections"), x, y + 116, 238, GOLD);
        u.text(label("mean"), x + 262, y + 116, 95, MUTED);
        u.text(label("peakPart"), x + 369, y + 116, 109, MUTED);
        for (int i = 0; i < PARTS.length; i++) {
            int top = y + 130 + i * 17;
            String name = PARTS[i];
            double avg = data.getDouble(name);
            u.text(label(name), x + (i >= 4 ? 12 : 0), top, 148, INK);
            u.fill(new Box(x + 155, top + 2, 94, 5), DARK);
            u.fill(
                    new Box(x + 155, top + 2, (int) Math.min(94, Math.ceil(94 * avg / budget)), 5),
                    avg > budget ? RED : GREEN);
            u.text(ms(avg), x + 262, top, 100, CYAN);
            u.text(ms(data.getDouble("peak_" + name)), x + 369, top, 109, INK);
        }
        u.text(label("scope"), x, y + 234, 477, MUTED);
        u.fill(new Box(x, y + 250, 478, 1), LINE);
        u.text(
                label(
                        "local",
                        live.getInt("residents"),
                        live.getInt("routes"),
                        live.getInt("queued"),
                        live.getInt("blocked")),
                x,
                y + 258,
                478,
                live.getInt("blocked") > 0 ? GOLD : INK);
        u.text(
                saved
                        ? label("interval", ms(data.getDouble("interval")))
                        : label("window", data.getInt("samples")),
                x,
                y + 274,
                478,
                MUTED);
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
