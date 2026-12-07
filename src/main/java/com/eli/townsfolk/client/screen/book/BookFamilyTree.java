package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.village.Calendar;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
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
        List<JsonObject> parents = roles(people, "father", "mother"),
                couple = roles(people, "self", "husband", "wife");
        List<JsonObject> children = roles(people, "son", "daughter");
        var extra =
                people.stream()
                        .filter(
                                p ->
                                        !parents.contains(p)
                                                && !couple.contains(p)
                                                && !children.contains(p))
                        .toList();
        int columns = Math.clamp((area.w() - 8) / 150, 1, 3);
        int height =
                groupHeight(parents, 2)
                        + groupHeight(couple, 2)
                        + groupHeight(children, columns)
                        + groupHeight(extra, columns);
        int top = area.y() - u.scroll("familyTree", area, height);
        u.clip(area);
        var inner = new Box(area.x(), top, area.w() - 6, area.h());
        int y = group(u, inner, parents, 2, top, false, true);
        y = group(u, inner, couple, 2, y, !parents.isEmpty(), !children.isEmpty());
        y = group(u, inner, children, columns, y, true, false);
        group(u, inner, extra, columns, y, false, false);
        u.unclip();
    }

    private static List<JsonObject> roles(List<JsonObject> people, String... roles) {
        var values = List.of(roles);
        return people.stream().filter(p -> values.contains(str(p, "role"))).toList();
    }

    private static int groupHeight(List<JsonObject> rows, int columns) {
        return rows.isEmpty() ? 0 : Math.ceilDiv(rows.size(), columns) * 59 + 12;
    }

    private int group(
            BookUi u,
            Box b,
            List<JsonObject> rows,
            int limit,
            int y,
            boolean above,
            boolean below) {
        if (rows.isEmpty()) return y;
        int count = Math.min(limit, rows.size());
        int width = Math.min(250, b.w() / count);
        int middle = b.x() + b.w() / 2;
        if (above) {
            u.g.fill(middle - 1, y, middle + 1, y + 5, LINE);
            u.g.fill(
                    middle - (count - 1) * width / 2,
                    y + 4,
                    middle + (count - 1) * width / 2 + 1,
                    y + 5,
                    LINE);
        }
        for (int i = 0; i < rows.size(); i++) {
            int row = i / count;
            int n = Math.min(count, rows.size() - row * count);
            int x = middle - n * width / 2 + (i % count) * width;
            int top = y + 9 + row * 59;
            int center = x + width / 2;
            if (above && row == 0) u.g.fill(center - 1, y + 4, center + 1, top, LINE);
            if (below) u.g.fill(center - 1, top + 54, center + 1, top + 57, LINE);
            drawCard(u, new Box(x + 3, top, width - 6, 54), rows.get(i));
        }
        int end = y + groupHeight(rows, limit);
        if (below) {
            u.g.fill(
                    middle - (count - 1) * width / 2,
                    end - 6,
                    middle + (count - 1) * width / 2 + 1,
                    end - 5,
                    LINE);
            u.g.fill(middle - 1, end - 5, middle + 1, end, LINE);
        }
        return end;
    }

    private static String date(long day) {
        if (day < 0) return t("treeBefore", -day);
        return t("treeDate", Calendar.dayOfYear(day) + 1, Calendar.year(day));
    }

    private void drawCard(BookUi u, Box card, JsonObject p) {
        boolean focus = "self".equals(str(p, "role"));
        boolean dead = p.has("died");
        String role = t(str(p, "role"));
        if (p.has("ended")) role += " · " + date(p.get("ended").getAsLong());
        String life = p.has("born") ? date(p.get("born").getAsLong()) : "?";
        if (dead) life += " – " + date(p.get("died").getAsLong());
        u.fill(card, focus ? GOLD : u.hover(card) ? CYAN : LINE);
        u.fill(card.inset(1), focus ? SELECT : u.hover(card) ? HOVER : DARK);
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
        u.tip(
                card,
                str(p, "name") + " · " + role + " · " + component(p.get("label")) + " · " + life);
        if (!focus) u.hit(card, () -> open(u.screen, str(p, "id"), -1));
        else if (!dead) u.hit(card, () -> u.resident(str(p, "id")));
        else {
            u.tip(card, tr("village.parish.card"));
            u.hit(card, () -> u.send("grave_card", UUID.fromString(str(p, "id")), 0));
        }
    }
}
