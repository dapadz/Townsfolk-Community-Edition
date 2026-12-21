package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.client.screen.AgendaHoursScreen;
import com.eli.townsfolk.client.screen.PanelButtons;
import com.eli.townsfolk.client.screen.PenScreen;
import com.eli.townsfolk.client.screen.VillageChoiceScreen;
import com.eli.townsfolk.client.screen.VillageDebugScreen;
import com.eli.townsfolk.client.screen.WikiScreen;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.network.book.BookPage;
import com.eli.townsfolk.network.book.BookPatch;
import com.eli.townsfolk.network.book.BookRefresh;
import com.eli.townsfolk.network.book.VillageActionPayload;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * One book, one server-authoritative settlement. The original tab IDs are also used by previews.
 */
public final class VillageOverviewScreen extends Screen {
    private static final UUID NONE = new UUID(0, 0);
    private static final String[] TABS = {
        "overview",
        "map",
        "residents",
        "buildings",
        "stocks",
        "economy",
        "events",
        "agenda",
        "vacancies",
        "policies",
        "safety"
    };
    private static final int[] ORDER = {0, 1, 2, 3, 8, 4, 5, BookSafety.TAB, 7, 6};
    private static final String[] ICONS = {
        "bell",
        "filled_map",
        "player_head",
        "oak_door",
        "chest",
        "emerald",
        "paper",
        "clock",
        "iron_pickaxe",
        "writable_book",
        "shield"
    };
    private final BookEconomy economy = new BookEconomy();
    private final BookCalendar calendar = new BookCalendar();
    private final BookBuildings buildings = new BookBuildings();
    private final BookOverview overview = new BookOverview();
    private final BookSafety safety = new BookSafety();
    final BookPatrol patrol = new BookPatrol();
    final BookResidents residents = new BookResidents();
    private final BookMap map = new BookMap();
    private final Map<String, Integer> offsets = new HashMap<>();
    private final Map<Integer, String> queries = new HashMap<>();
    private final Deque<Location> trail = new ArrayDeque<>();
    final PanelButtons controls = new PanelButtons(this::addWidget);

    private record Selection(String resident, Long building) {}

    private final Map<Integer, Selection> selections = new HashMap<>();

    private record Location(
            int tab,
            String resident,
            Long building,
            BookMap.View camera,
            int scroll,
            int list,
            boolean family,
            boolean wallet) {}

    JsonObject root, data;
    // The local view adds couple/route information. Never use those client edits as a delta
    // baseline.
    private JsonObject baseline;
    private final BookPolling polling = new BookPolling();
    private long revision;
    public UUID village;
    boolean governs, canEditZones;
    private final BookPolicies policies = new BookPolicies();
    private Component zoneRestriction;
    String selectedResident = "";
    Long selectedBuilding;
    int tab, ticks, noRouteUntil;
    private int top, logicalW, logicalH;
    float scale = 1;
    private boolean searchVisible, confirmRebuild;
    private EditBox search;
    private BookUi frame;

    public VillageOverviewScreen(String report) {
        this(report, 0);
    }

    public VillageOverviewScreen(String report, int initialTab) {
        super(t("title"));
        tab = Math.clamp(initialTab, 0, TABS.length - 1);
        update(report);
    }

    static Component t(String key, Object... args) {
        return Text.t("village.upgrade.ui." + key, args);
    }

    private static String tabLabel(int i) {
        return i == 7 ? word("calendar") : t(TABS[i]).getString();
    }

    public void update(String next) {
        update(JsonParser.parseString(next).getAsJsonObject());
    }

    public void update(JsonObject parsed) {
        if (parsed.has("patrolReply")) {
            patrol.receive(parsed);
            return;
        }
        if (parsed.has("gravePreview")) {
            buildings.cemetery.receive(parsed);
            return;
        }
        if (parsed.has("treeVillage")) {
            if (village != null && village.toString().equals(str(parsed, "treeVillage")))
                residents.tree.receive(parsed);
            return;
        }
        long response = parsed.has("bookUpdate") ? parsed.get("bookUpdate").getAsLong() : 0;
        if (response != 0) {
            if (!village.toString().equals(str(parsed, "village"))
                    || !polling.accepts(page(), response)) return;
            long base = parsed.get("base").getAsLong();
            if (base != 0 && base != revision) return;
            var patch = parsed.getAsJsonObject("patch");
            parsed = BookPatch.apply(baseline, patch);
            if (base == 0 && patch.has("overview")) {
                var info = parsed.getAsJsonObject("overview");
                if (!patch.getAsJsonObject("overview").has("captain")) info.remove("captain");
                if (yes(info, "canEditZones")) info.remove("zoneRestriction");
            }
        }
        var header = parsed.getAsJsonArray("header");
        UUID id = UUID.fromString(header.get(11).getAsString());
        if (village != null && !village.equals(id)) return;
        revision = response;
        polling.received();
        baseline = parsed;
        root = BookPatch.copy(parsed);
        village = id;
        governs = header.get(12).getAsBoolean();
        data =
                root.has("overview")
                        ? BookPatch.copy(root.getAsJsonObject("overview"))
                        : new JsonObject();
        root.add("overview", data);
        if (data.has("residents")) {
            JsonArray view = new JsonArray();
            for (var row : data.getAsJsonArray("residents"))
                view.add(BookPatch.copy(row.getAsJsonObject()));
            data.add("residents", view);
        }
        Map<String, JsonObject> people = new HashMap<>();
        for (var person : rows("residents")) people.put(str(person, "id"), person);
        for (var couple : rows("couples")) {
            String a = str(couple, "a"), b = str(couple, "b");
            for (String member : List.of(a, b)) {
                var person = people.get(member);
                if (person == null) continue;
                person.addProperty(
                        yes(couple, "married") ? "spouse" : "partner", member.equals(a) ? b : a);
                if (couple.has("familyStatus"))
                    person.add("familyStatus", couple.get("familyStatus"));
                if (couple.has("request")) person.add("housingRequest", couple.get("request"));
            }
        }
        canEditZones = data.has("canEditZones") ? yes(data, "canEditZones") : governs;
        zoneRestriction =
                canEditZones
                        ? null
                        : data.has("zoneRestriction")
                                ? Text.fromJson(data.get("zoneRestriction"))
                                : t("zone_edit_rights");
        if (selectedBuilding != null
                && rows("buildings").stream()
                        .noneMatch(row -> row.get("id").getAsLong() == selectedBuilding))
            selectedBuilding = null;
        if (!selectedResident.isEmpty()
                && rows("residents").stream()
                        .noneMatch(row -> str(row, "id").equals(selectedResident)))
            selectedResident = "";
    }

    List<JsonObject> rows(String key) {
        return array(data, key).asList().stream().map(JsonElement::getAsJsonObject).toList();
    }

    JsonObject selected() {
        if (tab != 3 && !selectedResident.isEmpty())
            return rows("residents").stream()
                    .filter(p -> str(p, "id").equals(selectedResident))
                    .findFirst()
                    .orElse(null);
        if (tab != 2 && selectedBuilding != null)
            return rows("buildings").stream()
                    .filter(b -> b.get("id").getAsLong() == selectedBuilding)
                    .findFirst()
                    .orElse(null);
        return null;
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
        scale = (float) Math.min(1, Math.min(width / 720d, height / 355d));
        logicalW = (int) (width / scale);
        logicalH = (int) (height / scale);
        controls.reset();
        frame = null;
        search = addWidget(new EditBox(font, 0, 0, 100, 18, t("search")));
        search.setMaxLength(100);
        search.setValue(query());
        search.setResponder(
                s -> {
                    queries.put(tab, s);
                    offsets.remove("roster" + tab);
                });
        search.visible = false;
        // Returning from housing, building settings, or a child screen refreshes the active
        // selection.
        if (ticks > 0) polling.invalidate();
        map.init(this);
        TerrainCache.session();
    }

    String query() {
        return queries.getOrDefault(tab, "");
    }

    void clearSearch() {
        if (search != null) search.setValue("");
        queries.remove(tab);
    }

    void searchAt(Box box) {
        searchVisible = true;
        search.setPosition(box.x(), box.y());
        search.setWidth(box.w());
        search.setHeight(box.h());
        search.setHint(tab == 4 ? t("search_items") : Component.literal(word("search")));
    }

    void openTab(int next) {
        remember();
        switchTab(next);
        if (next == 8) {
            buildings.clearHiring();
            clearSearch();
        }
    }

    private void switchTab(int next) {
        if (next < 0 || next >= TABS.length) return;
        if (tab != next) {
            residents.tree.close();
            map.switchView(next);
            if (tab >= 1 && tab <= 3)
                selections.put(tab, new Selection(selectedResident, selectedBuilding));
            var selection = selections.get(next);
            selectedResident = selection == null ? "" : selection.resident;
            selectedBuilding = selection == null ? null : selection.building;
            map.wide = false;
        }
        tab = next;
        confirmRebuild = false;
        if (search != null) {
            setFocused(null);
            if (!search.getValue().equals(query())) {
                String target = query();
                int saved = offsets.getOrDefault("roster" + tab, 0);
                search.setValue(target);
                offsets.put("roster" + tab, saved);
            }
            search.visible = false;
        }
    }

    private void remember() {
        if (trail.size() >= 24) trail.removeLast();
        trail.push(
                new Location(
                        tab,
                        selectedResident,
                        selectedBuilding,
                        map.view(),
                        offsets.getOrDefault("profile", 0),
                        offsets.getOrDefault("roster" + tab, 0),
                        residents.byFamily,
                        residents.wallet));
    }

    private void back() {
        if (tab == 2 && residents.tree.back(this)) return;
        if (trail.isEmpty()) {
            onClose();
            return;
        }
        Location last = trail.pop();
        switchTab(last.tab);
        selectedResident = last.resident;
        selectedBuilding = last.building;
        map.restore(last.camera);
        residents.byFamily = last.family;
        residents.wallet = last.wallet;
        offsets.put("profile", last.scroll);
        offsets.put("roster" + tab, last.list);
    }

    /** Preserve the chosen guard across the roster, route editor and world overlay. */
    void openSafety(int section, String guardId) {
        if (tab != BookSafety.TAB) openTab(BookSafety.TAB);
        if (section == BookSafety.PATROLS && !guardId.isBlank()) patrol.follow();
        safety.open(section, guardId);
    }

    String safetyGuard() {
        return safety.guardId();
    }

    void safetyGuard(String id) {
        safety.guardId(id);
    }

    private boolean editingPatrol() {
        return tab == BookSafety.TAB && safety.section() == BookSafety.PATROLS;
    }

    void openResident(String uuid) {
        if (uuid.isEmpty()) return;
        remember();
        switchTab(2);
        selectResident(uuid);
        residents.reveal = true;
    }

    void openBuilding(long key) {
        remember();
        switchTab(3);
        selectBuilding(key);
        residents.reveal = true;
    }

    void openHiring(long id) {
        openTab(8);
        clearSearch();
        buildings.filterHiring(id);
    }

    void openNews(int index) {
        openTab(6);
        clearSearch();
        calendar.selectNews(index);
    }

    void families() {
        openTab(2);
        residents.byFamily = true;
        clearSearch();
        residents.clearFilters(2);
    }

    void selectResident(String id) {
        selectedResident = id;
        if (tab == 1) {
            selectedBuilding = null;
            map.showObject(true);
        }
        if (tab == 2) {
            offsets.remove("profile");
            residents.wallet = false;
            residents.tree.close();
        }
        noRouteUntil = 0;
        map.fitNext();
    }

    void selectBuilding(long id) {
        selectedBuilding = id;
        if (tab == 1) {
            selectedResident = "";
            map.showObject(false);
        }
        map.fitNext();
    }

    void pin(int x, int z) {
        map.pin(x, z);
    }

    void setScroll(String key, int value) {
        offsets.put(key, value);
    }

    void focusSelection() {
        map.focus();
    }

    void expandMap(JsonObject row) {
        boolean person = row.has("profession");
        var before = map.view();
        remember();
        switchTab(1);
        clearSearch();
        residents.clearFilters(1);
        if (person) selectResident(str(row, "id"));
        else selectBuilding(row.get("id").getAsLong());
        map.showObject(person);
        map.shareLevel(before);
        map.focus();
        residents.reveal = true;
    }

    private String worldRequest = "";
    private int requestExpiry;

    void requestRoute() {
        requestRoute(false);
    }

    void requestRoute(boolean project) {
        if (selectedResident.isEmpty()) return;
        worldRequest = project ? selectedResident : "";
        requestExpiry = ticks + 60;
        send("show_route", UUID.fromString(selectedResident), 0);
        map.fitNext();
    }

    public boolean showResidentRoute(
            com.eli.townsfolk.network.resident.ResidentRoutePayload route) {
        JsonObject row = selected();
        boolean project = worldRequest.equals(route.resident().toString()) && ticks < requestExpiry;
        worldRequest = "";
        if ((tab != 1 && tab != 2)
                || row == null
                || !route.resident().toString().equals(selectedResident)) return false;
        long[] points = route.points();
        if (points.length == 0) {
            row.remove("path");
            row.remove("targetX");
            row.remove("targetY");
            row.remove("targetZ");
            noRouteUntil = ticks + 100;
            return false;
        }
        noRouteUntil = 0;
        var origin = net.minecraft.core.BlockPos.of(points[0]);
        row.addProperty("y", origin.getY());
        row.addProperty("x", origin.getX());
        row.addProperty("z", origin.getZ());
        var path = new JsonArray();
        for (int i = 1; i < points.length; i++) {
            var point = net.minecraft.core.BlockPos.of(points[i]);
            path.add(Text.row(point.getX(), point.getZ(), point.getY()));
        }
        row.add("path", path);
        map.fitNext();
        return project;
    }

    private BookPage page() {
        UUID target =
                (tab == 2 || tab == 1 && map.showsPaths()) && !selectedResident.isEmpty()
                        ? UUID.fromString(selectedResident)
                        : NONE;
        return new BookPage(
                tab,
                target,
                selectedBuilding == null ? 0 : selectedBuilding,
                tab == 2 || tab == 1 && map.showsPaths());
    }

    @Override
    public void tick() {
        ticks++;
        BookPage active = page();
        if (minecraft.getConnection() != null) {
            long request = polling.poll(active, ticks);
            if (request != 0)
                PacketDistributor.sendToServer(new BookRefresh(village, active, request, revision));
        }
        if (ticks % 2 == 0
                && !residents.tree.visible()
                && (tab <= 3 || tab == BookSafety.TAB && safety.section() == BookSafety.SUMMARY))
            map.request();
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float delta) {
        int mx = (int) (x / scale), my = (int) (y / scale);
        g.fill(0, 0, width, height, 0xdb031319);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        BookUi u = frame = new BookUi(this, g, font, mx, my, offsets);
        controls.begin();
        searchVisible = false;
        header(u);
        Box b = new Box(8, 39, logicalW - 16, logicalH - 72);
        switch (tab) {
            case 0 -> overview.overview(u, b);
            case 1, 2, 3 -> browse(u, b);
            case 4 -> economy.stocks(u, b);
            case 5 -> economy.economy(u, b);
            case 6 -> calendar.events(u, b);
            case 7 -> calendar.calendar(u, b);
            case 8 -> buildings.hiring(u, b);
            case 9 -> policies.draw(u, b);
            case BookSafety.TAB -> safety.draw(u, b);
        }
        footer(u);
        controls.finish();
        if (searchVisible) {
            search.visible = true;
            search.render(g, mx, my, delta);
        } else if (search.visible) {
            search.visible = false;
            if (getFocused() == search) setFocused(null);
        }
        g.pose().popPose();
        if (!u.tooltip.isBlank())
            g.renderTooltip(
                    font, font.split(Component.literal(u.tooltip), Math.min(245, width / 2)), x, y);
    }

    private void header(BookUi u) {
        Box bar = new Box(8, 6, logicalW - 16, 28);
        u.panel(bar);
        int start = bar.x() + 5;
        int total = 0;
        for (int i : ORDER) total += font.width(tabLabel(i)) + 8;
        // Keep icons and full tab names at the minimum logical width. Collapse duplicate
        // village information before sacrificing tab labels or the back control.
        int available = bar.w() - 10;
        int iconsWidth = 15 * ORDER.length;
        boolean icons = available >= total + iconsWidth + 22;
        if (icons) total += iconsWidth;
        int extra = available - total;
        int clock = extra >= 66 ? 44 : 0;
        int brand = Math.clamp(Math.min(logicalW / 8, extra - clock), 22, 175);
        var identity = new Box(start, bar.y() + 4, brand - 3, 20);
        String time = VillageAgenda.time(n(data, "dateTick"));
        if (trail.isEmpty()) {
            String name = root.getAsJsonArray("header").get(0).getAsString();
            u.item("minecraft:bell", start, bar.y() + 5, 17);
            if (brand >= 55) u.text(name, start + 21, bar.y() + 10, brand - 24, GOLD);
            u.tip(identity, name + (clock == 0 ? " · " + time : ""));
        } else {
            String destination = "← " + tabLabel(trail.peek().tab);
            u.fill(identity, u.hover(identity) ? HOVER : LINE);
            u.center(font.width(destination) + 4 > identity.w() ? "←" : destination, identity, INK);
            u.tip(identity, destination);
            controls.control(identity, destination, this::back);
        }
        start += brand;
        int space = available - brand - clock;
        int prev = start, weight = 0;
        for (int i : ORDER) {
            String name = tabLabel(i);
            weight += font.width(name) + (icons ? 23 : 8);
            int edge = start + space * weight / total;
            Box box = new Box(prev, bar.y() + 4, edge - prev - 2, 20);
            Runnable change =
                    () -> {
                        trail.clear();
                        switchTab(i);
                        if (i == 8) {
                            buildings.clearHiring();
                            clearSearch();
                        }
                    };
            if (icons) {
                u.fill(box, tab == i ? LIGHT : u.hover(box) ? HOVER : LINE);
                int pad = Math.max(2, (box.w() - font.width(name) - 16) / 2);
                u.item("minecraft:" + ICONS[i], box.x() + pad, box.y() + 3, 13);
                u.text(
                        name,
                        box.x() + pad + 16,
                        box.y() + 6,
                        box.w() - pad - 17,
                        tab == i ? DARK : INK);
                controls.control(box, name, change);
            } else u.button(box, name, tab == i, change);
            prev = edge;
        }
        if (clock > 0)
            u.center(time, new Box(bar.right() - clock - 4, bar.y(), clock, bar.h()), GOLD);
    }

    private void browse(BookUi u, Box b) {
        if (tab == 2 && residents.tree.visible()) {
            residents.tree.draw(u, b);
            return;
        }
        int listWidth = tab == 1 && map.wide ? 0 : Math.clamp(b.w() * 23 / 100, 158, 310);
        Box list = new Box(b.x(), b.y(), listWidth, b.h());
        top = listWidth == 0 ? 0 : residents.roster(u, list);
        JsonObject selected = selected();
        int x = list.right() + 6;
        if (tab != 1) {
            Box middle = new Box(x, b.y(), (b.right() - x) * 48 / 100, b.h());
            if (selected == null) {
                u.panel(middle);
                u.center(t("empty").getString(), middle, MUTED);
            } else if (tab == 2) residents.detail(u, middle, selected);
            else buildings.detail(u, middle, selected);
            x = middle.right() + 6;
        }
        map.draw(u, new Box(x, b.y(), b.right() - x, b.h()), selected);
    }

    private void footer(BookUi u) {
        int y = logicalH - 27;
        int end = logicalW - 8;
        u.button(new Box(end - 62, y, 62, 19), t("close").getString(), false, this::onClose);
        u.button(
                new Box(end - 120, y, 54, 19),
                tr("village.wiki.short"),
                false,
                () -> minecraft.setScreen(new WikiScreen(this)));
        int x = 8;
        if (governs || yes(data, "mayDebug")) {
            u.button(
                    new Box(end - 194, y, 70, 19),
                    tr("village.debug.title"),
                    com.eli.townsfolk.client.VillageDebugOverlay.enabled(),
                    () -> minecraft.setScreen(new VillageDebugScreen(this)));
            end -= 74;
        }
        u.button(
                new Box(x, y, 108, 19),
                t("policies").getString(),
                tab == 9,
                tab == 9 ? this::back : () -> openTab(9));
        x += 113;
        List<Command> cmds = new ArrayList<>();
        if (tab == 0 && governs) {
            cmds.add(new Command(surveyLabel().getString(), () -> send("toggle_survey", NONE, 0)));
            cmds.add(
                    new Command(
                            t(confirmRebuild ? "confirm" : "rebuild").getString(),
                            () -> {
                                if (confirmRebuild) send("rebuild", NONE, 0);
                                confirmRebuild = !confirmRebuild;
                            }));
            if (!array(data, "unknown").isEmpty())
                cmds.add(
                        new Command(
                                t("release").getString(),
                                () ->
                                        send(
                                                "release",
                                                UUID.fromString(
                                                        array(data, "unknown")
                                                                .get(0)
                                                                .getAsJsonArray()
                                                                .get(0)
                                                                .getAsString()),
                                                0)));
        }
        JsonObject row = selected();
        if (tab == 2 && !residents.tree.visible() && row != null && governs) {
            UUID id = UUID.fromString(str(row, "id"));
            cmds.add(
                    new Command(
                            tr("village.profile.move"), () -> ResidentActions.pickHome(this, id)));
            if (!workType(row).isEmpty())
                cmds.add(new Command(t("assignment").getString(), this::chooseAssignment));
        }
        if (tab == 2 && !residents.tree.visible() && row != null && row.has("watchRole"))
            cmds.add(
                    new Command(
                            BookSafety.text("card"),
                            () -> openSafety(BookSafety.GUARDS, str(row, "id"))));
        if (tab == 3) {
            cmds.add(
                    new Command(
                            t("create_zone").getString(),
                            canEditZones ? () -> editZone(false) : null));
            if (row != null) {
                cmds.add(
                        new Command(
                                t("edit_zone").getString(),
                                canEditZones ? () -> editZone(true) : null));
                if (!"town_hall".equals(str(row, "type")))
                    cmds.add(
                            new Command(
                                    t("remove_zone").getString(),
                                    canEditZones ? this::confirmRemoveZone : null));
                if (governs && allowsWorkers(row))
                    cmds.add(new Command(t("assign_worker").getString(), this::chooseAssignment));
                if (row.has("animalLimit"))
                    cmds.add(new Command(tr("village.pen.open"), this::openPen));
            }
        }
        if (!cmds.isEmpty()) {
            int w = Math.min(168, (end - 124 - x) / cmds.size());
            for (var cmd : cmds) {
                Box r = new Box(x, y, w - 3, 19);
                u.button(r, cmd.name, false, cmd.run);
                if (cmd.run == null && zoneRestriction != null)
                    u.tip(r, zoneRestriction.getString());
                x += w;
            }
        }
    }

    private record Command(String name, Runnable run) {}

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        double px = x / scale, py = y / scale;
        if (super.mouseClicked(px, py, button)) return true;
        if (editingPatrol() && patrol.click(px, py, button)) return true;
        if (button == 1 && tab == 1 && map.order(px, py, hasShiftDown())) return true;
        if (search != null && search.isFocused()) setFocused(null);
        if (button == 0 && frame != null) {
            if (frame.click(px, py)) return true;
            if (tab <= 3 && !residents.tree.visible() && map.press(px, py)) return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (editingPatrol() && patrol.drag(x / scale, y / scale, button)) return true;
        if (tab <= 3 && !residents.tree.visible() && map.drag(dx / scale, dy / scale)) return true;
        return super.mouseDragged(x / scale, y / scale, button, dx / scale, dy / scale);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (editingPatrol() && patrol.release(x / scale, y / scale, button)) return true;
        map.release();
        return super.mouseReleased(x / scale, y / scale, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        double px = x / scale, py = y / scale;
        if (frame != null && frame.wheel(px, py, vertical)) return true;
        if (editingPatrol() && patrol.scroll(px, py, vertical)) return true;
        return tab <= 3 && !residents.tree.visible() && map.wheel(px, py, vertical)
                || super.mouseScrolled(px, py, horizontal, vertical);
    }

    @Override
    public void onClose() {
        patrol.confirmClose(super::onClose);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (editingPatrol() && patrol.key(key)) return true;
        if (key == 256) {
            if (search != null && search.isFocused()) {
                setFocused(null);
                return true;
            }
            back();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    void openWatchMap() {
        openTab(1);
        map.revealWatch();
    }

    void miniMap(BookUi u, Box b) {
        map.mini(u, b);
    }

    void rename() {
        JsonObject b = selected();
        if (!governs || b == null || selectedBuilding == null) return;
        long key = selectedBuilding;
        minecraft.setScreen(
                new BookNameScreen(
                        this,
                        str(b, "customName"),
                        value -> {
                            if (minecraft.getConnection() != null)
                                PacketDistributor.sendToServer(
                                        new VillageActionPayload(
                                                village, "rename", NONE, key, value));
                        }));
    }

    void send(String action, UUID id, long building) {
        if (minecraft != null && minecraft.getConnection() != null)
            PacketDistributor.sendToServer(new VillageActionPayload(village, action, id, building));
    }

    void chooseField(long building, int section) {
        if (!governs || selectedBuilding == null || selectedBuilding != building) return;
        var modes = new ArrayList<VillageChoiceScreen.Choice>();
        for (var mode : com.eli.townsfolk.village.farming.AgriculturalFields.Mode.values()) {
            var tag = new UUID(section, mode.ordinal());
            modes.add(
                    new VillageChoiceScreen.Choice(
                            Component.translatable(
                                    "village.harvest.mode."
                                            + mode.name().toLowerCase(java.util.Locale.ROOT)),
                            () -> {
                                if (mode
                                        != com.eli.townsfolk.village.farming.AgriculturalFields.Mode
                                                .SINGLE) {
                                    send("field", tag, building);
                                    return;
                                }
                                var seeds = new ArrayList<VillageChoiceScreen.Choice>();
                                for (var item :
                                        com.eli.townsfolk.village.farming.AgriculturalFields
                                                .seeds()) {
                                    String id =
                                            net.minecraft.core.registries.BuiltInRegistries.ITEM
                                                    .getKey(item)
                                                    .toString();
                                    seeds.add(
                                            new VillageChoiceScreen.Choice(
                                                    item.getDescription()
                                                            .copy()
                                                            .append(" · " + id.split(":")[0]),
                                                    () -> {
                                                        if (minecraft.getConnection() != null)
                                                            PacketDistributor.sendToServer(
                                                                    new VillageActionPayload(
                                                                            village, "field", tag,
                                                                            building, id));
                                                    }));
                                }
                                seeds.sort(
                                        java.util.Comparator.comparing(c -> c.label().getString()));
                                minecraft.setScreen(
                                        new VillageChoiceScreen(
                                                this,
                                                Component.translatable("village.harvest.seed"),
                                                seeds));
                            }));
        }
        minecraft.setScreen(
                new VillageChoiceScreen(
                        this, Component.translatable("village.harvest.choose"), modes));
    }

    void openPen() {
        JsonObject selected = selected();
        if (selected == null || selectedBuilding == null || !selected.has("animalLimit")) return;
        long key = selectedBuilding;
        if (yes(selected, "pending")) {
            List<VillageChoiceScreen.Choice> choices = new ArrayList<>();
            for (BuildingType type : BuildingType.values())
                if (Husbandry.managed(type)) {
                    choices.add(
                            new VillageChoiceScreen.Choice(
                                    type.displayName,
                                    () -> send("pen_type", new UUID(0, type.ordinal()), key)));
                }
            minecraft.setScreen(
                    new VillageChoiceScreen(
                            this, Component.translatable("village.pen.choose"), choices));
        } else
            minecraft.setScreen(
                    new PenScreen(
                            this,
                            Component.literal(buildingName(selected)),
                            selected,
                            governs,
                            values -> send("pen_settings", values, key)));
    }

    private void editZone(boolean existing) {
        if (!canEditZones
                || existing && selectedBuilding == null
                || minecraft.getConnection() == null) return;
        PacketDistributor.sendToServer(
                new com.eli.townsfolk.network.survey.SurveyEdit(
                        existing ? "edit" : "new", village, existing ? selectedBuilding : 0, 0));
    }

    void chooseHours() {
        var choices = new ArrayList<VillageChoiceScreen.Choice>();
        Screen parent = this;
        for (var slot : com.eli.townsfolk.village.work.VillageAgenda.Slot.values()) {
            var raw = data.getAsJsonArray("hours").get(slot.ordinal()).getAsJsonArray();
            var window =
                    new com.eli.townsfolk.village.work.VillageAgenda.Window(
                            raw.get(0).getAsInt(), raw.get(1).getAsInt());
            choices.add(
                    new VillageChoiceScreen.Choice(
                            Text.t("village.agenda." + slot.key()),
                            () ->
                                    minecraft.setScreen(
                                            new AgendaHoursScreen(
                                                    parent,
                                                    slot,
                                                    window,
                                                    (start, end) -> {
                                                        send(
                                                                "agenda_hours",
                                                                NONE,
                                                                ((long) slot.ordinal() << 32)
                                                                        | ((long) start << 16)
                                                                        | end);
                                                        return 0;
                                                    }))));
        }
        minecraft.setScreen(new VillageChoiceScreen(this, t("agenda_edit"), choices));
    }

    private Component surveyLabel() {
        return t(yes(data, "emblemDiscovery") ? "survey_on" : "survey_off");
    }

    private void confirmRemoveZone() {
        JsonObject building = selected();
        if (!canEditZones || building == null || selectedBuilding == null) return;
        long id = selectedBuilding;
        minecraft.setScreen(
                new ConfirmScreen(
                        approved -> {
                            minecraft.setScreen(this);
                            if (approved) send("remove_zone", NONE, id);
                        },
                        t("remove_zone"),
                        t("remove_zone_confirm", buildingName(building))));
    }

    String buildingName(JsonObject b) {
        return label(b)
                + " #"
                + (rows("buildings").stream()
                                .filter(o -> str(o, "type").equals(str(b, "type")))
                                .sorted(Comparator.comparingLong(o -> o.get("id").getAsLong()))
                                .toList()
                                .indexOf(b)
                        + 1)
                + " · "
                + n(b, "doorX")
                + ", "
                + n(b, "doorZ");
    }

    private void chooseAssignment() {
        JsonObject selected = selected();
        if (selected == null) return;
        List<VillageChoiceScreen.Choice> choices = new ArrayList<>();
        if (tab == 2 && !selectedResident.isEmpty()) {
            UUID id = UUID.fromString(selectedResident);
            Profession role = Profession.byKey(str(selected, "profession"));
            choices.add(new VillageChoiceScreen.Choice(t("auto"), () -> send("auto", id, 0)));
            for (JsonObject b : rows("buildings"))
                if (role.worksAt(BuildingType.byKey(str(b, "type"))))
                    choices.add(
                            new VillageChoiceScreen.Choice(
                                    Component.literal(buildingName(b) + " · " + n(b, "workers")),
                                    () -> send("assign", id, b.get("id").getAsLong())));
        } else {
            long building = selectedBuilding;
            for (JsonObject p : rows("residents"))
                if (!workType(p).isEmpty()
                        && Profession.byKey(str(p, "profession"))
                                .worksAt(BuildingType.byKey(str(selected, "type"))))
                    choices.add(
                            new VillageChoiceScreen.Choice(
                                    Component.literal(str(p, "name") + " · " + label(p)),
                                    () -> send("assign", UUID.fromString(str(p, "id")), building)));
        }
        minecraft.setScreen(new VillageChoiceScreen(this, t("assignment"), choices));
    }

    private String workType(JsonObject p) {
        Profession profession = Profession.byKey(str(p, "profession"));
        return profession == Profession.CHILD || profession.workplace == null
                ? ""
                : profession.workplace.key();
    }

    private boolean allowsWorkers(JsonObject building) {
        var type = com.eli.townsfolk.village.building.BuildingType.byKey(str(building, "type"));
        return type != null
                && Arrays.stream(Profession.values())
                        .anyMatch(
                                profession ->
                                        profession != Profession.CHILD && profession.worksAt(type));
    }
}
