package com.eli.townsfolk.client.screen.survey;

import static com.eli.townsfolk.client.screen.PanelUi.*;

import com.eli.townsfolk.client.SurveyOverlay;
import com.eli.townsfolk.client.screen.PanelButtons;
import com.eli.townsfolk.client.screen.PanelUi;
import com.eli.townsfolk.client.screen.book.BookNameScreen;
import com.eli.townsfolk.client.screen.book.VillageOverviewScreen;
import com.eli.townsfolk.network.survey.SurveyEdit;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.network.PacketDistributor;

/** The server owns the draft. Only view state and a temporary X/Z drag live on this screen. */
public final class SurveyEditorScreen extends Screen implements SurveyPlan.Listener {
    private enum Step {
        AREAS,
        DOORS,
        PATHS,
        STALLS,
        REVIEW
    }

    private final PanelButtons controls = new PanelButtons(this::addWidget);
    private final Map<String, Integer> offsets = new HashMap<>();
    private final SurveyPlan plan = new SurveyPlan(this);
    private final Screen book;
    private CompoundTag data;
    private BuildingType type;
    private List<BoundingBox> areas;
    private List<Building.Entrance> doors;
    private int area = -1, door = -1;
    private Step step = Step.AREAS;
    private boolean adjusting, chooseOnOpen, checkOnOpen, reveal;
    private PanelUi frame;
    private float scale;
    private int w, h;

    public SurveyEditorScreen(CompoundTag data, Screen parent) {
        super(t("title"));
        book = parent instanceof VillageOverviewScreen ? parent : null;
        update(data);
    }

    static Component t(String key, Object... args) {
        return Text.t("village.survey." + key, args);
    }

    static String s(String key, Object... args) {
        return t(key, args).getString();
    }

    private boolean pending() {
        return data.contains("corner");
    }

    private boolean armed() {
        return !data.getString("mode").equals("view");
    }

    private boolean conflict() {
        String error = data.getString("feedback");
        return error.equals("townsfolk.survey.gone") || error.equals("village.survey.changed");
    }

    boolean existing() {
        return data.contains("edit");
    }

    boolean failed() {
        return !data.getString("feedback").isEmpty();
    }

    private boolean checked() {
        return data.contains("feedback") && !failed();
    }

    private boolean editable() {
        return type != null && !pending() && !conflict();
    }

    private String name() {
        String name = data.getString("name");
        return !name.isBlank() ? name : type != null ? type.displayName.getString() : s("new");
    }

    private String label(boolean entry, int i) {
        return data.getList(entry ? "doorNames" : "areaNames", Tag.TAG_STRING).getString(i);
    }

    private String title(boolean entry, int i) {
        String name = label(entry, i);
        return name.isBlank() ? s(entry ? "door_num" : "area_num", i + 1) : name;
    }

    private String inside(int i) {
        Direction direction = doors.get(i).facing().getOpposite();
        return switch (direction) {
                    case NORTH -> "↑ ";
                    case SOUTH -> "↓ ";
                    case WEST -> "← ";
                    default -> "→ ";
                }
                + s("dir." + direction.getName());
    }

    private static String size(BoundingBox b) {
        return b.getXSpan() + " × " + b.getZSpan() + " · Y " + b.minY() + "–" + b.maxY();
    }

    public void update(CompoundTag next) {
        boolean reset =
                data == null
                        || !Objects.equals(data.get("edit"), next.get("edit"))
                        || !Objects.equals(data.get("village"), next.get("village"))
                        || next.getBoolean("open");
        data = next;
        type = BuildingType.byKey(data.getString("type"));
        areas = BuildingZones.loadAreas(data.getList("areas", Tag.TAG_INT_ARRAY));
        doors = BuildingZones.loadEntrances(data.getList("entrances", Tag.TAG_COMPOUND));
        if (reset) {
            offsets.clear();
            adjusting = false;
            chooseOnOpen = type == null && !pending();
            SurveyOverlay.floor = null;
            step =
                    "entrance".equals(data.getString("target"))
                                    || "entrances".equals(data.getString("mode"))
                            ? Step.DOORS
                            : Step.AREAS;
            area = step == Step.AREAS ? data.getInt("index") : 0;
            door = step == Step.DOORS ? data.getInt("index") : 0;
            reveal = true;
        }
        if (!allowsMarks() && step == Step.STALLS) step = Step.AREAS;
        if (reset && allowsMarks() && data.getString("mode").equals("stall")) step = Step.STALLS;
        area = areas.isEmpty() ? -1 : Math.clamp(area, 0, areas.size() - 1);
        door = doors.isEmpty() ? -1 : Math.clamp(door, 0, doors.size() - 1);
        if (area < 0 || pending()) adjusting = false;
        plan.update(data, reset);
        // Inspect once per opening or geometry change, never on every render or while choosing A/B.
        checkOnOpen = editable() && !areas.isEmpty() && !data.contains("feedback");
    }

    void send(String action, int value) {
        PacketDistributor.sendToServer(
                new SurveyEdit(action, data.getUUID("village"), data.getLong("edit"), value));
    }

    private void world() {
        minecraft.setScreen(null);
        if (!data.getBoolean("hasTool") && minecraft.player != null)
            minecraft.player.displayClientMessage(t("hold_tool"), true);
    }

    void arm(String mode, int index) {
        SurveyOverlay.floor = null;
        send(mode, index);
        world();
    }

    private void rename(String action, int index, String name) {
        minecraft.setScreen(
                new BookNameScreen(
                        this,
                        name,
                        newName ->
                                PacketDistributor.sendToServer(
                                        new SurveyEdit(
                                                action,
                                                data.getUUID("village"),
                                                data.getLong("edit"),
                                                index,
                                                newName))));
    }

    void confirm(boolean delete) {
        minecraft.setScreen(
                new ConfirmScreen(
                        ok -> {
                            minecraft.setScreen(this);
                            if (ok) send(delete ? "delete" : "discard", 0);
                        },
                        delete ? Text.t("village.upgrade.ui.remove_zone") : t("discard"),
                        delete
                                ? Text.t("village.upgrade.ui.remove_zone_confirm", name())
                                : t("discard_confirm")));
    }

    @Override
    public void onClose() {
        minecraft.setScreen(book);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int x, int y, float delta) {}

    @Override
    protected void renderBlurredBackground(float delta) {}

    @Override
    protected void init() {
        scale = (float) Math.min(1, Math.min(width / 710d, height / 366d));
        w = (int) (width / scale);
        h = (int) (height / scale);
        controls.reset();
        frame = null;
    }

    @Override
    public void tick() {
        if (chooseOnOpen) {
            chooseOnOpen = false;
            chooseType();
        } else if (checkOnOpen) {
            checkOnOpen = false;
            send("check", 0);
        }
    }

    private void show(Step next) {
        if (step != next) {
            step = next;
            adjusting = false;
            reveal = true;
        }
        if (step == Step.REVIEW && !pending() && !conflict()) {
            checkOnOpen = false;
            send("check", 0);
        }
    }

    @Override
    public void selectArea(int index) {
        if (area != index) adjusting = false;
        area = index;
        show(Step.AREAS);
        reveal = true;
    }

    @Override
    public void selectDoor(int index) {
        door = index;
        show(Step.DOORS);
        reveal = true;
    }

    @Override
    public void adjust(int index, int minDx, int minDz, int maxDx, int maxDz) {
        if (!adjusting || !editable() || index != area) return;
        PacketDistributor.sendToServer(
                SurveyEdit.adjust(
                        data.getUUID("village"),
                        data.getLong("edit"),
                        index,
                        minDx,
                        minDz,
                        maxDx,
                        maxDz));
    }

    void focus(boolean entry, int i) {
        if (entry) selectDoor(i);
        else selectArea(i);
        Integer level = SurveyOverlay.floor;
        if (level != null
                && (entry
                        ? level != doors.get(i).pos().getY()
                        : level < areas.get(i).minY() || level > areas.get(i).maxY()))
            SurveyOverlay.floor = null;
        plan.center(entry ? doors.get(i).pos() : areas.get(i).getCenter());
    }

    private void chooseType() {
        var list = new ArrayList<SurveyPickerScreen.Option>();
        for (BuildingType candidate : BuildingType.values()) {
            if (candidate == BuildingType.TOWN_HALL) continue;
            list.add(
                    new SurveyPickerScreen.Option(
                            candidate,
                            candidate.displayName.getString(),
                            s(candidate.enclosed ? "required" : "optional"),
                            candidate == type,
                            () -> {
                                if (areas.isEmpty()) arm("type", candidate.ordinal());
                                else send("type", candidate.ordinal());
                            }));
        }
        if (!existing() && areas.isEmpty())
            list.addFirst(
                    new SurveyPickerScreen.Option(
                            BuildingType.HOUSE_MEDIUM,
                            s("auto_room"),
                            s("pick_room"),
                            false,
                            () -> arm("auto_room", 0)));
        picker("select_type", list);
    }

    void buildings() {
        var list = new ArrayList<SurveyPickerScreen.Option>();
        for (var item : data.getList("buildings", Tag.TAG_COMPOUND)) {
            CompoundTag b = (CompoundTag) item;
            BuildingType kind = BuildingType.byKey(b.getString("type"));
            if (kind == null) continue;
            long id = b.getLong("id");
            String title = b.getString("name");
            var boxes = BuildingZones.loadAreas(b.getList("areas", Tag.TAG_INT_ARRAY));
            String location =
                    boxes.isEmpty() ? "" : " · " + boxes.getFirst().getCenter().toShortString();
            String description =
                    (b.getBoolean("draft") ? s("draft") + " · " : "")
                            + kind.displayName.getString()
                            + location;
            list.add(
                    new SurveyPickerScreen.Option(
                            kind,
                            title.isBlank() ? kind.displayName.getString() : title,
                            description,
                            existing() && data.getLong("edit") == id,
                            () ->
                                    PacketDistributor.sendToServer(
                                            new SurveyEdit(
                                                    "edit", data.getUUID("village"), id, 0))));
        }
        list.sort(Comparator.comparing(SurveyPickerScreen.Option::name));
        if (!existing() && areas.isEmpty())
            list.addFirst(
                    new SurveyPickerScreen.Option(
                            BuildingType.HOUSE_MEDIUM,
                            s("auto_room"),
                            s("pick_room"),
                            false,
                            () -> arm("auto_room", 0)));
        list.addFirst(
                new SurveyPickerScreen.Option(
                        null,
                        s(data.getBoolean("newDraft") ? "continue_new" : "new"),
                        s("unsaved"),
                        !existing(),
                        () -> send("new", 0)));
        picker("buildings", list);
    }

    private void picker(String title, List<SurveyPickerScreen.Option> options) {
        minecraft.setScreen(new SurveyPickerScreen(this, title, options));
    }

    private String floorLabel(int y) {
        int[] heights = data.getIntArray("floors");
        for (int i = 0; i < heights.length; i++) if (heights[i] == y) return s("storeyY", i + 1, y);
        return "Y " + y;
    }

    private void floors() {
        var options = new ArrayList<SurveyPickerScreen.Option>();
        Integer floor = SurveyOverlay.floor;
        options.add(
                new SurveyPickerScreen.Option(
                        null,
                        s("all_levels"),
                        s("hud.stats", areas.size(), doors.size()),
                        floor == null,
                        () -> SurveyOverlay.floor = null));
        var levels = new TreeSet<Integer>();
        for (var a : areas) for (int y = a.minY(); y <= a.maxY(); y++) levels.add(y);
        for (var d : doors) levels.add(d.pos().getY());
        for (int y : levels) {
            long parts = areas.stream().filter(b -> b.minY() <= y && b.maxY() >= y).count();
            long entries = doors.stream().filter(d -> d.pos().getY() == y).count();
            options.add(
                    new SurveyPickerScreen.Option(
                            null,
                            floorLabel(y),
                            s("hud.stats", parts, entries),
                            floor != null && floor == y,
                            () -> SurveyOverlay.floor = y));
        }
        picker("floor", options);
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float delta) {
        g.fill(0, 0, width, height, 0xe708181e);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        controls.begin();
        PanelUi u =
                frame =
                        new PanelUi(
                                g,
                                font,
                                (int) (x / scale),
                                (int) (y / scale),
                                offsets,
                                scale,
                                controls::control);
        int left = Math.clamp(w / 5, 153, 220);
        int right = Math.clamp(w / 4, 171, 250);
        header(u);
        sidebar(u, new Box(6, 43, left, h - 84));
        map(u, new Box(12 + left, 43, w - left - right - 24, h - 84));
        inspector(u, new Box(w - right - 6, 43, right, h - 84));
        footer(u);
        controls.finish();
        g.pose().popPose();
        if (!u.tooltip.isBlank())
            g.renderTooltip(
                    font, font.split(Component.literal(u.tooltip), Math.min(260, width / 2)), x, y);
    }

    boolean allowsMarks() {
        return type == BuildingType.TOWN_SQUARE || type == BuildingType.GRAVEYARD;
    }

    String markTitle() {
        return type == BuildingType.GRAVEYARD ? "parish_count" : "stall_count";
    }

    private void header(PanelUi u) {
        u.panel(new Box(6, 6, w - 12, 32));
        u.item("townsfolk:survey_tool", 12, 11, 21);
        boolean square = allowsMarks();
        int stride = 81;
        int tabWidth = stride * (square ? 5 : 4);
        int x = Math.min(w / 2 - tabWidth / 2, w - 171 - tabWidth);
        u.text(data.getString("villageName"), 38, 12, x - 44, INK);
        u.text(s("title"), 38, 23, x - 44, MUTED);
        for (Step tab : Step.values()) {
            if (tab == Step.STALLS && !square) continue;
            String text =
                    switch (tab) {
                        case AREAS -> "1  " + s("areas");
                        case DOORS -> "2  " + s("entrance_list");
                        case PATHS -> "3  " + s("paths");
                        case STALLS ->
                                "4  " + s(type == BuildingType.GRAVEYARD ? "parish_tab" : "stalls");
                        case REVIEW -> (square ? "5  " : "4  ") + s("review");
                    };
            u.button(new Box(x, 11, stride - 3, 22), text, tab == step, () -> show(tab));
            x += stride;
        }
        u.button(new Box(w - 166, 11, 64, 22), s("buildings"), false, this::buildings);
        u.button(new Box(w - 98, 11, 60, 22), s("world"), true, this::world);
        Box more = new Box(w - 34, 11, 22, 22);
        u.button(more, "?", false, () -> minecraft.setScreen(new SurveyGuideScreen(this)));
        u.tip(more, s("help"));
    }

    private void editLabel(PanelUi u, int x, int y, Runnable action) {
        Box b = new Box(x, y, 18, 17);
        u.fill(b, u.hover(b) ? SELECT : DARK);
        controls.control(b, tr("village.book.rename"), pending() || conflict() ? null : action);
        u.item("minecraft:feather", x + 3, y + 2, 12);
        u.tip(b, tr("village.book.rename"));
    }

    private void sidebar(PanelUi u, Box panel) {
        u.panel(panel);
        Box b = panel.inset(7);
        u.text(s(existing() ? "editing" : "creating"), b.x(), b.y(), b.w() - 24, MUTED);
        u.text(name(), b.x(), b.y() + 12, b.w() - 24, INK);
        editLabel(u, b.right() - 18, b.y() + 2, () -> rename("rename", 0, data.getString("name")));
        Box typeButton = new Box(b.x(), b.y() + 26, b.w(), 23);
        boolean locked = type == BuildingType.TOWN_HALL || pending() || conflict();
        String typeName = type == null ? s("select_type") : type.displayName.getString();
        u.fill(typeButton, LINE);
        u.fill(typeButton.inset(1), !locked && u.hover(typeButton) ? HOVER : DARK);
        u.emblem(type, b.x() + 3, typeButton.y() + 3, 16);
        u.text(typeName, b.x() + 24, typeButton.y() + 8, b.w() - 39, INK);
        if (!locked) u.text("∨", b.right() - 12, typeButton.y() + 7, 11, CYAN);
        controls.control(typeButton, typeName, locked ? null : this::chooseType);

        Box rows = new Box(b.x(), b.y() + 55, b.w(), b.h() - 80);
        int areaHeight = 42 + areas.size() * 27;
        int content = areaHeight + 42 + doors.size() * 27;
        if (reveal) {
            int top =
                    step == Step.DOORS
                            ? areaHeight + 16 + Math.max(0, door) * 27
                            : 16 + Math.max(0, area) * 27;
            int scroll = offsets.getOrDefault("parts", 0);
            if (top < scroll + 16 || top + 26 > scroll + rows.h())
                offsets.put("parts", Math.max(0, top - 16));
            reveal = false;
        }
        int y = rows.y() - u.scroll("parts", rows, content);
        u.clip(rows);
        int width = rows.w() - 4;
        for (boolean entry : new boolean[] {false, true}) {
            int count = entry ? doors.size() : areas.size();
            int max = entry ? BuildingZones.MAX_ENTRANCES : BuildingZones.MAX_AREAS;
            boolean selected = step == (entry ? Step.DOORS : Step.AREAS);
            u.text(
                    s(entry ? "entrance_list" : "areas") + "   " + count + " / " + max,
                    b.x(),
                    y + 3,
                    width,
                    selected ? CYAN : INK);
            y += 16;
            for (int i = 0; i < count; i++) {
                int index = i;
                Box row = new Box(b.x(), y, width, 25);
                if (row.intersect(rows).h() > 0) {
                    boolean active = selected && (entry ? door : area) == i;
                    u.fill(row, active ? LIGHT : u.hover(row) ? HOVER : DARK);
                    Box badge = new Box(b.x() + 3, y + 4, 17, 17);
                    u.fill(badge, active ? SELECT : LINE);
                    u.center("" + (i + 1), badge, INK);
                    u.text(title(entry, i), b.x() + 25, y + 3, width - 28, active ? DARK : INK);
                    String sub =
                            entry
                                    ? inside(i) + " · Y " + doors.get(i).pos().getY()
                                    : size(areas.get(i));
                    u.text(sub, b.x() + 25, y + 14, width - 28, active ? SELECT : MUTED);
                    controls.control(
                            row.intersect(rows), title(entry, i), () -> focus(entry, index));
                }
                y += 27;
            }
            boolean enabled = editable() && count < max && (!entry || !areas.isEmpty());
            Box add = new Box(b.x(), y, width, 19);
            u.button(
                    add,
                    "+ " + s(entry ? "add_door" : "add_area"),
                    false,
                    enabled ? () -> arm(entry ? "entrances" : "corners", 0) : null);
            if (!enabled)
                u.tip(
                        add,
                        pending()
                                ? s("finish_corner")
                                : count >= max
                                        ? tr("townsfolk.survey.limit")
                                        : type == null
                                                ? s("select_type")
                                                : tr("townsfolk.survey.selection"));
            y += 26;
        }
        u.unclip();
        if (existing())
            u.button(
                    new Box(b.x(), b.bottom() - 20, b.w(), 20),
                    s(data.getBoolean("newDraft") ? "continue_new" : "new"),
                    false,
                    () -> send("new", 0));
        else
            u.button(
                    new Box(b.x(), b.bottom() - 20, b.w(), 20),
                    s("open_existing"),
                    false,
                    this::buildings);
    }

    private void history(PanelUi u, Box button, boolean redo) {
        String action = redo ? "redo" : "undo";
        boolean active = data.getBoolean(action) && !conflict();
        controls.control(button, s(action), active ? () -> send(action, 0) : null);
        u.tip(button, s(action));
        u.fill(button, active && u.hover(button) ? CYAN : LINE);
        u.fill(button.inset(1), active ? SELECT : DARK);
        int x = button.x() + 10,
                y = button.y() + 7,
                color = active ? INK : LINE,
                sign = redo ? -1 : 1;
        u.g.fill(x - 4, y, x + 5, y + 2, color);
        u.g.fill(x + 4 * sign, y + 1, x + 4 * sign + 2, y + 7, color);
        for (int i = 0; i < 4; i++) {
            int a = x - (5 - i) * sign;
            u.g.fill(a, y - i, a + 2, y - i + 2, color);
            u.g.fill(a, y + i, a + 2, y + i + 2, color);
        }
    }

    private void map(PanelUi u, Box panel) {
        u.panel(panel);
        int x = panel.x() + 5, y = panel.y() + 4;
        history(u, new Box(x, y, 21, 18), false);
        history(u, new Box(x + 24, y, 21, 18), true);
        u.button(new Box(x + 50, y, 20, 18), "−", false, () -> plan.zoom(0.8));
        u.button(new Box(x + 72, y, 20, 18), "+", false, () -> plan.zoom(1.25));
        u.button(new Box(x + 94, y, 52, 18), s("fit"), false, plan::fit);
        Integer level = SurveyOverlay.floor;
        u.button(
                new Box(panel.right() - 98, y, 93, 18),
                level == null ? s("all_levels") : floorLabel(level),
                level != null,
                this::floors);
        int[] heights = data.getIntArray("floors");
        if (heights.length > 1 && panel.w() >= 300) {
            var lower =
                    java.util.Arrays.stream(heights).filter(a -> level == null || a < level).max();
            var higher =
                    java.util.Arrays.stream(heights).filter(a -> level == null || a > level).min();
            u.button(
                    new Box(panel.right() - 142, y, 19, 18),
                    "▼",
                    false,
                    lower.isPresent() ? () -> SurveyOverlay.floor = lower.getAsInt() : null);
            u.button(
                    new Box(panel.right() - 120, y, 19, 18),
                    "▲",
                    false,
                    higher.isPresent() ? () -> SurveyOverlay.floor = higher.getAsInt() : null);
        }
        plan.render(
                u.g,
                font,
                panel.x() + 2,
                y + 22,
                panel.w() - 4,
                panel.h() - 68,
                u.mx,
                u.my,
                step == Step.AREAS ? area : -1,
                step == Step.DOORS ? door : -1,
                adjusting,
                level);
        y = panel.bottom() - 38;
        int col = (panel.w() - 8) / 4;
        u.button(new Box(x, y, col - 2, 16), s("grid"), plan.grid, () -> plan.grid = !plan.grid);
        u.button(
                new Box(x + col, y, col - 2, 16),
                s("nearby"),
                plan.nearby,
                () -> plan.nearby = !plan.nearby);
        u.button(
                new Box(x + 2 * col, y, col - 2, 16),
                s("labels"),
                plan.names,
                () -> plan.names = !plan.names);
        u.button(
                new Box(x + 3 * col, y, col - 2, 16),
                s("objects"),
                plan.objects,
                () -> plan.objects = !plan.objects);
        String hint =
                adjusting
                        ? s("drag_hint")
                        : step == Step.REVIEW && checked()
                                ? s("object_hint")
                                : pending() ? s("point_hint") : s("map_hint");
        u.center(
                hint,
                new Box(x, panel.bottom() - 19, panel.w() - 10, 17),
                adjusting ? GOLD : MUTED);
    }

    private void inspector(PanelUi u, Box panel) {
        u.panel(panel);
        Box b = panel.inset(8);
        int x = b.x(), y = b.y(), width = b.w();
        if (conflict()) {
            u.text(s("draft"), x, y, width, GOLD);
            SurveyInspector.instructions(
                    u,
                    b,
                    y + 20,
                    data.getString("feedback").equals("village.survey.changed")
                            ? "changed"
                            : "missing");
            u.button(new Box(x, y + 98, width, 21), s("discard"), true, () -> confirm(false));
            return;
        }
        if (pending()) {
            u.text(s("pending"), x, y, width, GOLD);
            u.text(BlockPos.of(data.getLong("corner")).toShortString(), x, y + 15, width, INK);
            u.button(new Box(x, y + 36, width, 22), s("back_to_world"), true, this::world);
            u.button(
                    new Box(x, y + 63, width, 20),
                    s("cancel_corner"),
                    false,
                    () -> send("cancel", 0));
            return;
        }
        var details = new SurveyInspector(this, plan, data, type, areas, doors, offsets);
        if (step == Step.STALLS) {
            details.stalls(u, b);
            return;
        }
        if (step == Step.PATHS) {
            details.paths(u, b);
            return;
        }
        if (step == Step.REVIEW) {
            details.review(u, b);
            y += 94;
        } else if (step == Step.AREAS && area >= 0) {
            BoundingBox a = areas.get(area);
            u.text(title(false, area), x, y + 4, width - 21, INK);
            editLabel(u, b.right() - 18, y, () -> rename("area_name", area, label(false, area)));
            u.text(
                    s("footprint", a.getXSpan(), a.getZSpan(), a.getXSpan() * a.getZSpan()),
                    x,
                    y + 21,
                    width,
                    CYAN);
            u.button(new Box(x, y + 37, width, 21), s("replace"), true, () -> arm("replace", area));
            u.text(s("height", a.getYSpan()), x, y + 67, width, MUTED);
            int half = (width - 4) / 2;
            u.button(
                    new Box(x, y + 81, half, 21),
                    s("bottom", a.minY()),
                    false,
                    () -> arm("bottom", area));
            u.button(
                    new Box(x + half + 4, y + 81, half, 21),
                    s("top", a.maxY()),
                    false,
                    () -> arm("top", area));
            u.button(
                    new Box(x, y + 108, width - 26, 21),
                    s(adjusting ? "finish_plan" : "edit_plan"),
                    adjusting,
                    () -> {
                        adjusting = !adjusting;
                        plan.cancelDrag();
                        if (adjusting) focus(false, area);
                    });
            removePart(u, b.right() - 22, y + 108, false);
            y += 142;
        } else if (step == Step.DOORS && door >= 0) {
            u.text(title(true, door), x, y + 4, width - 21, INK);
            editLabel(u, b.right() - 18, y, () -> rename("door_name", door, label(true, door)));
            u.text(doors.get(door).pos().toShortString(), x, y + 22, width, MUTED);
            u.text(s("inward", inside(door)), x, y + 41, width, GREEN);
            u.button(
                    new Box(x, y + 57, width, 21),
                    s("reverse"),
                    false,
                    () -> send("reverse", door));
            u.button(new Box(x, y + 84, width - 26, 21), s("move"), true, () -> arm("move", door));
            removePart(u, b.right() - 22, y + 84, true);
            y += 119;
        } else {
            boolean entry = step == Step.DOORS;
            u.text(s(entry ? "entrance_list" : "areas"), x, y, width, INK);
            SurveyInspector.instructions(u, b, y + 20, entry ? "guide_entrance" : "guide_corners");
            u.button(
                    new Box(x, y + 108, width, 21),
                    s(type == null ? "select_type" : entry ? "add_door" : "add_area"),
                    true,
                    type == null
                            ? this::chooseType
                            : entry && areas.isEmpty()
                                    ? null
                                    : () -> arm(entry ? "entrances" : "corners", 0));
            y += 142;
        }
        u.fill(new Box(x, y - 3, width, 1), LINE);
        if (allowsMarks()) {
            u.button(
                    new Box(x, y + 5, width, 20),
                    s(type == BuildingType.GRAVEYARD ? "parish_tab" : "stall_setup"),
                    false,
                    () -> show(Step.STALLS));
            SurveyInspector.instructions(
                    u, b, y + 33, type == BuildingType.GRAVEYARD ? "parish_note" : "stall_info");
            return;
        }
        details.contents(u, b, y);
    }

    private void removePart(PanelUi u, int x, int y, boolean entry) {
        Box remove = new Box(x, y, 22, 21);
        u.fill(remove, u.hover(remove) ? SELECT : DARK);
        controls.control(
                remove,
                s(entry ? "drop_door" : "drop_area"),
                () -> send(entry ? "remove_entrance" : "remove_area", entry ? door : area));
        u.center("×", remove, RED);
        u.tip(remove, s(entry ? "drop_door" : "drop_area"));
    }

    private void footer(PanelUi u) {
        Box panel = new Box(6, h - 36, w - 12, 30);
        u.panel(panel);
        String status =
                failed()
                        ? tr(data.getString("feedback"))
                        : pending()
                                ? s("finish_corner")
                                : type == null
                                        ? s("select_type")
                                        : areas.isEmpty()
                                                ? tr("townsfolk.survey.selection")
                                                : checked() ? s("checked") : s("after_check");
        String detail =
                data.getBoolean("dirty") ? s("unsaved") : existing() ? s("no_changes") : s("new");
        if (data.contains("problem")) detail = BlockPos.of(data.getLong("problem")).toShortString();
        int right = panel.right() - 5, y = panel.y() + 5;
        int button = right - 89;
        if (step == Step.REVIEW) {
            boolean ready = checked() && !pending();
            u.button(
                    new Box(button, y, 89, 20),
                    s(type == BuildingType.APARTMENT_BLOCK && !existing() ? "combine" : "save"),
                    ready,
                    ready ? () -> send("save", 0) : null);
        } else
            u.button(
                    new Box(button, y, 89, 20),
                    s("check"),
                    !pending(),
                    pending() ? null : () -> show(Step.REVIEW));
        button -= 108;
        u.button(
                new Box(button, y, 104, 20),
                s("discard"),
                false,
                data.getBoolean("dirty") ? () -> confirm(false) : null);
        if (book != null) {
            button -= 78;
            u.button(new Box(button, y, 74, 20), s("book"), false, this::onClose);
        }
        if (armed() && !pending() && !conflict()) {
            button -= 98;
            u.button(new Box(button, y, 94, 20), s("cancel_pick"), false, () -> send("cancel", 0));
            if (!failed()) detail = s("awaiting_block");
        }
        int color = failed() ? RED : pending() || !checked() ? GOLD : GREEN;
        u.fill(new Box(12, y, 3, 20), color);
        u.text(status, 21, y, button - 28, color);
        u.text(detail, 21, y + 12, button - 28, MUTED);
        if (data.contains("problem"))
            u.hit(
                    new Box(10, y, button - 12, 20),
                    () -> {
                        SurveyOverlay.floor = null;
                        plan.center(BlockPos.of(data.getLong("problem")));
                    });
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        x /= scale;
        y /= scale;
        return super.mouseClicked(x, y, button)
                || button == 0 && frame != null && frame.click(x, y)
                || plan.press(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return plan.drag(x / scale, y / scale, button)
                || super.mouseDragged(x / scale, y / scale, button, dx / scale, dy / scale);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        boolean handled = plan.release(x / scale, y / scale, button);
        return super.mouseReleased(x / scale, y / scale, button) || handled;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        x /= scale;
        y /= scale;
        return frame != null && frame.wheel(x, y, vertical)
                || plan.scroll(x, y, vertical)
                || super.mouseScrolled(x, y, horizontal, vertical);
    }
}
