package com.eli.townsfolk.client.screen;

import com.eli.townsfolk.client.text.ReadableText;
import com.eli.townsfolk.network.JusticePayload;
import com.eli.townsfolk.network.book.LedgerPolicyPayload;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.economy.Economy;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Presents the village's financial records and available management actions. */
public class LedgerScreen extends Screen {
    private final ReadableText readable = new ReadableText();
    private static final int W = 300;
    private static final int H = 240;
    private static final int ROWS_TOP = 58;
    private static final int ROW_H = 11;
    private String villageName = "";
    private String dateLine = "";
    private int population;
    private int tax = 1;
    private int workStart = 1000;
    private int workEnd = 11000;
    private int exportLevel = 2;
    private final List<LedgerScreen.Row> calendar = new ArrayList<>();
    private final List<LedgerScreen.Row> people = new ArrayList<>();
    private final List<LedgerScreen.Row> books = new ArrayList<>();
    private final List<LedgerScreen.Row> history = new ArrayList<>();
    private final List<LedgerScreen.Case> cases = new ArrayList<>();
    private LedgerScreen.Tab tab = LedgerScreen.Tab.CALENDAR;
    private int scroll;
    private int purse;
    private UUID villageId;
    private boolean governs;

    public LedgerScreen(String text) {
        super(Text.literal(Text.t("text.townsfolk.ledgerscreen.town_ledger.70f73a").getString()));
        this.parse(text);
    }

    private void parse(String report) {
        JsonObject data = JsonParser.parseString(report).getAsJsonObject();
        this.header(data.getAsJsonArray("header"));
        for (JsonElement element : data.getAsJsonArray("calendar")) {
            JsonArray row = element.getAsJsonArray();
            int away = row.get(0).getAsInt();
            String when =
                    Text.t(
                                    away == 0
                                            ? "text.townsfolk.ledger.today"
                                            : away == 1
                                                    ? "text.townsfolk.ledger.tomorrow"
                                                    : "text.townsfolk.ledger.in_days",
                                    away)
                            .getString();
            this.calendar.add(
                    new Row(
                            Text.fromJson(row.get(1)).getString(),
                            when,
                            away == 0 ? -11930 : -3161168));
            this.calendar.add(new Row("  " + Text.fromJson(row.get(2)).getString(), "", -7700882));
        }
        for (JsonElement element : data.getAsJsonArray("people")) {
            JsonArray row = element.getAsJsonArray();
            String name = row.get(0).getAsString();
            String spouse = row.get(3).getAsString();
            if (!spouse.isEmpty())
                name = Text.t("text.townsfolk.ledger.couple", name, spouse).getString();
            this.people.add(new Row(name, row.get(5).getAsString(), -1457046));
            Component age =
                    row.get(2).getAsInt() < 0
                            ? Component.empty()
                            : Text.t("text.townsfolk.ledger.age", row.get(2).getAsInt() / 96);
            Component children =
                    row.get(4).getAsInt() == 0
                            ? Component.empty()
                            : Text.t("text.townsfolk.ledger.children", row.get(4).getAsInt());
            this.people.add(
                    new Row(
                            Text.join(
                                            "  ",
                                            Text.t(
                                                            "text.townsfolk.ledger.resident",
                                                            Text.fromJson(row.get(1)),
                                                            age,
                                                            children,
                                                            Text.fromJson(row.get(6)))
                                                    .getString())
                                    .getString(),
                            "",
                            -6307702));
            this.people.add(
                    new Row(
                            Text.join(
                                            "  ",
                                            Text.t(
                                                            "text.townsfolk.ledger.traits",
                                                            Text.fromJson(row.get(7)),
                                                            Text.fromJson(row.get(8)))
                                                    .getString())
                                    .getString(),
                            "",
                            -7700882));
        }
        for (JsonElement element : data.getAsJsonArray("books")) {
            JsonArray row = element.getAsJsonArray();
            this.books.add(
                    new Row(
                            Text.fromJson(row.get(0)).getString(),
                            Text.fromJson(row.get(1)).getString(),
                            -3161168));
        }
        for (JsonElement element : data.getAsJsonArray("history")) {
            JsonArray row = element.getAsJsonArray();
            this.history.add(
                    new Row(
                            Text.fromJson(row.get(2)).getString(),
                            Text.t("text.townsfolk.ledger.day", row.get(0).getAsLong()).getString(),
                            colourFor(row.get(1).getAsString())));
        }
        for (JsonElement element : data.getAsJsonArray("justice")) {
            JsonArray row = element.getAsJsonArray();
            this.cases.add(
                    new Case(
                            UUID.fromString(row.get(0).getAsString()),
                            row.get(1).getAsString(),
                            row.get(2).getAsString(),
                            Text.fromJson(row.get(3)).getString(),
                            row.get(4).getAsBoolean()));
        }
    }

    private void header(JsonArray row) {
        this.villageName = row.get(0).getAsString();
        this.dateLine =
                Text.t(
                                "text.townsfolk.ledger.date",
                                Text.fromJson(row.get(4)),
                                row.get(2).getAsInt(),
                                row.get(3).getAsInt())
                        .getString();
        this.population = row.get(5).getAsInt();
        this.tax = row.get(6).getAsInt();
        this.workStart = row.get(7).getAsInt();
        this.workEnd = row.get(8).getAsInt();
        this.exportLevel = row.get(9).getAsInt();
        this.purse = row.get(10).getAsInt();
        this.villageId = UUID.fromString(row.get(11).getAsString());
        this.governs = row.get(12).getAsBoolean();
    }

    private static int safeInt(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException numberFormatException) {
            return 0;
        }
    }

    private static int colourFor(String text) {
        return switch (text) {
            case "WEDDING" -> -1733952;
            case "BIRTH", "BIRTHDAY" -> -7353969;
            case "DEATH" -> -5199456;
            case "FESTIVAL" -> -11930;
            case "CRIME" -> -3110294;
            default -> -3161168;
        };
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int count, int quantity, float factor) {
        graphics.fill(0, 0, this.width, this.height, -2146430960);
    }

    @Override
    protected void renderBlurredBackground(float factor) {}

    @Override
    protected void renderMenuBackground(GuiGraphics graphics) {}

    @Override
    protected void init() {
        int amount = (this.width - 300) / 2;
        int amount2 = (this.height - 240) / 2;
        int amount3 = 300 / LedgerScreen.Tab.values().length;
        int total = 0;

        for (LedgerScreen.Tab tab : LedgerScreen.Tab.values()) {
            LedgerScreen.Tab tab2 = tab;
            this.addRenderableWidget(
                    Button.builder(
                                    Text.literal(label(tab)),
                                    button -> {
                                        this.tab = tab2;
                                        this.scroll = 0;
                                        this.rebuild();
                                    })
                            .bounds(amount + total * amount3 + 1, amount2 + 24, amount3 - 2, 18)
                            .build());
            total++;
        }

        if (this.tab == LedgerScreen.Tab.POLICY && this.governs) {
            this.policyControls(amount, amount2);
        }

        if (this.tab == LedgerScreen.Tab.JUSTICE && this.governs) {
            this.justiceControls(amount, amount2);
        }

        this.addRenderableWidget(
                Button.builder(
                                Text.literal(
                                        Text.t("text.townsfolk.ledgerscreen.close.bbfa77")
                                                .getString()),
                                button2 -> this.onClose())
                        .bounds(amount + 150 - 30, amount2 + 240 - 24, 60, 20)
                        .build());
    }

    private void rebuild() {
        this.rebuildWidgets();
    }

    private static String label(LedgerScreen.Tab tab) {
        return switch (tab) {
            case CALENDAR -> Text.t("text.townsfolk.ledgerscreen.calendar.adab50").getString();
            case PEOPLE -> Text.t("text.townsfolk.ledgerscreen.people.b37554").getString();
            case BOOKS -> Text.t("text.townsfolk.ledgerscreen.books.4a7fdd").getString();
            case POLICY -> Text.t("text.townsfolk.ledgerscreen.policy.bb9cf1").getString();
            case HISTORY -> Text.t("text.townsfolk.ledgerscreen.history.90ccd6").getString();
            case JUSTICE -> Text.t("text.townsfolk.ledgerscreen.law.a52d09").getString();
        };
    }

    private void policyControls(int count, int quantity) {
        int amount = count + 300 - 96;
        this.addRenderableWidget(
                Button.builder(Text.literal("-"), button -> this.adjust(0, -1))
                        .bounds(amount, quantity + 58 + 8, 18, 18)
                        .build());
        this.addRenderableWidget(
                Button.builder(Text.literal("+"), button2 -> this.adjust(0, 1))
                        .bounds(amount + 60, quantity + 58 + 8, 18, 18)
                        .build());
        this.addRenderableWidget(
                Button.builder(Text.literal("-"), button3 -> this.adjust(1, -500))
                        .bounds(amount, quantity + 58 + 34, 18, 18)
                        .build());
        this.addRenderableWidget(
                Button.builder(Text.literal("+"), button4 -> this.adjust(1, 500))
                        .bounds(amount + 60, quantity + 58 + 34, 18, 18)
                        .build());
        this.addRenderableWidget(
                Button.builder(Text.literal("-"), button5 -> this.adjust(2, -500))
                        .bounds(amount, quantity + 58 + 60, 18, 18)
                        .build());
        this.addRenderableWidget(
                Button.builder(Text.literal("+"), button6 -> this.adjust(2, 500))
                        .bounds(amount + 60, quantity + 58 + 60, 18, 18)
                        .build());
        this.addRenderableWidget(
                Button.builder(Text.literal("-"), button7 -> this.adjust(3, -1))
                        .bounds(amount, quantity + 58 + 86, 18, 18)
                        .build());
        this.addRenderableWidget(
                Button.builder(Text.literal("+"), button8 -> this.adjust(3, 1))
                        .bounds(amount + 60, quantity + 58 + 86, 18, 18)
                        .build());
    }

    private void justiceControls(int count, int quantity) {
        int total = 0;

        for (LedgerScreen.Case value : this.cases) {
            int amount = quantity + 58 + 4 + total * 22;
            if (amount > quantity + 240 - 40) {
                break;
            }

            total++;
            if (value.awaiting() && value.who() != null) {
                UUID id = value.who();
                this.addRenderableWidget(
                        Button.builder(
                                        Text.literal(
                                                Text.t("text.townsfolk.ledgerscreen.pardon.649925")
                                                        .getString()),
                                        button -> this.verdict(id, true))
                                .bounds(count + 300 - 130, amount - 4, 56, 18)
                                .build());
                this.addRenderableWidget(
                        Button.builder(
                                        Text.literal(
                                                Text.t("text.townsfolk.ledgerscreen.condemn.2f034d")
                                                        .getString()),
                                        button2 -> this.verdict(id, false))
                                .bounds(count + 300 - 70, amount - 4, 60, 18)
                                .build());
            }
        }
    }

    private void verdict(UUID id, boolean enabled) {
        if (this.villageId != null) {
            PacketDistributor.sendToServer(new JusticePayload(this.villageId, id, enabled));
            this.onClose();
        }
    }

    private void adjust(int count, int quantity) {
        switch (count) {
            case 0:
                this.tax = Math.max(0, Math.min(5, this.tax + quantity));
                break;
            case 1:
                this.workStart = Math.max(0, Math.min(6000, this.workStart + quantity));
                if (this.workEnd < this.workStart + 2000) {
                    this.workEnd = this.workStart + 2000;
                }
                break;
            case 2:
                this.workEnd =
                        Math.max(this.workStart + 2000, Math.min(12000, this.workEnd + quantity));
                break;
            default:
                this.exportLevel = Math.max(0, Math.min(4, this.exportLevel + quantity));
        }

        if (this.villageId != null) {
            PacketDistributor.sendToServer(
                    new LedgerPolicyPayload(
                            this.villageId,
                            this.tax,
                            this.workStart,
                            this.workEnd,
                            this.exportLevel));
        }
    }

    private List<LedgerScreen.Row> rows() {
        return switch (this.tab) {
            case CALENDAR -> this.calendar;
            case PEOPLE -> this.people;
            case BOOKS -> this.books;
            case POLICY, JUSTICE -> List.of();
            case HISTORY -> this.history;
        };
    }

    private int visibleRows() {
        return 13;
    }

    @Override
    public boolean mouseScrolled(
            double distance, double distance2, double distance3, double distance4) {
        int count = Math.max(0, this.rows().size() - this.visibleRows());
        this.scroll = Math.max(0, Math.min(count, this.scroll - (int) Math.signum(distance4) * 2));
        return true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.readable.begin(mouseX, mouseY);
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        int amount = (this.width - 300) / 2;
        int amount2 = (this.height - 240) / 2;
        graphics.fill(amount - 2, amount2 - 2, amount + 300 + 2, amount2 + 240 + 2, -13950696);
        graphics.fill(amount, amount2, amount + 300, amount2 + 240, -12701146);
        graphics.fill(amount, amount2, amount + 300, amount2 + 22, -11123409);
        String title =
                Text.t("text.townsfolk.ledgerscreen.s_town_ledger.5780f2", this.villageName)
                        .getString();
        graphics.drawString(
                this.font,
                this.font.plainSubstrByWidth(title, 242),
                amount + 8,
                amount2 + 7,
                -1457046);
        if (minecraft.level != null)
            graphics.drawString(
                    this.font,
                    com.eli.townsfolk.village.work.VillageAgenda.time(
                            Math.floorMod(minecraft.level.getDayTime(), 24000)),
                    amount + 259,
                    amount2 + 7,
                    0xFFE5C77C);
        graphics.drawString(this.font, this.dateLine, amount + 8, amount2 + 58 - 12, -6307702);
        graphics.drawString(
                this.font,
                Text.t("text.townsfolk.ledgerscreen.s_townspeople.8f40af", this.population)
                        .getString(),
                amount
                        + 300
                        - 8
                        - this.font.width(
                                Text.t(
                                                "text.townsfolk.ledgerscreen.s_townspeople.8f40af",
                                                this.population)
                                        .getString()),
                amount2 + 58 - 12,
                -4214630);
        graphics.fill(amount + 8, amount2 + 58 - 2, amount + 300 - 8, amount2 + 58 - 1, -11123409);
        if (this.tab == LedgerScreen.Tab.POLICY) {
            this.renderPolicy(graphics, amount, amount2);
        } else if (this.tab == LedgerScreen.Tab.JUSTICE) {
            this.renderJustice(graphics, amount, amount2);
        } else {
            this.renderRows(graphics, amount, amount2);
        }

        super.render(graphics, mouseX, mouseY, partialTick);
        this.readable.tooltip(graphics, this.font, this.width);
    }

    private void renderRows(GuiGraphics graphics, int count, int quantity) {
        var rows = this.rows();
        int count2 = this.visibleRows();
        if (rows.isEmpty()) {
            graphics.drawString(
                    this.font,
                    Text.t("text.townsfolk.ledgerscreen.nothing_written_here_yet.c087d8")
                            .getString(),
                    count + 10,
                    quantity + 58 + 6,
                    -7700882);
        } else {
            for (int index = 0; index < count2 && index + this.scroll < rows.size(); index++) {
                LedgerScreen.Row row = rows.get(index + this.scroll);
                int amount = quantity + 58 + 4 + index * 11;
                int rightWidth = Math.min(148, this.font.width(row.right()));
                int count3 = row.right().isEmpty() ? 0 : rightWidth + 6;
                this.readable.draw(
                        graphics,
                        this.font,
                        row.left(),
                        count + 10,
                        amount,
                        row.colour(),
                        280 - count3);
                if (!row.right().isEmpty()) {
                    this.readable.draw(
                            graphics,
                            this.font,
                            row.right(),
                            count + 290 - rightWidth,
                            amount,
                            -4214630,
                            rightWidth);
                }
            }

            if (rows.size() > count2) {
                graphics.drawString(
                        this.font,
                        Text.t("text.townsfolk.ledgerscreen.scroll_for_more.ebae84").getString(),
                        count
                                + 300
                                - 8
                                - this.font.width(
                                        Text.t("text.townsfolk.ledgerscreen.scroll_for_more.ebae84")
                                                .getString()),
                        quantity + 240 - 38,
                        -9542827);
            }
        }
    }

    private void renderJustice(GuiGraphics graphics, int count, int quantity) {
        if (!this.governs) {
            this.readable.draw(
                    graphics,
                    this.font,
                    Text.t(
                                    "text.townsfolk.ledgerscreen.you_hold_no_charter_sentence_is_not_yours.a8db84")
                            .getString(),
                    count + 10,
                    quantity + 58 - 12,
                    -3110294,
                    280);
        }

        if (this.cases.isEmpty()) {
            graphics.drawString(
                    this.font,
                    Text.t("text.townsfolk.ledgerscreen.nobody_has_troubled_the_peace.881a2a")
                            .getString(),
                    count + 10,
                    quantity + 58 + 6,
                    -7700882);
        } else {
            int total = 0;

            for (LedgerScreen.Case value : this.cases) {
                int amount = quantity + 58 + 4 + total * 22;
                if (amount > quantity + 240 - 40) {
                    break;
                }

                int count2 =
                        value.awaiting()
                                ? -2594198
                                : (value.state().equals("wanted")
                                        ? -2055846
                                        : (value.state().equals("jailed") ? -4214630 : -7700882));
                this.readable.draw(
                        graphics, this.font, value.name(), count + 10, amount, count2, 150);
                this.readable.draw(
                        graphics,
                        this.font,
                        Text.join(
                                        Text.t("text.townsfolk.ledger.state." + value.state())
                                                .getString(),
                                        (value.detail().isEmpty() ? "" : " - " + value.detail()))
                                .getString(),
                        count + 14,
                        amount + 10,
                        -7700882,
                        150);
                total++;
            }
        }
    }

    private void renderPolicy(GuiGraphics graphics, int count, int quantity) {
        int amount = count + 300 - 96;
        this.row(
                graphics,
                count,
                quantity + 58 + 13,
                Text.t("text.townsfolk.ledgerscreen.tax.9be70f").getString(),
                String.valueOf(this.tax),
                amount);
        this.row(
                graphics,
                count,
                quantity + 58 + 39,
                Text.t("text.townsfolk.ledgerscreen.shift_start.2b2cd4").getString(),
                clock(this.workStart),
                amount);
        this.row(
                graphics,
                count,
                quantity + 58 + 65,
                Text.t("text.townsfolk.ledgerscreen.shift_end.fdd11e").getString(),
                clock(this.workEnd),
                amount);
        this.row(
                graphics,
                count,
                quantity + 58 + 91,
                Text.t("text.townsfolk.ledgerscreen.exports.0e1653").getString(),
                exportName(this.exportLevel),
                amount);
        graphics.drawString(
                this.font,
                Text.t(
                                "text.townsfolk.ledgerscreen.tax_takes_s_of_the_day_s_earnings_and_s_of.3f3d20",
                                com.eli.townsfolk.village.economy.VillageEconomy.taxPercent(
                                        this.tax))
                        .getString(),
                count + 10,
                quantity + 58 + 116,
                -4214630);
        graphics.drawString(
                this.font,
                Text.t(
                                "text.townsfolk.ledgerscreen.village_purse_s_emeralds.e2c897",
                                Economy.format(this.purse))
                        .getString(),
                count + 10,
                quantity + 58 + 130,
                -7353969);
        this.readable.draw(
                graphics,
                this.font,
                this.governs
                        ? Text.t(
                                        "text.townsfolk.ledgerscreen.the_mayor_keeps_the_same_book_either_may_b.08fac8")
                                .getString()
                        : Text.t(
                                        "text.townsfolk.ledgerscreen.read_only_take_the_town_s_charter_from_the.64c631")
                                .getString(),
                count + 10,
                quantity + 58 + 144,
                this.governs ? -7700882 : -3110294,
                280);
    }

    private void row(
            GuiGraphics graphics, int count, int quantity, String text, String label, int count2) {
        graphics.drawString(this.font, text, count + 10, quantity, -3161168);
        graphics.drawCenteredString(this.font, label, count2 + 39, quantity, -11930);
    }

    private String trim(String text, int count) {
        return this.font.width(text) <= count
                ? text
                : this.font.plainSubstrByWidth(text, count - this.font.width("...")) + "...";
    }

    private static String clock(int count) {
        int amount = (count + 6000) % 24000;
        return String.format("%02d:%02d", amount / 1000, amount % 1000 * 60 / 1000);
    }

    private static String exportName(int count) {
        return switch (count) {
            case 0 -> Text.t("text.townsfolk.ledgerscreen.none.6eef66").getString();
            case 1 -> Text.t("text.townsfolk.ledgerscreen.cautious.d38713").getString();
            case 2 -> Text.t("text.townsfolk.ledgerscreen.steady.b3012d").getString();
            case 3 -> Text.t("text.townsfolk.ledgerscreen.brisk.5d0389").getString();
            default -> Text.t("text.townsfolk.ledgerscreen.aggressive.b46eb2").getString();
        };
    }

    private record Case(UUID who, String name, String state, String detail, boolean awaiting) {}

    private record Row(String left, String right, int colour) {}

    private enum Tab {
        CALENDAR,
        PEOPLE,
        BOOKS,
        POLICY,
        HISTORY,
        JUSTICE;
    }
}
