package com.eli.townsfolk.client.screen.book;

import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Captures a proposed name before returning to the originating book page. */
public final class BookNameScreen extends Screen {
    private final Screen parent;
    private final Consumer<String> save;
    private String value;

    public BookNameScreen(Screen parent, String value, Consumer<String> save) {
        super(Component.translatable("village.book.rename"));
        this.parent = parent;
        this.value = value;
        this.save = save;
    }

    @Override
    protected void init() {
        int x = width / 2 - 115, y = height / 2 - 10;
        EditBox name = addRenderableWidget(new EditBox(font, x, y, 230, 20, title));
        name.setMaxLength(32);
        name.setValue(value);
        name.setHint(Component.translatable("village.book.defaultName"));
        name.setResponder(v -> value = v);
        setInitialFocus(name);
        addRenderableWidget(
                Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                        .bounds(x, y + 30, 112, 20)
                        .build());
        addRenderableWidget(
                Button.builder(CommonComponents.GUI_DONE, b -> apply())
                        .bounds(x + 118, y + 30, 112, 20)
                        .build());
    }

    private void apply() {
        save.accept(value.strip());
        onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == 257 || key == 335) {
            apply();
            return true;
        }
        return super.keyPressed(key, scan, mods);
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
    public void render(GuiGraphics g, int x, int y, float delta) {
        super.render(g, x, y, delta);
        g.drawCenteredString(font, title, width / 2, height / 2 - 31, BookUi.INK);
    }
}
