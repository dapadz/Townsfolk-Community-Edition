package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.book.BookAccounts.Flow;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.*;

/**
 * Local presentation and selection state. All balances, stock and transactions come from the
 * server.
 */
final class BookEconomy {
    private static final Flow[] FLOWS = Flow.values();
    private static final String[] PAGES = {"journal", "sales", "people", "budget"};
    private final BookBudget budget = new BookBudget();
    private int period = 1, page, sign, filter;
    private long bucket = -1, chartDay = -1;
    private boolean stores, revealStock;
    private String selected = "", marketQuery = "", stockQuery = "";
    private JsonArray lastBooks;
    private final List<Line> accountLines = new ArrayList<>();

    static String t(String key, Object... args) {
        return tr("village.book.eco." + key, args);
    }

    static String money(long n) {
        long abs = Math.abs(n);
        return (n < 0 ? "-" : "") + abs / 100 + (abs % 100 < 10 ? ".0" : ".") + abs % 100;
    }

    static String signed(long n) {
        return (n > 0 ? "+" : "") + money(n);
    }

    private static String value(JsonObject data, String key) {
        return data.has(key) ? money(data.get(key).getAsLong()) : "—";
    }

    private static String norm(String text) {
        return text.strip().toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    private static Box[] split(BookUi u, Box b) {
        int left = (b.w() - 7) * 55 / 100;
        Box a = new Box(b.x(), b.y(), left, b.h()),
                c = new Box(a.right() + 7, b.y(), b.w() - left - 7, b.h());
        u.panel(a);
        u.panel(c);
        return new Box[] {a.inset(7), c.inset(7)};
    }

    private static void highlight(BookUi u, Box line, boolean active) {
        if (active || u.hover(line))
            u.g.fill(line.x(), line.y(), line.right(), line.bottom(), active ? SELECT : HOVER);
    }

    private static void pair(BookUi u, Box b, String key, String amount, int color) {
        int w = Math.min(u.font.width(amount), Math.max(b.w() / 2, b.w() - u.font.width(key) - 6));
        u.text(key, b.x(), b.y() + (b.h() - 9) / 2, b.w() - w - 4, INK);
        u.text(amount, b.right() - w, b.y() + (b.h() - 9) / 2, w, color);
    }

    private void reset(BookUi u, int next) {
        page = next;
        bucket = -1;
        sign = 0;
        u.clearSearch();
        u.resetScroll("economic");
    }

    private static final class Bin {
        final long date;
        final long[] values = new long[FLOWS.length];
        long in, out;

        Bin(long date) {
            this.date = date;
        }

        void add(JsonArray a) {
            for (Flow f : FLOWS) {
                int i = f.ordinal();
                // Older reports have no fines, restitution or event expenses.
                if (i + 1 >= a.size()) break;
                long n = a.get(i + 1).getAsLong();
                values[i] += n;
                if (f.income) in += n;
                else out += n;
            }
        }
    }

    private String stamp(long date) {
        if (period != 1) return t("day_no", Math.floorMod(date, 96) + 1);
        long h = (date + 6) % 24;
        return (h < 10 ? "0" : "") + h + ":00";
    }

    void economy(BookUi u, Box b) {
        if (!marketQuery.equals(u.query)) {
            marketQuery = u.query;
            u.resetScroll("economic");
        }
        Box[] halves = split(u, b);
        Box a = halves[0], detail = halves[1];
        long today = u.root.getAsJsonArray("header").get(1).getAsLong();
        if (today != chartDay) {
            // An hour selected in yesterday's chart must not select the same hour today.
            if (period == 1) bucket = -1;
            chartDay = today;
        }
        String key = period == 1 ? "cashHours" : "cashDays";
        List<Bin> bins = new ArrayList<>();
        Bin total = new Bin(-1), chosen = total;
        if (u.data.has(key))
            for (JsonElement element : u.data.getAsJsonArray(key)) {
                JsonArray row = element.getAsJsonArray();
                long date = row.get(0).getAsLong();
                if (period != 1 && (date <= today - period || date > today)) continue;
                Bin bin = new Bin(date);
                bin.add(row);
                total.add(row);
                bins.add(bin);
                if (date == bucket) chosen = bin;
            }
        if (chosen == total) bucket = -1;
        int w = Math.min(64, a.w() / 6);
        long wealth = u.root.getAsJsonArray("header").get(10).getAsLong();
        Box cash = new Box(a.x(), a.y(), a.w() - 3 * w - 2, 18);
        highlight(u, cash, page == 3);
        u.item("minecraft:emerald", a.x(), a.y() + 1, 16);
        u.text(
                t("treasury") + "  " + money(wealth),
                a.x() + 20,
                a.y() + 5,
                a.w() - 3 * w - 22,
                GOLD);
        u.hit(cash, () -> reset(u, 3));
        int i = 0;
        for (int days : new int[] {1, 7, 30}) {
            u.button(
                    new Box(a.right() - w * (3 - i++), a.y(), w - 2, 18),
                    t("days" + days),
                    period == days,
                    () -> {
                        period = days;
                        bucket = -1;
                        sign = 0;
                        if (page < 2) u.resetScroll("economic");
                    });
        }
        for (int index = 0; index < 3; index++) {
            int dir = index == 0 ? 1 : index == 1 ? -1 : 0;
            Box stat = new Box(a.x() + a.w() * index / 3, a.y() + 25, a.w() / 3 - 2, 34);
            int color = dir > 0 ? GREEN : dir < 0 ? RED : INK;
            highlight(u, stat, page == 0 && sign == dir && dir != 0);
            u.center(
                    t(dir > 0 ? "in" : dir < 0 ? "out" : "net"),
                    new Box(stat.x(), stat.y(), stat.w(), 15),
                    MUTED);
            u.center(
                    bins.isEmpty()
                            ? "—"
                            : signed(
                                    dir > 0
                                            ? total.in
                                            : dir < 0 ? -total.out : total.in - total.out),
                    new Box(stat.x(), stat.y() + 15, stat.w(), 16),
                    color);
            u.hit(
                    stat,
                    () -> {
                        reset(u, 0);
                        sign = dir;
                    });
        }
        Box plot = new Box(a.x(), a.y() + 66, a.w(), a.h() - 113);
        chart(u, plot, bins);
        String[] parts = {"publicCash", "wageReserved", "publicReserved"};
        for (int j = 0; j < 3; j++) {
            Box part = new Box(a.x() + a.w() * j / 3, a.bottom() - 36, a.w() / 3 - 1, 36);
            highlight(u, part, false);
            u.center(t(parts[j]), new Box(part.x(), part.y(), part.w(), 17), MUTED);
            u.center(
                    value(u.data, parts[j]),
                    new Box(part.x(), part.y() + 16, part.w(), 17),
                    j == 0 ? GREEN : INK);
            u.hit(part, () -> reset(u, 3));
        }
        int tabW = detail.w() / 4;
        for (int p = 0; p < 4; p++) {
            int next = p;
            u.button(
                    new Box(detail.x() + tabW * p, detail.y(), tabW - 2, 18),
                    t(PAGES[p]),
                    page == p,
                    () -> reset(u, next));
        }
        Box body = new Box(detail.x(), detail.y() + 24, detail.w(), detail.h() - 24);
        if (page == 1 || page == 2) {
            u.search(new Box(body.x(), body.y(), body.w(), 18));
            listings(u, new Box(body.x(), body.y() + 24, body.w(), body.h() - 24), page == 2);
        } else if (page == 3 && u.data.has("tariffs")) {
            Box plan = budget.section(u, body);
            if (plan != null) summary(u, plan, chosen, wealth);
        } else summary(u, body, chosen, wealth);
    }

    private void chart(BookUi u, Box b, List<Bin> bins) {
        if (bins.isEmpty()) {
            u.center(t("empty"), b, MUTED);
            return;
        }
        long peak = 0;
        for (Bin bin : bins) peak = Math.max(peak, Math.max(bin.in, bin.out));
        Box graph = new Box(b.x(), b.y() + 18, b.w(), b.h() - 34);
        for (int line = 0; line <= 4; line++) {
            int y = graph.bottom() - line * graph.h() / 4;
            u.g.fill(graph.x(), y, graph.right(), y + 1, LINE);
        }
        int size = bins.size();
        String caption =
                stamp(bins.getFirst().date) + (size > 1 ? " – " + stamp(bins.getLast().date) : "");
        for (int i = 0; i < size; i++) {
            Bin bin = bins.get(i);
            int x = graph.x() + graph.w() * i / size;
            int width = Math.max(1, graph.x() + graph.w() * (i + 1) / size - x);
            Box bar = new Box(x, graph.y(), width, graph.h() + 14);
            highlight(u, bar, bin.date == bucket);
            int half = Math.clamp((width - 3) / 2, 1, 24);
            int middle = x + width / 2;
            if (bin.in > 0)
                u.g.fill(
                        middle - half,
                        graph.bottom() - Math.max(1, (int) (graph.h() * bin.in / peak)),
                        middle,
                        graph.bottom(),
                        GREEN);
            if (bin.out > 0)
                u.g.fill(
                        middle + 1,
                        graph.bottom() - Math.max(1, (int) (graph.h() * bin.out / peak)),
                        middle + half + 1,
                        graph.bottom(),
                        RED);
            String at = stamp(bin.date);
            if (i % Math.max(1, (30 + width - 1) / width) == 0) {
                String tick = period == 1 ? at.substring(0, 2) : Long.toString(bin.date % 96 + 1);
                int pos =
                        Math.clamp(
                                middle - u.font.width(tick) / 2,
                                graph.x(),
                                graph.right() - u.font.width(tick));
                u.text(tick, pos, graph.bottom() + 5, 22, MUTED);
            }
            if (u.hover(bar)) caption = at + "   +" + money(bin.in) + "   -" + money(bin.out);
            u.hit(
                    bar,
                    () -> {
                        boolean clear = bucket == bin.date;
                        reset(u, 0);
                        if (!clear) bucket = bin.date;
                    });
        }
        pair(u, new Box(b.x(), b.y(), b.w(), 14), caption, t("max", money(peak)), MUTED);
    }

    private record Line(String text, String amount, int color) {}

    /**
     * Keep server-calculated balances and loan details separate from the selected cash-flow
     * interval.
     */
    private void accounts(BookUi u, List<Line> lines) {
        JsonArray books = array(u.root, "books");
        if (books.isEmpty()) return;
        if (books == lastBooks) {
            lines.addAll(accountLines);
            return;
        }
        accountLines.clear();
        accountLines.add(new Line(tr("text.townsfolk.ledgerscreen.books.4a7fdd"), "", CYAN));
        for (JsonElement entry : books) {
            JsonArray row = entry.getAsJsonArray();
            JsonElement caption = row.get(0);
            String key = caption.isJsonObject() ? str(caption.getAsJsonObject(), "translate") : "";
            if (key.equals("text.townsfolk.ledgerreport.village_purse.ed7f21")
                    || key.equals("text.townsfolk.ledgerreport.tax_rate.e7692e")) continue;
            accountLines.add(new Line(component(caption), component(row.get(1)), INK));
        }
        lastBooks = books;
        lines.addAll(accountLines);
    }

    private void summary(BookUi u, Box b, Bin chosen, long treasury) {
        boolean budget = page == 3;
        List<Line> lines = new ArrayList<>();
        if (budget) {
            lines.add(new Line(t("treasury"), money(treasury), GOLD));
            if (u.data.has("weeklyNet")) {
                for (String key : List.of("weeklyNet", "monthlyNet")) {
                    long net = u.data.get(key).getAsLong();
                    lines.add(new Line(t(key), signed(net), net < 0 ? RED : GREEN));
                }
                int days = n(u.data, "observedDays"), runway = n(u.data, "runwayDays");
                lines.add(
                        new Line(
                                t("runway"),
                                runway < 0 ? t("stableBudget") : t("daysLeft", runway),
                                runway >= 0 && runway < 7 ? RED : GREEN));
                lines.add(new Line(days == 0 ? t("noHistory") : t("estimate", days), "", MUTED));
                lines.add(
                        new Line(
                                t("discretionaryCash"), value(u.data, "discretionaryCash"), GREEN));
                lines.add(new Line(t("safetyReserve"), value(u.data, "safetyReserve"), GOLD));
            }
            for (String key :
                    List.of(
                            "publicCash",
                            "publicReserved",
                            "defenseReserved",
                            "wageReserved",
                            "debt",
                            "payrollForecast",
                            "pensionForecast",
                            "pensionDebt",
                            "taxesCollected")) {
                if (!u.data.has(key)) continue;
                lines.add(
                        new Line(
                                t(key),
                                value(u.data, key),
                                key.equals("publicCash") ? GREEN : INK));
            }
            lines.add(new Line(t("taxRate"), n(u.data, "taxPercent") + "%", GOLD));
            if (u.data.has("taxAccrued")) {
                lines.add(
                        new Line(
                                t("taxAccrued", n(u.data, "taxInDays")),
                                value(u.data, "taxAccrued"),
                                INK));
                lines.add(new Line(t("taxArrears"), value(u.data, "taxArrears"), GOLD));
                if (n(u.data, "taxPercent") > 20) lines.add(new Line(t("taxPressure"), "", RED));
            }
            accounts(u, lines);
        } else {
            for (Flow f : FLOWS) {
                long n = chosen.values[f.ordinal()];
                if (n == 0 || sign != 0 && (sign > 0) != f.income) continue;
                lines.add(
                        new Line(
                                t("flow." + f.name().toLowerCase(Locale.ROOT)),
                                signed(f.income ? n : -n),
                                f.income ? GREEN : RED));
            }
        }
        String title = budget ? t("budget") : bucket >= 0 ? stamp(bucket) : t("days" + period);
        if (bucket < 0 && !budget) {
            if (period == 1 && n(u.data, "cashStartHour") > 0)
                title += " · " + t("from", stamp(n(u.data, "cashStartHour")));
            if (period != 1
                    && u.data.has("cashDays")
                    && u.data.getAsJsonArray("cashDays").size() < period)
                title += " · " + t("observed", u.data.getAsJsonArray("cashDays").size());
        }
        Box header = new Box(b.x(), b.y(), b.w(), 19);
        if (bucket >= 0 || sign != 0) u.button(header, title + "   ×", true, () -> reset(u, 0));
        else u.text(title, b.x(), b.y() + 5, b.w(), GOLD);
        Box list = new Box(b.x(), header.bottom() + 3, b.w(), b.h() - (budget ? 22 : 46));
        int h = Math.clamp(list.h() / (budget ? 11 : 8), 18, 29);
        int width = list.w() - 6;
        int[] heights = new int[lines.size()];
        int totalHeight = 0;
        for (int i = 0; i < lines.size(); i++) {
            Line row = lines.get(i);
            boolean stacked = u.font.width(row.text()) + u.font.width(row.amount()) + 10 > width;
            heights[i] = stacked ? Math.max(h, 28) : h;
            totalHeight += heights[i];
        }
        int y = list.y() - u.scroll("economic", list, totalHeight);
        u.clip(list);
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            int height = heights[i];
            if (y >= list.bottom()) break;
            if (y + height > list.y()) {
                if (line.amount().isEmpty())
                    u.text(line.text(), list.x(), y + (height - 9) / 2, width, line.color());
                else if (u.font.width(line.text()) + u.font.width(line.amount()) + 10 > width) {
                    u.text(line.text(), list.x(), y + 3, width, MUTED);
                    u.text(line.amount(), list.x() + 5, y + 15, width - 5, line.color());
                } else
                    pair(
                            u,
                            new Box(list.x(), y, width, height),
                            line.text(),
                            line.amount(),
                            line.color());
                u.g.fill(list.x(), y + height - 1, list.right() - 5, y + height, LINE);
            }
            y += height;
        }
        if (lines.isEmpty()) u.center(t("empty"), list, MUTED);
        u.unclip();
        if (!budget)
            pair(
                    u,
                    new Box(b.x(), b.bottom() - 19, b.w(), 19),
                    t(sign > 0 ? "in" : sign < 0 ? "out" : "net"),
                    signed(sign > 0 ? chosen.in : sign < 0 ? -chosen.out : chosen.in - chosen.out),
                    GOLD);
    }

    private void listings(BookUi u, Box b, boolean people) {
        List<JsonElement> shown = new ArrayList<>();
        String query = norm(u.query);
        String key = people ? "residents" : "sales";
        if (!u.data.has(key)) {
            u.center(t("empty"), b, MUTED);
            return;
        }
        for (JsonElement row : u.data.getAsJsonArray(key)) {
            String name;
            if (people) {
                if (query.isEmpty()) {
                    shown.add(row);
                    continue;
                }
                name = str(row.getAsJsonObject(), "name") + " " + label(row.getAsJsonObject());
            } else {
                JsonArray trade = row.getAsJsonArray();
                long day = trade.get(0).getAsLong();
                if (day <= chartDay - period || day > chartDay) continue;
                if (query.isEmpty()) {
                    shown.add(row);
                    continue;
                }
                name =
                        trade.get(1).getAsString()
                                + " "
                                + trade.get(2).getAsString()
                                + " "
                                + Text.fromJson(trade.get(3)).getString();
            }
            if (norm(name).contains(query)) shown.add(row);
        }
        int h = people ? 60 : 45;
        int offset = u.scroll("economic", b, h * shown.size());
        u.clip(b);
        for (int i = offset / h; i < shown.size(); i++) {
            int y = b.y() + i * h - offset;
            if (y >= b.bottom()) break;
            Box row = new Box(b.x(), y, b.w(), h);
            JsonElement element = shown.get(i);
            if (people) {
                JsonObject p = element.getAsJsonObject();
                highlight(u, row, false);
                u.face(p, row.x() + 3, y + 3, 17);
                pair(
                        u,
                        new Box(row.x() + 26, y + 1, row.w() - 30, 16),
                        str(p, "name") + " ›",
                        value(p, "purse"),
                        GREEN);
                String income =
                        p.has("pensionPaid")
                                ? t(
                                        "pensionSummary",
                                        value(p, "pensionRate"),
                                        value(p, "pensionPaid"),
                                        value(p, "pensionDebt"))
                                : t(
                                        "income",
                                        value(p, "sales"),
                                        value(p, "wages"),
                                        value(p, "supplies"));
                String taxes =
                        t("personal", value(p, "taxPaid"), value(p, "taxDue"), value(p, "pending"));
                String source =
                        label(p)
                                + (p.has("income")
                                        ? " · "
                                                + tr(
                                                        "village.upgrade.ui.source_"
                                                                + str(p, "income"))
                                        : "");
                u.text(source, row.x() + 26, y + 16, row.w() - 30, CYAN);
                u.text(income, row.x() + 3, y + 31, row.w() - 6, MUTED);
                u.text(taxes, row.x() + 3, y + 44, row.w() - 6, MUTED);
                u.tip(
                        row,
                        source
                                + " · "
                                + income
                                + " · "
                                + taxes
                                + " · "
                                + tr("village.book.people.totals"));
                u.hit(row, () -> u.resident(str(p, "id")));
            } else {
                JsonArray trade = element.getAsJsonArray();
                String buyer = trade.get(1).getAsString(), seller = trade.get(2).getAsString();
                String title =
                        Text.fromJson(trade.get(3)).getString() + " × " + trade.get(4).getAsInt();
                String route =
                        (seller.isBlank() ? t("foreign") : seller)
                                + " → "
                                + (buyer.isBlank() ? t("foreign") : buyer);
                String date = t("day_no", trade.get(0).getAsLong() % 96 + 1);
                String purpose = t("trade." + trade.get(6).getAsString().toLowerCase(Locale.ROOT));
                pair(
                        u,
                        new Box(row.x(), y, row.w(), 16),
                        title,
                        money(trade.get(5).getAsLong()),
                        GOLD);
                u.text(route, row.x(), y + 17, row.w(), MUTED);
                u.text(date + " · " + purpose, row.x(), y + 30, row.w(), CYAN);
                u.tip(row, date + " · " + title + " · " + route + " · " + purpose);
            }
            u.g.fill(row.x(), row.bottom() - 1, row.right(), row.bottom(), LINE);
        }
        if (shown.isEmpty()) u.center(t("empty"), b, MUTED);
        u.unclip();
    }

    private record Stock(
            JsonObject store, JsonObject building, String key, String name, int count, int sale) {}

    private static final class Group {
        final String key, label;
        final JsonObject store, building;
        final List<Stock> rows = new ArrayList<>();
        int count, sale;

        Group(String key, String label, JsonObject store, JsonObject building) {
            this.key = key;
            this.label = label;
            this.store = store;
            this.building = building;
        }

        void add(Stock stock) {
            count += stock.count();
            sale += stock.sale();
            rows.add(stock);
        }
    }

    private void group(BookUi u, boolean byStore, String id) {
        stores = byStore;
        filter = 0;
        selected = id;
        revealStock = !id.isEmpty();
        u.clearSearch();
        u.resetScroll("stock");
        u.resetScroll("stockDetail");
    }

    private void icon(BookUi u, JsonObject site, String key, int x, int y, int size) {
        if (site != null) u.emblem(site, x, y, size);
        else if (!key.isEmpty()) u.item(key, x, y, size);
    }

    private String location(JsonObject building, JsonObject store) {
        String title = building == null ? "" : str(building, "customName");
        return (title.isBlank() ? label(store) : title)
                + " · "
                + n(store, "x")
                + ", "
                + n(store, "z");
    }

    private static void counts(BookUi u, Box row, String total, String sale, int color) {
        int w = Math.min(75, row.w() / 5);
        u.center(total, new Box(row.right() - w * 2, row.y(), w, row.h()), color);
        u.center(
                sale,
                new Box(row.right() - w, row.y(), w, row.h()),
                color == MUTED ? MUTED : GREEN);
    }

    void stocks(BookUi u, Box b) {
        if (!stockQuery.equals(u.query)) {
            stockQuery = u.query;
            u.resetScroll("stock");
            u.resetScroll("stockDetail");
        }
        Box[] halves = split(u, b);
        Box a = halves[0], detail = halves[1];
        int w = Math.min(92, a.w() / 4);
        for (int i = 0; i < 2; i++) {
            boolean next = i == 1;
            u.button(
                    new Box(a.x() + i * w, a.y(), w - 3, 18),
                    t(next ? "stores" : "items"),
                    stores == next,
                    () -> group(u, next, ""));
        }
        u.search(new Box(a.x() + 2 * w + 2, a.y(), a.w() - 2 * w - 2, 18));
        for (int i = 0; i < 3; i++) {
            int idx = i;
            u.button(
                    new Box(a.x() + i * a.w() / 3, a.y() + 23, a.w() / 3 - 2, 18),
                    t("filter" + i),
                    filter == i,
                    () -> {
                        filter = idx;
                        u.resetScroll("stock");
                        u.resetScroll("stockDetail");
                    });
        }
        Map<Long, JsonObject> buildings = new HashMap<>();
        for (JsonObject building : u.rows("buildings"))
            buildings.put(building.get("id").getAsLong(), building);
        Map<String, Group> groups = new LinkedHashMap<>();
        int unavailable = 0;
        for (JsonObject store : u.rows("stores")) {
            long id = store.get("id").getAsLong();
            JsonObject site = buildings.get(id);
            if (!yes(store, "loaded")) unavailable++;
            Group place = new Group(Long.toString(id), location(site, store), store, site);
            if (stores && filter == 0) groups.put(place.key, place);
            for (JsonElement element : store.getAsJsonArray("stock")) {
                JsonArray row = element.getAsJsonArray();
                int count = row.get(1).getAsInt(), sale = row.get(2).getAsInt();
                if (filter == 1 && sale == 0 || filter == 2 && sale == count) continue;
                String name = Text.fromJson(row.get(0)).getString();
                String key = row.size() > 3 ? row.get(3).getAsString() : name;
                Stock stock = new Stock(store, site, key, name, count, sale);
                if (stores) {
                    place.add(stock);
                    groups.put(place.key, place);
                } else groups.computeIfAbsent(key, k -> new Group(k, name, null, null)).add(stock);
            }
        }
        String q = norm(u.query);
        List<Group> shown =
                groups.values().stream()
                        .filter(g -> norm(g.label).contains(q))
                        .sorted(
                                Comparator.comparingInt((Group g) -> g.count)
                                        .reversed()
                                        .thenComparing(g -> g.label))
                        .toList();
        Group active =
                shown.stream()
                        .filter(g -> g.key.equals(selected))
                        .findFirst()
                        .orElse(shown.isEmpty() ? null : shown.getFirst());
        Box head = new Box(a.x(), a.y() + 44, a.w(), 18);
        u.text(
                t(stores ? "stores" : "items") + " · " + shown.size(),
                head.x() + 4,
                head.y() + 5,
                head.w() / 2,
                MUTED);
        counts(u, head, t("total"), t("sale"), MUTED);
        Box area = new Box(a.x(), head.bottom(), a.w(), a.bottom() - head.bottom() - 31);
        int h = Math.clamp(a.h() / 11, 24, 36);
        if (revealStock && active != null && active.key.equals(selected))
            u.screen.setScroll(
                    "stock", Math.max(0, shown.indexOf(active) * h - (area.h() - h) / 2));
        revealStock = false;
        int offset = u.scroll("stock", area, h * shown.size());
        u.clip(area);
        for (int i = offset / h; i < shown.size(); i++) {
            Group g = shown.get(i);
            Box row = new Box(area.x(), area.y() + i * h - offset, area.w(), h - 1);
            if (row.y() >= area.bottom()) break;
            highlight(u, row, g == active);
            icon(u, g.building, g.key, row.x() + 3, row.y() + (row.h() - 16) / 2, 16);
            u.text(
                    g.label,
                    row.x() + 24,
                    row.y() + (row.h() - 9) / 2,
                    row.w() - 2 * Math.min(75, row.w() / 5) - 26,
                    g == active ? GOLD : INK);
            boolean unknown = stores && !yes(g.store, "loaded") && g.count == 0;
            counts(
                    u,
                    row,
                    unknown ? "—" : Integer.toString(g.count),
                    unknown ? "—" : Integer.toString(g.sale),
                    INK);
            u.hit(
                    row,
                    () -> {
                        selected = g.key;
                        u.resetScroll("stockDetail");
                    });
            u.tip(row, g.label);
        }
        if (shown.isEmpty()) u.center(t("empty"), area, MUTED);
        u.unclip();
        Box foot = new Box(a.x(), a.bottom() - 30, a.w(), 17);
        u.g.fill(foot.x(), foot.y(), foot.right(), foot.y() + 1, LINE);
        u.text(t("sum"), foot.x() + 4, foot.y() + 4, foot.w() / 2, GOLD);
        boolean unknown =
                unavailable > 0 && shown.isEmpty()
                        || stores
                                && !shown.isEmpty()
                                && shown.stream()
                                        .allMatch(g -> !yes(g.store, "loaded") && g.count == 0);
        counts(
                u,
                foot,
                unknown ? "—" : Long.toString(shown.stream().mapToLong(g -> g.count).sum()),
                unknown ? "—" : Long.toString(shown.stream().mapToLong(g -> g.sale).sum()),
                GOLD);
        u.text(
                unavailable == 0
                        ? t(
                                "food",
                                u.data.has("foodDays")
                                        ? String.format(
                                                Locale.ROOT,
                                                "%.1f",
                                                u.data.get("foodDays").getAsDouble())
                                        : "—")
                        : t("unloaded", unavailable),
                a.x() + 4,
                a.bottom() - 10,
                a.w() - 5,
                unavailable == 0 ? MUTED : GOLD);
        if (active != null) stockDetail(u, detail, active);
        else u.center(t("empty"), detail, MUTED);
    }

    private void stockDetail(BookUi u, Box b, Group group) {
        icon(u, group.building, group.key, b.x() + 3, b.y() + 2, 25);
        u.text(group.label, b.x() + 35, b.y() + 3, b.w() - 36, GOLD);
        boolean unloaded = stores && !yes(group.store, "loaded");
        String owner = stores ? str(group.store, "owner") : "";
        String sub =
                unloaded
                        ? t("partial")
                        : !owner.isEmpty()
                                ? owner
                                : stores
                                        ? t(yes(group.store, "public") ? "public" : "stores")
                                        : t("locations", group.rows.size());
        u.text(sub, b.x() + 35, b.y() + 17, b.w() - 36, MUTED);
        boolean missing = unloaded && group.count == 0;
        pair(
                u,
                new Box(b.x(), b.y() + 34, b.w(), 18),
                t("total"),
                missing ? "—" : Integer.toString(group.count),
                INK);
        int y = b.y() + 54;
        u.g.fill(b.x(), y, b.right(), y + 5, LINE);
        if (group.sale > 0)
            u.g.fill(
                    b.x(),
                    y,
                    b.x() + (int) ((long) b.w() * group.sale / group.count),
                    y + 5,
                    GREEN);
        pair(
                u,
                new Box(b.x(), y + 6, b.w(), 17),
                t("sale"),
                missing ? "—" : Integer.toString(group.sale),
                GREEN);
        pair(
                u,
                new Box(b.x(), y + 22, b.w(), 17),
                t("notSale"),
                missing ? "—" : Integer.toString(group.count - group.sale),
                MUTED);
        y += 43;
        u.text(t(stores ? "items" : "places"), b.x(), y, b.w(), CYAN);
        Box body = new Box(b.x(), y + 14, b.w(), b.bottom() - y - 14 - (stores ? 24 : 0));
        int h = Math.clamp(b.h() / 8, 32, 44);
        int offset = u.scroll("stockDetail", body, h * group.rows.size());
        u.clip(body);
        for (int i = offset / h; i < group.rows.size(); i++) {
            Stock item = group.rows.get(i);
            Box row = new Box(body.x(), body.y() + i * h - offset, body.w(), h - 1);
            if (row.y() >= body.bottom()) break;
            highlight(u, row, false);
            icon(
                    u,
                    stores ? null : item.building(),
                    stores ? item.key() : "",
                    row.x() + 3,
                    row.y() + 6,
                    18);
            String name = stores ? item.name() : location(item.building(), item.store());
            u.text(name, row.x() + 27, row.y() + 4, row.w() - 43, INK);
            u.text(
                    t("stock", item.count(), item.sale()),
                    row.x() + 27,
                    row.y() + 17,
                    row.w() - 43,
                    MUTED);
            u.text("›", row.right() - 10, row.y() + 10, 10, CYAN);
            u.hit(
                    row,
                    () -> {
                        if (stores) group(u, false, item.key());
                        else u.building(item.store().get("id").getAsLong());
                    });
            u.tip(row, name);
        }
        if (group.rows.isEmpty()) u.center(unloaded ? t("partial") : t("empty"), body, MUTED);
        u.unclip();
        if (stores)
            u.button(
                    new Box(b.x(), b.bottom() - 18, b.w(), 18),
                    t("open"),
                    false,
                    () -> u.building(group.store.get("id").getAsLong()));
    }
}
