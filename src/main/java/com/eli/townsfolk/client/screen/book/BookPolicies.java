package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.network.book.LedgerPolicyPayload;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.JsonArray;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;

/** Tax, working hours and exports are saved together as a town policy. */
final class BookPolicies {
    private static String text(String name, Object... args) {
        return tr("text.townsfolk.ledgerscreen." + name, args);
    }

    private static final String[] EXPORTS = {
        "none.6eef66", "cautious.d38713", "steady.b3012d", "brisk.5d0389", "aggressive.b46eb2"
    };

    private record Settings(int tax, int start, int end, int trade) {
        static Settings read(JsonArray h) {
            return new Settings(
                    h.get(6).getAsInt(),
                    h.get(7).getAsInt(),
                    h.get(8).getAsInt(),
                    h.get(9).getAsInt());
        }

        Settings change(int key, int direction) {
            int nextStart = Math.clamp(start + 500 * direction, 0, 6000);
            return switch (key) {
                case 0 -> new Settings(Math.clamp(tax + direction, 0, 5), start, end, trade);
                case 1 -> new Settings(tax, nextStart, Math.max(end, nextStart + 2000), trade);
                case 2 ->
                        new Settings(
                                tax,
                                start,
                                Math.clamp(end + 500 * direction, start + 2000, 12000),
                                trade);
                default -> new Settings(tax, start, end, Math.clamp(trade + direction, 0, 4));
            };
        }
    }

    private Settings pending;
    private int expires;

    void draw(BookUi u, Box b) {
        int w = b.w() * 58 / 100;
        var left = new Box(b.x(), b.y(), w, b.h());
        u.panel(left);
        var side = left.inset(10);
        int offset = u.scroll("townPolicy", side, 200);
        u.clip(side);
        policy(u, new Box(side.x(), side.y() - offset, side.w() - 5, side.h()));
        u.unclip();
        var area =
                BookSafety.card(
                        u,
                        new Box(left.right() + 6, b.y(), b.w() - w - 6, b.h()),
                        BookSafety.text("management"),
                        "bell");
        int x = area.x(), y = area.y() + 3, width = area.w();
        u.button(
                new Box(x, y, width, 21),
                VillageOverviewScreen.t("economy").getString(),
                false,
                () -> u.tab(5));
        u.button(new Box(x, y + 26, width, 21), tr("village.book.calendar"), false, () -> u.tab(7));
        u.button(
                new Box(x, y + 52, width, 21),
                VillageOverviewScreen.t("vacancies").getString(),
                false,
                () -> u.tab(8));
        y += 89;
        u.text(VillageOverviewScreen.t("safety").getString(), x, y, width, GOLD);
        u.button(
                new Box(x, y + 18, width, 21),
                tr("village.law.title"),
                false,
                () -> u.screen.openSafety(BookSafety.LAWS, ""));
        u.button(
                new Box(x, y + 44, width, 21),
                BookSafety.text("activeCases", BookCourt.active(u)),
                false,
                () -> u.screen.openSafety(BookSafety.COURT, ""));
    }

    private void policy(BookUi u, Box b) {
        Settings saved = Settings.read(array(u.root, "header"));
        if (!u.governs || saved.equals(pending) || u.screen.ticks >= expires) pending = null;
        Settings s = pending == null ? saved : pending;
        int x = b.x(), y = b.y();
        u.item("minecraft:writable_book", x, y, 16);
        u.text(text("policy.bb9cf1"), x + 22, y + 4, b.w() - 23, GOLD);
        String[] labels = {
            "tax.9be70f", "shift_start.2b2cd4", "shift_end.fdd11e", "exports.0e1653"
        };
        String[] values = {
            VillageEconomy.taxPercent(s.tax) + "%",
            VillageAgenda.time(s.start),
            VillageAgenda.time(s.end),
            text(EXPORTS[Math.clamp(s.trade, 0, 4)])
        };
        String[] icons = {"emerald", "sunflower", "clock", "chest_minecart"};
        y += 27;
        for (int i = 0; i < 4; i++) {
            int next = b.right() - 124;
            u.fill(new Box(x, y, b.w(), 27), DARK);
            u.item("minecraft:" + icons[i], x + 5, y + 5, 16);
            u.text(text(labels[i]), x + 28, y + 9, next - x - 32, INK);
            u.center(values[i], new Box(next + 22, y, 76, 27), CYAN);
            for (int d : new int[] {-1, 1}) {
                Settings changed = s.change(i, d);
                u.button(
                        new Box(next + (d > 0 ? 101 : 0), y + 4, 18, 19),
                        d > 0 ? "+" : "−",
                        false,
                        !u.governs || s.equals(changed) ? null : () -> save(u, changed));
            }
            y += 32;
        }
        u.text(
                text(
                        "tax_takes_s_of_the_day_s_earnings_and_s_of.3f3d20",
                        VillageEconomy.taxPercent(s.tax)),
                x,
                y + 5,
                b.w(),
                MUTED);
        if (!u.governs)
            u.text(
                    text("read_only_take_the_town_s_charter_from_the.64c631"),
                    x,
                    y + 24,
                    b.w(),
                    GOLD);
        if (u.governs && u.data.has("hours"))
            u.button(
                    new Box(x, y + 24, b.w(), 19),
                    VillageOverviewScreen.t("agenda_edit").getString(),
                    false,
                    u::hours);
    }

    private void save(BookUi u, Settings s) {
        if (Minecraft.getInstance().getConnection() == null) return;
        pending = s;
        expires = u.screen.ticks + 50;
        PacketDistributor.sendToServer(
                new LedgerPolicyPayload(u.screen.village, s.tax, s.start, s.end, s.trade));
    }
}
