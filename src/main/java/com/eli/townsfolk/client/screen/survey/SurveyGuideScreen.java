package com.eli.townsfolk.client.screen.survey;

import static com.eli.townsfolk.client.screen.PanelUi.*;

import com.eli.townsfolk.client.screen.PanelButtons;
import com.eli.townsfolk.client.screen.PanelUi;
import java.util.HashMap;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Explains the selection steps used when marking a building. */
final class SurveyGuideScreen extends Screen {
    private final Screen parent;
    private final PanelButtons buttons = new PanelButtons(this::addWidget);
    private float scale;

    SurveyGuideScreen(Screen parent) {
        super(Component.translatable("village.survey.help"));
        this.parent = parent;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        buttons.reset();
        scale = (float) Math.min(1, Math.min(width / 400d, height / 354d));
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        parent.render(g, -1, -1, delta);
        g.fill(0, 0, width, height, 0xc0010d11);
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
        Box box =
                new Box(
                        (int) (width / scale) / 2 - 191,
                        (int) (height / scale) / 2 - 167,
                        382,
                        334);
        u.panel(box);
        u.text(title.getString(), box.x() + 12, box.y() + 12, 350, INK);
        int y = box.y() + 34;
        for (String key :
                List.of(
                        "guide_corners",
                        "guide_entrance",
                        "guide_plan",
                        "guide_paths",
                        "guide_review")) {
            for (var line :
                    font.split(Component.translatable("village.survey." + key), box.w() - 24)) {
                g.drawString(font, line, box.x() + 12, y, MUTED, false);
                y += 12;
            }
            y += 12;
        }
        u.button(
                new Box(box.x() + 12, box.bottom() - 32, box.w() - 24, 20),
                tr("gui.back"),
                true,
                this::onClose);
        buttons.finish();
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return super.mouseClicked(x / scale, y / scale, button);
    }
}
