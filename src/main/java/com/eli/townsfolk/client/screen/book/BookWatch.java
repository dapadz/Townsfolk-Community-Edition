package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.village.security.WatchOrders;
import com.google.gson.JsonObject;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;

/**
 * Map orders are issued to one officer. The server resolves and validates every street position.
 */
final class BookWatch {
    private BookWatch() {}

    static String labelFor(String key, Object... args) {
        return tr("village.watch." + key, args);
    }

    static boolean editable(VillageOverviewScreen screen, JsonObject guard) {
        return screen.tab == 1 && screen.governs && guard != null && guard.has("watchRole");
    }

    static void controls(BookUi u, JsonObject guard, Box area) {
        UUID id = UUID.fromString(str(guard, "id"));
        var role = WatchOrders.Role.valueOf(str(guard, "watchRole").toUpperCase(Locale.ROOT));
        var shift = WatchOrders.Shift.valueOf(str(guard, "watchShift").toUpperCase(Locale.ROOT));
        int wait = n(guard, "watchWait");
        boolean ride = yes(guard, "watchRide"), train = yes(guard, "watchTrain");
        int x = area.x(), y = area.y(), width = (area.w() + 3) / 5;
        Box roleButton = new Box(x, y, width - 3, 17);
        u.button(
                roleButton,
                labelFor("role." + str(guard, "watchRole")),
                false,
                () ->
                        u.send(
                                "watch_role",
                                id,
                                (role.ordinal() + 1) % WatchOrders.Role.values().length));
        u.tip(roleButton, labelFor("roleHelp"));
        Box shiftButton = new Box(x + width, y, width - 3, 17);
        u.button(
                shiftButton,
                labelFor("shift." + str(guard, "watchShift")),
                false,
                () ->
                        u.send(
                                "watch_shift",
                                id,
                                (shift.ordinal() + 1) % WatchOrders.Shift.values().length));
        u.tip(shiftButton, labelFor("shiftHelp"));
        var delay = new Box(x + 2 * width, y, width - 3, 17);
        u.button(
                delay,
                labelFor("delay", wait),
                false,
                () ->
                        u.send(
                                "watch_wait",
                                id,
                                wait < 3
                                        ? 3
                                        : wait < 5
                                                ? 5
                                                : wait < 10
                                                        ? 10
                                                        : wait < 20 ? 20 : wait < 30 ? 30 : 1));
        u.tip(delay, labelFor("waitHelp"));
        u.button(
                new Box(x + 3 * width, y, width - 3, 17),
                labelFor(ride ? "riding" : "walking"),
                ride,
                () -> u.send("watch_ride", id, ride ? 0 : 1));
        var practice = new Box(x + 4 * width, y, width - 3, 17);
        u.button(
                practice,
                labelFor("practice"),
                train,
                () -> u.send("watch_train", id, train ? 0 : 1));
        u.tip(practice, labelFor("practiceHelp"));
        int count = array(guard, "watchPoints").size();
        y += 20;
        if (n(guard, "watchRoute") > 0) {
            u.button(
                    new Box(x, y, width * 2 - 3, 17),
                    BookSafety.text("card"),
                    false,
                    () -> u.screen.openSafety(BookSafety.GUARDS, id.toString()));
            u.button(
                    new Box(x + width * 2, y, width * 2 - 3, 17),
                    BookSafety.text("routesLink"),
                    false,
                    () -> u.screen.openSafety(BookSafety.PATROLS, id.toString()));
            trace(u, id, new Box(x + 4 * width, y, width - 3, 17));
            u.text(BookSafety.text("sharedHelp"), x, y + 21, area.w(), CYAN);
            return;
        }
        String mode = guard.has("watchFocus") ? "district" : count == 0 ? "auto" : "manual";
        u.text(
                labelFor(mode) + "  " + count + "/" + WatchOrders.LIMIT,
                x,
                y + 4,
                width * 2 - 4,
                GOLD);
        u.button(
                new Box(x + 2 * width, y, width - 3, 17),
                labelFor("undo"),
                false,
                count > 0 ? () -> u.send("watch_remove", id, count - 1) : null);
        u.button(
                new Box(x + 3 * width, y, width - 3, 17),
                labelFor("clear"),
                false,
                count > 0 || guard.has("watchFocus") ? () -> u.send("watch_clear", id, 0) : null);
        trace(u, id, new Box(x + 4 * width, y, width - 3, 17));
        u.text(labelFor("mapHelp"), x, y + 21, area.w(), CYAN);
    }

    private static void trace(BookUi u, UUID id, Box button) {
        if (BookSafety.mayObserve(u))
            u.button(button, labelFor("trace"), false, () -> BookSafety.observe(u, id.toString()));
    }

    static boolean point(
            VillageOverviewScreen screen, int x, int z, Integer floor, boolean district) {
        JsonObject guard = screen.selected();
        if (!editable(screen, guard) || n(guard, "watchRoute") > 0) return false;
        if (district && !array(guard, "watchPoints").isEmpty()) return false;
        int y = floor == null ? n(guard, "y") : floor;
        screen.send(
                district ? "watch_focus" : "watch_add",
                UUID.fromString(str(guard, "id")),
                BlockPos.asLong(x, y, z));
        return true;
    }
}
