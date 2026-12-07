package com.eli.townsfolk.client.screen;

import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Searchable choices are explicit and keyboard accessible; callbacks preserve the parent state. */
public final class VillageChoiceScreen extends Screen {
    public record Choice(Component label, Runnable action) {}

    private final Screen parent;
    private final List<Choice> choices;
    private String query = "";
    private int scroll;
    private EditBox search;

    public VillageChoiceScreen(Screen parent, Component title, List<Choice> choices) {
        super(title);
        this.parent = parent;
        this.choices = choices;
    }

    private List<Choice> filtered() {
        return choices.stream()
                .filter(
                        c ->
                                c.label
                                        .getString()
                                        .toLowerCase(Locale.ROOT)
                                        .contains(query.toLowerCase(Locale.ROOT)))
                .toList();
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
        int w = Math.min(440, width - 24), x = (width - w) / 2;
        search =
                new EditBox(
                        font, x, 34, w, 20, Component.translatable("village.upgrade.ui.search"));
        search.setValue(query);
        search.setResponder(
                q -> {
                    query = q;
                    scroll = 0;
                    rebuild();
                });
        addRenderableWidget(search);
        addRenderableWidget(
                Button.builder(Component.translatable("gui.back"), b -> onClose())
                        .bounds(x, height - 28, w, 20)
                        .build());
        rebuild();
        setInitialFocus(search);
    }

    private void rebuild() {
        var retained =
                children().stream()
                        .filter(c -> c instanceof Button)
                        .map(c -> (Button) c)
                        .filter(b -> b.getY() != height - 28)
                        .toList();
        retained.forEach(this::removeWidget);
        var list = filtered();
        int capacity = Math.max(1, (height - 100) / 24);
        scroll = Math.min(scroll, Math.max(0, list.size() - capacity));
        int w = Math.min(440, width - 24), x = (width - w) / 2;
        for (int i = scroll; i < Math.min(list.size(), scroll + capacity); i++) {
            Choice choice = list.get(i);
            addRenderableWidget(
                    Button.builder(
                                    choice.label,
                                    b -> {
                                        choice.action.run();
                                        if (minecraft.screen == this) onClose();
                                    })
                            .bounds(x, 62 + (i - scroll) * 24, w, 20)
                            .tooltip(Tooltip.create(choice.label))
                            .build());
        }
    }

    @Override
    public boolean mouseScrolled(double x, double y, double h, double v) {
        scroll = Math.max(0, scroll - (int) v * 3);
        rebuild();
        return true;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xFF18252B);
        g.drawCenteredString(font, title, width / 2, 14, 0xFFE5C77C);
        super.render(g, mx, my, delta);
    }
}
