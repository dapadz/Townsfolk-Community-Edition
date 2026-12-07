package com.eli.townsfolk.client.screen;

import com.eli.townsfolk.client.screen.PanelUi.Box;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Lays out shared screen controls in the panel's coordinate system. */
public final class PanelButtons {
    private final Consumer<Button> register;
    private final List<Button> buttons = new ArrayList<>();
    private final List<Runnable> actions = new ArrayList<>();

    public PanelButtons(Consumer<Button> register) {
        this.register = register;
    }

    public void reset() {
        buttons.clear();
        actions.clear();
    }

    public void begin() {
        actions.clear();
    }

    public void finish() {
        for (int i = actions.size(); i < buttons.size(); i++) buttons.get(i).visible = false;
    }

    // Keep native widgets for keyboard activation and narration. Geometry is refreshed with the
    // drawing.
    public void control(Box rect, String text, Runnable action) {
        int i = actions.size();
        if (i == buttons.size()) {
            Button widget =
                    Button.builder(
                                    Component.empty(),
                                    ignored -> {
                                        if (i < actions.size() && actions.get(i) != null)
                                            actions.get(i).run();
                                    })
                            .bounds(0, 0, 10, 16)
                            .build();
            buttons.add(widget);
            register.accept(widget);
        }
        var widget = buttons.get(i);
        widget.setPosition(rect.x(), rect.y());
        widget.setWidth(rect.w());
        widget.setHeight(rect.h());
        if (!widget.getMessage().getString().equals(text))
            widget.setMessage(Component.literal(text));
        widget.visible = true;
        widget.active = action != null;
        actions.add(action);
    }
}
