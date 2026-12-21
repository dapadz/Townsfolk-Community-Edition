package com.eli.townsfolk.client.screen;

import com.eli.townsfolk.client.screen.book.VillageOverviewScreen;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.farming.PenSettings;
import com.google.gson.JsonObject;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Edits a snapshot. All fields are applied together, after permission and range checks on the
 * server.
 */
public final class PenScreen extends Screen {
    private final VillageOverviewScreen parent;
    private final JsonObject data;
    private final BuildingType type;
    private final boolean editable;
    private final Consumer<UUID> save;
    private int limit, reserve;
    private boolean breed, buy, sell, milk;
    private int x, y, w;

    public PenScreen(
            VillageOverviewScreen parent,
            Component title,
            JsonObject data,
            boolean editable,
            Consumer<UUID> save) {
        super(title);
        this.parent = parent;
        this.data = data;
        this.type = BuildingType.byKey(data.get("type").getAsString());
        this.editable = editable;
        this.save = save;
        limit = number("animalLimit");
        reserve = number("animalReserve");
        breed = flag("breedAnimals");
        buy = flag("buyAnimals");
        sell = flag("sellAnimals");
        milk = flag("produceMilk");
    }

    private int number(String key) {
        return data.has(key) ? data.get(key).getAsInt() : 0;
    }

    private boolean flag(String key) {
        return data.has(key) && data.get(key).getAsBoolean();
    }

    private Component t(String key, Object... args) {
        return Component.translatable("village.pen." + key, args);
    }

    private void adjust(boolean maximum, int delta) {
        if (maximum) limit = Math.clamp(limit + delta, 2, 256);
        reserve = Math.clamp(reserve + (maximum ? 0 : delta), 2, limit);
    }

    private void toggler(String key, boolean value, Runnable action, int column, int row) {
        int bw = (w - 4) / 2;
        Button button =
                Button.builder(
                                t(key, t(value ? "on" : "off")),
                                b -> {
                                    action.run();
                                    rebuildWidgets();
                                })
                        .bounds(x + column * (bw + 4), y + 122 + row * 21, bw, 19)
                        .tooltip(Tooltip.create(t(key + "_help")))
                        .build();
        button.active = editable;
        addRenderableWidget(button);
    }

    @Override
    protected void init() {
        w = Math.min(width - 32, 390);
        x = (width - w) / 2;
        y = (height - 204) / 2;
        for (int i = 0; i < (PenSettings.sells(type) ? 2 : 1); i++) {
            boolean max = i == 0;
            int column = 0;
            for (int delta : new int[] {-5, -1, 1, 5}) {
                Button button =
                        Button.builder(
                                        Component.literal((delta > 0 ? "+" : "") + delta),
                                        b -> adjust(max, delta))
                                .bounds(x + w - 104 + 26 * column++, y + 76 + i * 21, 24, 18)
                                .build();
                button.active = editable;
                addRenderableWidget(button);
            }
        }
        toggler("breed", breed, () -> breed = !breed, 0, 0);
        toggler("buy", buy, () -> buy = !buy, 1, 0);
        if (PenSettings.sells(type))
            toggler(
                    type == BuildingType.PET_PASTURE ? "pets" : "sell",
                    sell,
                    () -> sell = !sell,
                    0,
                    1);
        if (PenSettings.dairy(type)) toggler("milk", milk, () -> milk = !milk, 1, 1);
        addRenderableWidget(
                Button.builder(CommonComponents.GUI_BACK, b -> onClose())
                        .bounds(x, y + 180, w / 3, 20)
                        .build());
        addRenderableWidget(
                                Button.builder(
                                                t("save"),
                                                b -> {
                                                    onClose();
                                                    save.accept(
                                                            PenSettings.encode(
                                                                    type, limit, reserve, breed,
                                                                    buy, sell, milk));
                                                })
                                        .bounds(x + w / 3 + 4, y + 180, w - w / 3 - 4, 20)
                                        .build())
                        .active =
                editable;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    private void line(GuiGraphics g, Component c, int row, int width, int colour) {
        g.drawString(
                font, font.plainSubstrByWidth(c.getString(), width), x, y + row, colour, false);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xF6101A20);
        g.fill(x - 10, y - 8, x + w + 10, y + 210, 0xFF21333A);
        int gold = 0xFFE5C77C, ink = 0xFFE5EBDD, muted = 0xFFB7CCC7;
        line(g, title, 2, w, gold);
        if (data.has("animals")) {
            int adults = number("adults"), total = number("animals");
            line(g, t("count", total, adults, number("young")), 20, w, ink);
            line(
                    g,
                    t(
                            "equipment",
                            t(flag("fenced") ? "yes" : "no"),
                            t(flag("chest") ? "yes" : "no")),
                    34,
                    w,
                    muted);
            if (data.has("feeders")) {
                line(
                        g,
                        t(
                                "supply",
                                number("feeders"),
                                number("rations"),
                                number("drinkers"),
                                number("water")),
                        48,
                        w,
                        gold);
                if (type == BuildingType.CHICKEN_COOP)
                    line(g, t("housed", number("housed"), number("coopEggs")), 61, w, muted);
            } else if (data.has("cats")) {
                line(g, t("pets", number("cats"), number("wolves")), 48, w, ink);
                line(g, t("petFood"), 61, w, muted);
            } else line(g, t("hand"), 48, w, muted);
        } else line(g, t("unloaded"), 21, w, muted);
        line(g, t("limit", limit), 81, w - 106, ink);
        if (PenSettings.sells(type)) line(g, t("reserve", reserve), 102, w - 106, ink);
        else line(g, t("no_sale"), 102, w, muted);
        line(
                g,
                number("away") > 0
                        ? t("away", number("away"))
                        : t(number("animals") > limit ? "excess" : "hint"),
                167,
                w,
                muted);
        super.render(g, mx, my, delta);
    }
}
