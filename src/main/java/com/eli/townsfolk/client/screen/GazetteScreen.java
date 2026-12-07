package com.eli.townsfolk.client.screen;

import static com.eli.townsfolk.client.screen.PanelUi.*;
import static com.eli.townsfolk.client.screen.book.BookUi.array;
import static com.eli.townsfolk.client.screen.book.BookUi.n;
import static com.eli.townsfolk.client.screen.book.BookUi.str;
import static com.eli.townsfolk.client.screen.book.BookUi.yes;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.book.Gazette;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/** The pins, alternate accounts and already published replies are entirely local to this reader. */
public final class GazetteScreen extends Screen {
    private static final ResourceLocation SHEET = Townsfolk.id("textures/gui/gazette.png");
    private static final int[] PAPER = {
        0xfff8e3b2,
        0xfff4d0a6,
        0xffefe0bd,
        0xfff0c796,
        0xffffe5ae,
        0xfff0d7ae,
        0xfff1dfba,
        0xfffae7bc
    };
    private static final int[] RUBRIC = {
        0xff843a24,
        0xff7b3223,
        0xff14514e,
        0xff813126,
        0xff663222,
        0xff1d524b,
        0xff7c3424,
        0xff8a3026
    };
    private static final int BROWN = 0xff432923;
    private static final String SCROLL = "story";
    private final @Nullable Screen parent;
    private final JsonObject issue;
    private final int[] pins;
    private final PanelButtons buttons = new PanelButtons(this::addWidget);
    private final Map<String, Integer> offsets = new HashMap<>();
    private PanelUi frame;
    private Box box;
    private float scale;
    private int selected, current, ending;
    private boolean reply, keyboardFocus, chronicle;

    public GazetteScreen(@Nullable Screen parent, JsonObject issue) {
        super(Component.translatable("village.gazette.title"));
        this.parent = parent;
        this.issue = issue;
        pins = array(issue, "pins").asList().stream().mapToInt(JsonElement::getAsInt).toArray();
        select(n(issue, "selected"));
    }

    private static String t(String key, Object... args) {
        return tr("village.gazette." + key, args);
    }

    private static int group(int id) {
        if (id < Gazette.SERIAL) return id / 24;
        if (id < Gazette.RUMOUR) return 5;
        return id < Gazette.LETTER ? 6 : 7;
    }

    private void select(int slot) {
        selected = Math.floorMod(slot, pins.length);
        current = pins[selected];
        ending = n(issue, "ending");
        reply = chronicle = false;
        offsets.clear();
    }

    private String value() {
        String value = str(issue, "value");
        return value.isBlank() ? t("chief") : value;
    }

    private String headline(int id) {
        boolean feminine = (id == 157 || id == 175) && yes(issue, "female");
        return t(id + (feminine ? ".title_f" : ".title"), value());
    }

    private String story() {
        if (reply) return t(current + ".reply");
        if (group(current) != 6) return t(current + ".body", value()).replace('¶', '\n');
        boolean female = yes(issue, "female");
        String who =
                issue.has("name")
                        ? str(issue, "name")
                                + " ("
                                + Profession.byKey(str(issue, "role"))
                                        .displayName(female)
                                        .getString()
                                + ")"
                        : t("name." + n(issue, "alias"));
        String where =
                issue.has("sign")
                        ? t("place.sign", str(issue, "sign"))
                        : t("place." + str(issue, "place"));
        String suffix = female ? "_f" : "";
        return t(current + ".body" + suffix, who, where)
                + " "
                + t(current + ".end" + ending + suffix);
    }

    private String signature() {
        if (!reply) return t(current + ".by");
        var readers = array(issue, "readers");
        if (selected < readers.size()) {
            var person = readers.get(selected).getAsJsonArray();
            return person.get(0).getAsString()
                    + " · "
                    + Profession.byKey(person.get(1).getAsString())
                            .displayName(person.get(2).getAsBoolean())
                            .getString();
        }
        if (selected == readers.size() && issue.has("name"))
            return str(issue, "name")
                    + " · "
                    + Profession.byKey(str(issue, "role"))
                            .displayName(yes(issue, "female"))
                            .getString();
        return t("name." + (n(issue, "alias") + selected + 1) % 16);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    protected void init() {
        scale = Math.min(1f, Math.min(width / 510f, height / 330f));
        int w = (int) (width / scale), h = (int) (height / scale);
        int bw = Math.min(w - 12, 550), bh = Math.min(h - 12, 362);
        box = new Box((w - bw) / 2, (h - bh) / 2, bw, bh);
        buttons.reset();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xbd011115);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        buttons.begin();
        PanelUi u =
                frame =
                        new PanelUi(
                                g,
                                font,
                                (int) (mx / scale),
                                (int) (my / scale),
                                offsets,
                                scale,
                                buttons::control);
        u.panel(box);
        int x = box.x() + 8, y = box.y(), right = box.right() - 8;
        sprite(g, 216, x + 17, y + 6, 1f);
        g.pose().pushPose();
        g.pose().translate(x + 36, y + 7, 0);
        g.pose().scale(1.35f, 1.35f, 1);
        g.drawString(font, title.copy().withStyle(ChatFormatting.BOLD), 0, 0, GOLD, false);
        g.pose().popPose();
        String town = str(issue, "village");
        String edition =
                t(
                        "edition",
                        town.isBlank() ? t("elsewhere") : town,
                        issue.get("day").getAsLong() + 1);
        int closeWidth = parent == null ? 18 : 90;
        u.text(edition, x + 36, y + 22, box.w() - 66 - closeWidth, MUTED);
        u.button(
                new Box(right - closeWidth, y + 9, closeWidth, 18),
                parent == null ? "×" : "← " + t("board"),
                false,
                this::onClose);
        Box board = new Box(x, y + 36, right - x, box.h() - 68);
        wood(u, board);
        Box area = board.inset(12);
        int left = area.w() * 45 / 100;
        int cw = (left - 10) / 2, ch = (area.h() - 22) / 3;
        for (int i = 0; i < pins.length; i++) {
            Box pin =
                    new Box(area.x() + (i % 2) * (cw + 10), area.y() + (i / 2) * (ch + 11), cw, ch);
            pin(u, pin, i);
        }
        y = box.bottom() - 25;
        u.button(
                new Box(x, y, 92, 18),
                t("shuffle"),
                false,
                () -> select(selected + ThreadLocalRandom.current().nextInt(1, pins.length)));
        var toggle = new Box(x + 95, y, right - x - 297, 18);
        if (issue.has("chronicle"))
            u.button(
                    toggle,
                    t(chronicle ? "fiction" : "chronicle"),
                    chronicle,
                    () -> {
                        chronicle = !chronicle;
                        offsets.clear();
                    });
        else u.center(t("fiction"), toggle, MUTED);
        u.button(
                new Box(right - 198, y, 76, 18),
                "← " + t("previous"),
                false,
                () -> select(selected - 1));
        u.center((selected + 1) + " / " + pins.length, new Box(right - 122, y, 46, 18), GOLD);
        u.button(
                new Box(right - 76, y, 76, 18), t("next") + " →", true, () -> select(selected + 1));
        // Register variable-length article controls last so tab focus stays on the page arrows.
        page(u, new Box(area.x() + left + 12, area.y(), area.w() - left - 12, area.h()));
        buttons.finish();
        if (keyboardFocus && getFocused() instanceof Button button && button.visible)
            g.renderOutline(
                    button.getX() - 2,
                    button.getY() - 2,
                    button.getWidth() + 4,
                    button.getHeight() + 4,
                    CYAN);
        g.pose().popPose();
        if (!u.tooltip.isBlank()) g.renderTooltip(font, Component.literal(u.tooltip), mx, my);
    }

    private void wood(PanelUi u, Box b) {
        u.fill(b, 0xff291a17);
        u.fill(b.inset(2), 0xffa16d41);
        u.fill(b.inset(4), 0xff51301f);
        for (int y = b.y() + 6, i = 0; y < b.bottom() - 6; y += 31, i++) {
            int height = Math.min(29, b.bottom() - 6 - y);
            u.fill(new Box(b.x() + 6, y, b.w() - 12, height), i % 2 == 0 ? 0xff76472c : 0xff693f2a);
            u.fill(new Box(b.x() + 6, y, b.w() - 12, 1), 0xff93603b);
            if (height > 13) u.fill(new Box(b.x() + 8, y + 12, b.w() - 16, 1), 0x30662a18);
        }
    }

    private void paper(PanelUi u, Box b, int group, boolean picked) {
        u.fill(new Box(b.x() + 2, b.y() + 3, b.w(), b.h()), 0x9b351b13);
        u.fill(b, 0xffbf844e);
        u.fill(b.inset(1), PAPER[group]);
        u.fill(new Box(b.x() + 2, b.y() + 1, b.w() - 4, 1), 0x50ffffff);
        int x = b.x() + b.w() / 2 - 3, y = b.y() - 3;
        u.fill(new Box(x + 1, y + 2, 7, 7), 0x65442316);
        u.fill(new Box(x, y, 7, 7), picked ? 0xff15505a : 0xff8e2c22);
        u.fill(new Box(x, y, 6, 5), picked ? 0xff117d78 : 0xffd25838);
        u.fill(new Box(x, y, 4, 2), picked ? 0xff65d8b8 : 0xfff99b59);
    }

    private void pin(PanelUi u, Box b, int slot) {
        int id = pins[slot];
        boolean picked = selected == slot;
        if (picked || u.hover(b)) {
            u.fill(b.inset(-3), picked ? GOLD : CYAN);
            u.fill(b.inset(-1), BROWN);
        }
        paper(u, b, group(id), picked);
        String heading = headline(id);
        var lines = font.split(Component.literal(heading), b.w() - 8);
        int rows = Math.min(3, lines.size());
        float zoom = Math.min(2f, (b.h() - 10 - rows * 10) / 26f);
        sprite(
                u.g,
                id,
                b.x() + b.w() / 2,
                b.y() + (b.h() - rows * 10 - (int) (zoom * 26)) / 2,
                zoom);
        int y = b.bottom() - 5 - rows * 10;
        for (int i = 0; i < rows; i++) {
            var line = lines.get(i);
            u.g.drawString(
                    font, line, b.x() + (b.w() - font.width(line)) / 2, y + 10 * i, BROWN, false);
        }
        if (group(id) == 5) u.text((id % 3 + 1) + "/3", b.x() + 4, b.y() + 5, 24, RUBRIC[5]);
        u.tip(b, t("group." + group(id)) + " · " + heading);
        buttons.control(b, heading, () -> select(slot));
    }

    private void page(PanelUi u, Box b) {
        if (chronicle) {
            paper(u, b, 2, false);
            var page = b.inset(9);
            u.center(t("chronicle"), new Box(page.x(), page.y(), page.w(), 16), RUBRIC[2]);
            u.fill(new Box(page.x(), page.y() + 16, page.w(), 1), RUBRIC[2]);
            Box inner = new Box(page.x(), page.y() + 21, page.w(), page.h() - 21);
            var rows = new java.util.ArrayList<List<FormattedCharSequence>>();
            int height = 0;
            for (var entry : issue.getAsJsonArray("chronicle")) {
                var lines = font.split(com.eli.townsfolk.text.Text.fromJson(entry), inner.w() - 8);
                rows.add(lines);
                height += 12 * lines.size() + 10;
            }
            int y = inner.y() - u.scroll(SCROLL, inner, height);
            u.clip(inner);
            for (var lines : rows)
                y = write(u.g, lines, inner.x() + inner.w() / 2 - 3, y, 12, BROWN) + 10;
            u.unclip();
            return;
        }
        int group = group(current), ink = RUBRIC[reply ? 2 : group];
        paper(u, b, reply ? 2 : group, false);
        Box page = b.inset(5);
        u.g.renderOutline(page.x(), page.y(), page.w(), page.h(), 0x8869431f);
        int center = b.x() + b.w() / 2;
        String label = reply ? t("reply") : t("group." + group);
        if (group == 5) label += " · " + t("part", current % 3 + 1);
        u.center(label, new Box(page.x(), page.y() + 1, page.w(), 16), ink);
        u.fill(new Box(page.x() + 7, page.y() + 17, page.w() - 14, 1), ink);
        int controls = group < 7 ? 23 : 0;
        Box inner = new Box(page.x() + 6, page.y() + 21, page.w() - 12, page.h() - 24 - controls);
        int width = inner.w() - 6;
        var title =
                font.split(
                        Component.literal(headline(current)).withStyle(ChatFormatting.BOLD), width);
        Component body = Component.literal(story());
        if (reply) body = body.copy().withStyle(ChatFormatting.ITALIC);
        else if (group == 4) body = body.copy().withStyle(ChatFormatting.BOLD);
        var lines = font.split(body, width);
        String by = signature();
        var author = font.split(Component.literal(by), width - 18);
        int textHeight =
                title.size() * 12 + lines.size() * 12 + Math.max(16, author.size() * 10) + 18;
        int zoom = Math.clamp((inner.h() - textHeight) / 26, 2, 4);
        int height = textHeight + zoom * 26;
        int y = inner.y() - u.scroll(SCROLL, inner, height);
        u.clip(inner);
        y = write(u.g, title, center, y + 3, 12, BROWN);
        int extra = Math.max(0, inner.h() - height);
        sprite(u.g, current, center, y + extra / 2, zoom);
        y = write(u.g, lines, center, y + extra + zoom * 26 + 3, 12, reply ? ink : 0xff321e18);
        for (int x = inner.x() + 3; x < inner.right() - 6; x += 5)
            u.fill(new Box(x, y + 3, 3, 1), 0x7069431f);
        int byWidth = author.stream().mapToInt(font::width).max().orElse(0);
        int sealX = center - (byWidth + 18) / 2;
        int byHeight = Math.max(16, author.size() * 10);
        u.g.blit(
                SHEET,
                sealX,
                y + 8 + (byHeight - 16) / 2,
                (9 + current % 2) * 32,
                13 * 26,
                14,
                16,
                512,
                364);
        write(u.g, author, center + 9, y + 9 + (byHeight - author.size() * 10) / 2, 10, ink);
        u.unclip();

        int top = page.bottom() - 22;
        if (group < 5) {
            u.button(
                    new Box(center - 75, top, 150, 18),
                    t(reply ? "back" : "read_reply"),
                    reply,
                    () -> {
                        reply = !reply;
                        offsets.clear();
                    });
        } else if (group == 6) {
            u.button(
                    new Box(center - 75, top, 150, 18),
                    t("variant"),
                    false,
                    () -> {
                        ending = 1 - ending;
                        offsets.clear();
                    });
        } else if (group == 5) {
            int last = pins[selected], start = last - last % 3;
            for (int i = 0; i < 3; i++) {
                int id = start + i;
                Box button = new Box(page.x() + 7 + 25 * i, top, 22, 18);
                u.button(
                        button,
                        Integer.toString(i + 1),
                        id == current,
                        id > last
                                ? null
                                : () -> {
                                    current = id;
                                    offsets.clear();
                                });
                u.tip(
                        button,
                        id <= last
                                ? headline(id)
                                : id == last + 1 ? t("tomorrow") : t("part", i + 1));
            }
            u.center(
                    t(last % 3 == 2 ? "end" : "tomorrow"),
                    new Box(page.x() + 82, top, page.w() - 88, 18),
                    ink);
        }
    }

    private int write(
            GuiGraphics g,
            List<FormattedCharSequence> lines,
            int center,
            int y,
            int step,
            int color) {
        for (var line : lines) {
            g.drawString(font, line, center - font.width(line) / 2, y, color, false);
            y += step;
        }
        return y;
    }

    private static void sprite(GuiGraphics g, int index, int center, int y, float zoom) {
        g.pose().pushPose();
        g.pose().translate(center - Math.round(16 * zoom), y, 0);
        g.pose().scale(zoom, zoom, 1);
        g.blit(SHEET, 0, 0, index % 16 * 32, index / 16 * 26, 32, 26, 512, 364);
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        keyboardFocus = false;
        return super.mouseClicked(x / scale, y / scale, button);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return super.mouseReleased(x / scale, y / scale, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return frame != null && frame.wheel(x / scale, y / scale, vertical);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_TAB) keyboardFocus = true;
        if (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN) {
            offsets.merge(SCROLL, key == GLFW.GLFW_KEY_PAGE_UP ? -48 : 48, Integer::sum);
            return true;
        }
        if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
            select(selected + (key == GLFW.GLFW_KEY_LEFT ? -1 : 1));
            return true;
        }
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_6) {
            select(key - GLFW.GLFW_KEY_1);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}
