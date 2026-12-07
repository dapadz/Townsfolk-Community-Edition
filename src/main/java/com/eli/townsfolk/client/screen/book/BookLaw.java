package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.client.screen.VillageChoiceScreen;
import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.village.justice.CityLaws;
import com.eli.townsfolk.village.justice.CityLaws.Preset;
import com.eli.townsfolk.village.justice.VillageJustice.Decision;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;

/** The server supplies the current code and allowed decisions for each open case. */
final class BookLaw {
    private static final UUID NONE = new UUID(0, 0);

    private static String label(String key, Object... args) {
        return tr("village.law." + key, args);
    }

    static void draw(BookUi ui, Box b) {
        int left = (b.w() - 6) * 58 / 100;
        var area =
                BookSafety.card(
                        ui,
                        new Box(b.x(), b.y(), left, b.h()),
                        label("title"),
                        "writable_book",
                        ui.governs ? "" : BookSafety.text("readOnly"),
                        null);
        var notes =
                BookSafety.card(
                        ui,
                        new Box(b.x() + left + 6, b.y(), b.w() - left - 6, b.h()),
                        BookSafety.text("currentCode"),
                        "book",
                        BookSafety.text("court"),
                        () -> ui.screen.openSafety(BookSafety.COURT, ""));
        JsonObject laws = ui.root.getAsJsonObject("laws");
        if (laws == null) return;
        String preset = str(laws, "preset");
        String[] titles = {
            label("preset", label("preset." + preset)),
            label(yes(laws, "automatic") ? "autoOn" : "autoOff"),
            BookSafety.text("review")
        };
        String[] explanations = {
            label("custom".equals(preset) ? "customTip" : "tip." + preset),
            label("repeatTip"),
            BookSafety.text("reviewHelp")
        };
        int content = 24;
        for (var explanation : explanations)
            content +=
                    24 + 12 * ui.font.split(Component.literal(explanation), notes.w() - 7).size();
        int y = notes.y() - ui.scroll("lawNotes", notes, content);
        ui.clip(notes);
        for (int i = 0; i < titles.length; i++) {
            ui.text(titles[i], notes.x(), y + 4, notes.w() - 7, GOLD);
            y += 18;
            for (var line : ui.font.split(Component.literal(explanations[i]), notes.w() - 7)) {
                ui.g.drawString(ui.font, line, notes.x(), y, MUTED, false);
                y += 12;
            }
            y += 6;
        }
        ui.button(
                new Box(notes.x(), y, notes.w() - 5, 19),
                BookSafety.text("activeCases", BookCourt.active(ui)),
                false,
                () -> ui.screen.openSafety(BookSafety.COURT, ""));
        ui.unclip();
        rules(ui, area, laws);
    }

    private static void rules(BookUi ui, Box area, JsonObject laws) {
        int height = Math.clamp((area.h() - 50) / (Crime.values().length - 1), 23, 32);
        int x = area.x(),
                w = area.w() - 5,
                y =
                        area.y()
                                - ui.scroll(
                                        "cityLaws",
                                        area,
                                        50 + (Crime.values().length - 1) * height);
        ui.clip(area);
        var style = new Box(x, y, w, 20);
        ui.button(
                style,
                label("preset", label("preset." + str(laws, "preset"))),
                false,
                ui.governs ? () -> presets(ui) : null);
        ui.tip(style, label("customTip"));
        y += 26;
        for (Crime crime : Crime.values()) {
            if (crime == Crime.NONE) continue;
            var row = new Box(x, y, w, 23);
            ui.fill(row, DARK);
            ui.text(crime.displayName.getString(), x + 5, y + 7, w / 2 - 9, INK);
            String key = str(laws, crime.key());
            var button = new Box(x + w / 2, y + 2, w - w / 2 - 2, 19);
            ui.button(
                    button,
                    label("penalty." + key),
                    false,
                    ui.governs ? () -> penalty(ui, crime) : null);
            ui.tip(
                    row,
                    crime.displayName.getString()
                            + " · "
                            + label("penalty." + key)
                            + "\n"
                            + label("tip." + key));
            y += height;
        }
        boolean automatic = yes(laws, "automatic");
        var toggle = new Box(x, y + 3, w, 20);
        ui.button(
                toggle,
                label(automatic ? "autoOn" : "autoOff"),
                automatic,
                ui.governs
                        ? () ->
                                confirm(
                                        ui,
                                        label(automatic ? "autoOff" : "autoOn"),
                                        label("repeatTip"),
                                        () -> ui.send("law_auto", NONE, automatic ? 0 : 1))
                        : null);
        ui.tip(toggle, label("repeatTip"));
        ui.unclip();
    }

    private static void presets(BookUi ui) {
        var list = new ArrayList<VillageChoiceScreen.Choice>();
        for (Preset preset : Preset.values()) {
            if (preset == Preset.CUSTOM) continue;
            String name = label("preset." + CityLaws.key(preset));
            list.add(
                    new VillageChoiceScreen.Choice(
                            Component.literal(name),
                            () ->
                                    confirm(
                                            ui,
                                            name,
                                            label("tip." + CityLaws.key(preset)),
                                            () -> ui.send("law_preset", NONE, preset.ordinal()))));
        }
        Minecraft.getInstance()
                .setScreen(
                        new VillageChoiceScreen(
                                ui.screen, Component.literal(label("title")), list));
    }

    private static void penalty(BookUi ui, Crime crime) {
        var list = new ArrayList<VillageChoiceScreen.Choice>();
        for (var option : CityLaws.choices(crime)) {
            String key = CityLaws.key(option);
            String name = label("penalty." + key);
            list.add(
                    new VillageChoiceScreen.Choice(
                            Component.literal(name),
                            () ->
                                    confirm(
                                            ui,
                                            crime.displayName.getString() + " · " + name,
                                            label("tip." + key),
                                            () ->
                                                    ui.send(
                                                            "law_rule",
                                                            new UUID(0, crime.ordinal()),
                                                            option.ordinal()))));
        }
        Minecraft.getInstance()
                .setScreen(new VillageChoiceScreen(ui.screen, crime.displayName, list));
    }

    static void review(BookUi ui, JsonObject row) {
        var list = new ArrayList<VillageChoiceScreen.Choice>();
        String who = str(row, "name");
        UUID caseId = UUID.fromString(str(row, "id"));
        for (var raw : array(row, "decisions")) {
            int index = raw.getAsInt();
            if (index < 0 || index >= Decision.values().length) continue;
            String key = CityLaws.key(Decision.values()[index]);
            String name = label("decision." + key);
            list.add(
                    new VillageChoiceScreen.Choice(
                            Component.literal(name),
                            () ->
                                    confirm(
                                            ui,
                                            name + " · " + who,
                                            label("tip." + key),
                                            () -> ui.send("case_revise", caseId, index))));
        }
        Minecraft.getInstance()
                .setScreen(new VillageChoiceScreen(ui.screen, Component.literal(who), list));
    }

    private static void confirm(BookUi ui, String title, String detail, Runnable send) {
        Minecraft client = Minecraft.getInstance();
        client.setScreen(
                new ConfirmScreen(
                        approved -> {
                            client.setScreen(ui.screen);
                            if (approved && client.getConnection() != null) send.run();
                        },
                        Component.literal(title + "?"),
                        Component.literal(detail)));
    }
}
