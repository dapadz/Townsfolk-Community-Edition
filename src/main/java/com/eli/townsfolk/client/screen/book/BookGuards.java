package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookSafety.*;
import static com.eli.townsfolk.client.screen.book.BookUi.*;
import static com.eli.townsfolk.client.screen.book.BookWatch.labelFor;

import com.eli.townsfolk.client.screen.VillageChoiceScreen;
import com.eli.townsfolk.client.screen.VillageChoiceScreen.Choice;
import com.eli.townsfolk.village.security.WatchOrders;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Guard selection is local to the watch. Orders and equipment always come from the server. */
final class BookGuards {
    String selected = "";
    private boolean reveal;
    private BookDeployment deployment;

    void select(String id) {
        deployment = null;
        reveal = !selected.equals(id);
        selected = id;
    }

    void draw(BookUi u, Box b) {
        var roster = officers(u);
        if (roster.isEmpty()) {
            var empty = card(u, b, text("roster"), "shield");
            var center = new Box(empty.x(), empty.y() + empty.h() / 2 - 22, empty.w(), 19);
            u.center(text("noGuards"), center, MUTED);
            u.button(
                    new Box(center.x() + (center.w() - 168) / 2, center.bottom() + 5, 168, 19),
                    BookDefense.t("hire"),
                    false,
                    () -> u.tab(8));
            return;
        }
        JsonObject chosen =
                roster.stream()
                        .filter(p -> str(p, "id").equals(selected))
                        .findFirst()
                        .orElse(roster.getFirst());
        if (!selected.equals(str(chosen, "id"))) select(str(chosen, "id"));
        if (deployment != null) {
            deployment.draw(u, b, this);
            return;
        }
        int listWidth = Math.clamp(b.w() * 23 / 100, 158, 300);
        int gearWidth = Math.clamp(b.w() * 29 / 100, 186, 400);
        var list = new Box(b.x(), b.y(), listWidth, b.h());
        var gear = new Box(b.right() - gearWidth, b.y(), gearWidth, b.h());
        roster(u, list, roster, chosen);
        profile(u, new Box(list.right() + 6, b.y(), gear.x() - list.right() - 12, b.h()), chosen);
        equipment(u, gear, chosen);
    }

    private void roster(BookUi u, Box box, List<JsonObject> people, JsonObject guard) {
        var body = card(u, box, text("roster"), "", Integer.toString(people.size()), null);
        var area = new Box(body.x(), body.y(), body.w(), body.h() - 24);
        var button = new Box(body.x(), body.bottom() - 20, body.w(), 20);
        u.button(
                button,
                text("deployment"),
                yes(u.data, "watchDistributed"),
                () -> deployment = new BookDeployment(u, guard));
        u.tip(button, text("deploymentHelp"));
        int h = Math.clamp(area.h() / 6, 32, 41);
        if (reveal) {
            u.screen.setScroll(
                    "watchRoster", Math.max(0, people.indexOf(guard) * h - (area.h() - h) / 2));
            reveal = false;
        }
        int y = area.y() - u.scroll("watchRoster", area, h * people.size());
        u.clip(area);
        for (var entry : people) {
            var line = new Box(area.x(), y, area.w() - 4, h - 2);
            y += h;
            var visible = line.intersect(area);
            if (visible.h() <= 0) continue;
            boolean selectedRow = entry == guard;
            u.fill(line, selectedRow ? SELECT : u.hover(line) ? HOVER : DARK);
            if (selectedRow) u.fill(new Box(line.x(), line.y(), 2, line.h()), CYAN);
            int size = h - 11;
            u.face(entry, line.x() + 5, line.y() + 4, size);
            int x = line.x() + size + 10, top = line.y() + (line.h() - 21) / 2;
            String name = str(entry, "name");
            u.text(name, x, top, line.right() - x - 8, selectedRow ? CYAN : INK);
            u.text(
                    labelFor("role." + str(entry, "watchRole")),
                    x,
                    top + 12,
                    line.right() - x - 9,
                    MUTED);
            u.fill(new Box(line.right() - 6, top + 14, 3, 4), yes(entry, "onWatch") ? GREEN : LINE);
            u.screen.controls.control(
                    visible,
                    name,
                    () -> {
                        selected = str(entry, "id");
                        u.resetScroll("watchKit");
                        u.resetScroll("watchCard");
                    });
        }
        u.unclip();
    }

    private void profile(BookUi u, Box box, JsonObject guard) {
        String key = str(guard, "id");
        UUID id = UUID.fromString(key);
        var area = card(u, box, text("card"), "", text("profile"), () -> u.resident(key));
        boolean online = yes(guard, "present");
        int x = area.x(), w = area.w() - 4;
        int line = Math.clamp((area.h() - 68) / 4, 25, 34);
        int y = area.y() - u.scroll("watchCard", area, line * 4 + 68);
        u.clip(area);
        u.face(guard, x, y + 1, 37);
        u.text(str(guard, "name"), x + 43, y + 2, w - 43, GOLD);
        String duty =
                online
                        ? text(yes(guard, "onWatch") ? "onDuty" : "offDuty")
                                + " · "
                                + labelFor("shift." + str(guard, "shift"))
                        : BookDefense.t("away");
        u.text(duty, x + 43, y + 15, w - 43, MUTED);
        if (guard.has("hp"))
            u.text(
                    "♥ "
                            + BookResidents.hp(n(guard, "hp"))
                            + " / "
                            + BookResidents.hp(n(guard, "maxHp")),
                    x + 43,
                    y + 28,
                    w - 43,
                    n(guard, "health") < 45 ? RED : GREEN);
        y += 42;
        var route =
                u.rows("patrolRoutes").stream()
                        .filter(r -> n(r, "id") == n(guard, "watchRoute"))
                        .findFirst()
                        .orElse(null);
        String routeName =
                route != null
                        ? str(route, "name")
                        : guard.has("watchFocus")
                                ? labelFor("district")
                                : array(guard, "watchPoints").isEmpty()
                                        ? labelFor("auto")
                                        : labelFor("manual");
        var dogs =
                array(defense(u), "units").asList().stream()
                        .map(e -> e.getAsJsonObject())
                        .filter(d -> yes(d, "dog"))
                        .toList();
        var preferred =
                dogs.stream().filter(d -> key.equals(str(d, "preferred"))).findFirst().orElse(null);
        var companion =
                dogs.stream().filter(d -> key.equals(str(d, "handler"))).findFirst().orElse(null);
        String dog = preferred == null ? text("autoDog") : dogName(preferred);
        String dogTip = text("dogHelp");
        if (companion != null) dogTip += "\n" + text("accompanying", dogName(companion));

        field(
                u,
                x,
                y,
                w,
                line,
                "role",
                labelFor("role." + str(guard, "watchRole")),
                labelFor("roleHelp"),
                () -> options(u, id, "role", WatchOrders.Role.values()));
        y += line;
        field(
                u,
                x,
                y,
                w,
                line,
                "shift",
                labelFor("shift." + str(guard, "watchShift")),
                labelFor("shiftHelp"),
                () -> options(u, id, "shift", WatchOrders.Shift.values()));
        y += line;
        field(u, x, y, w, line, "route", routeName, text("routeHelp"), () -> routes(u, id));
        y += line;
        field(
                u,
                x,
                y,
                w,
                line,
                "dog",
                dogs.isEmpty() ? text("noDogs") : dog,
                dogTip,
                dogs.isEmpty() ? null : () -> dogChoices(u, id, dogs));
        y += line + 3;
        boolean observe = mayObserve(u);
        int half = observe ? (w - 4) / 2 : w;
        u.button(
                new Box(x, y, half, 20),
                text("viewRoute"),
                false,
                () -> u.screen.openSafety(PATROLS, key));
        if (observe)
            u.button(
                    new Box(x + half + 4, y, w - half - 4, 20),
                    text("observe"),
                    true,
                    () -> observe(u, key));
        u.unclip();
    }

    private static void field(
            BookUi u,
            int x,
            int y,
            int width,
            int height,
            String key,
            String value,
            String tip,
            Runnable choose) {
        int left = width * 38 / 100;
        u.text(text(key), x, y + (height - 9) / 2, left - 4, MUTED);
        var control = new Box(x + left, y + (height - 20) / 2, width - left, 20);
        u.button(control, value, false, u.governs ? choose : null);
        u.tip(control, text(key) + " · " + value + "\n" + tip);
    }

    private static void choices(BookUi u, String title, List<Choice> list) {
        Minecraft.getInstance()
                .setScreen(new VillageChoiceScreen(u.screen, Component.literal(title), list));
    }

    private static void options(BookUi u, UUID id, String key, Enum<?>[] values) {
        var list = new ArrayList<Choice>();
        for (var value : values) {
            String label = labelFor(key + "." + value.name().toLowerCase(Locale.ROOT));
            list.add(
                    new Choice(
                            Component.literal(label),
                            () -> u.send("watch_" + key, id, value.ordinal())));
        }
        choices(u, text(key), list);
    }

    private static void routes(BookUi u, UUID id) {
        var list = new ArrayList<Choice>();
        list.add(
                new Choice(
                        Component.literal(labelFor("auto")), () -> u.send("watch_route", id, 0)));
        for (var route : u.rows("patrolRoutes")) {
            String label = str(route, "name") + " · " + labelFor("shift." + str(route, "shift"));
            list.add(
                    new Choice(
                            Component.literal(label),
                            () -> u.send("watch_route", id, n(route, "id"))));
        }
        list.add(
                new Choice(
                        Component.literal(text("routesLink")),
                        () -> u.screen.openSafety(PATROLS, id.toString())));
        choices(u, text("route"), list);
    }

    static String dogName(JsonObject dog) {
        if (dog.has("name")) return component(dog.get("name"));
        String uuid = str(dog, "id");
        return text("dog") + " · " + uuid.substring(0, Math.min(6, uuid.length()));
    }

    private static void dogChoices(BookUi u, UUID id, List<JsonObject> dogs) {
        var list = new ArrayList<Choice>();
        list.add(new Choice(Component.literal(text("autoDog")), () -> u.send("watch_dog", id, 0)));
        for (var dog : dogs) {
            if (n(dog, "dogId") <= 0) continue;
            var keeper = u.person(str(dog, "preferred"));
            String name = dogName(dog) + (keeper == null ? "" : " · " + str(keeper, "name"));
            list.add(
                    new Choice(
                            Component.literal(name),
                            () -> u.send("watch_dog", id, n(dog, "dogId"))));
        }
        choices(u, text("dog"), list);
    }

    private static void equipment(BookUi u, Box box, JsonObject guard) {
        var body =
                card(
                        u,
                        box,
                        text("gear"),
                        "iron_chestplate",
                        text("supplies"),
                        () -> u.screen.openSafety(SUPPLIES, str(guard, "id")));
        var kit = array(guard, "watchEquipment");
        int rowHeight = Math.clamp((body.h() - 84) / Math.max(1, kit.size()), 19, 27);
        int y = body.y() - u.scroll("watchKit", body, Math.max(1, kit.size()) * rowHeight + 84);
        int x = body.x(), w = body.w() - 4;
        u.clip(body);
        if (kit.isEmpty()) {
            u.text(
                    yes(guard, "present") ? text("noGear") : BookDefense.t("away"),
                    x,
                    y + 5,
                    w,
                    MUTED);
            y += rowHeight;
        }
        for (var item : kit) {
            var resource = ResourceLocation.tryParse(item.getAsString());
            if (resource == null) continue;
            var name = BuiltInRegistries.ITEM.get(resource).getDescription().getString();
            u.item(resource.toString(), x, y + 1, 16);
            u.text(name, x + 22, y + 5, w - 22, INK);
            y += rowHeight;
        }
        UUID id = UUID.fromString(str(guard, "id"));
        pair(
                u,
                new Box(x, y, w, 16),
                text("arrows"),
                guard.has("watchArrows") ? str(guard, "watchArrows") : "—",
                INK);
        pair(
                u,
                new Box(x, y + 16, w, 16),
                tr("village.book.people.satiety"),
                guard.has("hunger") ? n(guard, "hunger") + "%" : "—",
                n(guard, "hunger") < 30 ? GOLD : GREEN);
        y += 37;
        boolean ride = yes(guard, "watchRide"), training = yes(guard, "watchTrain");
        var travel = new Box(x, y, (w - 4) / 2, 19);
        u.button(
                travel,
                labelFor(ride ? "riding" : "walking"),
                ride,
                u.governs ? () -> u.send("watch_ride", id, ride ? 0 : 1) : null);
        var practice = new Box(travel.right() + 4, y, w - travel.w() - 4, 19);
        u.button(
                practice,
                labelFor("practice"),
                training,
                u.governs ? () -> u.send("watch_train", id, training ? 0 : 1) : null);
        u.tip(practice, labelFor("practiceHelp"));
        var delay = new Box(x, y + 23, w, 19);
        u.button(
                delay,
                labelFor("delay", n(guard, "watchWait")),
                false,
                u.governs
                        ? () -> {
                            var choices = new ArrayList<Choice>();
                            for (int seconds = 1; seconds <= 30; seconds++) {
                                int wait = seconds;
                                choices.add(
                                        new Choice(
                                                Component.literal(labelFor("delay", wait)),
                                                () -> u.send("watch_wait", id, wait)));
                            }
                            choices(u, labelFor("delay", n(guard, "watchWait")), choices);
                        }
                        : null);
        u.tip(delay, labelFor("waitHelp"));
        u.unclip();
    }
}
