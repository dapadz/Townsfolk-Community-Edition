package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookSafety.*;
import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.client.screen.VillageChoiceScreen;
import com.eli.townsfolk.client.screen.VillageChoiceScreen.Choice;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Economy;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Defence contracts, their actual progress and the defenders already in service. */
final class BookDefense {
    private static final UUID NONE = new UUID(0, 0);

    static String t(String key, Object... args) {
        return tr("village.defense." + key, args);
    }

    static void draw(BookUi u, Box b) {
        var data = defense(u);
        int height = Math.clamp(b.h() * 2 / 5, 120, 144);
        int left = (b.w() - 6) / 2;
        order(u, data, new Box(b.x(), b.y(), left, height), true);
        order(u, data, new Box(b.x() + left + 6, b.y(), b.w() - left - 6, height), false);
        var roster = new Box(b.x(), b.y() + height + 6, b.w(), b.h() - height - 6);
        var body =
                card(
                        u,
                        roster,
                        t("roster"),
                        "shield",
                        t(
                                "funds",
                                Economy.format(n(data, "spendable")),
                                Economy.format(n(data, "reserved"))),
                        () -> u.tab(5));
        var units = array(data, "units");
        if (units.isEmpty()) {
            u.center(text("noDefenders"), body, MUTED);
            return;
        }
        int y = body.y() - u.scroll("defenseUnits", body, units.size() * 28);
        u.clip(body);
        for (var raw : units) {
            var line = new Box(body.x(), y, body.w() - 5, 25);
            y += 28;
            if (line.bottom() <= body.y() || line.y() >= body.bottom()) continue;
            unit(u, raw.getAsJsonObject(), line);
        }
        u.unclip();
    }

    private static void unit(BookUi u, JsonObject row, Box line) {
        boolean dog = yes(row, "dog");
        int x = line.x(), y = line.y(), width = line.w();
        u.fill(line, DARK);
        u.item(dog ? "minecraft:bone" : "minecraft:iron_block", x + 5, y + 4, 16);
        String name =
                dog
                        ? BookGuards.dogName(row)
                        : row.has("name") ? component(row.get("name")) : text("golem");
        u.text(name, x + 26, y + 8, width / 4 - 29, INK);
        int hp = n(row, "health"), max = n(row, "max");
        u.text(
                max > 0 ? "♥ " + hp + " / " + max : t("away"),
                x + width / 4,
                y + 8,
                width / 5 - 6,
                max <= 0 ? MUTED : hp * 2 <= max ? RED : GREEN);
        var right = new Box(x + width * 2 / 3, y + 3, width - width * 2 / 3 - 4, 19);
        int mid = x + width * 9 / 20;
        if (dog) {
            var handler = u.person(str(row, "handler"));
            var preferred = u.person(str(row, "preferred"));
            u.text(
                    row.has("fed") ? t(yes(row, "fed") ? "fed" : "ration") : "—",
                    mid,
                    y + 8,
                    right.x() - mid - 4,
                    yes(row, "fed") ? GREEN : GOLD);
            String keeper = handler == null ? t("rest") : str(handler, "name");
            String id = str(handler == null ? preferred : handler, "id");
            u.button(right, keeper, false, () -> u.screen.openSafety(GUARDS, id));
            u.tip(
                    right,
                    text("dog")
                            + " · "
                            + (preferred == null ? text("autoDog") : str(preferred, "name"))
                            + "\n"
                            + text("keeperHelp"));
        } else {
            long post = row.get("post").getAsLong();
            var site = post == 0 ? null : u.place(post);
            u.text(text("golem"), mid, y + 8, right.x() - mid - 4, MUTED);
            u.button(
                    right,
                    t("post", site == null ? t("auto") : label(site)),
                    false,
                    u.governs ? () -> posts(u, UUID.fromString(str(row, "id"))) : null);
            u.tip(right, t("postTip"));
        }
    }

    private static void order(BookUi u, JsonObject data, Box box, boolean dog) {
        String key = dog ? "dog" : "golem";
        String command = dog ? "guard_dogs" : "city_golems";
        int target = n(data, key + "Target"), cost = n(data, key + "Cost");
        var area =
                card(
                        u,
                        box,
                        t(key, n(data, key + "Count"), target),
                        dog ? "wolf_armor" : "carved_pumpkin",
                        cost > 0 ? Economy.format(cost) : "",
                        null);
        int x = area.x(), y = area.y(), w = area.w();
        u.text(text("target"), x + 2, y + 5, w - 150, MUTED);
        int start = area.right() - 143;
        u.button(
                new Box(start, y, 62, 18),
                t("auto"),
                yes(data, key + "Auto"),
                u.governs ? () -> u.send(command, NONE, -1) : null);
        u.button(
                new Box(start + 66, y, 21, 18),
                "−",
                false,
                u.governs && target > 0 ? () -> u.send(command, NONE, target - 1) : null);
        u.center(Integer.toString(target), new Box(start + 87, y, 35, 18), CYAN);
        u.button(
                new Box(start + 122, y, 21, 18),
                "+",
                false,
                u.governs && target < 32 ? () -> u.send(command, NONE, target + 1) : null);
        var tip = t(key + "Tip");
        var lines = u.font.split(Component.literal(tip), w - 6);
        int lineY = y + 24;
        for (var line : lines) {
            if (lineY + 9 > area.bottom() - 25) break;
            u.g.drawString(u.font, line, x + 2, lineY, MUTED, false);
            lineY += 11;
        }
        u.tip(new Box(x, y + 21, w, area.h() - 46), tip);
        String status = str(data, key + "Status");
        int progress = n(data, key + "Progress");
        var state = new Box(x, area.bottom() - 23, w, 18);
        boolean ordered = cost > 0 && data.has(key + "Site");
        u.fill(state, ordered && u.hover(state) ? HOVER : DARK);
        String description = status.isEmpty() ? "—" : t("order." + status);
        u.text(
                description,
                x + 4,
                state.y() + 5,
                w - (ordered ? 41 : 8),
                "ready".equals(status) ? GREEN : ordered ? INK : GOLD);
        if (ordered) {
            u.text(progress + "%", area.right() - 35, state.y() + 5, 33, CYAN);
            u.fill(new Box(x, area.bottom() - 3, w, 3), LINE);
            u.fill(new Box(x, area.bottom() - 3, w * progress / 100, 3), CYAN);
            u.screen.controls.control(
                    state, description, () -> u.building(data.get(key + "Site").getAsLong()));
            u.tip(state, t("vendor"));
        }
    }

    private static void posts(BookUi u, UUID unit) {
        var choices = new ArrayList<Choice>();
        choices.add(new Choice(Component.literal(t("auto")), () -> u.send("golem_post", unit, 0)));
        for (var place : u.rows("buildings")) {
            switch (BuildingType.byKey(str(place, "type"))) {
                case GUARD_POST, TOWN_HALL, TOWN_SQUARE, BARRACKS, GENERAL_STORE -> {
                    long id = place.get("id").getAsLong();
                    String name =
                            label(place) + " · " + n(place, "doorX") + ", " + n(place, "doorZ");
                    choices.add(
                            new Choice(
                                    Component.literal(name), () -> u.send("golem_post", unit, id)));
                }
                default -> {}
            }
        }
        Minecraft.getInstance()
                .setScreen(
                        new VillageChoiceScreen(
                                u.screen, Component.literal(BookWatch.labelFor("post")), choices));
    }
}
