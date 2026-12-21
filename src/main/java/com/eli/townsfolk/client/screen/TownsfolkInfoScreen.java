package com.eli.townsfolk.client.screen;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.ThoughtBubble;
import com.eli.townsfolk.client.render.StreetTalk;
import com.eli.townsfolk.client.screen.book.BookUi;
import com.eli.townsfolk.client.screen.book.ResidentActions;
import com.eli.townsfolk.client.screen.book.ResidentMapScreen;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.network.OpenShopPayload;
import com.eli.townsfolk.network.book.VillageActionPayload;
import com.eli.townsfolk.network.resident.RetinuePayload;
import com.eli.townsfolk.network.resident.TalkPayload;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Dialogue.Topic;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** The local card also works for guests and people who have no entry in a village ledger. */
public final class TownsfolkInfoScreen extends Screen {
    private enum Tab {
        OVERVIEW,
        ROUTINE,
        SHEET,
        TALK
    }

    private static final List<Topic> OPENING =
            List.of(Topic.GREETING, Topic.GOSSIP, Topic.THEMSELVES, Topic.VILLAGE);
    private static final List<Topic> FOLLOW_UP =
            List.of(Topic.WORK, Topic.FAMILY, Topic.PLACE, Topic.GOSSIP);

    private record Turn(String question, List<Component> replies) {}

    private static int sequence;
    private static final String[] SLOTS = {
        "tool.9a830c",
        "in_hand.17e3b7",
        "off_hand.111a8b",
        "head.e5ffd1",
        "chest.d8bfbc",
        "legs.29518d",
        "feet.7037c8"
    };

    private static String old(String key, Object... args) {
        return tr("text.townsfolk.townsfolkinfoscreen." + key, args);
    }

    private static String people(String key, Object... args) {
        return tr("village.book.people." + key, args);
    }

    private static String profile(String key, Object... args) {
        return tr("village.profile." + key, args);
    }

    private final TownsfolkEntity folk;
    private final PanelButtons controls = new PanelButtons(this::addWidget);
    private final Map<String, Integer> scroll = new HashMap<>();
    private final ResidentMapScreen.Terrain terrain = new ResidentMapScreen.Terrain();
    private Tab tab = Tab.OVERVIEW;
    private JsonObject row = new JsonObject();
    private int refreshTicks;
    private final List<Turn> history = new ArrayList<>();
    private int regard = -1;
    private int pending, waitTicks;
    private boolean more;
    private Topic question;
    private float scale = 1;
    private Box card, left, right;
    private PanelUi ui;
    private List<Component> itemTooltip;
    private String routineData = "";
    private JsonArray plan = new JsonArray();

    public TownsfolkInfoScreen(TownsfolkEntity resident) {
        super(Component.literal(resident.getFullName()));
        folk = resident;
    }

    public void heard(int entityId, int standing, int request, List<Component> lines) {
        if (entityId != folk.getId() || pending != request || waitTicks == 0) return;
        regard = standing;
        finish(lines);
        more = question != Topic.PLACE && question != Topic.FAMILY && question != Topic.WORK;
    }

    private void finish(List<Component> lines) {
        waitTicks = 0;
        history.set(history.size() - 1, new Turn(history.getLast().question(), List.copyOf(lines)));
        scroll.put(Tab.TALK.name(), Integer.MAX_VALUE);
    }

    private boolean nearby() {
        return minecraft.player != null && minecraft.player.distanceToSqr(folk) <= 100;
    }

    private String prompt(Topic topic) {
        if (topic == Topic.WORK && folk.getProfession() == Profession.PENSIONER)
            return tr("village.talk.ask.past");
        return tr("village.talk.ask." + topic.name().toLowerCase(Locale.ROOT));
    }

    private void ask(Topic topic) {
        if (waitTicks != 0 || !nearby()) return;
        question = topic;
        pending = ++sequence;
        waitTicks = 100;
        if (history.size() >= 12) history.removeFirst();
        history.add(new Turn(prompt(topic), List.of()));
        scroll.put(Tab.TALK.name(), Integer.MAX_VALUE);
        PacketDistributor.sendToServer(new TalkPayload(folk.getId(), topic.ordinal(), pending));
    }

    public void updateProfile(JsonObject data) {
        if (!folk.getUUID().toString().equals(str(data, "id"))) return;
        row = data;
        if (data.has("regard")) regard = n(data, "regard");
    }

    public JsonObject profileData() {
        return row;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (waitTicks > 0 && --waitTicks == 0)
            finish(List.of(Component.translatable("village.talk.timeout")));
        if (!folk.isAlive() || folk.isRemoved()) {
            onClose();
            return;
        }
        if (minecraft.player == null || minecraft.player.distanceToSqr(folk) > 32 * 32) {
            if (row.has("id")) row = new JsonObject();
            refreshTicks = 0;
        } else if (refreshTicks++ % 40 == 0) ResidentActions.refresh(folk.getUUID());
    }

    @Override
    protected void init() {
        scale = (float) Math.min(1, Math.min(width / 556d, height / 306d));
        int logicalW = (int) (width / scale), logicalH = (int) (height / scale);
        int w = Math.min(588, logicalW - 10), h = Math.min(329, logicalH - 10);
        card = new Box((logicalW - w) / 2, (logicalH - h) / 2, w, h);
        int rail = w / 3 + 5;
        left = new Box(card.x() + 5, card.y() + 28, rail, h - 56);
        right = new Box(left.right() + 4, left.y(), card.right() - left.right() - 9, left.h());
        controls.reset();
        ui = null;
        buttons(); // Native actions must also be ready on the tick the screen opens.
    }

    private void button(Box b, String label, boolean selected, Runnable click) {
        if (ui == null) controls.control(b, label, click);
        else ui.button(b, label, selected, click);
    }

    private void buttons() {
        controls.begin();
        int x = card.x() + 5, y = card.y() + 5;
        int available = card.w() - 91;
        if (ui != null) {
            ui.item("minecraft:clock", x + 1, y + 1, 16);
            ui.text(VillageAgenda.time(now()), x + 20, y + 5, 35, GOLD);
        }
        x += 57;
        for (Tab next : Tab.values()) {
            int i = next.ordinal();
            button(
                    new Box(x + i * available / 4, y, available / 4 - 2, 18),
                    profile(next.name().toLowerCase(Locale.ROOT)),
                    tab == next,
                    tab == next
                            ? null
                            : () -> {
                                tab = next;
                                rebuildWidgets();
                            });
        }
        button(new Box(card.right() - 23, y, 18, 18), "×", false, this::onClose);
        if (ui != null) ui.tip(new Box(card.right() - 23, y, 18, 18), tr("gui.done"));

        boolean shop = !folk.isChild() && folk.getProfession().keepsShop();
        boolean guard = !folk.isChild() && folk.getProfession() == Profession.GUARD;
        boolean move = yes(row, "canMove");
        int count = 2 + (shop ? 1 : 0) + (guard ? 1 : 0) + (move ? 1 : 0);
        int step = (card.w() - 7) / count;
        x = card.x() + 5;
        y = card.bottom() - 23;
        button(new Box(x, y, step - 3, 18), tr("village.upgrade.ui.focus"), false, this::openMap);
        button(
                new Box(x += step, y, step - 3, 18),
                tr("village.upgrade.ui.show_route"),
                false,
                () -> {
                    PacketDistributor.sendToServer(
                            VillageActionPayload.nearbyRoute(folk.getUUID()));
                    onClose();
                });
        if (move)
            button(
                    new Box(x += step, y, step - 3, 18),
                    profile("move"),
                    false,
                    () -> ResidentActions.pickHome(this, folk.getUUID()));
        if (shop)
            button(
                    new Box(x += step, y, step - 3, 18),
                    old("trade_buy_from_the_shop.fa34a3"),
                    false,
                    () -> {
                        PacketDistributor.sendToServer(new OpenShopPayload(folk.getId()));
                        onClose();
                    });
        if (guard) {
            boolean sworn = stats()[20] > 0;
            button(
                    new Box(x + step, y, step - 3, 18),
                    old(sworn ? "release_from_service.448684" : "swear_to_follow_you.44f499"),
                    false,
                    () -> {
                        PacketDistributor.sendToServer(new RetinuePayload(folk.getId(), !sworn));
                        onClose();
                    });
        }
        if (tab == Tab.TALK) {
            var topics = more ? FOLLOW_UP : OPENING;
            int width = (right.w() - 10) / 3;
            for (int i = 0; i < topics.size(); i++) {
                Topic topic = topics.get(i);
                button(
                        new Box(
                                right.x() + 5 + i % 3 * width,
                                right.bottom() - 46 + i / 3 * 21,
                                width - 2,
                                19),
                        prompt(topic),
                        false,
                        waitTicks == 0 && nearby() ? () -> ask(topic) : null);
            }
            button(
                    new Box(right.x() + 5 + width, right.bottom() - 25, width - 2, 19),
                    tr(more ? "village.talk.topics" : "village.talk.more"),
                    false,
                    waitTicks == 0 ? () -> more = !more : null);
            button(
                    new Box(right.x() + 5 + width * 2, right.bottom() - 25, width - 2, 19),
                    tr("village.talk.bye"),
                    false,
                    this::onClose);
            button(
                    new Box(left.x() + 6, left.bottom() - 25, left.w() - 12, 19),
                    StreetTalk.label(),
                    false,
                    StreetTalk::cycle);
        }
        controls.finish();
    }

    private void openMap() {
        minecraft.setScreen(new ResidentMapScreen(this, folk));
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return super.mouseClicked(x / scale, y / scale, button)
                || button == 0 && ui != null && ui.click(x / scale, y / scale);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return super.mouseReleased(x / scale, y / scale, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return ui != null && ui.wheel(x / scale, y / scale, vertical);
    }

    private int now() {
        return Math.floorMod(folk.level().getDayTime(), 24000);
    }

    private int current() {
        int active = -1;
        for (int i = 0; i < plan.size(); i++) if (start(i) <= now()) active = i;
        return active;
    }

    private int start(int i) {
        return plan.get(i).getAsJsonArray().get(0).getAsInt();
    }

    private String event(int i) {
        return component(plan.get(i).getAsJsonArray().get(1));
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        if (!routineData.equals(folk.getRoutineData())) {
            routineData = folk.getRoutineData();
            plan =
                    routineData.isEmpty()
                            ? new JsonArray()
                            : JsonParser.parseString(routineData).getAsJsonArray();
        }
        ui =
                new PanelUi(
                        g,
                        font,
                        (int) (mx / scale),
                        (int) (my / scale),
                        scroll,
                        scale,
                        controls::control);
        itemTooltip = null;
        g.fill(0, 0, width, height, 0x99040e13);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        ui.fill(card, LINE);
        ui.fill(card.inset(1), DARK);
        ui.panel(left);
        ui.panel(right);
        int[] values = stats();
        String[] family = fields(folk.getFamily());
        identity(values, family);
        Box content = right.inset(6);
        if (tab == Tab.TALK) {
            relationship(content);
            content = new Box(content.x(), content.y() + 20, content.w(), content.h() - 64);
        }
        Body body = new Body(content);
        switch (tab) {
            case OVERVIEW -> overview(body, values, family);
            case ROUTINE -> routine(body);
            case SHEET -> details(body, values);
            case TALK -> talk(body);
        }
        body.draw();
        buttons();
        g.pose().popPose();
        if (itemTooltip != null) g.renderComponentTooltip(font, itemTooltip, mx, my);
        else if (!ui.tooltip.isEmpty())
            g.renderTooltip(
                    font,
                    font.split(Component.literal(ui.tooltip), Math.min(260, width - 20)),
                    mx,
                    my);
    }

    private void identity(int[] stats, String[] family) {
        Box inner = left.inset(6);
        int x = inner.x(), y = inner.y(), w = inner.w();
        int size = 32;
        var skin =
                Townsfolk.id(
                        "textures/entity/townsfolk/base_"
                                + (folk.isFemale() ? "female" : "male")
                                + "_"
                                + Math.floorMod(folk.getSkin(), 4)
                                + ".png");
        var pose = ui.g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(size / 10f, size / 10f, 1);
        ui.g.blit(skin, 1, 0, 8, 8, 8, 10, 64, 64);
        ui.g.blit(skin, 4, 7, 2, 22, 2, 4, 64, 64);
        pose.popPose();
        int tx = x + size + 4, tw = w - size - 4;
        ui.text(folk.getFullName(), tx, y, tw, INK);
        ui.text(
                folk.getProfession().displayName(folk.isFemale()).getString(),
                tx,
                y + 12,
                tw,
                GOLD);
        int age = row.has("age") ? n(row, "age") : family.length >= 3 ? parse(family[2]) : -1;
        String bio = old(folk.isFemale() ? "female.b7c17e" : "male.3f3a48");
        if (age >= 0)
            bio +=
                    " · "
                            + age
                            + tr(
                                    age == 1
                                            ? "text.townsfolk.arrestgoal.day.80ee8c"
                                            : "text.townsfolk.arrestgoal.days.e72d54");
        ui.text(bio, tx, y + 24, tw, MUTED);
        y += 39;
        float hp = folk.getHealth(), max = folk.getMaxHealth();
        meter(
                new Box(x, y, w, 16),
                people("health"),
                health(hp) + " / " + health(max),
                hp / Math.max(1, max),
                hp < max * .3 ? RED : GREEN);
        meter(
                new Box(x, y + 17, w, 16),
                people("satiety"),
                stats[9] + "%",
                stats[9] / 100f,
                stats[9] < 35 ? RED : GOLD);
        meter(
                new Box(x, y + 34, w, 16),
                people("mood"),
                stats[10] + "%",
                stats[10] / 100f,
                stats[10] < 40 ? RED : CYAN);
        y += 53;
        ui.item("minecraft:emerald", x, y, 13);
        String amount = Economy.format(stats[17]);
        ui.text(people("wallet"), x + 16, y + 3, w - font.width(amount) - 21, MUTED);
        ui.text(
                amount,
                inner.right() - Math.min(w - 16, font.width(amount)),
                y + 3,
                w - 16,
                stats[17] == 0 ? RED : GREEN);
        y += 18;
        int bottom = inner.bottom() - (tab == Tab.TALK ? 23 : 0);
        Box map = new Box(x, y, w, bottom - y - 14);
        terrain.draw(ui, map, folk, row, 2);
        ui.hit(map, this::openMap);
        if (ui.tooltip.isEmpty()) ui.tip(map, people("locate"));
        String place = folk.blockPosition().toShortString();
        if (!folk.getVillageName().isBlank()) place = folk.getVillageName() + " · " + place;
        ui.text(place, x, bottom - 9, w, CYAN);
    }

    private static String health(float value) {
        return Math.round(value * 10) % 10 == 0
                ? Integer.toString(Math.round(value))
                : Float.toString(Math.round(value * 10) / 10f);
    }

    private void meter(Box b, String label, String value, float fraction, int color) {
        int w = Math.min(b.w() * 2 / 3, font.width(value));
        ui.text(label, b.x(), b.y(), b.w() - w - 3, INK);
        ui.text(value, b.right() - w, b.y(), w, color);
        ui.fill(new Box(b.x(), b.y() + 10, b.w(), 3), DARK);
        ui.fill(
                new Box(b.x(), b.y() + 10, Math.round(b.w() * Math.clamp(fraction, 0f, 1f)), 3),
                color);
    }

    /**
     * Measure before drawing so long reports, names and conversations share one clipped scrollbar.
     */
    private final class Body {
        final Box area;
        final List<Consumer<Box>> rows = new ArrayList<>();
        int height;

        Body(Box area) {
            this.area = area;
        }

        void add(int h, Consumer<Box> row) {
            int y = height;
            rows.add(b -> row.accept(new Box(b.x(), b.y() + y, b.w() - 4, h)));
            height += h;
        }

        void section(String item, String text) {
            add(
                    20,
                    b -> {
                        ui.item("minecraft:" + item, b.x(), b.y() + 2, 14);
                        ui.text(text, b.x() + 18, b.y() + 5, b.w() - 18, GOLD);
                        int start = b.x() + font.width(text) + 23;
                        ui.fill(new Box(start, b.y() + 9, b.right() - start, 1), LINE);
                    });
        }

        void note(String text, int color) {
            if (text.isBlank()) return;
            var lines = font.split(Component.literal(text), area.w() - 8);
            add(
                    12 * lines.size() + 1,
                    b -> {
                        int y = b.y() + 1;
                        for (var line : lines) {
                            ui.g.drawString(font, line, b.x() + 1, y, color, false);
                            y += 12;
                        }
                    });
        }

        void pair(String label, String value, int color) {
            if (value.isBlank()) return;
            add(
                    15,
                    b -> {
                        int split = Math.min(b.w() / 2, font.width(label) + 4);
                        ui.text(label, b.x(), b.y() + 2, split, MUTED);
                        ui.text(
                                value,
                                b.right() - Math.min(b.w() - split - 3, font.width(value)),
                                b.y() + 2,
                                b.w() - split - 3,
                                color);
                    });
        }

        void draw() {
            int offset = ui.scroll(tab.name(), area, height);
            ui.clip(area);
            Box start = new Box(area.x(), area.y() - offset, area.w(), height);
            rows.forEach(r -> r.accept(start));
            ui.unclip();
        }
    }

    private void overview(Body body, int[] stats, String[] family) {
        String action = folk.getActivity().getString(), status = folk.getWorkStatus().getString();
        String activity = action.isBlank() ? component(row.get("activity")) : action;
        body.add(
                23,
                b -> {
                    ui.fill(b, SELECT);
                    ui.item(
                            yes(row, "problem")
                                    ? "minecraft:redstone_torch"
                                    : row.has("targetX")
                                            ? "minecraft:leather_boots"
                                            : "minecraft:clock",
                            b.x() + 3,
                            b.y() + 3,
                            16);
                    ui.text(
                            profile("now", activity.isBlank() ? status : activity),
                            b.x() + 23,
                            b.y() + 7,
                            b.w() - 28,
                            yes(row, "problem") ? RED : INK);
                });
        var bubble = ThoughtBubble.of(folk);
        String thought = bubble == null ? "" : bubble.label(folk).getString();
        if (!thought.isBlank() && !thought.equals(activity.isBlank() ? status : activity))
            body.add(
                    20,
                    b -> {
                        bubble.draw(ui.g, b.x() + 2, b.y() + 1);
                        ui.text(thought, b.x() + 23, b.y() + 6, b.w() - 28, GOLD);
                    });
        if (!activity.isBlank() && !activity.equals(status) && !thought.equals(status))
            body.note(status, yes(row, "problem") ? RED : CYAN);
        if (row.has("targetX"))
            body.note(
                    profile(
                            "target",
                            new BlockPos(n(row, "targetX"), n(row, "targetY"), n(row, "targetZ"))
                                    .toShortString()),
                    CYAN);
        int next = current() + 1;
        if (next < plan.size())
            body.note(people("next", VillageAgenda.time(start(next)), event(next)), MUTED);
        if (stats[21] >= 30) body.note(profile("sickness", stats[21]), RED);
        if (stats[22] != 0) body.note(profile("patient"), GOLD);
        body.note(folk.getServiceStatus().getString(), CYAN);
        body.note(component(row.get("drink")), GOLD);
        boolean child = folk.isChild();
        String key = child ? "school" : "work";
        String home =
                yes(row, "home") ? buildingTitle(row, "home") : component(row.get("innTitle"));
        String work = row.has(key) ? buildingTitle(row, key) : "";
        String lodging = folk.getLodging().getString();
        String place = row.has(key) ? workPosition(row, key).toShortString() : workStatus(stats);
        if (row.has("bedX") && !home.isBlank())
            lodging =
                    people("bed")
                            + " · "
                            + new BlockPos(n(row, "bedX"), n(row, "bedY"), n(row, "bedZ"))
                                    .toShortString();
        if (row.has("roomX"))
            lodging = people("bed") + " · " + workPosition(row, "room").toShortString();
        String address = lodging;
        boolean retired = row.has("formerTrade");
        body.add(
                45,
                b -> {
                    int w = (b.w() - 3) / 2;
                    String title =
                            row.has("tenancy")
                                    ? tr("village.lodging.rent")
                                    : row.has("manualHome")
                                            ? tr("village.housing.pinned")
                                            : people("home");
                    place(new Box(b.x(), b.y() + 3, w, 39), "red_bed", title, home, address);
                    place(
                            new Box(b.x() + w + 3, b.y() + 3, w, 39),
                            retired ? "clock" : child ? "book" : "crafting_table",
                            retired ? profile("former") : people(key),
                            retired ? component(row.get("formerTrade")) : work,
                            retired
                                    ? folk.getProfession().displayName(folk.isFemale()).getString()
                                    : place);
                });
        if (yes(row, "moving") && yes(row, "home")) body.note(people("waitingMove"), GOLD);
        body.note(component(row.get("roomStatus")), CYAN);
        body.note(component(row.get("rentLine")), GREEN);
        body.note(component(row.get("meeting")), CYAN);
        body.section("golden_apple", people("family"));
        String spouse = family.length >= 4 ? family[1] : "";
        int children = family.length >= 4 ? parse(family[3]) : 0;
        if (row.has("partnerName"))
            body.pair(people(folk.isFemale() ? "groom" : "bride"), str(row, "partnerName"), GOLD);
        if (!spouse.isBlank()) body.pair(people(folk.isFemale() ? "husband" : "wife"), spouse, INK);
        if (children > 0) body.note(tr("text.townsfolk.ui.children", children), MUTED);
        if (spouse.isBlank() && children <= 0 && !row.has("partnerName"))
            body.note(
                    array(row, "familyNames").isEmpty()
                            ? people("noFamily")
                            : array(row, "familyNames").asList().stream()
                                    .map(BookUi::component)
                                    .limit(2)
                                    .collect(java.util.stream.Collectors.joining(" · ")),
                    MUTED);
        if (row.has("familyCash")) body.note(people("familyBalance", money("familyCash")), GREEN);
        if (row.has("familyStatus")) body.note(component(row.get("familyStatus")), GOLD);
    }

    public static String buildingTitle(JsonObject data, String key) {
        String name = str(data, key + "Name");
        if ("home".equals(key) && n(data, "flatNumber") > 0) {
            int number = n(data, "flatNumber");
            return name.isBlank() ? tr("village.book.flatNumber", number) : name + " · #" + number;
        }
        var type = BuildingType.byKey(str(data, key + "Type"));
        return name.isBlank() && type != null ? type.displayName.getString() : name;
    }

    public static BlockPos workPosition(JsonObject data, String key) {
        return data.has(key + "X")
                ? new BlockPos(n(data, key + "X"), n(data, key + "Y"), n(data, key + "Z"))
                : BlockPos.of(data.get(key).getAsLong());
    }

    private void place(Box b, String icon, String title, String name, String value) {
        ui.fill(b, 0xff1d3740);
        ui.item("minecraft:" + icon, b.x() + 3, b.y() + 2, 13);
        ui.text(title, b.x() + 19, b.y() + 4, b.w() - 21, CYAN);
        if (!name.isBlank()) ui.text(name, b.x() + 4, b.y() + 16, b.w() - 8, INK);
        ui.text(
                value,
                b.x() + 4,
                b.y() + (name.isBlank() ? 20 : 27),
                b.w() - 8,
                name.isBlank() ? INK : MUTED);
        if (font.width(name) > b.w() - 8 || font.width(value) > b.w() - 8)
            ui.tip(
                    b,
                    String.join(
                            " · ",
                            name.isEmpty() ? List.of(title, value) : List.of(title, name, value)));
    }

    private String workStatus(int[] stats) {
        var job = folk.getProfession();
        if (folk.isChild())
            return row.has("id") ? people("noSchool") : old("will_grow_up_soon.a205c6");
        if (!job.isWorker()) return people("noJob");
        if (job.workplace == null) return old("works_out_in_the_wide_world.ae298e");
        if (row.has("id")) return people("noJob");
        return stats[12] > 0
                ? job.workplace.displayName.getString()
                : old("no_s_in_village.5cd65d", job.workplace.displayName);
    }

    private void routine(Body body) {
        body.section("clock", people("plan") + " · " + VillageAgenda.time(now()));
        if (row.has("shift")) body.note(tr("village.evening." + str(row, "shift")), GOLD);
        if (plan.isEmpty()) body.note(people("unknown"), MUTED);
        int active = current();
        for (int i = 0; i < plan.size(); i++) {
            boolean selected = active == i;
            String time = VillageAgenda.time(start(i));
            if (body.area.w() > 238)
                time += " – " + VillageAgenda.time(i + 1 < plan.size() ? start(i + 1) : 24000);
            String range = time;
            var lines =
                    font.split(Component.literal(event(i)), body.area.w() - font.width(range) - 27);
            body.add(
                    9 + lines.size() * 11,
                    b -> {
                        if (selected) ui.fill(new Box(b.x(), b.y(), b.w(), b.h() - 2), SELECT);
                        ui.fill(new Box(b.x() + 5, b.y(), 1, b.h()), LINE);
                        ui.fill(new Box(b.x() + 3, b.y() + 6, 5, 5), selected ? GOLD : CYAN);
                        ui.text(
                                range,
                                b.x() + 13,
                                b.y() + 5,
                                font.width(range),
                                selected ? GOLD : MUTED);
                        int y = b.y() + 5;
                        for (var line : lines) {
                            ui.g.drawString(
                                    font, line, b.x() + font.width(range) + 20, y, INK, false);
                            y += 11;
                        }
                    });
        }
        body.note(component(row.get("meeting")), CYAN);
        String duties = str(row, "duties");
        if (duties.isEmpty()) return;
        body.section("paper", profile("week"));
        for (int i = 0; i < Math.min(7, duties.length()); i++) {
            String duty =
                    switch (duties.charAt(i)) {
                        case 'd', 'n', 'r' -> tr("village.life.watch_" + duties.charAt(i));
                        case 'o', 'c', 'm' -> tr("village.life.rest");
                        case 's' -> tr("village.life.substitute");
                        case 'u' -> tr("village.life.absent");
                        default -> people("work");
                    };
            body.pair(
                    i == 0
                            ? tr("village.book.dates.today")
                            : i == 1 ? tr("village.book.dates.tomorrow") : profile("after", i),
                    duty,
                    i == 0 ? GOLD : INK);
        }
    }

    private String money(String field) {
        long cents = row.get(field).getAsLong();
        return (cents < 0 ? "-" : "")
                + String.format(
                        Locale.ROOT, "%d.%02d", Math.abs(cents / 100), Math.abs(cents % 100));
    }

    private void details(Body body, int[] stats) {
        var job = folk.getProfession();
        body.add(
                20,
                b ->
                        meter(
                                b,
                                old("level_s.35f2d3", Math.max(1, stats[6])),
                                old("s_s_xp.e8d9f9", stats[7], stats[8]),
                                stats[7] / Math.max(1f, stats[8]),
                                CYAN));
        for (Stat stat : Stat.values()) {
            int value = stats[stat.ordinal()];
            boolean main = job.primary == stat, secondary = job.secondary == stat;
            int color = stats[13] > 0 ? CYAN : main ? GOLD : secondary ? GREEN : MUTED;
            body.add(
                    15,
                    b -> {
                        int bar = b.w() / 2;
                        ui.text(
                                stat.displayName.getString()
                                        + (main ? " *" : secondary ? " +" : ""),
                                b.x(),
                                b.y() + 2,
                                b.w() - bar - 19,
                                color);
                        ui.text(
                                Integer.toString(value),
                                b.right() - bar - 17,
                                b.y() + 2,
                                15,
                                color);
                        ui.fill(new Box(b.right() - bar, b.y() + 4, bar, 5), DARK);
                        ui.fill(
                                new Box(
                                        b.right() - bar,
                                        b.y() + 4,
                                        bar * Math.min(20, value) / 20,
                                        5),
                                color);
                    });
        }
        if (stats[13] > 0)
            body.note(
                    old(
                            "blessed_s_to_all_stats_sm_ss.0bce92",
                            stats[13],
                            stats[14] / 60,
                            stats[14] % 60),
                    GREEN);
        if (stats[16] > 0)
            body.add(
                    18,
                    b ->
                            meter(
                                    b,
                                    old("study.14143a"),
                                    stats[15] + " / " + stats[16],
                                    stats[15] / (float) stats[16],
                                    CYAN));
        if (job == Profession.GUARD || stats[19] > 0) {
            int kills = stats[19];
            String rank =
                    job != Profession.GUARD
                            ? ""
                            : " · "
                                    + old(
                                            kills >= 100
                                                    ? "veteran.c33131"
                                                    : kills >= 36
                                                            ? "seasoned.894386"
                                                            : kills >= 12
                                                                    ? "blooded.894d79"
                                                                    : "recruit.9332e4");
            body.pair(old("monsters_slain.706a5d"), kills + rank, GOLD);
        }
        if (yes(row, "captain")) body.note(tr("village.evening.captain", folk.getFullName()), GOLD);
        String[] traits = fields(folk.getTraits());
        if (traits.length >= 4) {
            body.section("poppy", people("friends"));
            body.pair(profile("personality"), traits[0], INK);
            body.pair(profile("hobby"), traits[1], INK);
            if (!traits[2].isEmpty()) body.note(old("closest_to.d000bf") + traits[2], CYAN);
            if (parse(traits[3]) > 0)
                body.note(tr("text.townsfolk.ui.ornaments", traits[3]), MUTED);
        }
        body.section("emerald", profile("wallet"));
        body.pair(
                people("wallet"),
                Economy.format(stats[17])
                        + (stats[18] > 0
                                ? " · " + old("s_today.985607", Economy.format(stats[18]))
                                : ""),
                GREEN);
        for (String key : List.of("savings", "totalSavings", "loan"))
            if (row.has(key)) body.pair(people(key), money(key), key.equals("loan") ? GOLD : INK);
        for (String key :
                List.of(
                        "pensionRate",
                        "pensionPaid",
                        "pensionDebt",
                        "sales",
                        "supplies",
                        "wages",
                        "taxPaid",
                        "taxDue",
                        "debt",
                        "pending"))
            if (row.has(key) && (row.get(key).getAsLong() != 0 || key.equals("pensionRate")))
                body.pair(
                        key.startsWith("pension") ? tr("village.book.eco." + key) : people(key),
                        money(key),
                        INK);
        if (row.has("sales")) body.note(people("totals"), MUTED);
        String[] record = fields(folk.getRecord());
        if (record.length >= 4) {
            int days = parse(record[2]);
            if (yes(row, "publicSentence")) body.note(tr("village.justice.state.public"), RED);
            else if (yes(row, "life")) body.note(tr("village.justice.state.life"), RED);
            else if ("1".equals(record[3])) body.note(tr("village.justice.state.held"), RED);
            else if (days >= 0)
                body.note(
                        old(
                                "in_the_cells_s_s.0e758c",
                                days,
                                old(days == 1 ? "day_left.ff2932" : "days_left.9cdeb7")),
                        RED);
            else if (!record[1].isEmpty()) body.note(old("wanted_for_s.e23b53", record[1]), RED);
            if (parse(record[0]) > 0)
                body.note(tr("text.townsfolk.ui.convictions", record[0]), GOLD);
        }
        if (n(row, "served") > 0)
            body.note(
                    row.has("criminalTerms")
                            ? tr("village.law.terms", n(row, "criminalTerms"), n(row, "served"))
                            : tr("village.evening.served", n(row, "served")),
                    GOLD);
        if (!array(row, "habits").isEmpty()) {
            body.section("honey_bottle", profile("habits"));
            for (var item : array(row, "habits")) body.note(component(item), INK);
        }
        if (!array(row, "familyNames").isEmpty()) {
            body.section("golden_apple", people("family"));
            for (var relative : array(row, "familyNames")) body.note(component(relative), CYAN);
        }
        body.section("potion", tr("village.health.chart"));
        for (String line : folk.chart().getString().split("\\n")) body.note(line, INK);
        inventory(body);
    }

    private void inventory(Body body) {
        String[] parts = folk.getInventoryData().split("[|]", -1);
        for (int group = 0; group < parts.length; group++) {
            boolean equip = group > 0;
            String[] slots = parts[group].split(";", -1);
            boolean empty = parts[group].replace(";", "").isEmpty();
            if (equip && empty) continue;
            body.section(
                    equip ? "leather_chestplate" : "chest",
                    equip ? old("equipment.36155d") : people("inventory"));
            if (empty) {
                body.note(people("emptyBag"), MUTED);
                continue;
            }
            int cols = Math.max(1, (body.area.w() - 4) / 20);
            body.add(
                    20 * ((slots.length + cols - 1) / cols),
                    b -> {
                        for (int i = 0; i < slots.length; i++) {
                            int x = b.x() + i % cols * 20, y = b.y() + i / cols * 20;
                            Box box = new Box(x, y, 18, 18);
                            if (y + 18 <= body.area.y() || y >= body.area.bottom()) continue;
                            ui.fill(box, ui.hover(box) ? SELECT : DARK);
                            if (equip && i < SLOTS.length) ui.tip(box, old(SLOTS[i]));
                            if (slots[i].isBlank()) continue;
                            String[] entry = slots[i].split("[*]");
                            ResourceLocation id = ResourceLocation.tryParse(entry[0]);
                            if (id == null) continue;
                            ItemStack stack =
                                    new ItemStack(
                                            BuiltInRegistries.ITEM.get(id),
                                            entry.length > 1 ? parse(entry[1]) : 1);
                            if (stack.isEmpty()) continue;
                            boolean local = entry.length > 2 && "1".equals(entry[2]);
                            if (local) ui.fill(new Box(x, y + 17, 18, 1), GREEN);
                            ui.g.renderItem(stack, x + 1, y + 1);
                            ui.g.renderItemDecorations(font, stack, x + 1, y + 1);
                            if (ui.hover(box)) {
                                itemTooltip = new ArrayList<>();
                                itemTooltip.add(stack.getHoverName());
                                if (equip && i < SLOTS.length)
                                    itemTooltip.add(
                                            Component.literal(old(SLOTS[i]))
                                                    .withStyle(ChatFormatting.GRAY));
                                if (local)
                                    itemTooltip.add(
                                            Component.translatable("lore.townsfolk.village_made")
                                                    .withStyle(ChatFormatting.GREEN));
                            }
                        }
                    });
        }
    }

    private void relationship(Box area) {
        if (!nearby()) {
            ui.text(tr("village.talk.near"), area.x(), area.y(), area.w(), GOLD);
        } else if (regard >= 0) {
            String standing =
                    old(
                            regard >= 90
                                    ? "like_family.09f482"
                                    : regard >= 70
                                            ? "a_dear_friend.6aec9f"
                                            : regard >= 50
                                                    ? "a_good_friend.4f78f9"
                                                    : regard >= 35
                                                            ? "a_friend.991136"
                                                            : regard >= 15
                                                                    ? "an_acquaintance.996af1"
                                                                    : regard > 0
                                                                            ? "a_face_they_know.7b3d21"
                                                                            : "a_stranger.a75308");
            meter(
                    new Box(area.x(), area.y(), area.w(), 16),
                    profile("reputation"),
                    standing,
                    regard / 100f,
                    GREEN);
        } else ui.text(folk.getFullName(), area.x(), area.y(), area.w(), CYAN);
    }

    private void talk(Body body) {
        if (history.isEmpty()) {
            body.section("writable_book", tr("village.talk.start", folk.getFolkName()));
            body.note(tr("village.talk.hint"), MUTED);
            return;
        }
        for (Turn turn : history) {
            speech(body, true, List.of(Component.literal(turn.question())));
            speech(
                    body,
                    false,
                    turn.replies().isEmpty() ? List.of(Component.literal("…")) : turn.replies());
        }
    }

    private void speech(Body body, boolean player, List<Component> messages) {
        String name = player ? tr("village.talk.you") : folk.getFullName();
        int max = body.area.w() - 51;
        var lines = messages.stream().flatMap(line -> font.split(line, max).stream()).toList();
        int width =
                Math.min(
                                max,
                                Math.max(
                                        font.width(name),
                                        lines.stream().mapToInt(font::width).max().orElse(0)))
                        + 14;
        body.add(
                24 + lines.size() * 12,
                b -> {
                    int x = player ? b.right() - width : b.x();
                    int color = player ? GOLD : CYAN;
                    ui.fill(new Box(x, b.y(), width, b.h() - 4), player ? 0xff433928 : SELECT);
                    ui.fill(new Box(player ? b.right() - 2 : x, b.y(), 2, b.h() - 4), color);
                    ui.text(name, x + 7, b.y() + 4, width - 14, color);
                    int y = b.y() + 16;
                    for (var line : lines) {
                        ui.g.drawString(font, line, x + 7, y, INK, false);
                        y += 12;
                    }
                });
    }

    private static int parse(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private int[] stats() {
        int[] values = new int[23];
        String[] parts = folk.getInfo().split(",");
        for (int i = 0; i < Math.min(parts.length, values.length); i++)
            if (!parts[i].isEmpty()) values[i] = parse(parts[i]);
        return values;
    }

    private static String[] fields(String encoded) {
        if (encoded.isEmpty()) return new String[0];
        return JsonParser.parseString(encoded).getAsJsonArray().asList().stream()
                .map(BookUi::component)
                .toArray(String[]::new);
    }
}
