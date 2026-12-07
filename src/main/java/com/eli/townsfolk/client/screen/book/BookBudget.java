package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookEconomy.money;
import static com.eli.townsfolk.client.screen.book.BookEconomy.signed;
import static com.eli.townsfolk.client.screen.book.BookEconomy.t;
import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.client.screen.book.BookBuildings.Column;
import com.eli.townsfolk.village.economy.CivicPolicy.Setting;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The budget panel uses the same server report and permissions as the rest of the town book. */
final class BookBudget {
    private static final String[] SECTIONS = {"plan", "sites", "tariffs", "trade"};
    private int selected;

    /** Render the selected detail or return the remaining area for the main balance sheet. */
    @Nullable Box section(BookUi ui, Box body) {
        for (int i = 0; i < SECTIONS.length; i++) {
            int tab = i;
            int x = body.x() + i * body.w() / SECTIONS.length;
            ui.button(
                    new Box(x, body.y(), body.w() / SECTIONS.length - 2, 18),
                    t(SECTIONS[i]),
                    tab == selected,
                    () -> {
                        selected = tab;
                        ui.resetScroll("economic");
                    });
        }
        Box area = new Box(body.x(), body.y() + 22, body.w(), body.h() - 22);
        if (selected == 0) return area;
        var column = new Column(ui, area);
        switch (selected) {
            case 1 -> sites(column);
            case 2 -> tariffs(column);
            case 3 -> trade(column);
        }
        column.draw("budget_" + SECTIONS[selected]);
        return null;
    }

    private static void sites(Column column) {
        var ui = column.u;
        var rows = array(ui.data, "municipalSites");
        column.heading(t("sitesWeek"));
        if (rows.isEmpty()) column.line(t("noSites"), MUTED);
        for (var entry : rows) {
            var row = entry.getAsJsonArray();
            if (row.size() < 7) continue;
            long id = row.get(0).getAsLong();
            long receipts = row.get(3).getAsLong(), wages = row.get(4).getAsLong();
            long bonuses = row.get(5).getAsLong(), supplies = row.get(6).getAsLong();
            long net = receipts - wages - bonuses - supplies;
            column.add(
                    21,
                    r ->
                            ui.button(
                                    new Box(r.x(), r.y(), r.w(), 18),
                                    component(row.get(1)) + " · " + signed(net) + "  ›",
                                    false,
                                    () -> ui.building(id)));
            column.line(t("serviceIncome", row.get(2).getAsLong(), money(receipts)), GREEN);
            column.line(t("serviceCosts", money(wages), money(bonuses), money(supplies)), INK);
        }
        column.line(t("siteNote"), MUTED);
    }

    private static void tariff(Column column, Setting setting) {
        var ui = column.u;
        int value = n(ui.data.getAsJsonObject("tariffs"), setting.key());
        String display =
                switch (setting) {
                    case BONUS -> value + "%";
                    case RESERVE -> t("daysLeft", value);
                    case CONTRACT -> t("contract" + value);
                    default -> money(value);
                };
        column.add(
                22,
                row -> {
                    int left = row.right() - 42;
                    ui.text(
                            t("tariff." + setting.key()) + " · " + display,
                            row.x() + 1,
                            row.y() + 5,
                            row.w() - 44,
                            INK);
                    for (int dir : new int[] {-1, 1}) {
                        int next = value + dir * setting.step;
                        boolean edit = ui.governs && next >= 0 && next <= setting.maximum;
                        ui.button(
                                new Box(left + (dir == 1 ? 21 : 0), row.y(), 19, 18),
                                dir == 1 ? "+" : "−",
                                false,
                                edit
                                        ? () ->
                                                ui.send(
                                                        "civic_policy",
                                                        new UUID(0, setting.ordinal()),
                                                        next)
                                        : null);
                    }
                });
    }

    private static void tariffs(Column column) {
        column.heading(t("dayPasses"));
        tariff(column, Setting.BATH);
        tariff(column, Setting.STALL);
        tariff(column, Setting.STABLE);
        column.line(t("waiver"), MUTED);
        column.heading(t("payPolicy"));
        tariff(column, Setting.BONUS);
        column.line(t("bonusNote"), MUTED);
        tariff(column, Setting.RESERVE);
        column.line(t("reserveNote"), MUTED);
        column.line(t("clinicNote"), CYAN);
    }

    private static void trade(Column column) {
        var data = column.u.data;
        column.heading(t("exportsToday", n(data, "shipped"), n(data, "quota")));
        column.line(t("tradeStatus." + str(data, "tradeStatus")), CYAN);
        column.line(t("shareNote"), MUTED);
        column.heading(t("weeklyContract"));
        tariff(column, Setting.CONTRACT);
        int active = n(data, "contract");
        if (active > 0) {
            int delivered = n(data, "delivered"), target = n(data, "target");
            column.line(t("shipment", t("contract" + active), delivered, target), INK);
            column.line(
                    t(
                            delivered == target ? "premiumPaid" : "premiumPending",
                            money(n(data, "premium"))),
                    GOLD);
        }
        column.line(t("contractNote"), MUTED);
    }
}
