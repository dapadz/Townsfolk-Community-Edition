package com.eli.townsfolk.client.screen;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.farming.Husbandry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/** The index and articles are resolved in the reader's language, including profession searches. */
public final class WikiScreen extends Screen {
    private static final int PAPER = 0xFFF3E5BD,
            INK = 0xFF3B2A22,
            ACCENT = 0xFF754227,
            LINE = 0xFFBB9964;
    private static final String[] GROUPS = {"all", "start", "trade", "herds", "buildings"};

    private record Page(int group, String title, ItemStack icon, String body) {}

    private record Line(FormattedCharSequence text, int colour) {}

    private final @Nullable Screen parent;
    private final List<Page> pages = new ArrayList<>();
    private List<Page> matches = List.of();
    private final List<Line> lines = new ArrayList<>();
    private int group, selected, offset, part, x, y, w, h, split, visible, rows;
    private String query = "";
    private EditBox search;
    private Button previous, next;

    public WikiScreen(@Nullable Screen parent) {
        super(Component.translatable("item.townsfolk.wiki_book"));
        this.parent = parent;
    }

    private static Component t(String key, Object... args) {
        return Component.translatable("village.wiki." + key, args);
    }

    private void article(int section, String key, ItemStack icon) {
        pages.add(new Page(section, t(key).getString(), icon, t(key + "_body").getString()));
    }

    // Show one valid choice from each ingredient tag in the active recipe data.
    private void example(List<String> examples, String id) {
        if (minecraft.level == null) return;
        var holder = minecraft.level.getRecipeManager().byKey(Townsfolk.id(id)).orElse(null);
        if (holder == null || !(holder.value() instanceof ShapelessRecipe recipe)) return;
        List<String> inputs = new ArrayList<>();
        for (var ingredient : recipe.getIngredients()) {
            var options = ingredient.getItems();
            if (options.length == 0) return;
            inputs.add(options[0].getHoverName().getString());
        }
        var output = recipe.getResultItem(minecraft.level.registryAccess());
        if (!output.isEmpty())
            examples.add(String.join(" + ", inputs) + " → " + output.getHoverName().getString());
    }

    private void index() {
        pages.clear();
        article(
                1,
                "found",
                ModItems.EMBLEMS.get(BuildingType.TOWN_HALL).get().getDefaultInstance());
        article(1, "zones", Items.ITEM_FRAME.getDefaultInstance());
        article(1, "staff", Items.PAPER.getDefaultInstance());
        article(1, "clock", Items.CLOCK.getDefaultInstance());
        article(1, "shifts", Items.SHIELD.getDefaultInstance());
        article(1, "ageing", Items.CAKE.getDefaultInstance());
        article(1, "family", Items.RED_BED.getDefaultInstance());
        article(1, "assign_home", Items.OAK_DOOR.getDefaultInstance());
        article(1, "genealogy", Items.OAK_SAPLING.getDefaultInstance());
        article(2, "household", Items.GOLD_NUGGET.getDefaultInstance());
        article(1, "meetings", Items.POPPY.getDefaultInstance());
        article(1, "roads", Items.DIRT_PATH.getDefaultInstance());
        article(1, "indoor", Items.OAK_STAIRS.getDefaultInstance());
        article(1, "debug_layers", Items.SPYGLASS.getDefaultInstance());
        article(1, "performance", Items.CLOCK.getDefaultInstance());
        article(1, "square", ModItems.MARKET_STALL.toStack());
        article(1, "bulletin", ModItems.MISSION_BOARD.toStack());
        article(1, "furniture", Items.BARREL.getDefaultInstance());
        article(1, "health", Items.HONEY_BOTTLE.getDefaultInstance());
        article(2, "market", Items.EMERALD.getDefaultInstance());
        article(2, "stock", Items.CHEST.getDefaultInstance());
        article(2, "missed_shifts", Items.BARREL.getDefaultInstance());
        article(2, "budget", ModItems.VILLAGE_LEDGER.get().getDefaultInstance());
        article(2, "food", Items.BREAD.getDefaultInstance());
        article(2, "credit", Items.GOLD_NUGGET.getDefaultInstance());
        article(2, "crops", Items.WHEAT.getDefaultInstance());
        article(2, "fields", Items.WHEAT_SEEDS.getDefaultInstance());
        article(3, "pens", Items.OAK_FENCE_GATE.getDefaultInstance());
        article(3, "care", ModItems.MIXED_FEED.get().getDefaultInstance());
        article(3, "butcher", Items.BEEF.getDefaultInstance());
        article(3, "dairy", ModItems.CHEESE.get().getDefaultInstance());
        article(3, "pets", Items.LEAD.getDefaultInstance());
        for (BuildingType type : BuildingType.values()) {
            var roles =
                    Arrays.stream(Profession.values())
                            .filter(p -> p.worksAt(type) && p != Profession.CHILD)
                            .toList();
            String workers =
                    roles.stream()
                            .map(p -> p.displayName.getString())
                            .collect(Collectors.joining(", "));
            String body = "@" + t(type.enclosed ? "room" : "outdoors").getString() + "\n";
            if (!workers.isEmpty()) body += t("workers", workers).getString() + "\n";
            body += "\n" + t("building." + type.key()).getString();
            if (Husbandry.managed(type)) body += "\n\n" + t("pen_link").getString();
            List<String> recipes = new ArrayList<>();
            example(recipes, "emblem_" + type.key());
            for (Profession role : roles) example(recipes, "contract_" + role.key());
            if (!recipes.isEmpty())
                body += "\n\n@" + t("recipes").getString() + "\n" + String.join("\n\n", recipes);
            pages.add(
                    new Page(
                            4,
                            type.displayName.getString(),
                            ModItems.EMBLEMS.get(type).get().getDefaultInstance(),
                            body));
        }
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
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) {}

    @Override
    protected void init() {
        index();
        w = Math.min(width - 16, 620);
        h = Math.min(height - 12, 382);
        x = (width - w) / 2;
        y = (height - h) / 2;
        split = x + Math.clamp(w / 3, 102, 188);
        visible = Math.max(1, (h - 100) / 16);
        rows = Math.max(1, (h - 104) / 11);
        int bw = (w - 20) / GROUPS.length;
        for (int i = 0; i < GROUPS.length; i++) {
            int category = i;
            var button =
                    Button.builder(
                                    t(GROUPS[i]),
                                    b -> {
                                        group = category;
                                        selected = offset = part = 0;
                                        rebuildWidgets();
                                    })
                            .bounds(x + 10 + i * bw, y + 29, bw - 1, 18)
                            .build();
            button.active = i != group;
            addRenderableWidget(button);
        }
        search = new EditBox(font, x + 11, y + 52, split - x - 19, 17, t("search"));
        search.setValue(query);
        search.setHint(t("search"));
        search.setResponder(
                value -> {
                    query = value;
                    selected = offset = part = 0;
                    filter();
                });
        addRenderableWidget(search);
        previous =
                addRenderableWidget(
                        Button.builder(Component.literal("<"), b -> turn(-1))
                                .bounds(split + 9, y + h - 28, 27, 19)
                                .build());
        next =
                addRenderableWidget(
                        Button.builder(Component.literal(">"), b -> turn(1))
                                .bounds(x + w - 37, y + h - 28, 27, 19)
                                .build());
        addRenderableWidget(
                Button.builder(CommonComponents.GUI_BACK, b -> onClose())
                        .bounds(x + w - 70, y + 6, 60, 18)
                        .build());
        addRenderableWidget(
                Button.builder(Component.literal("▲"), b -> scroll(-visible))
                        .bounds(x + 10, y + h - 25, 24, 16)
                        .build());
        addRenderableWidget(
                Button.builder(Component.literal("▼"), b -> scroll(visible))
                        .bounds(split - 32, y + h - 25, 24, 16)
                        .build());
        filter();
    }

    private static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е').strip();
    }

    private void filter() {
        String q = normalize(query);
        matches =
                pages.stream()
                        .filter(
                                p ->
                                        group == 0
                                                || group == p.group
                                                || group == 3 && p.group == 4 && isAnimalPage(p))
                        .filter(p -> q.isEmpty() || normalize(p.title + " " + p.body).contains(q))
                        .sorted(
                                java.util.Comparator.comparing(
                                        p -> !normalize(p.title).contains(q)))
                        .toList();
        selected = Math.clamp(selected, 0, Math.max(0, matches.size() - 1));
        scroll(0);
        layout();
    }

    private boolean isAnimalPage(Page p) {
        return p.icon.getItem() instanceof com.eli.townsfolk.item.EmblemItem item
                && (Husbandry.managed(item.type)
                        || item.type == BuildingType.CHEESE_DAIRY
                        || item.type == BuildingType.BUTCHERY);
    }

    private void layout() {
        lines.clear();
        if (!matches.isEmpty()) {
            for (String paragraph : matches.get(selected).body.split("\n")) {
                boolean heading = paragraph.startsWith("@");
                if (paragraph.isEmpty()) lines.add(new Line(FormattedCharSequence.EMPTY, INK));
                else
                    for (var line :
                            font.split(
                                    Component.literal(heading ? paragraph.substring(1) : paragraph),
                                    x + w - split - 22)) {
                        lines.add(new Line(line, heading ? ACCENT : INK));
                    }
            }
        }
        turn(0);
    }

    private int countParts() {
        return Math.max(1, (lines.size() + rows - 1) / rows);
    }

    private void turn(int by) {
        part = Math.clamp(part + by, 0, countParts() - 1);
        previous.active = part > 0;
        next.active = part + 1 < countParts();
    }

    private void scroll(int by) {
        offset = Math.clamp(offset + by, 0, Math.max(0, matches.size() - visible));
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (mx < split) scroll(-(int) Math.signum(dy) * 3);
        else turn(-(int) Math.signum(dy));
        return true;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0
                && mx >= x + 7
                && mx < split - 4
                && my >= y + 73
                && my < y + 73 + visible * 16) {
            int index = offset + (int) (my - y - 73) / 16;
            if (index < matches.size()) {
                selected = index;
                part = 0;
                layout();
                setFocused(null);
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN) {
            turn(key == GLFW.GLFW_KEY_PAGE_UP ? -1 : 1);
            return true;
        }
        if (!search.isFocused()
                && !matches.isEmpty()
                && (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN)) {
            selected =
                    Math.clamp(
                            selected + (key == GLFW.GLFW_KEY_UP ? -1 : 1), 0, matches.size() - 1);
            offset = Math.clamp(offset, Math.max(0, selected - visible + 1), selected);
            part = 0;
            layout();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xCC0D1718);
        g.fill(x - 2, y - 2, x + w + 2, y + h + 2, 0xFF34231D);
        g.fill(x, y, x + w, y + h, 0xFF834833);
        g.fill(x + 4, y + 4, x + w - 4, y + h - 4, PAPER);
        g.fill(x + 6, y + 48, split - 2, y + h - 6, 0xFFE7D2A2);
        g.fill(split - 2, y + 48, split + 1, y + h - 6, LINE);
        g.fill(split + 1, y + 48, split + 3, y + h - 6, 0xFFFFF3CE);
        g.renderItem(ModItems.WIKI_BOOK.get().getDefaultInstance(), x + 11, y + 7);
        g.drawString(font, title, x + 32, y + 12, INK, false);
        String hover = null;
        for (int i = offset; i < Math.min(matches.size(), offset + visible); i++) {
            int sy = y + 73 + (i - offset) * 16;
            boolean over = mx >= x + 7 && mx < split - 4 && my >= sy && my < sy + 16;
            if (over) hover = matches.get(i).title;
            if (i == selected || over)
                g.fill(x + 8, sy, split - 5, sy + 15, i == selected ? 0xFF416359 : 0xFFD8BC85);
            g.drawString(
                    font,
                    font.plainSubstrByWidth(matches.get(i).title, split - x - 21),
                    x + 11,
                    sy + 4,
                    i == selected ? 0xFFFFF2CB : INK,
                    false);
        }
        String position = matches.isEmpty() ? "0" : (selected + 1) + "/" + matches.size();
        g.drawString(
                font, position, (x + split - font.width(position)) / 2, y + h - 21, INK, false);
        if (matches.isEmpty()) g.drawString(font, t("nothing"), split + 10, y + 59, ACCENT, false);
        else {
            Page page = matches.get(selected);
            g.renderItem(page.icon, split + 8, y + 52);
            g.drawString(
                    font,
                    font.plainSubstrByWidth(page.title, x + w - split - 40),
                    split + 29,
                    y + 56,
                    ACCENT,
                    false);
            g.fill(split + 9, y + 70, x + w - 10, y + 71, LINE);
            for (int i = part * rows; i < Math.min((part + 1) * rows, lines.size()); i++) {
                Line line = lines.get(i);
                g.drawString(
                        font, line.text, split + 11, y + 76 + (i % rows) * 11, line.colour, false);
            }
            String number = (part + 1) + " / " + countParts();
            g.drawString(
                    font, number, (split + x + w - font.width(number)) / 2, y + h - 22, INK, false);
        }
        super.render(g, mx, my, delta);
        if (hover != null && font.width(hover) > split - x - 21)
            g.renderTooltip(font, Component.literal(hover), mx, my);
    }
}
