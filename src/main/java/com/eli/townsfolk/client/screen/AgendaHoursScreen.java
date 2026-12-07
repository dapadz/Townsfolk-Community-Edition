package com.eli.townsfolk.client.screen;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.work.VillageAgenda;
import java.util.function.IntBinaryOperator;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

/** Edits the hours assigned to an activity in the village agenda. */
public final class AgendaHoursScreen extends Screen {
    private final Screen parent;
    private final VillageAgenda.Window initial;
    private final IntBinaryOperator save;
    private EditBox from, until;
    private boolean invalid;

    public AgendaHoursScreen(
            Screen parent,
            VillageAgenda.Slot slot,
            VillageAgenda.Window initial,
            IntBinaryOperator save) {
        super(Text.t("village.agenda." + slot.key()));
        this.parent = parent;
        this.initial = initial;
        this.save = save;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {}

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    protected void init() {
        int x = width / 2 - 106;
        int y = height / 2 - 36;
        from = addRenderableWidget(new EditBox(font, x, y, 100, 20, Text.t("village.agenda.from")));
        until =
                addRenderableWidget(
                        new EditBox(font, x + 112, y, 100, 20, Text.t("village.agenda.until")));
        from.setMaxLength(5);
        until.setMaxLength(5);
        from.setValue(VillageAgenda.time(initial.start()));
        until.setValue(VillageAgenda.time(initial.end()));
        addRenderableWidget(
                Button.builder(
                                Text.t("village.survey.save"),
                                b -> {
                                    int start = parse(from.getValue()),
                                            end = parse(until.getValue());
                                    invalid =
                                            !new VillageAgenda.Window(start, end).valid()
                                                    || end > 22000;
                                    if (!invalid) {
                                        onClose();
                                        save.applyAsInt(start, end);
                                    }
                                })
                        .bounds(x, y + 32, 100, 20)
                        .build());
        addRenderableWidget(
                Button.builder(Text.t("gui.cancel"), b -> onClose())
                        .bounds(x + 112, y + 32, 100, 20)
                        .build());
        setInitialFocus(from);
    }

    private static int parse(String value) {
        if (!value.matches("[0-9]{2}:[0-9]{2}")) return -1;
        int hour = Integer.parseInt(value.substring(0, 2)),
                minute = Integer.parseInt(value.substring(3, 5));
        if (hour >= 24 || minute >= 60) return -1;
        return Math.floorMod(hour * 60 + minute - 360, 1440) * 1000 / 60;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xED18252B);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 67, 0xFFE5C77C);
        graphics.drawString(
                font, Text.t("village.agenda.from"), width / 2 - 106, height / 2 - 48, 0xFFE5EBDD);
        graphics.drawString(
                font, Text.t("village.agenda.until"), width / 2 + 6, height / 2 - 48, 0xFFE5EBDD);
        if (invalid)
            graphics.drawCenteredString(
                    font, Text.t("village.agenda.invalid"), width / 2, height / 2 + 29, 0xFFFFAA90);
        super.render(graphics, mouseX, mouseY, delta);
    }
}
