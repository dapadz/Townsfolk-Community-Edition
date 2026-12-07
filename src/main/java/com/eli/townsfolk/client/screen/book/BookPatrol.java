package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;
import static com.eli.townsfolk.network.book.PatrolEdit.Operation.*;

import com.eli.townsfolk.network.book.PatrolEdit;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Coordinates draft edits, versioned server checks and the three columns of the patrol page. */
final class BookPatrol {
    private enum Tool {
        BROWSE,
        ADD,
        MOVE
    }

    private final PatrolMap map = new PatrolMap(this);
    private final Deque<PatrolDraft> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final PatrolPanels panels = new PatrolPanels(this);
    private PatrolDraft original;
    PatrolDraft draft;
    private VillageOverviewScreen screen;
    private boolean editable;
    private Tool tool = Tool.BROWSE;
    private int retries;
    private int validateAt = -1, expires, retryAt = -1;
    private PatrolEdit.Operation retry;
    private long request;
    private PatrolEdit.Operation pending;
    private String previousGuard = "", status = "";
    int point, failed = -1;
    final List<List<BlockPos>> legs = new ArrayList<>();

    static String label(String key, Object... values) {
        return tr("village.patrol." + key, values);
    }

    boolean dirty() {
        return !Objects.equals(original, draft);
    }

    boolean placing() {
        return tool != Tool.BROWSE;
    }

    boolean adding() {
        return tool == Tool.ADD;
    }

    boolean moving() {
        return tool == Tool.MOVE;
    }

    boolean locked() {
        return pending == SAVE || pending == DELETE;
    }

    boolean canEdit() {
        return editable && !locked();
    }

    boolean canUndo() {
        return canEdit() && !undo.isEmpty();
    }

    boolean canRedo() {
        return canEdit() && !redo.isEmpty();
    }

    int length() {
        return legs.stream().mapToInt(l -> Math.max(0, l.size() - 1)).sum();
    }

    void follow() {
        previousGuard = "";
    }

    void draw(BookUi u, Box b) {
        screen = u.screen;
        editable = u.governs;
        if (!u.data.has("patrolRoutes")) {
            u.center(label("loading"), b, MUTED);
            return;
        }
        var routes = u.rows("patrolRoutes");
        String guard = screen.safetyGuard();
        if (!guard.isEmpty()) guard += ":" + n(u.person(guard), "watchRoute");
        if (draft == null || !guard.equals(previousGuard) && !dirty() && !locked()) {
            JsonObject officer = u.person(screen.safetyGuard());
            int id = n(officer, "watchRoute");
            var row = routes.stream().filter(r -> n(r, "id") == id).findFirst().orElse(null);
            if (row != null) load(PatrolDraft.from(row));
            else if (officer != null && !array(officer, "watchPoints").isEmpty())
                load(PatrolDraft.from(officer));
            else if (!routes.isEmpty()) load(PatrolDraft.from(routes.getFirst()));
            else load(PatrolDraft.empty(label("default")));
        } else if (draft.id() > 0 && !dirty() && !locked()) {
            for (var row : routes) {
                if (n(row, "id") == draft.id()
                        && row.get("version").getAsLong() > draft.version()) {
                    load(PatrolDraft.from(row));
                    break;
                }
            }
        }
        previousGuard = guard;
        if (retryAt >= 0 && screen.ticks >= retryAt) {
            pending = null;
            retryAt = -1;
            var op = retry;
            retry = null;
            send(op);
        }
        if (pending != null && screen.ticks > expires) {
            pending = null;
            status = "timeout";
        }
        if (pending == null && validateAt >= 0 && screen.ticks >= validateAt) send(CHECK);
        int left = Math.clamp(b.w() / 5, 150, 310), right = Math.clamp(b.w() / 4, 186, 345);
        panels.routes(u, new Box(b.x(), b.y(), left, b.h()), routes);
        panels.points(u, new Box(b.right() - right, b.y(), right, b.h()));
        String message =
                placing()
                        ? label(adding() ? "place" : "relocate")
                        : status.isEmpty() ? "" : label(status, failed + 1);
        boolean error =
                failed >= 0
                        || Set.of("conflict", "denied", "inUse", "timeout", "busy", "duplicate")
                                .contains(status);
        map.draw(
                u,
                new Box(b.x() + left + 6, b.y(), b.w() - left - right - 12, b.h()),
                message,
                error && !placing() ? RED : CYAN);
    }

    private void load(PatrolDraft route) {
        original = draft = route;
        undo.clear();
        redo.clear();
        map.fit();
        cancel();
        pending = null;
        point = 0;
        screen.setScroll("patrolStops", 0);
        invalidatePath();
    }

    private void invalidatePath() {
        legs.clear();
        failed = -1;
        if (pending == CHECK) pending = null;
        validateAt = draft.points().isEmpty() ? -1 : screen.ticks + 8;
        status = draft.points().isEmpty() ? "empty" : "";
    }

    private void confirm(String message, Runnable next) {
        var client = Minecraft.getInstance();
        client.setScreen(
                new ConfirmScreen(
                        yes -> {
                            client.setScreen(screen);
                            if (yes) next.run();
                        },
                        Component.literal(draft.name()),
                        Component.literal(label(message))));
    }

    void confirmClose(Runnable close) {
        if (dirty()) confirm("discard", close);
        else close.run();
    }

    void choose(PatrolDraft next) {
        if (locked()) return;
        if (dirty()) confirm("discard", () -> load(next));
        else load(next);
    }

    void name(boolean create) {
        Runnable prompt =
                () ->
                        Minecraft.getInstance()
                                .setScreen(
                                        new BookNameScreen(
                                                screen,
                                                create ? "" : draft.name(),
                                                value -> {
                                                    if (value.isBlank()) return;
                                                    if (create) {
                                                        load(PatrolDraft.empty(value));
                                                        tool = Tool.ADD;
                                                    } else edit(draft.rename(value), point);
                                                }));
        if (create && dirty()) confirm("discard", prompt);
        else prompt.run();
    }

    void delete() {
        confirm("remove", () -> send(DELETE));
    }

    void select(int i) {
        point = i;
        cancel();
    }

    void center(int i) {
        select(i);
        map.reveal(draft.points().get(i));
    }

    void cancel() {
        tool = Tool.BROWSE;
    }

    void add() {
        tool = adding() ? Tool.BROWSE : Tool.ADD;
    }

    void move() {
        tool = moving() ? Tool.BROWSE : Tool.MOVE;
    }

    void shift() {
        edit(draft.cycle(), point);
    }

    void order(int i, int offset) {
        edit(draft.reorder(i, offset), i + offset);
    }

    void place(BlockPos at, int dragged) {
        if (!canEdit()) return;
        int target = dragged >= 0 ? dragged : adding() ? draft.points().size() : point;
        var next = draft.place(target, at);
        if (next == draft) {
            cancel();
            status = "duplicate";
            return;
        }
        edit(next, target);
    }

    private void edit(PatrolDraft next, int i) {
        if (!canEdit()) return;
        if (!draft.equals(next)) {
            if (undo.size() >= 48) undo.removeLast();
            undo.push(draft);
            redo.clear();
        }
        apply(next, i);
    }

    private void apply(PatrolDraft next, int i) {
        if (!draft.points().equals(next.points())) {
            draft = next;
            invalidatePath();
        } else draft = next;
        select(Math.max(0, Math.min(i, draft.points().size() - 1)));
        panels.reveal = true;
    }

    void history(boolean back) {
        var from = back ? undo : redo;
        if (!canEdit() || from.isEmpty()) return;
        (back ? redo : undo).push(draft);
        apply(from.pop(), point);
    }

    void send(PatrolEdit.Operation op) {
        if (locked() || op != CHECK && !editable) return;
        pending = op;
        validateAt = -1;
        request = ThreadLocalRandom.current().nextLong();
        failed = -1;
        expires = screen.ticks + 400;
        cancel();
        status = "checking";
        PacketDistributor.sendToServer(
                new PatrolEdit(
                        screen.village,
                        request,
                        op,
                        draft.id(),
                        draft.version(),
                        draft.name(),
                        draft.shift(),
                        draft.points()));
    }

    /** Ignore replies for an abandoned draft, a different book or an older selection. */
    void receive(JsonObject data) {
        if (screen == null
                || pending == null
                || data.get("patrolReply").getAsLong() != request
                || !screen.village.toString().equals(str(data, "village"))) return;
        var op = pending;
        pending = null;
        status = str(data, "status");
        if (!status.equals("busy")) retries = 0;
        int value = n(data, "value");
        if (status.equals("busy") && op == CHECK) {
            validateAt = screen.ticks + 12;
            return;
        }
        if (status.equals("busy") && retries++ < 2) {
            retryAt = screen.ticks + 8;
            retry = op;
            pending = op;
            status = "checking";
            return;
        }
        if (status.equals("deleted") || status.equals("saved")) {
            var routes = array(data, "patrolRoutes");
            screen.data.add("patrolRoutes", routes);
            if (status.equals("deleted")) {
                load(
                        routes.isEmpty()
                                ? PatrolDraft.empty(label("default"))
                                : PatrolDraft.from(routes.get(0).getAsJsonObject()));
                status = "deleted";
                return;
            }
            var saved =
                    routes.asList().stream()
                            .map(e -> e.getAsJsonObject())
                            .filter(r -> n(r, "id") == value)
                            .findFirst()
                            .orElseThrow();
            original = draft = PatrolDraft.from(saved);
            undo.clear();
            redo.clear();
        }
        if (status.equals("blocked") || status.equals("invalid")) failed = value - 1;
        if (status.equals("valid")) {
            var points =
                    array(data, "stops").asList().stream()
                            .map(e -> BlockPos.of(e.getAsLong()))
                            .toList();
            boolean clean = !dirty();
            draft = draft.replace(points);
            if (clean) original = draft;
        }
        legs.clear();
        for (var leg : array(data, "legs"))
            legs.add(
                    leg.getAsJsonArray().asList().stream()
                            .map(e -> BlockPos.of(e.getAsLong()))
                            .toList());
    }

    boolean click(double x, double y, int button) {
        return draft != null && map.click(x, y, button);
    }

    boolean drag(double x, double y, int button) {
        return map.drag(x, y, button);
    }

    boolean release(double x, double y, int button) {
        return map.release(x, y, button);
    }

    boolean scroll(double x, double y, double delta) {
        return map.scroll(x, y, delta);
    }

    boolean key(int key) {
        if (placing() && key == 256) {
            cancel();
            return true;
        }
        if (draft != null && Screen.hasControlDown() && (key == 90 || key == 89)) {
            history(key == 90 && !Screen.hasShiftDown());
            return true;
        }
        return false;
    }
}
