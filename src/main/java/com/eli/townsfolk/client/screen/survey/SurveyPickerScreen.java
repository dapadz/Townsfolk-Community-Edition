package com.eli.townsfolk.client.screen.survey;

import static com.eli.townsfolk.client.screen.PanelUi.*;

import com.eli.townsfolk.client.screen.PanelButtons;
import com.eli.townsfolk.client.screen.PanelUi;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Searchable emblem list shared by the type and existing building pickers. */
final class SurveyPickerScreen extends Screen {
    record Option(BuildingType type, String name, String detail, boolean selected, Runnable run) {}

    private final SurveyEditorScreen parent;
    private final String kind;
    private final List<Option> all;
    private final PanelButtons buttons = new PanelButtons(this::addWidget);
    private final Map<String, Integer> offsets = new HashMap<>();
    private List<Option> visible;
    private EditBox search;
    private float scale;
    private Box box;
    private PanelUi frame;

    SurveyPickerScreen(SurveyEditorScreen parent, String kind, List<Option> options) {
        super(Component.translatable("village.survey." + kind));
        this.kind = kind;
        this.parent = parent;
        all = visible = options;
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
        scale = (float) Math.min(1, Math.min(width / 490d, height / 335d));
        int w = (int) (width / scale), h = (int) (height / scale), size = Math.min(440, h - 16);
        box = new Box(w / 2 - 195, (h - size) / 2, 390, size);
        buttons.reset();
        String previous = search == null ? "" : search.getValue();
        Component hint =
                Component.translatable(
                        kind.equals("floor")
                                ? "village.survey.search_y"
                                : "village.upgrade.ui.search");
        search = addWidget(new EditBox(font, box.x() + 12, box.y() + 30, box.w() - 24, 18, hint));
        search.setHint(hint);
        search.setResponder(
                value -> {
                    String query = value.toLowerCase(Locale.ROOT).strip();
                    visible =
                            all.stream()
                                    .filter(
                                            o ->
                                                    (o.name() + " " + o.detail())
                                                            .toLowerCase(Locale.ROOT)
                                                            .contains(query))
                                    .toList();
                    offsets.clear();
                });
        search.setValue(previous);
        setInitialFocus(search);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        parent.render(g, -1, -1, delta);
        g.fill(0, 0, width, height, 0xc0010d11);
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
        u.text(
                title.getString() + "   " + visible.size() + " / " + all.size(),
                box.x() + 12,
                box.y() + 11,
                box.w() - 55,
                INK);
        if (kind.equals("select_type"))
            u.button(
                    new Box(box.right() - 139, box.y() + 5, 106, 19),
                    tr("village.survey.open_existing"),
                    false,
                    parent::buildings);
        u.button(new Box(box.right() - 27, box.y() + 5, 21, 19), "×", false, this::onClose);
        search.render(g, u.mx, u.my, delta);
        if (search.getValue().isEmpty() && search.isFocused())
            u.text(
                    tr(
                            kind.equals("floor")
                                    ? "village.survey.search_y"
                                    : "village.upgrade.ui.search"),
                    search.getX() + 12,
                    search.getY() + 5,
                    search.getWidth() - 18,
                    0xff7c9496);
        Box b = new Box(box.x() + 9, box.y() + 56, box.w() - 18, box.h() - 65);
        int y = b.y() - u.scroll("options", b, visible.size() * 31);
        u.clip(b);
        if (visible.isEmpty()) u.center(tr("village.survey.no_results"), b, MUTED);
        for (Option o : visible) {
            Box row = new Box(b.x(), y, b.w() - 5, 29);
            if (row.intersect(b).h() > 0) {
                u.fill(row, o.selected() ? LIGHT : u.hover(row) ? HOVER : DARK);
                if (o.type() == null)
                    u.item(
                            kind.equals("floor")
                                    ? "minecraft:smooth_stone_slab"
                                    : "townsfolk:survey_tool",
                            b.x() + 5,
                            y + 4,
                            20);
                else u.emblem(o.type(), b.x() + 5, y + 4, 20);
                u.text(o.name(), b.x() + 31, y + 4, row.w() - 45, o.selected() ? DARK : INK);
                u.text(o.detail(), b.x() + 31, y + 16, row.w() - 45, o.selected() ? SELECT : MUTED);
                u.text("›", row.right() - 12, y + 10, 10, o.selected() ? DARK : CYAN);
                buttons.control(
                        row.intersect(b),
                        o.name(),
                        () -> {
                            onClose();
                            o.run().run();
                        });
            }
            y += 31;
            if (y > b.bottom()) break;
        }
        u.unclip();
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
