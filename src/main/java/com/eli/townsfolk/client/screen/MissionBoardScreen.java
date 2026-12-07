package com.eli.townsfolk.client.screen;

import static com.eli.townsfolk.client.screen.PanelUi.*;

import com.eli.townsfolk.network.mission.MissionActionPayload;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Public board. Posters can open a section, but only the board can offer quest actions. */
public final class MissionBoardScreen extends Screen {
    private final BlockPos board;
    private final String village;
    private final JsonObject data;
    private final PanelButtons controls = new PanelButtons(this::addWidget);
    private final Map<String, Integer> offsets = new HashMap<>();
    private final Map<String, List<Card>> pages = new HashMap<>();
    private final List<String> tabs = new ArrayList<>();
    private PanelUi frame;
    private String tab;
    private int day;
    private float scale;

    private record Card(String icon, String title, String subtitle, String body, Notice quest) {}

    public MissionBoardScreen(BlockPos board, String village, JsonObject data) {
        super(Text.t("block.townsfolk.mission_board"));
        this.board = board;
        this.village = village;
        this.data = data;
        tab = data.get("tab").getAsString();
        for (String page :
                List.of("sign", "today", "week", "events", "quests", "jobs", "wanted", "news")) {
            if (page.equals("today") || data.has(page)) tabs.add(page);
        }
        for (int i = 0; i < 7; i++) {
            var list = new ArrayList<Card>();
            for (var value :
                    data.getAsJsonArray("week").get(i).getAsJsonArray().get(1).getAsJsonArray()) {
                var row = value.getAsJsonArray();
                list.add(
                        new Card(
                                "minecraft:clock",
                                resolve(row.get(1)),
                                row.get(0).getAsString(),
                                resolve(row.get(2)),
                                null));
            }
            pages.put("day" + i, list);
        }
        for (var page : tabs) {
            if (page.equals("today") || page.equals("week")) continue;
            var list = new ArrayList<Card>();
            for (var value : data.getAsJsonArray(page)) {
                var row = value.getAsJsonArray();
                if (page.equals("quests")) {
                    var n =
                            new Notice(
                                    row.get(0).getAsString(),
                                    resolve(row.get(1)),
                                    row.get(2).getAsString(),
                                    resolve(row.get(3)),
                                    row.get(4).getAsString(),
                                    row.get(5).getAsBoolean(),
                                    row.get(6).getAsInt(),
                                    row.get(7).getAsInt(),
                                    resolve(row.get(8)),
                                    row.get(9).getAsInt(),
                                    UUID.fromString(row.get(10).getAsString()));
                    list.add(new Card("minecraft:emerald", n.title(), n.detail(), footer(n), n));
                } else
                    list.add(
                            new Card(
                                    row.get(0).getAsString(),
                                    resolve(row.get(1)),
                                    resolve(row.get(2)),
                                    resolve(row.get(3)),
                                    null));
            }
            pages.put(page, list);
        }
    }

    private static String resolve(JsonElement text) {
        return Text.fromJson(text).getString();
    }

    private static String s(String key) {
        return tr("village.bulletin." + key);
    }

    private static String icon(String tab) {
        return switch (tab) {
            case "today" -> "minecraft:clock";
            case "week" -> "minecraft:book";
            case "events" -> "minecraft:bell";
            case "quests" -> "minecraft:emerald";
            case "jobs" -> "minecraft:iron_pickaxe";
            case "wanted" -> "minecraft:shield";
            case "sign" -> "townsfolk:trade_sign";
            default -> "minecraft:paper";
        };
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int x, int y, float delta) {}

    @Override
    protected void renderBlurredBackground(float delta) {}

    @Override
    protected void init() {
        controls.reset();
        scale = (float) Math.min(1, Math.min(width / 528d, height / 326d));
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0x99061219);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        controls.begin();
        var u =
                frame =
                        new PanelUi(
                                g,
                                font,
                                (int) (mx / scale),
                                (int) (my / scale),
                                offsets,
                                scale,
                                controls::control);
        int w = Math.min(646, (int) (width / scale) - 14),
                h = Math.min(422, (int) (height / scale) - 14);
        int x = ((int) (width / scale) - w) / 2, y = ((int) (height / scale) - h) / 2;
        long today = data.get("day").getAsLong();
        u.panel(new Box(x, y, w, 35));
        u.item("townsfolk:mission_board", x + 7, y + 6, 23);
        u.text(village, x + 36, y + 7, w - 220, INK);
        u.text(getTitle().getString(), x + 36, y + 19, w - 220, CYAN);
        u.text(Calendar.describe(today).getString(), x + w - 190, y + 7, 157, MUTED);
        u.text(data.get("clock").getAsString(), x + w - 190, y + 19, 150, GOLD);
        u.button(new Box(x + w - 28, y + 7, 21, 21), "×", false, this::onClose);
        var side = new Box(x, y + 40, 136, h - 40);
        u.panel(side);
        int top = side.y() + 6;
        for (String key : tabs) {
            boolean selected = key.equals(tab);
            var b = new Box(x + 6, top, 124, 21);
            u.fill(b, selected ? LIGHT : u.hover(b) ? HOVER : DARK);
            u.item(icon(key), b.x() + 4, b.y() + 3, 15);
            u.text(s(key), b.x() + 23, b.y() + 7, 76, selected ? DARK : INK);
            if (pages.containsKey(key))
                u.center(
                        "" + pages.get(key).size(),
                        new Box(b.right() - 26, top, 26, 21),
                        selected ? SELECT : CYAN);
            controls.control(
                    b,
                    s(key),
                    () -> {
                        tab = key;
                        day = 0;
                    });
            top += 24;
        }
        int foot = side.bottom() - 64;
        u.fill(new Box(x + 6, foot, 124, 1), LINE);
        u.text(tr("village.gazette.title"), x + 8, foot + 7, 120, GOLD);
        u.text(s("rag"), x + 8, foot + 19, 120, MUTED);
        u.button(
                new Box(x + 6, foot + 36, 124, 21),
                s("play"),
                false,
                () ->
                        minecraft.setScreen(
                                new GazetteScreen(this, data.getAsJsonObject("gazette"))));

        Box main = new Box(x + 141, y + 40, w - 141, h - 40);
        u.panel(main);
        top = main.y() + 7;
        if (tab.equals("week")) {
            for (int i = 0; i < 7; i++) {
                int n = i;
                int col = (main.w() - 12) / 7;
                String label = Calendar.weekdayName(today + i).getString();
                var b = new Box(main.x() + 7 + col * i, top, col - 2, 18);
                u.button(
                        b,
                        font.width(label) <= b.w() - 5
                                ? label
                                : label.substring(0, Math.min(3, label.length())),
                        day == i,
                        () -> day = n);
                u.tip(b, Calendar.describe(today + i).getString());
            }
            top += 24;
        }
        String page = tab.equals("today") || tab.equals("week") ? "day" + day : tab;
        var list = pages.get(page);
        u.text(
                tab.equals("week") ? Calendar.describe(today + day).getString() : s(tab),
                main.x() + 10,
                top + 3,
                main.w() - 20,
                GOLD);
        var view = new Box(main.x() + 6, top + 18, main.w() - 12, main.bottom() - top - 24);
        if (list.isEmpty()) u.center(s("empty." + tab), view, MUTED);
        int content = 0;
        for (var card : list) content += cardHeight(card, view.w()) + 3;
        int line = view.y() - u.scroll(page, view, content);
        u.clip(view);
        for (Card card : list) {
            int height = cardHeight(card, view.w());
            if (line + height > view.y() && line < view.bottom())
                drawCard(
                        u,
                        new Box(view.x(), line, view.w() - 5, height),
                        card,
                        day == 0 && page.equals("day0"));
            line += height + 3;
        }
        u.unclip();
        controls.finish();
        g.pose().popPose();
        if (!u.tooltip.isBlank())
            g.renderTooltip(
                    font,
                    font.split(Component.literal(u.tooltip), Math.min(260, width / 2)),
                    mx,
                    my);
    }

    private int cardHeight(Card c, int w) {
        int lines = 0;
        for (String text : List.of(c.title, c.subtitle, c.body))
            if (!text.isEmpty()) lines += font.split(Component.literal(text), w - 42).size();
        return Math.max(32, 10 + 11 * lines + (actionable(c) ? 24 : 0));
    }

    private boolean actionable(Card c) {
        return c.quest != null && (c.quest.mine || c.quest.takenBy.isEmpty());
    }

    private void drawCard(PanelUi u, Box b, Card c, boolean today) {
        String clock = data.get("clock").getAsString();
        boolean current =
                today
                        && c.subtitle.length() == 11
                        && contains(c.subtitle.substring(0, 5), c.subtitle.substring(6), clock);
        u.fill(b, current ? SELECT : DARK);
        u.fill(new Box(b.x(), b.y(), 2, b.h()), current ? GOLD : LINE);
        u.item(c.icon, b.x() + 7, b.y() + 6, 16);
        int row = b.y() + 6;
        int color = current ? GOLD : INK;
        for (String text : List.of(c.title, c.subtitle, c.body)) {
            if (!text.isEmpty())
                for (var line : font.split(Component.literal(text), b.w() - 37)) {
                    u.g.drawString(font, line, b.x() + 29, row, color, false);
                    row += 11;
                }
            color = color == CYAN ? MUTED : CYAN;
        }
        if (!actionable(c)) return;
        int left = b.x() + 29, top = b.bottom() - 24;
        if (c.quest.mine) {
            u.button(
                    new Box(left, top, 86, 18),
                    tr("text.townsfolk.missionboardscreen.hand_in.865f58"),
                    true,
                    () -> act(c.quest, MissionActionPayload.HAND_IN));
            u.button(
                    new Box(left + 90, top, 86, 18),
                    tr("text.townsfolk.missionboardscreen.return.24f096"),
                    false,
                    () -> act(c.quest, MissionActionPayload.DROP));
        } else
            u.button(
                    new Box(left, top, 86, 18),
                    tr("text.townsfolk.missionboardscreen.take.56806a"),
                    false,
                    () -> act(c.quest, MissionActionPayload.TAKE));
    }

    private static boolean contains(String start, String end, String clock) {
        return start.compareTo(end) < 0
                ? start.compareTo(clock) <= 0 && end.compareTo(clock) > 0
                : start.compareTo(clock) <= 0 || end.compareTo(clock) > 0;
    }

    private void act(Notice notice, int action) {
        PacketDistributor.sendToServer(new MissionActionPayload(board, notice.id, action));
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return super.mouseClicked(x / scale, y / scale, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return frame != null && frame.wheel(x / scale, y / scale, vertical)
                || super.mouseScrolled(x / scale, y / scale, horizontal, vertical);
    }

    private String footer(MissionBoardScreen.Notice notice) {
        String text;
        if (notice.repute() > 0) {
            text =
                    Text.t("text.townsfolk.missionboardscreen.s_reputation.4ead76", notice.repute())
                            .getString();
            if (!notice.reward().equals("0")) {
                text =
                        Text.t(
                                        "text.townsfolk.missionboardscreen.s_se.87b450",
                                        text,
                                        notice.reward())
                                .getString();
            }
        } else {
            text = Text.t("text.townsfolk.ui.emeralds", notice.reward()).getString();
        }

        if (notice.standing() > 0) {
            text =
                    Text.t(
                                    "text.townsfolk.missionboardscreen.s_s_mayor_s_regard.22701f",
                                    text,
                                    notice.standing())
                            .getString();
        }

        if (!notice.progress().isEmpty()) {
            text = text + "  -  " + notice.progress();
        }

        if (!notice.mine() && !notice.takenBy().isEmpty()) {
            text =
                    Text.t(
                                    "text.townsfolk.missionboardscreen.s_taken_by_s.75c0e5",
                                    text,
                                    notice.takenBy())
                            .getString();
        } else if (notice.daysLeft() <= 1) {
            text = Text.t("text.townsfolk.missionboardscreen.s_last_day.514ad1", text).getString();
        } else {
            text =
                    Text.t(
                                    "text.townsfolk.missionboardscreen.s_sd_left.870ed3",
                                    text,
                                    notice.daysLeft())
                            .getString();
        }

        return text;
    }

    private record Notice(
            String kind,
            String title,
            String reward,
            String progress,
            String takenBy,
            boolean mine,
            int daysLeft,
            int repute,
            String detail,
            int standing,
            UUID id) {}
}
