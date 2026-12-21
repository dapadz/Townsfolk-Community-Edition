package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.village.Calendar;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * A branch spans three generations. Select a relative to move the focus, including across deaths.
 */
final class BookFamilyTree {
    private static final UUID NONE = new UUID(0L, 0L);

    private record Branch(UUID person, int page) {}

    private final ArrayDeque<Branch> previous = new ArrayDeque<>();
    private Branch current;
    private JsonObject report;
    private int retry;
    private int zoom, pan;

    private static String t(String key, Object... values) {
        return tr("village.book.people." + key, values);
    }

    boolean visible() {
        return current != null;
    }

    void close() {
        current = null;
        report = null;
        previous.clear();
    }

    void open(VillageOverviewScreen screen, String id, int page) {
        Branch next = new Branch(id.isEmpty() ? NONE : UUID.fromString(id), page);
        if (next.equals(current)) return;
        if (current != null && (current.page < 0 || page < 0)) previous.push(current);
        show(screen, next);
    }

    private void show(VillageOverviewScreen screen, Branch branch) {
        current = branch;
        pan = 0;
        zoom = 0;
        report = null;
        screen.setScroll("familyTree", 0);
        request(screen);
    }

    private void request(VillageOverviewScreen screen) {
        retry = screen.ticks + 20;
        screen.send("family_tree", current.person, current.page);
    }

    void receive(JsonObject data) {
        if (current != null
                && current.person.toString().equals(str(data, "person"))
                && current.page == n(data, "page")) report = data;
    }

    boolean back(VillageOverviewScreen screen) {
        if (current == null) return false;
        if (previous.isEmpty()) close();
        else show(screen, previous.pop());
        return true;
    }

    void draw(BookUi u, Box frame) {
        u.panel(frame);
        Box b = frame.inset(7);
        boolean archive = current.page >= 0;
        u.button(new Box(b.x(), b.y(), 62, 18), t("treeBack"), false, () -> back(u.screen));
        u.center(
                t(archive ? "archive" : "tree"), new Box(b.x() + 64, b.y(), b.w() - 158, 18), GOLD);
        if (!archive)
            u.button(
                    new Box(b.right() - 90, b.y(), 90, 18),
                    t("archive"),
                    false,
                    () -> open(u.screen, "", 0));
        if (report == null) {
            if (u.screen.ticks >= retry) request(u.screen);
            u.center(t("treeLoading"), b, MUTED);
            return;
        }
        var people =
                array(report, "cards").asList().stream().map(JsonElement::getAsJsonObject).toList();
        if (people.isEmpty()) {
            u.center(t("noFamily"), b, MUTED);
            return;
        }
        if (archive) {
            int pages = n(report, "pages");
            u.button(
                    new Box(b.right() - 90, b.y(), 18, 18),
                    "‹",
                    false,
                    current.page == 0 ? null : () -> open(u.screen, "", current.page - 1));
            u.center((current.page + 1) + "/" + pages, new Box(b.right() - 72, b.y(), 54, 18), INK);
            u.button(
                    new Box(b.right() - 18, b.y(), 18, 18),
                    "›",
                    false,
                    current.page + 1 >= pages ? null : () -> open(u.screen, "", current.page + 1));
        }
        int extraTop = report.has("memorial") ? 21 : 0;
        if (extraTop != 0)
            u.button(
                    new Box(b.x(), b.y() + 23, b.w(), 18),
                    tr("village.parish.card"),
                    false,
                    () -> u.send("grave_card", current.person, 0));
        Box area = new Box(b.x(), b.y() + 24 + extraTop, b.w(), b.h() - 24 - extraTop);
        if (archive) {
            int columns = Math.clamp(area.w() / 155, 1, 4);
            int top = area.y() - u.scroll("familyTree", area, gridHeight(people, columns));
            u.clip(area);
            grid(u, area, people, columns, top);
            u.unclip();
            return;
        }
        drawBranch(u, area, people);
    }

    private static List<JsonObject> roles(List<JsonObject> people, String... roles) {
        var values = List.of(roles);
        return people.stream().filter(p -> values.contains(str(p, "role"))).toList();
    }

    private static long born(JsonObject p) {
        return p.has("born") ? p.get("born").getAsLong() : Long.MAX_VALUE;
    }

    private record Node(JsonObject person, Box box) {
        int center() {
            return box.x() + box.w() / 2;
        }
    }

    private static List<Node> row(List<JsonObject> people, int center, int step, int y) {
        List<Node> nodes = new ArrayList<>();
        int x = center - people.size() * step / 2;
        for (var p : people) {
            nodes.add(new Node(p, new Box(x + 5, y, step - 10, 54)));
            x += step;
        }
        return nodes;
    }

    private void drawBranch(BookUi u, Box area, List<JsonObject> people) {
        var parents = roles(people, "father", "mother");
        var peers = new ArrayList<>(roles(people, "self", "brother", "sister"));
        peers.sort(Comparator.comparingLong(BookFamilyTree::born));
        var self = roles(peers, "self");
        if (self.isEmpty()) {
            u.center(t("noFamily"), area, MUTED);
            return;
        }
        int focus = peers.indexOf(self.getFirst());
        var spouse = roles(people, "husband", "wife");
        peers.addAll(focus + 1, spouse);
        var children =
                roles(people, "son", "daughter").stream()
                        .sorted(Comparator.comparingLong(BookFamilyTree::born))
                        .toList();
        var extra =
                people.stream()
                        .filter(
                                p ->
                                        !parents.contains(p)
                                                && !peers.contains(p)
                                                && !children.contains(p))
                        .toList();
        int count = Math.max(peers.size(), Math.max(parents.size(), children.size()));
        int width = area.w() - 6;
        int step = Math.clamp(width / count, 86, 168) + zoom * 24;
        int overflow = Math.max(0, count * step - width);
        int start =
                Math.clamp((2 * focus + 1 - peers.size()) * step / 2, -overflow / 2, overflow / 2);
        int offset = Math.clamp(start + pan, -overflow / 2, overflow / 2);
        int cx = area.x() + width / 2 - offset;
        int y = area.y();
        u.button(
                new Box(area.x(), y, 22, 18),
                "‹",
                false,
                offset <= -overflow / 2 ? null : () -> pan = offset - start - step);
        u.button(
                new Box(area.right() - 22, y, 22, 18),
                "›",
                false,
                offset >= overflow / 2 ? null : () -> pan = offset - start + step);
        int mid = area.x() + width / 2;
        u.button(new Box(mid - 77, y, 20, 18), "−", false, zoom == 0 ? null : () -> zoom--);
        u.button(
                new Box(mid - 54, y, 108, 18),
                t("treeCenter"),
                false,
                () -> {
                    pan = zoom = 0;
                    u.screen.setScroll("familyTree", 0);
                });
        u.button(new Box(mid + 57, y, 20, 18), "+", false, zoom == 3 ? null : () -> zoom++);
        int footer = area.h() >= 240 ? 26 : 0;
        Box view = new Box(area.x(), y + 23, area.w(), area.h() - 23 - footer);
        int columns = Math.clamp(width / 155, 1, 4);
        int gap = Math.clamp((view.h() - 170) / 3, 21, 44);
        int stride = 54 + gap;
        int height =
                60
                        + (parents.isEmpty() ? 0 : stride)
                        + (children.isEmpty() ? 0 : stride)
                        + gridHeight(extra, columns);
        int top =
                view.y()
                        + Math.clamp((view.h() - height) / 3, 0, 34)
                        - u.scroll("familyTree", view, height);
        u.clip(new Box(view.x(), view.y(), width, view.h()));
        var first = row(parents, cx, step, top);
        int middle = top + (parents.isEmpty() ? 0 : stride);
        var second = row(peers, cx, step, middle);
        var third = row(children, cx, step, middle + stride);
        connect(u, first, second, gap);
        connect(u, second, third, gap);
        if (!spouse.isEmpty()) {
            var a = second.get(focus).box();
            u.center("♥", new Box(a.right(), a.y(), 10, a.h()), GOLD);
        }
        JsonObject selected = self.getFirst();
        for (var group : List.of(first, second, third))
            for (var node : group) {
                if (u.hover(node.box())) selected = node.person();
                drawCard(u, node.box(), node.person(), footer == 0);
            }
        grid(u, view, extra, columns, middle + 60 + (children.isEmpty() ? 0 : stride));
        u.unclip();
        if (footer != 0) {
            var bar = new Box(area.x(), area.bottom() - 22, width, 22);
            u.fill(bar, SELECT);
            u.face(selected, bar.x() + 4, bar.y() + 2, 17);
            String description = str(selected, "name") + " · " + component(selected.get("label"));
            if (selected.has("born")) description += " · " + date(born(selected));
            if (selected.has("died")) description += " – " + date(selected.get("died").getAsLong());
            u.text(description, bar.x() + 26, bar.y() + 7, width - 31, INK);
        }
    }

    // Different rails keep a half-sibling's single known parent distinct from a shared pair.
    private static void connect(BookUi u, List<Node> parents, List<Node> children, int gap) {
        for (Node child : children) {
            var p = child.person();
            var links =
                    parents.stream()
                            .filter(
                                    n -> {
                                        String id = str(n.person(), "id");
                                        return !id.isEmpty()
                                                && (id.equals(str(p, "father"))
                                                        || id.equals(str(p, "mother")));
                                    })
                            .toList();
            if (links.isEmpty()) continue;
            int rail =
                    child.box().y()
                            - (links.size() > 1
                                    ? gap / 3
                                    : links.getFirst() == parents.getFirst()
                                            ? gap * 2 / 3
                                            : gap / 2);
            int color = links.size() == 1 ? CYAN : MUTED;
            for (Node parent : links) {
                int a = parent.center(), b = child.center();
                u.g.fill(a, parent.box().bottom(), a + 1, rail, color);
                u.g.fill(Math.min(a, b), rail, Math.max(a, b) + 1, rail + 1, color);
            }
            u.g.fill(child.center(), rail, child.center() + 1, child.box().y(), color);
        }
    }

    private static int gridHeight(List<JsonObject> rows, int columns) {
        return Math.ceilDiv(rows.size(), columns) * 59;
    }

    private void grid(BookUi u, Box area, List<JsonObject> rows, int columns, int top) {
        int step = Math.min(244, (area.w() - 6) / columns);
        for (int i = 0; i < rows.size(); i++) {
            int count = Math.min(columns, rows.size() - i / columns * columns);
            int x = area.x() + (area.w() - count * step) / 2 + i % columns * step;
            drawCard(u, new Box(x + 3, top + i / columns * 59, step - 6, 54), rows.get(i));
        }
    }

    private static String date(long day) {
        if (day < 0) return t("treeBefore", -day);
        return t("treeDate", Calendar.dayOfYear(day) + 1, Calendar.year(day));
    }

    private void drawCard(BookUi u, Box card, JsonObject p) {
        drawCard(u, card, p, true);
    }

    private void drawCard(BookUi u, Box card, JsonObject p, boolean tooltip) {
        boolean focus = "self".equals(str(p, "role"));
        boolean dead = p.has("died");
        String role = focus ? t("treeFocus") : t(str(p, "role"));
        if (p.has("ended")) role += " · " + date(p.get("ended").getAsLong());
        String life = p.has("born") ? date(p.get("born").getAsLong()) : "?";
        if (dead) life += " – " + date(p.get("died").getAsLong());
        u.fill(card, focus ? GOLD : u.hover(card) ? CYAN : LINE);
        u.fill(card.inset(1), focus ? SELECT : u.hover(card) ? HOVER : DARK);
        if (card.w() < 116) {
            u.face(p, card.x() + (card.w() - 20) / 2, card.y() + 4, 20);
            u.center(
                    str(p, "name").split(" ", 2)[0],
                    new Box(card.x() + 2, card.y() + 25, card.w() - 4, 13),
                    dead ? MUTED : INK);
            u.center(
                    (dead ? "† " : "") + role,
                    new Box(card.x() + 2, card.y() + 38, card.w() - 4, 13),
                    focus ? GOLD : CYAN);
        } else {
            u.face(p, card.x() + 5, card.y() + 6, 20);
            u.text(str(p, "name"), card.x() + 29, card.y() + 5, card.w() - 33, dead ? MUTED : INK);
            u.text(role, card.x() + 29, card.y() + 17, card.w() - 33, focus ? GOLD : CYAN);
            u.text(component(p.get("label")), card.x() + 5, card.y() + 30, card.w() - 10, MUTED);
            u.text(
                    (dead ? "† " : "") + life,
                    card.x() + 5,
                    card.y() + 41,
                    card.w() - 10,
                    dead ? MUTED : GREEN);
        }
        if (tooltip)
            u.tip(
                    card,
                    str(p, "name")
                            + " · "
                            + role
                            + " · "
                            + component(p.get("label"))
                            + " · "
                            + life);
        if (!focus) u.hit(card, () -> open(u.screen, str(p, "id"), -1));
        else if (!dead) u.hit(card, () -> u.resident(str(p, "id")));
        else {
            u.tip(card, tr("village.parish.card"));
            u.hit(card, () -> u.send("grave_card", UUID.fromString(str(p, "id")), 0));
        }
    }
}
