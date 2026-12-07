package com.eli.townsfolk.client.screen;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.client.screen.book.ResidentActions;
import com.eli.townsfolk.client.screen.book.VillageOverviewScreen;
import com.eli.townsfolk.network.book.VillageActionPayload;
import com.eli.townsfolk.village.building.BuildingType;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** A row selects a preview. Only the explicit confirmation asks the server to move anyone. */
public final class HomePickerScreen extends Screen {
    private record Option(
            long id,
            BuildingType type,
            String title,
            String detail,
            String status,
            boolean current,
            boolean available) {}

    private final Screen parent;
    private final UUID village, resident;
    private final PanelButtons buttons = new PanelButtons(this::addWidget);
    private final Map<String, Integer> offsets = new HashMap<>();
    private final List<Option> homes = new ArrayList<>();
    private EditBox search;
    private float scale;
    private Box box;
    private PanelUi frame;
    private String household = "", message = "", current = "";
    private boolean pinned;
    private int waiting;
    private Option selected;

    public HomePickerScreen(Screen parent, UUID village, UUID resident) {
        super(Component.translatable("village.profile.move"));
        this.parent = parent;
        this.village = village;
        this.resident = resident;
        request("homes", 0);
    }

    private static String t(String key, Object... args) {
        return tr("village.housing." + key, args);
    }

    private void request(String action, long id) {
        waiting = 100;
        PacketDistributor.sendToServer(new VillageActionPayload(village, action, resident, id));
    }

    public void update(JsonObject data) {
        if (!resident.toString().equals(str(data, "subject"))
                || !village.toString().equals(str(data, "context"))) return;
        waiting = 0;
        selected = null;
        pinned = false;
        homes.clear();
        message = component(data.get("message"));
        if (!data.has("resident")) return;
        var person = data.getAsJsonObject("resident");
        pinned = person.has("manualHome");
        int size = n(person, "housingCount");
        household = str(person, "name") + "  ·  " + t("group", size);
        current = t("none");
        var choices = new HashSet<Long>();
        array(person, "housingChoices").forEach(e -> choices.add(e.getAsLong()));
        String reason = component(person.get("housingReason"));
        if (message.isBlank()) message = reason.isBlank() ? t("hint") : reason;
        for (var element : array(data, "buildings")) {
            var b = element.getAsJsonObject();
            long id = b.get("id").getAsLong();
            boolean same = person.has("dwelling") && person.get("dwelling").getAsLong() == id;
            String name = label(b), block = str(b, "blockName");
            if (!block.isBlank()) name = block + " · " + name;
            if (yes(b, "flat")) name += " · " + t("floor", n(b, "storey"));
            if (same) current = name;
            int free = n(b, "housingFree");
            String detail = str(b, "door") + "    ·    " + t("beds", free, n(b, "housingBeds"));
            boolean ok = choices.contains(id);
            String state =
                    t(
                            ok
                                    ? same ? "here" : "ready"
                                    : !yes(b, "loaded")
                                            ? "far"
                                            : !reason.isBlank()
                                                    ? "wait"
                                                    : yes(b, "housingExclusive")
                                                                    && free < n(b, "housingBeds")
                                                                    && !same
                                                            ? "private"
                                                            : free < size ? "full" : "reserved");
            homes.add(
                    new Option(
                            id, BuildingType.byKey(str(b, "type")), name, detail, state, same, ok));
        }
        homes.sort(Comparator.comparing(Option::available).reversed().thenComparing(Option::title));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (waiting > 0 && --waiting == 0) message = t("timeout");
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
        if (!(parent instanceof VillageOverviewScreen)) ResidentActions.refresh(resident);
    }

    @Override
    protected void init() {
        scale = (float) Math.min(1, Math.min(width / 510d, height / 335d));
        int w = (int) (width / scale), h = (int) (height / scale), size = Math.min(445, h - 16);
        box = new Box(w / 2 - 241, (h - size) / 2, 482, size);
        buttons.reset();
        String previous = search == null ? "" : search.getValue();
        search =
                addWidget(
                        new EditBox(
                                font,
                                box.x() + 12,
                                box.y() + 49,
                                box.w() - 108,
                                18,
                                Component.translatable("village.housing.search")));
        search.setResponder(
                value -> {
                    offsets.clear();
                    selected = null;
                });
        search.setValue(previous);
        setInitialFocus(search);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xbd011115);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        buttons.begin();
        PanelUi u =
                frame =
                        new PanelUi(
                                g,
                                font,
                                (int) (mx / scale),
                                (int) (my / scale),
                                offsets,
                                scale,
                                buttons::control);
        u.panel(box);
        int x = box.x() + 12, y = box.y(), right = box.right() - 12;
        u.item("minecraft:red_bed", x, y + 8, 23);
        u.text(title.getString() + "   ·   " + household, x + 30, y + 10, box.w() - 76, INK);
        u.text(
                t(pinned ? "pinned" : "auto") + "  ·  " + current,
                x + 30,
                y + 27,
                box.w() - 76,
                pinned ? GOLD : CYAN);
        u.button(new Box(right - 16, y + 7, 19, 18), "×", false, this::onClose);
        search.render(g, u.mx, u.my, delta);
        String query = search.getValue().strip().toLowerCase(Locale.ROOT);
        if (search.getValue().isEmpty()) u.text(t("search"), x + 8, y + 54, 300, MUTED);
        u.button(
                new Box(right - 76, y + 49, 76, 18),
                t("refresh"),
                false,
                waiting > 0 ? null : () -> request("homes", 0));
        Box list = new Box(x, y + 74, box.w() - 24, box.h() - 141);
        var visible =
                homes.stream()
                        .filter(
                                h ->
                                        (h.title() + " " + h.detail())
                                                .toLowerCase(Locale.ROOT)
                                                .contains(query))
                        .toList();
        int top = list.y() - u.scroll("homes", list, visible.size() * 33);
        u.clip(list);
        if (visible.isEmpty())
            u.center(waiting > 0 ? t("checking") : tr("village.survey.no_results"), list, MUTED);
        for (Option o : visible) {
            Box row = new Box(x, top, list.w() - 5, 31);
            if (row.intersect(list).h() > 0) {
                boolean chosen = o == selected;
                u.fill(row, chosen ? LIGHT : u.hover(row) ? HOVER : DARK);
                u.emblem(o.type(), x + 5, top + 5, 21);
                u.text(
                        o.title(),
                        x + 32,
                        top + 5,
                        row.w() - 166,
                        chosen ? DARK : o.available() ? INK : MUTED);
                u.text(o.detail(), x + 32, top + 17, row.w() - 166, chosen ? SELECT : MUTED);
                u.text(
                        o.status(),
                        row.right() - 120,
                        top + 11,
                        116,
                        chosen ? DARK : o.current() ? GOLD : o.available() ? GREEN : MUTED);
                buttons.control(
                        row.intersect(list),
                        o.title(),
                        o.available() && waiting == 0 ? () -> selected = o : null);
            }
            top += 33;
            if (top >= list.bottom()) break;
        }
        u.unclip();
        int bottom = box.bottom();
        String line =
                waiting > 0
                        ? t("checking")
                        : selected == null
                                ? message
                                : t("choice", selected.title(), selected.detail());
        var lines = font.split(Component.literal(line), box.w() - 24);
        for (int i = 0; i < Math.min(lines.size(), 2); i++)
            g.drawString(
                    font,
                    lines.get(i),
                    x,
                    bottom - 58 + 11 * i,
                    selected != null ? GOLD : CYAN,
                    false);
        u.button(new Box(x, bottom - 30, 90, 19), tr("gui.back"), false, this::onClose);
        u.button(
                new Box(x + 98, bottom - 30, 174, 19),
                t("restore"),
                false,
                pinned && waiting == 0 ? () -> request("auto_home", 0) : null);
        u.button(
                new Box(x + 280, bottom - 30, right - x - 280, 19),
                t("confirm"),
                selected != null && waiting == 0,
                selected != null && waiting == 0 ? () -> request("set_home", selected.id()) : null);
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
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return super.mouseDragged(x / scale, y / scale, button, dx / scale, dy / scale);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return frame != null && frame.wheel(x / scale, y / scale, vertical);
    }
}
