package com.eli.townsfolk.gametest;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.ResidentRoutePreview;
import com.eli.townsfolk.client.VillageDebugOverlay;
import com.eli.townsfolk.client.WatchDisplay;
import com.eli.townsfolk.client.screen.HomePickerScreen;
import com.eli.townsfolk.client.screen.PenScreen;
import com.eli.townsfolk.client.screen.TownsfolkInfoScreen;
import com.eli.townsfolk.client.screen.WikiScreen;
import com.eli.townsfolk.client.screen.book.VillageOverviewScreen;
import com.eli.townsfolk.client.screen.book.WatchOptionsScreen;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.guard.GuardPatrolGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.google.gson.JsonObject;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.FastColor.ABGR32;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Drives the public client controls against a local server in a dedicated development world. */
@EventBusSubscriber(modid = "townsfolk", value = Dist.CLIENT)
public final class ResidentButtonsClient {
    private static final String WORLD = "Resident controls", NAME = "Матвей";
    private static final String PEN_NAME = "Северный коровник";
    private static final UUID VILLAGE = new UUID(776, 17), RESIDENT = new UUID(776, 18);
    private static final BlockPos START = new BlockPos(2, 64, 0), END = START.offset(8, 0, 0);
    private static final BlockPos FARM = new BlockPos(-4, 64, 3);
    private static final BlockPos PEN = new BlockPos(6, 64, 3);
    private static final String FLAT_NAME = "Квартира у сада";
    private static final BlockPos FLAT = new BlockPos(0, 64, 9),
            NEW_BED = FLAT.south(3),
            OLD_BED = NEW_BED.west(5);
    private static final boolean WATCH = Boolean.getBoolean("townsfolk.verifyWatch");

    private record WatchPage(String next, String capture) {}

    private static final WatchPage[] WATCH_TOUR = {
        new WatchPage("village.upgrade.ui.safety", "overview"),
        new WatchPage("village.safety.guards", "summary"),
        new WatchPage("village.safety.patrols", "guards"),
        new WatchPage("village.safety.defenders", "patrols"),
        new WatchPage("village.safety.supplies", "defenders"),
        new WatchPage("village.safety.court", "supplies"),
        new WatchPage("village.safety.laws", "court"),
        new WatchPage("village.upgrade.ui.economy", "laws"),
        new WatchPage("village.book.eco.budget", null),
        new WatchPage("village.book.eco.sites", "budget"),
        new WatchPage("village.book.eco.tariffs", "services"),
        new WatchPage("village.upgrade.ui.policies", "tariffs"),
        new WatchPage("village.upgrade.ui.map", "policies"),
        new WatchPage("village.book.watchLayer", null),
        new WatchPage("selectGuard", null),
        new WatchPage("village.watch.role.general", null),
        new WatchPage("village.book.calendar", "watch"),
        new WatchPage("village.upgrade.ui.residents", "calendar"),
        new WatchPage(null, "people")
    };

    private enum Step {
        WORLD,
        LOGIN,
        WATCH_PAGES,
        WATCH_PREVIEW,
        WATCH_ENABLE,
        WATCH_DISABLE,
        WATCH_TRACES,
        WATCH_OPTIONS,
        WATCH_RETURN,
        WATCH_DISCARD,
        WATCH_SAVE,
        WATCH_SAVE_RESULT,
        WATCH_WORLD,
        WATCH_PLAN,
        WATCH_FINISH,
        MEMORIAL,
        PAPER,
        NEWS,
        LAWN,
        AISLE,
        GRAVE_BOOK,
        GRAVE_PREVIEW,
        GRAVE_CONFIRM,
        GRAVE_CAPTURE,
        GRAVE_WORLD,
        BATH,
        ROBE_MAN,
        ROBE_WOMAN,
        ELDERS,
        STREET_OPENING,
        STREET_ANSWER,
        PROFILE,
        MAP,
        BACK,
        TIMETABLE,
        STATS,
        CHAT,
        CHAT_REPLY,
        CHAT_FOLLOW_UP,
        CARD,
        PICK_HOME,
        PREVIEW_HOME,
        PINNED,
        MOVED,
        ROUTE,
        BOOK,
        RESIDENTS,
        DEBUG,
        BOUNDS,
        ROUTES,
        PERIMETER,
        HIDE,
        PERFORMANCE,
        BACK_PERFORMANCE,
        RETURN_DEBUG,
        SEARCH,
        ROW,
        SELECTED,
        RESTORE_HOME,
        UNPINNED,
        AUTO,
        WALLET,
        PATH,
        PREPARE_PROJECTION,
        WORLD_BUTTON,
        PROJECT,
        CLEAR,
        RESPONSE,
        EXPANDED,
        RESTORED,
        TREE,
        BRANCH,
        WIDE_BRANCH,
        TREE_ZOOM,
        ARCHIVE,
        REFOCUS,
        DOSSIER,
        WIKI,
        RETURN,
        TOUR,
        CITY_FIND,
        CITY_SELECT,
        CITY_OPEN,
        CITY_CHECK,
        FIND_BLOCK,
        BLOCK_ROW,
        LEVEL_ONE,
        LEVEL_TWO,
        LEVEL_MAP,
        LEVEL_BACK,
        FIND_FARM,
        FARM_ROW,
        FIELD_RULE,
        FIELD_PICK,
        FIELD_SAVED,
        FIND_PEN,
        PEN_ROW,
        RENAME,
        NAME_ENTRY,
        RENAMED,
        OPEN_PEN,
        EDIT_PEN,
        SAVED,
        WIKI_ITEM,
        WAIT_REPORT,
        CHECK_REPORT,
        DONE
    }

    private static Screen recorded;
    private static JsonObject paper;
    private static Step step = Step.WORLD;

    private record Visit(int page, String key) {}

    private static int visit;
    private static int stop;
    private static final BuildingType[] SERVICES = {
        BuildingType.LIBRARY, BuildingType.HOSPITAL, BuildingType.BANK
    };
    private static final Visit[] TOUR = {
        new Visit(2, "village.upgrade.ui.vacancies"),
        new Visit(8, "village.book.places.wanted"),
        new Visit(8, "village.upgrade.ui.stocks"),
        new Visit(4, "village.book.eco.stores"),
        new Visit(4, "village.upgrade.ui.economy"),
        new Visit(5, "village.book.eco.days7"),
        new Visit(5, "village.book.eco.sales"),
        new Visit(5, "village.book.eco.days30"),
        new Visit(5, "village.book.eco.people"),
        new Visit(5, "village.book.eco.budget"),
        new Visit(5, "village.upgrade.ui.events"),
        new Visit(6, "village.book.calendar"),
        new Visit(7, "village.book.dates.festivals"),
        new Visit(7, "village.upgrade.ui.safety"),
        new Visit(10, "village.upgrade.ui.policies"),
        new Visit(9, "village.upgrade.ui.overview"),
        new Visit(0, "village.upgrade.ui.residents")
    };
    // Driven on the integrated server only. The test officer has other AI disabled.
    private static GuardPatrolGoal watchGoal;
    private static int ticks;
    private static Object previousFrame;
    private static long[] earlierRoute;
    private static int receivedAt;
    private static boolean checkedProjection;
    private static CompletableFuture<Void> task = CompletableFuture.completedFuture(null);

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) throws ReflectiveOperationException {
        if (!Boolean.getBoolean("townsfolk.verifyResidentButtons") || step == Step.DONE) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) mc.getToasts().clear();
        if (++ticks > 1800)
            throw new AssertionError("Resident UI timed out at " + step + ", screen=" + mc.screen);
        if (!task.isDone()) return;
        task.join();
        if (mc.getOverlay() != null || ticks < 3) return;
        // Client ticks can run in batches. The book rebuilds its click targets at render time.
        if (mc.screen instanceof VillageOverviewScreen screen) {
            Object frame = field(VillageOverviewScreen.class, screen, "frame");
            if (frame == null || frame == previousFrame) return;
        }
        switch (step) {
            case WORLD -> {
                if (mc.screen == null) return;
                mc.options.pauseOnLostFocus = false;
                var language = mc.getLanguageManager();
                language.setSelected("ru_ru");
                language.onResourceManagerReload(mc.getResourceManager());
                advance(Step.LOGIN);
                if (mc.getLevelSource().levelExists(WORLD)) {
                    mc.createWorldOpenFlows()
                            .openWorld(
                                    WORLD,
                                    () -> {
                                        throw new AssertionError("Could not open fixture world");
                                    });
                } else {
                    mc.createWorldOpenFlows()
                            .createFreshLevel(
                                    WORLD,
                                    new LevelSettings(
                                            WORLD,
                                            GameType.CREATIVE,
                                            false,
                                            Difficulty.PEACEFUL,
                                            true,
                                            new GameRules(),
                                            WorldDataConfiguration.DEFAULT),
                                    new WorldOptions(776, false, false),
                                    access ->
                                            access.registryOrThrow(Registries.WORLD_PRESET)
                                                    .getHolderOrThrow(WorldPresets.FLAT)
                                                    .value()
                                                    .createWorldDimensions(),
                                    mc.screen);
                }
            }
            case LOGIN -> {
                if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null)
                    return;
                if (mc.screen != null) return;
                var server = mc.getSingleplayerServer();
                if (WATCH) {
                    var id = mc.player.getUUID();
                    task =
                            server.submit(
                                    () -> {
                                        var player = server.getPlayerList().getPlayer(id);
                                        prepare(player);
                                        player.setItemInHand(
                                                InteractionHand.MAIN_HAND,
                                                ModItems.VILLAGE_LEDGER.toStack());
                                    });
                    advance(Step.BOOK);
                    return;
                }
                task =
                        server.submit(
                                () -> {
                                    // Stop the previous run's village simulation before the
                                    // extended screenshot tour.
                                    VillageSavedData.get(server.overworld())
                                            .villages
                                            .remove(VILLAGE);
                                });
                var sample =
                        com.google.gson.JsonParser.parseString(
                                        """
                    {"name":"Варвара Соколова","day":127,"age":81,"level":4,"care":2,"cared":129,
                     "cards":[{"role":"self","name":"Варвара Соколова","label":"Пекарь","skin":1,"female":true,"born":46},
                              {"role":"bereaved","name":"Матвей Соколов","female":false}],
                     "epitaph":"В её доме всегда хватало хлеба для соседей.",
                     "memories":["Угощала свежим хлебом после ярмарки."]}
                    """)
                                .getAsJsonObject();
                com.eli.townsfolk.client.screen.MemorialScreen.show(sample);
                advance(Step.MEMORIAL);
            }
            case MEMORIAL -> {
                if (ticks < 10) return;
                require(
                        mc.screen instanceof com.eli.townsfolk.client.screen.MemorialScreen,
                        "Memorial failed to open");
                screenshot(mc, "ce-memorial.png");
                mc.screen.onClose();
                var server = mc.getSingleplayerServer();
                task =
                        server.submit(
                                () -> {
                                    var town = new Village(VILLAGE, "Греймур", BlockPos.ZERO);
                                    town.record(
                                            com.eli.townsfolk.village.Calendar.day(
                                                    server.overworld()),
                                            com.eli.townsfolk.village.community.VillageEvent.Kind
                                                    .FESTIVAL,
                                            Component.literal("На площади открылась ярмарка."));
                                    paper =
                                            com.eli.townsfolk.village.book.Gazette.issue(
                                                    server.overworld(), town);
                                });
                advance(Step.PAPER);
            }
            case PAPER -> {
                if (mc.screen == null)
                    mc.setScreen(new com.eli.townsfolk.client.screen.GazetteScreen(null, paper));
                if (!ready(mc.screen, "village.gazette.chronicle")) return;
                click(mc.screen, "village.gazette.chronicle");
                advance(Step.NEWS);
            }
            case NEWS -> {
                if (ticks < 10 || !ready(mc.screen, "village.gazette.fiction")) return;
                screenshot(mc, "ce-news.png");
                click(mc.screen, "village.gazette.fiction");
                mc.screen.onClose();
                Townsfolk.LOGGER.info("RESIDENT_UI_PASS memorial and town chronicle");
                mc.options.hideGui = true;
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () ->
                                        com.eli.townsfolk.village.culture.ChurchyardPreview.setUp(
                                                server.getPlayerList().getPlayer(id)));
                advance(Step.LAWN);
            }
            case LAWN -> {
                if (ticks < 45 || !mc.player.isSpectator()) return;
                screenshot(mc, "ce-churchyard.png");
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () ->
                                        server.getPlayerList()
                                                .getPlayer(id)
                                                .teleportTo(
                                                        server.overworld(),
                                                        -36,
                                                        -59.55,
                                                        -8,
                                                        -90,
                                                        14));
                advance(Step.AISLE);
            }
            case AISLE -> {
                if (ticks < 18) return;
                screenshot(mc, "ce-aisle.png");
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () ->
                                        com.eli.townsfolk.village.culture.ChurchyardPreview
                                                .startPreview(
                                                        server.getPlayerList().getPlayer(id)));
                advance(Step.GRAVE_BOOK);
            }
            case GRAVE_BOOK -> {
                if (ticks < 8) return;
                mc.options.hideGui = false;
                var screen =
                        new VillageOverviewScreen(
                                com.eli.townsfolk.village.culture.ChurchyardPreview.report, 3);
                var site = VillageOverviewScreen.class.getDeclaredField("selectedBuilding");
                site.setAccessible(true);
                site.set(
                        screen,
                        com.eli.townsfolk.village.culture.ChurchyardPreview.yard.framePos.asLong());
                mc.setScreen(screen);
                advance(Step.GRAVE_PREVIEW);
            }
            case GRAVE_PREVIEW, GRAVE_CONFIRM -> {
                boolean reviewing = step == Step.GRAVE_CONFIRM;
                if (reviewing && VillageDebugOverlay.count(8) < 12) return;
                String key = reviewing ? "village.graves.cancel" : "village.graves.preview";
                boolean clipped =
                        mc.screen.children().stream()
                                .anyMatch(
                                        w ->
                                                w instanceof Button b
                                                        && b.visible
                                                        && b.getMessage()
                                                                .getString()
                                                                .equals(
                                                                        Component.translatable(key)
                                                                                .getString())
                                                        && b.getHeight() < 18);
                if (clipped || !ready(mc.screen, key)) {
                    int width = (int) field(VillageOverviewScreen.class, mc.screen, "logicalW");
                    int height = (int) field(VillageOverviewScreen.class, mc.screen, "logicalH");
                    float scale = (float) field(VillageOverviewScreen.class, mc.screen, "scale");
                    require(
                            mc.screen.mouseScrolled(
                                    width * .37 * scale,
                                    (height - 60) * scale,
                                    0,
                                    clipped ? -.125 : -1),
                            "Missing graveyard control " + key);
                    previousFrame = field(VillageOverviewScreen.class, mc.screen, "frame");
                    return;
                }
                if (!reviewing) {
                    click(mc.screen, key);
                    advance(Step.GRAVE_CONFIRM);
                    return;
                }
                require(
                        ready(mc.screen, "village.graves.grave_apply")
                                && ready(mc.screen, "village.graves.grave_refresh"),
                        "No approval for complete layout and style update");
                advance(Step.GRAVE_CAPTURE);
            }
            case GRAVE_CAPTURE -> {
                // Let the last visible terrain tiles reach the book before capturing its map.
                if (ticks < 20) return;
                screenshot(mc, "ce-grave-book.png");
                click(mc.screen, "village.debug.world");
                advance(Step.GRAVE_WORLD);
            }
            case GRAVE_WORLD -> {
                if (ticks < 20) return;
                require(
                        mc.screen == null && VillageDebugOverlay.count(8) >= 12,
                        "Graveyard projection disappeared on exit");
                screenshot(mc, "ce-grave-preview.png");
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS grave plan, protected reservations and persistent world overlay");
                VillageDebugOverlay.clear();
                mc.options.hideGui = true;
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () -> {
                                    var player = server.getPlayerList().getPlayer(id);
                                    com.eli.townsfolk.village.culture.ChurchyardPreview.endPreview(
                                            player);
                                    CityLifePreview.setUp(player, true);
                                });
                advance(Step.BATH);
            }
            case BATH -> {
                if (ticks < 48) return;
                CityLifePreview.verify(mc, true);
                screenshot(mc, "ce-bath.png");
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () ->
                                        CityLifePreview.portrait(
                                                server.getPlayerList().getPlayer(id), false));
                advance(Step.ROBE_MAN);
            }
            case ROBE_MAN -> {
                if (ticks < 25) return;
                screenshot(mc, "ce-bath-male.png");
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () ->
                                        CityLifePreview.portrait(
                                                server.getPlayerList().getPlayer(id), true));
                advance(Step.ROBE_WOMAN);
            }
            case ROBE_WOMAN -> {
                if (ticks < 25) return;
                screenshot(mc, "ce-bath-female.png");
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () ->
                                        CityLifePreview.setUp(
                                                server.getPlayerList().getPlayer(id), false));
                advance(Step.ELDERS);
            }
            case ELDERS -> {
                if (ticks < 48) return;
                CityLifePreview.verify(mc, false);
                screenshot(mc, "ce-library.png");
                mc.options.hideGui = false;
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () -> {
                                    var player = server.getPlayerList().getPlayer(id);
                                    prepare(player);
                                    var level = player.serverLevel();
                                    var first = (TownsfolkEntity) level.getEntity(RESIDENT);
                                    var second = ModEntities.TOWNSFOLK.get().create(level);
                                    second.setUUID(new UUID(776, 19));
                                    second.setFolkName("Лидия");
                                    second.setFemale(true);
                                    second.setVillageId(VILLAGE);
                                    second.setNoAi(true);
                                    second.moveTo(2.5, 64, 2.5, 180, 0);
                                    level.addFreshEntity(second);
                                    first.setChat(second.getUUID(), 180);
                                    second.setChat(first.getUUID(), 180);
                                    first.setAction(TownsfolkEntity.Action.CHAT);
                                    second.setAction(TownsfolkEntity.Action.CHAT);
                                    player.teleportTo(level, -3.5, 64, 1.5, -90, -7);
                                    com.eli.townsfolk.network.resident.StreetTalkPayload.say(
                                            first,
                                            second,
                                            80,
                                            Component.translatable("village.street.meal"));
                                });
                advance(Step.STREET_OPENING);
            }
            case STREET_OPENING, STREET_ANSWER -> {
                if (ticks < 20) return;
                int visible =
                        (int)
                                field(
                                        com.eli.townsfolk.client.render.StreetTalk.class,
                                        null,
                                        "nearest");
                var speaker = mc.level.getEntity(visible);
                boolean opening = step == Step.STREET_OPENING;
                require(
                        speaker != null
                                && speaker.getUUID().equals(opening ? RESIDENT : new UUID(776, 19)),
                        "Street subtitle missing or displayed over the wrong resident");
                screenshot(mc, opening ? "street-opening.png" : "street-answer.png");
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () -> {
                                    var first =
                                            (TownsfolkEntity)
                                                    server.overworld().getEntity(RESIDENT);
                                    var second =
                                            (TownsfolkEntity)
                                                    server.overworld().getEntity(new UUID(776, 19));
                                    if (opening) {
                                        com.eli.townsfolk.network.resident.StreetTalkPayload.say(
                                                second,
                                                first,
                                                80,
                                                Component.translatable("village.street.hungry"));
                                    } else {
                                        second.discard();
                                        first.setChat(null, 0);
                                        first.setAction(TownsfolkEntity.Action.IDLE);
                                        server.getPlayerList()
                                                .getPlayer(id)
                                                .teleportTo(
                                                        server.overworld(), -.5, 64, .5, -90, 0);
                                    }
                                });
                advance(opening ? Step.STREET_ANSWER : Step.PROFILE);
            }
            case PROFILE -> {
                if (mc.screen != null || mc.player == null || mc.gameMode == null) return;
                for (var entity : mc.level.entitiesForRendering()) {
                    if (!RESIDENT.equals(entity.getUUID())) continue;
                    if (ticks < 12 || ((TownsfolkEntity) entity).getThought() != Thought.NEEDS_TOOL)
                        return;
                    if (mc.crosshairPickEntity != entity) {
                        mc.player.lookAt(
                                net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                                entity.getEyePosition());
                        return;
                    }
                    screenshot(mc, "resident-thought.png");
                    mc.gameMode.interact(mc.player, entity, InteractionHand.MAIN_HAND);
                    require(
                            mc.screen instanceof TownsfolkInfoScreen,
                            "Interaction did not open the resident card");
                    click(mc.screen, "village.upgrade.ui.focus");
                    advance(Step.MAP);
                    return;
                }
            }
            case MAP -> {
                require(
                        mc.screen != null
                                && mc.screen.getTitle().getString().contains(NAME)
                                && mc.screen.getClass().getSimpleName().equals("ResidentMapScreen"),
                        "Focus did not open the selected resident's map");
                if (ticks < 8 || field(mc.screen.getClass(), mc.screen, "ui") == null) return;
                checkTerrain(mc, "resident-map.png");
                click(mc.screen, "gui.back");
                advance(Step.BACK);
            }
            case BACK -> {
                require(
                        mc.screen instanceof TownsfolkInfoScreen,
                        "Back did not restore the resident card");
                if (!ready(mc.screen, "village.profile.move")) return;
                click(mc.screen, "village.profile.routine");
                advance(Step.TIMETABLE);
            }
            case TIMETABLE -> {
                if (!renderedCard(mc.screen, "ROUTINE")) return;
                click(mc.screen, "village.profile.sheet");
                advance(Step.STATS);
            }
            case STATS -> {
                if (!renderedCard(mc.screen, "SHEET")) return;
                click(mc.screen, "village.profile.talk");
                advance(Step.CHAT);
            }
            case CHAT -> {
                if (!renderedCard(mc.screen, "TALK") || ticks < 4) return;
                require(
                        ((List<?>) field(TownsfolkInfoScreen.class, mc.screen, "history"))
                                .isEmpty(),
                        "Opening the conversation sent a greeting without a player choice");
                click(mc.screen, "village.talk.ask.greeting");
                advance(Step.CHAT_REPLY);
            }
            case CHAT_REPLY, CHAT_FOLLOW_UP -> {
                if (!renderedCard(mc.screen, "TALK")
                        || ticks < 6
                        || (int) field(TownsfolkInfoScreen.class, mc.screen, "waitTicks") != 0)
                    return;
                require(ticks < 100, "Timed out waiting for a real reply");
                int turns =
                        ((List<?>) field(TownsfolkInfoScreen.class, mc.screen, "history")).size();
                if (step == Step.CHAT_REPLY) {
                    require(turns == 1, "Missing first conversation turn");
                    if (!ready(mc.screen, "village.talk.ask.work")) return;
                    click(mc.screen, "village.talk.ask.work");
                    advance(Step.CHAT_FOLLOW_UP);
                    return;
                }
                require(turns == 2, "A follow-up replaced the first answer");
                screenshot(mc, "resident-dialogue.png");
                Townsfolk.LOGGER.info("RESIDENT_UI_PASS greeting and work follow-up with history");
                click(mc.screen, "village.profile.overview");
                advance(Step.CARD);
            }
            case CARD -> {
                if (!renderedCard(mc.screen, "OVERVIEW") || ticks < 8) return;
                var profile = (JsonObject) field(TownsfolkInfoScreen.class, mc.screen, "row");
                require(
                        profile.get("bedX").getAsInt() == OLD_BED.getX(),
                        "Resident card lost the previous bed");
                checkTerrain(mc, "resident-profile.png");
                click(mc.screen, "village.profile.move");
                advance(Step.PICK_HOME);
            }
            case PICK_HOME -> {
                require(
                        mc.screen instanceof HomePickerScreen,
                        "No housing picker from the resident card");
                var choice =
                        mc.screen.children().stream()
                                .filter(Button.class::isInstance)
                                .map(Button.class::cast)
                                .filter(
                                        b ->
                                                b.visible
                                                        && b.active
                                                        && b.getMessage()
                                                                .getString()
                                                                .contains(FLAT_NAME))
                                .findFirst();
                if (choice.isEmpty()) return;
                require(
                        !ready(mc.screen, "village.housing.confirm"),
                        "Picker allowed confirmation before selecting a home");
                var button = choice.get();
                press(mc.screen, button.getX() + 20, button.getY() + 12, "available apartment");
                advance(Step.PREVIEW_HOME);
            }
            case PREVIEW_HOME -> {
                if (!ready(mc.screen, "village.housing.confirm") || ticks < 7) return;
                screenshot(mc, "resident-housing.png");
                var server = mc.getSingleplayerServer();
                task =
                        server.submit(
                                () ->
                                        require(
                                                OLD_BED.equals(
                                                        VillageSavedData.get(server.overworld())
                                                                .villages
                                                                .get(VILLAGE)
                                                                .bedOf(RESIDENT)),
                                                "Previewing the apartment moved the resident before confirmation"));
                advance(Step.PINNED);
            }
            case PINNED -> {
                click(mc.screen, "village.housing.confirm");
                advance(Step.MOVED);
            }
            case MOVED -> {
                if (mc.screen instanceof HomePickerScreen) {
                    if (!ready(mc.screen, "village.housing.restore")) return;
                    click(mc.screen, "gui.back");
                    return;
                }
                require(
                        mc.screen instanceof TownsfolkInfoScreen,
                        "Picker did not restore the resident card");
                var profile = (JsonObject) field(TownsfolkInfoScreen.class, mc.screen, "row");
                if (!profile.has("manualHome")) return;
                require(
                        profile.get("manualHome").getAsLong() == FLAT.asLong()
                                && profile.get("bedX").getAsInt() == NEW_BED.getX(),
                        "Card did not reflect the pinned apartment");
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS resident tabs, preview, confirm apartment and refresh card");
                click(mc.screen, "village.upgrade.ui.show_route");
                require(mc.screen == null, "Route button did not return to the world");
                advance(Step.ROUTE);
            }
            case ROUTE -> {
                var points = (long[]) field(ResidentRoutePreview.class, null, "points");
                if (points == null || !Arrays.stream(points).anyMatch(p -> p == END.asLong()))
                    return;
                require(
                        (boolean) field(ResidentRoutePreview.class, null, "projected"),
                        "Missing route in the world");
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS card opened local map, restored card and received server route");
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () ->
                                        server.getPlayerList()
                                                .getPlayer(id)
                                                .setItemInHand(
                                                        InteractionHand.MAIN_HAND,
                                                        ModItems.VILLAGE_LEDGER.toStack()));
                advance(Step.BOOK);
            }
            case BOOK -> {
                if (!mc.player.getMainHandItem().is(ModItems.VILLAGE_LEDGER.get())) return;
                mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                advance(WATCH ? Step.WATCH_PAGES : Step.RESIDENTS);
            }
            case WATCH_PAGES -> {
                if (ticks < 10) {
                    // Park only the test client's pointer. GLFW can ignore warps in a background
                    // window.
                    for (String axis : List.of("xpos", "ypos")) {
                        var coordinate =
                                net.minecraft.client.MouseHandler.class.getDeclaredField(axis);
                        coordinate.setAccessible(true);
                        coordinate.setDouble(mc.mouseHandler, 1);
                    }
                }
                if (!(mc.screen instanceof VillageOverviewScreen) || ticks < 15) return;
                var page = WATCH_TOUR[visit];
                if (("patrols".equals(page.capture()) || "overview".equals(page.capture()))
                        && ticks < 50) return;
                if ("watch".equals(page.capture()))
                    require(
                            ready(mc.screen, "village.watch.role.sword"),
                            "Server did not confirm the role change");
                if (visit >= 1 && visit <= 7) {
                    var safety = field(VillageOverviewScreen.class, mc.screen, "safety");
                    require(
                            (int) field(VillageOverviewScreen.class, mc.screen, "tab") == 10
                                    && (int) field(safety.getClass(), safety, "section")
                                            == visit - 1,
                            "Did not reach Safety > " + page.capture());
                    if ("patrols".equals(page.capture())) {
                        var data =
                                (JsonObject) field(VillageOverviewScreen.class, mc.screen, "data");
                        require(
                                data.getAsJsonArray("patrolRoutes").size() == 3
                                        && data.getAsJsonArray("residents")
                                                        .get(0)
                                                        .getAsJsonObject()
                                                        .get("watchRoute")
                                                        .getAsInt()
                                                == 1,
                                "Named patrol or its officer missing on the client");
                    }
                }
                visit++;
                if (page.capture() != null) screenshot(mc, "ce-" + page.capture() + ".png");
                if ("patrols".equals(page.capture())) {
                    var editor = field(VillageOverviewScreen.class, mc.screen, "patrol");
                    require(
                            "valid".equals(field(editor.getClass(), editor, "status")),
                            "Route preview did not pass");
                    require(
                            ((List<?>) field(editor.getClass(), editor, "legs")).size() == 6,
                            "Missing patrol legs");
                    clickLabel(mc.screen, "↓");
                    advance(Step.WATCH_DISCARD);
                    return;
                }
                if ("guards".equals(page.capture())) {
                    click(mc.screen, "village.safety.deployment");
                    advance(Step.WATCH_PREVIEW);
                    return;
                }
                if ("selectGuard".equals(page.next())) {
                    firstRow(mc.screen, "");
                } else if ("village.book.watchLayer".equals(page.next())) {
                    var map = field(VillageOverviewScreen.class, mc.screen, "map");
                    if (!(boolean) field(map.getClass(), map, "showWatch"))
                        click(mc.screen, page.next());
                } else if (page.next() != null) {
                    click(mc.screen, page.next());
                }
                advance(visit < WATCH_TOUR.length ? Step.WATCH_PAGES : Step.WATCH_FINISH);
            }
            case WATCH_PREVIEW -> {
                if (ticks < 8 || !ready(mc.screen, "village.safety.distribute")) return;
                var data = (JsonObject) field(VillageOverviewScreen.class, mc.screen, "data");
                require(
                        !data.getAsJsonArray("watchDeployment").isEmpty(),
                        "Active guard missing from preview");
                screenshot(mc, "ce-watch-deployment.png");
                click(mc.screen, "village.safety.distribute");
                advance(Step.WATCH_ENABLE);
            }
            case WATCH_ENABLE -> {
                if (ticks < 10 || !ready(mc.screen, "village.safety.endDistribution")) return;
                click(mc.screen, "village.safety.endDistribution");
                advance(Step.WATCH_DISABLE);
            }
            case WATCH_DISABLE -> {
                if (ticks < 10 || !ready(mc.screen, "village.safety.distribute")) return;
                var server = mc.getSingleplayerServer();
                task =
                        server.submit(
                                () -> {
                                    var guard =
                                            (TownsfolkEntity)
                                                    server.overworld().getEntity(RESIDENT);
                                    guard.setNoAi(true);
                                    guard.getNavigation().stop();
                                });
                click(mc.screen, "gui.back");
                advance(Step.WATCH_TRACES);
            }
            case WATCH_TRACES -> {
                if (!ready(mc.screen, "village.watch.trace")) return;
                Townsfolk.LOGGER.info("WATCH_UI_PASS previewed and toggled automatic deployment");
                click(mc.screen, "village.watch.trace");
                advance(Step.WATCH_OPTIONS);
            }
            case WATCH_OPTIONS -> {
                if (ticks < 12) return;
                require(mc.screen instanceof WatchOptionsScreen, "Watch settings did not open");
                screenshot(mc, "ce-watch-settings.png");
                for (var setting : WatchDisplay.values()) {
                    String key =
                            "village.patrol." + setting.name().toLowerCase(java.util.Locale.ROOT);
                    boolean before = setting.enabled();
                    click(mc.screen, key);
                    require(
                            setting.enabled() != before,
                            "Watch setting did not change: " + setting);
                    click(mc.screen, key);
                    require(
                            setting.enabled() == before,
                            "Watch setting did not revert: " + setting);
                }
                click(mc.screen, "gui.back");
                advance(Step.WATCH_RETURN);
            }
            case WATCH_RETURN -> {
                if (ticks < 15) return;
                require(
                        mc.screen instanceof VillageOverviewScreen,
                        "Watch settings did not return to the book");
                var safety = field(VillageOverviewScreen.class, mc.screen, "safety");
                require(
                        (int) field(safety.getClass(), safety, "section") == 1,
                        "Watch settings lost the guard profile");
                click(mc.screen, "village.safety.patrols");
                advance(Step.WATCH_PAGES);
            }
            case WATCH_DISCARD -> {
                if (ticks < 7) return;
                var book = mc.screen;
                book.onClose();
                require(
                        mc.screen instanceof net.minecraft.client.gui.screens.ConfirmScreen,
                        "Lost dirty patrol without confirming");
                mc.screen.keyPressed(256, 0, 0);
                require(mc.screen == book, "Did not restore patrol draft");
                advance(Step.WATCH_SAVE);
            }
            case WATCH_SAVE -> {
                if (ticks < 15) return;
                click(mc.screen, "village.patrol.save");
                advance(Step.WATCH_SAVE_RESULT);
            }
            case WATCH_SAVE_RESULT -> {
                var editor = field(VillageOverviewScreen.class, mc.screen, "patrol");
                if (!"saved".equals(field(editor.getClass(), editor, "status"))) {
                    if (ticks > 150)
                        throw new AssertionError(
                                "Server rejected route: "
                                        + field(editor.getClass(), editor, "status"));
                    return;
                }
                click(mc.screen, "village.safety.defenders");
                advance(Step.WATCH_PAGES);
            }
            case WATCH_FINISH -> {
                if (ticks < 14) return;
                var server = mc.getSingleplayerServer();
                var playerId = mc.player.getUUID();
                task =
                        server.submit(
                                () -> {
                                    var village =
                                            VillageSavedData.get(server.overworld())
                                                    .villages
                                                    .get(VILLAGE);
                                    var guard =
                                            (TownsfolkEntity)
                                                    server.overworld().getEntity(RESIDENT);
                                    require(
                                            village.watch
                                                    .orders(RESIDENT)
                                                    .points()
                                                    .getFirst()
                                                    .equals(WatchStreetFixture.loop().get(1)),
                                            "Reordered points not committed");
                                    watchGoal =
                                            WatchStreetFixture.inspect(
                                                    server.getPlayerList().getPlayer(playerId),
                                                    village,
                                                    guard);
                                });
                mc.setScreen(null);
                mc.gui.getChat().clearMessages(false);
                VillageDebugOverlay.observe(VILLAGE, RESIDENT);
                advance(Step.WATCH_WORLD);
            }
            case WATCH_WORLD -> {
                if (ticks < 40 || VillageDebugOverlay.count(9) != 1) return;
                screenshot(mc, "ce-world.png");
                WatchDisplay.PLAN.toggle();
                var server = mc.getSingleplayerServer();
                var playerId = mc.player.getUUID();
                task =
                        server.submit(
                                () -> {
                                    var viewer = server.getPlayerList().getPlayer(playerId);
                                    viewer.teleportTo(viewer.serverLevel(), -13, 84, -10, -54, 54);
                                });
                advance(Step.WATCH_PLAN);
            }
            case WATCH_PLAN -> {
                if (ticks < 130) {
                    task =
                            mc.getSingleplayerServer()
                                    .submit(
                                            () -> {
                                                watchGoal.tick();
                                            });
                    return;
                }
                var overlay = Class.forName("com.eli.townsfolk.client.WatchOverlay");
                var guards = (List<?>) field(overlay, null, "patrols");
                require(guards.size() == 1, "More than one guard in patrol frame");
                var observed = (net.minecraft.nbt.CompoundTag) guards.getFirst();
                var plans = observed.getList("plan", net.minecraft.nbt.Tag.TAG_LONG_ARRAY);
                require(plans.size() == 6, "Expected six checked streets, got " + plans.size());
                for (int i = 0; i < plans.size(); i++) {
                    var leg = plans.getLongArray(i);
                    for (int k = 1; k < leg.length; k++)
                        require(
                                BlockPos.of(leg[k - 1]).distSqr(BlockPos.of(leg[k])) <= 3,
                                "Disconnected street nodes");
                }
                screenshot(mc, "ce-plan.png");
                WatchDisplay.PLAN.toggle();
                VillageDebugOverlay.clear();
                Townsfolk.LOGGER.info(
                        "WATCH_UI_PASS all seven safety sections, watch settings, named patrol, budget, services, tariffs, policies and guard orders");
                advance(Step.DONE);
                mc.stop();
            }
            case RESIDENTS -> {
                if (!(mc.screen instanceof VillageOverviewScreen)) return;
                if (!checkedProjection) {
                    click(mc.screen, "village.debug.title");
                    advance(Step.DEBUG);
                } else advance(Step.RETURN_DEBUG);
            }
            case DEBUG -> {
                if (!ready(mc.screen, "village.debug.bounds")) return;
                click(mc.screen, "village.debug.bounds");
                advance(Step.BOUNDS);
            }
            case BOUNDS -> {
                if (!VillageDebugOverlay.enabled() || VillageDebugOverlay.count(0) <= 0) return;
                click(mc.screen, "village.debug.routes");
                advance(Step.ROUTES);
            }
            case ROUTES -> {
                if (VillageDebugOverlay.count(1) <= 0 || ticks < 8) return;
                require(
                        VillageDebugOverlay.count(0) > 0,
                        "Showing routes cleared building boundaries");
                click(mc.screen, "village.debug.territory");
                advance(Step.PERIMETER);
            }
            case PERIMETER -> {
                if (VillageDebugOverlay.count(7) == 0 || ticks < 8) return;
                require(
                        VillageDebugOverlay.count(0) > 0 && VillageDebugOverlay.count(1) > 0,
                        "Perimeter cleared other layers");
                screenshot(mc, "village-debug.png");
                click(mc.screen, "village.debug.clear");
                advance(Step.HIDE);
            }
            case HIDE -> {
                if (VillageDebugOverlay.enabled()) return;
                require(
                        VillageDebugOverlay.count(0) == 0 && VillageDebugOverlay.count(1) == 0,
                        "Disabled debug retained geometry");
                click(mc.screen, "village.debug.performance");
                advance(Step.PERFORMANCE);
            }
            case PERFORMANCE -> {
                if (!ready(mc.screen, "village.perf.record") || ticks < 8) return;
                screenshot(mc, "village-performance.png");
                if ("1".equals(System.getenv("TOWNSFOLK_TEST_PROFILE"))) recorded = mc.screen;
                click(mc.screen, "village.perf.record");
                advance(Step.BACK_PERFORMANCE);
            }
            case BACK_PERFORMANCE -> {
                if (mc.screen instanceof com.eli.townsfolk.client.screen.PerformanceScreen) {
                    if (ticks < 8 || ready(mc.screen, "village.perf.record")) return;
                    require(
                            mc.screen.children().stream()
                                    .anyMatch(
                                            w ->
                                                    w instanceof Button b
                                                            && b.visible
                                                            && b.getMessage()
                                                                    .getString()
                                                                    .matches(".*[0-9]+.*")),
                            "The profiler did not start");
                    click(mc.screen, "gui.back");
                    return;
                }
                if (!ready(mc.screen, "village.debug.performance")) return;
                click(mc.screen, "gui.back");
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS debug layers loaded boundaries and routes, then cleared both");
                advance(Step.RETURN_DEBUG);
            }
            case RETURN_DEBUG -> {
                require(
                        mc.screen instanceof VillageOverviewScreen,
                        "Debug did not return to the ledger");
                click(mc.screen, "village.upgrade.ui.residents");
                advance(Step.SEARCH);
            }
            case SEARCH -> {
                search(mc.screen, NAME);
                advance(Step.ROW);
            }
            case ROW -> {
                firstRow(mc.screen, NAME);
                advance(Step.SELECTED);
            }
            case SELECTED -> {
                require(
                        RESIDENT.toString()
                                .equals(
                                        field(
                                                VillageOverviewScreen.class,
                                                mc.screen,
                                                "selectedResident")),
                        "Book selected another resident");
                if (checkedProjection) {
                    advance(Step.CLEAR);
                    return;
                }
                var person = dossier(mc.screen);
                require(
                        person.has("manualHome")
                                && person.get("manualHome").getAsLong() == FLAT.asLong(),
                        "Ledger missed pinned apartment");
                click(mc.screen, "village.profile.move");
                advance(Step.RESTORE_HOME);
            }
            case RESTORE_HOME -> {
                require(mc.screen instanceof HomePickerScreen, "No picker from the ledger");
                if (!ready(mc.screen, "village.housing.restore")) return;
                click(mc.screen, "village.housing.restore");
                advance(Step.UNPINNED);
            }
            case UNPINNED -> {
                if ((int) field(HomePickerScreen.class, mc.screen, "waiting") > 0
                        || ready(mc.screen, "village.housing.restore")) return;
                require(
                        !(boolean) field(HomePickerScreen.class, mc.screen, "pinned"),
                        "Server did not release pinned apartment");
                click(mc.screen, "gui.back");
                advance(Step.AUTO);
            }
            case AUTO -> {
                var person = dossier(mc.screen);
                if (person.has("manualHome")) return;
                require(
                        person.has("dwelling")
                                && person.get("dwelling").getAsLong() == FLAT.asLong(),
                        "Switching back to automatic placement unexpectedly evicted the resident");
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS restored automatic housing in the book and kept the existing bed");
                clickWallet(mc.screen);
                advance(Step.WALLET);
            }
            case WALLET -> {
                dossier(mc.screen);
                var residents = field(VillageOverviewScreen.class, mc.screen, "residents");
                require(
                        (boolean) field(residents.getClass(), residents, "wallet"),
                        "Wallet did not expand in the dossier");
                Townsfolk.LOGGER.info("RESIDENT_UI_PASS wallet opened without leaving the dossier");
                earlierRoute = (long[]) field(ResidentRoutePreview.class, null, "points");
                click(mc.screen, "village.upgrade.ui.show_route");
                advance(Step.PATH);
            }
            case PATH -> {
                var points = (long[]) field(ResidentRoutePreview.class, null, "points");
                if (points == null || points == earlierRoute) return;
                require(
                        Arrays.stream(points).anyMatch(p -> p == END.asLong()),
                        "The ledger received an unexpected route");
                var row = dossier(mc.screen);
                require(
                        !(boolean) field(ResidentRoutePreview.class, null, "projected"),
                        "Dossier route leaked into world");
                var path = row.getAsJsonArray("path");
                require(path != null && !path.isEmpty(), "The dossier has no route on its map");
                var end = path.get(path.size() - 1).getAsJsonArray();
                require(
                        end.get(0).getAsInt() == END.getX()
                                && end.get(1).getAsInt() == END.getZ()
                                && end.get(2).getAsInt() == END.getY(),
                        "Wrong destination on dossier map");
                receivedAt = mc.getSingleplayerServer().getTickCount();
                advance(Step.PREPARE_PROJECTION);
            }
            case PREPARE_PROJECTION -> {
                // Starting a second request depends on elapsed server ticks since the first reply.
                var server = mc.getSingleplayerServer();
                if (server.getTickCount() - receivedAt < 7) return;
                task =
                        server.submit(
                                () -> {
                                    var resident =
                                            (TownsfolkEntity)
                                                    server.overworld().getEntity(RESIDENT);
                                    var navigation = resident.getNavigation();
                                    navigation.stop();
                                    require(
                                            navigation.moveTo(navigation.createPath(END, 0), .5)
                                                    && resident.activeRoute() != null,
                                            "Could not prepare the separate world projection route");
                                });
                advance(Step.WORLD_BUTTON);
            }
            case WORLD_BUTTON -> {
                dossier(mc.screen);
                click(mc.screen, "village.book.worldRoute");
                advance(Step.PROJECT);
            }
            case PROJECT -> {
                if (mc.screen != null) return;
                require(
                        (boolean) field(ResidentRoutePreview.class, null, "projected"),
                        "Missing route from ledger world button");
                Townsfolk.LOGGER.info("RESIDENT_UI_PASS separate world route button");
                checkedProjection = true;
                var server = mc.getSingleplayerServer();
                task =
                        server.submit(
                                () ->
                                        ((TownsfolkEntity) server.overworld().getEntity(RESIDENT))
                                                .getNavigation()
                                                .stop());
                advance(Step.BOOK);
            }
            case CLEAR -> {
                if (ticks < 10)
                    return; // Give the server's five-tick action cooldown time to expire.
                click(mc.screen, "village.upgrade.ui.show_route");
                advance(Step.RESPONSE);
            }
            case RESPONSE -> {
                var row = dossier(mc.screen);
                if ((int) field(VillageOverviewScreen.class, mc.screen, "noRouteUntil") <= 0)
                    return;
                require(
                        !row.has("path") && !row.has("targetX"),
                        "The dossier still shows an old route");
                var points = (long[]) field(ResidentRoutePreview.class, null, "points");
                require(
                        points == null || points.length == 0,
                        "Previous route survived an empty server reply");
                click(mc.screen, "village.book.expand");
                advance(Step.EXPANDED);
            }
            case EXPANDED -> {
                require(
                        (int) field(VillageOverviewScreen.class, mc.screen, "tab") == 1,
                        "Expand did not open the full map");
                require(
                        RESIDENT.toString()
                                .equals(
                                        field(
                                                VillageOverviewScreen.class,
                                                mc.screen,
                                                "selectedResident")),
                        "Map lost selection");
                clickLabel(
                        mc.screen,
                        "← " + Component.translatable("village.upgrade.ui.residents").getString());
                advance(Step.RESTORED);
            }
            case RESTORED -> {
                dossier(mc.screen);
                var search = (EditBox) field(VillageOverviewScreen.class, mc.screen, "search");
                require(
                        search.getValue().equals(NAME),
                        "Returning from the full map lost the resident query");
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS ledger received and cleared the dossier route, then opened the full map and restored selection and search");
                advance(Step.TREE);
            }
            case TREE -> {
                String title = Component.translatable("village.book.people.tree").getString();
                if (mc.screen.children().stream()
                        .noneMatch(
                                w ->
                                        w instanceof Button b
                                                && b.visible
                                                && b.active
                                                && b.getMessage().getString().equals(title))) {
                    int width = (int) field(VillageOverviewScreen.class, mc.screen, "logicalW");
                    int height = (int) field(VillageOverviewScreen.class, mc.screen, "logicalH");
                    float scale = (float) field(VillageOverviewScreen.class, mc.screen, "scale");
                    require(
                            mc.screen.mouseScrolled(
                                    width * .37 * scale, (height - 60) * scale, 0, -1),
                            "The genealogy action was missing from the profile");
                    previousFrame = field(VillageOverviewScreen.class, mc.screen, "frame");
                    return;
                }
                clickLabel(mc.screen, title);
                advance(Step.BRANCH);
            }
            case BRANCH, REFOCUS -> {
                var branch = treeReport(mc.screen);
                if (branch == null) return;
                require(
                        branch.get("page").getAsInt() == -1
                                && branch.get("person").getAsString().equals(RESIDENT.toString())
                                && !branch.getAsJsonArray("cards").isEmpty(),
                        "Server did not return this resident's family tree");
                if (step == Step.BRANCH) {
                    if (ticks < 6 || !ready(mc.screen, "village.book.people.treeCenter")) return;
                    wideBranch(branch);
                    advance(Step.WIDE_BRANCH);
                } else {
                    click(mc.screen, "village.book.people.treeBack");
                    advance(Step.DOSSIER);
                }
            }
            case WIDE_BRANCH -> {
                if (ticks < 6) return;
                screenshot(mc, "resident-tree.png");
                clickLabel(mc.screen, "+");
                advance(Step.TREE_ZOOM);
            }
            case TREE_ZOOM -> {
                if (ticks < 5) return;
                click(mc.screen, "village.book.people.treeCenter");
                click(mc.screen, "village.book.people.archive");
                advance(Step.ARCHIVE);
            }
            case ARCHIVE -> {
                var archive = treeReport(mc.screen);
                if (archive == null) return;
                require(
                        archive.get("page").getAsInt() == 0 && archive.has("cards"),
                        "Archive request failed");
                click(mc.screen, "village.book.people.treeBack");
                advance(Step.REFOCUS);
            }
            case DOSSIER -> {
                dossier(mc.screen);
                var search = (EditBox) field(VillageOverviewScreen.class, mc.screen, "search");
                require(
                        treeReport(mc.screen) == null && search.getValue().equals(NAME),
                        "Lost the original dossier or search on return from family tree");
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS family tree, archive and return to the same dossier");
                click(mc.screen, "village.wiki.short");
                advance(Step.WIKI);
            }
            case WIKI -> {
                require(mc.screen instanceof WikiScreen, "Wiki failed to open");
                var search = (EditBox) field(WikiScreen.class, mc.screen, "search");
                for (String article :
                        List.of("square", "bulletin", "furniture", "assign_home", "debug_layers")) {
                    String title =
                            net.minecraft.network.chat.Component.translatable(
                                            "village.wiki." + article)
                                    .getString();
                    search.setValue(title);
                    var hits = (List<?>) field(WikiScreen.class, mc.screen, "matches");
                    require(
                            !hits.isEmpty()
                                    && field(hits.getFirst().getClass(), hits.getFirst(), "title")
                                            .equals(title),
                            "Missing handbook article " + article);
                }
                search.setValue(Profession.CHEESEMAKER.displayName.getString());
                require(
                        !((List<?>) field(WikiScreen.class, mc.screen, "matches")).isEmpty(),
                        "Profession search failed");
                mc.screen.onClose();
                advance(Step.RETURN);
            }
            case RETURN -> {
                require(
                        mc.screen instanceof VillageOverviewScreen,
                        "Wiki failed to return to ledger");
                advance(Step.TOUR);
            }
            case TOUR -> {
                if (visit < TOUR.length) {
                    Visit current = TOUR[visit++];
                    require(
                            (int) field(VillageOverviewScreen.class, mc.screen, "tab")
                                    == current.page(),
                            "Wrong page before " + current.key());
                    // The economic subpage and the people tab can have the same localized label.
                    if (current.key().equals("village.book.eco.people")) {
                        String name = Component.translatable(current.key()).getString();
                        var people =
                                mc.screen.children().stream()
                                        .filter(Button.class::isInstance)
                                        .map(Button.class::cast)
                                        .filter(
                                                b ->
                                                        b.visible
                                                                && b.active
                                                                && b.getY() > 34
                                                                && b.getMessage()
                                                                        .getString()
                                                                        .equals(name))
                                        .findFirst()
                                        .orElseThrow();
                        press(
                                mc.screen,
                                people.getX() + 10,
                                people.getY() + 7,
                                "personal accounts");
                    } else click(mc.screen, current.key());
                    advance(Step.TOUR);
                    return;
                }
                dossier(mc.screen);
                var query = (EditBox) field(VillageOverviewScreen.class, mc.screen, "search");
                require(query.getValue().equals(NAME), "Tab switching cleared the resident search");
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS all ten tabs, chart periods, market, personal accounts, budget, festivals and policies");
                click(mc.screen, "village.upgrade.ui.buildings");
                advance(Step.CITY_FIND);
            }
            case CITY_FIND -> {
                search(mc.screen, SERVICES[stop].displayName.getString());
                advance(Step.CITY_SELECT);
            }
            case CITY_SELECT -> {
                firstRow(mc.screen, SERVICES[stop].displayName.getString());
                advance(Step.CITY_OPEN);
            }
            case CITY_OPEN -> {
                if (ticks < 12) return;
                var name =
                        switch (stop) {
                            case 0 ->
                                    Component.translatable("village.library.children").getString()
                                            + " · "
                                            + Component.translatable("options.on").getString();
                            case 1 -> Component.translatable("village.health.policy").getString();
                            default -> Component.translatable("village.bank.settings").getString();
                        };
                var button =
                        mc.screen.children().stream()
                                .filter(Button.class::isInstance)
                                .map(Button.class::cast)
                                .filter(
                                        b ->
                                                b.visible
                                                        && b.active
                                                        && b.getHeight() >= 17
                                                        && b.getMessage().getString().equals(name))
                                .findFirst();
                if (button.isEmpty()) {
                    int width = (int) field(VillageOverviewScreen.class, mc.screen, "logicalW");
                    int height = (int) field(VillageOverviewScreen.class, mc.screen, "logicalH");
                    float scale = (float) field(VillageOverviewScreen.class, mc.screen, "scale");
                    require(
                            ticks < 45
                                    && mc.screen.mouseScrolled(
                                            width * .37 * scale, (height - 60) * scale, 0, -.5),
                            "Missing " + name);
                    return;
                }
                clickLabel(mc.screen, name);
                advance(Step.CITY_CHECK);
            }
            case CITY_CHECK -> {
                if (ticks < 18) return;
                if (stop == 0) {
                    var server = mc.getSingleplayerServer();
                    task =
                            server.submit(
                                    () -> {
                                        var library =
                                                VillageSavedData.get(server.overworld())
                                                        .villages
                                                        .get(VILLAGE)
                                                        .buildingsOf(BuildingType.LIBRARY)
                                                        .getFirst();
                                        require(
                                                library.library.open(8000, false)
                                                        && !library.library.open(8000, true),
                                                "Server ignored the child access setting");
                                    });
                }
                screenshot(mc, "ce-settings-" + SERVICES[stop].key() + ".png");
                Townsfolk.LOGGER.info("RESIDENT_UI_PASS settings {}", SERVICES[stop]);
                advance(++stop < SERVICES.length ? Step.CITY_FIND : Step.FIND_BLOCK);
            }
            case FIND_BLOCK -> {
                search(mc.screen, "Сталинка");
                advance(Step.BLOCK_ROW);
            }
            case BLOCK_ROW -> {
                firstRow(mc.screen, "Сталинка");
                advance(Step.LEVEL_ONE);
            }
            case LEVEL_ONE -> {
                var map = field(VillageOverviewScreen.class, mc.screen, "map");
                require(
                        Integer.valueOf(64).equals(field(map.getClass(), map, "mapFloor")),
                        "Apartment block didn't open its entrance floor");
                clickLabel(mc.screen, "▲");
                advance(Step.LEVEL_TWO);
            }
            case LEVEL_TWO -> {
                var map = field(VillageOverviewScreen.class, mc.screen, "map");
                require(
                        Integer.valueOf(67).equals(field(map.getClass(), map, "mapFloor")),
                        "Floor up lost local storey");
                net.minecraft.client.Screenshot.grab(
                        mc.gameDirectory,
                        "apartments.png",
                        mc.getMainRenderTarget(),
                        message -> {});
                click(mc.screen, "village.book.expand");
                advance(Step.LEVEL_MAP);
            }
            case LEVEL_MAP -> {
                var map = field(VillageOverviewScreen.class, mc.screen, "map");
                require(
                        Integer.valueOf(67).equals(field(map.getClass(), map, "mapFloor")),
                        "Expansion lost floor");
                clickLabel(mc.screen, "▼");
                advance(Step.LEVEL_BACK);
            }
            case LEVEL_BACK -> {
                var map = field(VillageOverviewScreen.class, mc.screen, "map");
                require(
                        Integer.valueOf(64).equals(field(map.getClass(), map, "mapFloor")),
                        "Floor down lost local storey");
                clickLabel(
                        mc.screen,
                        "← " + Component.translatable("village.upgrade.ui.buildings").getString());
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS stacked apartments, local floor switching and full map");
                advance(Step.FIND_FARM);
            }
            case FIND_FARM -> {
                search(mc.screen, BuildingType.FARM.displayName.getString());
                advance(Step.FARM_ROW);
            }
            case FARM_ROW -> {
                firstRow(mc.screen, BuildingType.FARM.displayName.getString());
                advance(Step.FIELD_RULE);
            }
            case FIELD_RULE -> {
                require(
                        Long.valueOf(FARM.asLong())
                                .equals(
                                        field(
                                                VillageOverviewScreen.class,
                                                mc.screen,
                                                "selectedBuilding")),
                        "Wrong field");
                var open =
                        VillageOverviewScreen.class.getDeclaredMethod(
                                "chooseField", long.class, int.class);
                open.setAccessible(true);
                open.invoke(mc.screen, FARM.asLong(), 0);
                advance(Step.FIELD_PICK);
            }
            case FIELD_PICK -> {
                click(mc.screen, "village.harvest.mode.demand");
                advance(Step.FIELD_SAVED);
            }
            case FIELD_SAVED -> {
                if (ticks < 16) return;
                var server = mc.getSingleplayerServer();
                task =
                        server.submit(
                                () -> {
                                    var village =
                                            VillageSavedData.get(server.overworld())
                                                    .villages
                                                    .get(VILLAGE);
                                    var farm = village.buildings.get(FARM.asLong());
                                    require(
                                            farm.agriculture.get(0).mode()
                                                    == com.eli.townsfolk.village.farming
                                                            .AgriculturalFields.Mode.DEMAND,
                                            "Server lost sowing rule");
                                });
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS farm selection and sowing policy round trip");
                advance(Step.FIND_PEN);
            }
            case FIND_PEN -> {
                search(mc.screen, BuildingType.COWSHED.displayName.getString());
                advance(Step.PEN_ROW);
            }
            case PEN_ROW -> {
                firstRow(mc.screen, BuildingType.COWSHED.displayName.getString());
                advance(Step.RENAME);
            }
            case RENAME -> {
                require(
                        Long.valueOf(PEN.asLong())
                                .equals(
                                        field(
                                                VillageOverviewScreen.class,
                                                mc.screen,
                                                "selectedBuilding")),
                        "Wrong pen selected");
                click(mc.screen, "village.book.nameAction");
                advance(Step.NAME_ENTRY);
            }
            case NAME_ENTRY -> {
                require(
                        mc.screen != null
                                && mc.screen.getClass().getSimpleName().equals("BookNameScreen"),
                        "Building rename form did not open");
                var name =
                        mc.screen.children().stream()
                                .filter(EditBox.class::isInstance)
                                .map(EditBox.class::cast)
                                .findFirst()
                                .orElseThrow();
                press(
                        mc.screen,
                        name.getX() + 10,
                        name.getY() + name.getHeight() / 2.,
                        "building name");
                name.setValue(PEN_NAME);
                click(mc.screen, "gui.done");
                advance(Step.RENAMED);
            }
            case RENAMED -> {
                if (ticks < 8) return;
                require(
                        mc.screen instanceof VillageOverviewScreen,
                        "Rename did not return to the book");
                var server = mc.getSingleplayerServer();
                task =
                        server.submit(
                                () -> {
                                    var village =
                                            VillageSavedData.get(server.overworld())
                                                    .villages
                                                    .get(VILLAGE);
                                    require(
                                            PEN_NAME.equals(
                                                    village.buildings
                                                            .get(PEN.asLong())
                                                            .customName()),
                                            "Server did not save the building name");
                                });
                advance(Step.OPEN_PEN);
            }
            case OPEN_PEN -> {
                require(
                        Long.valueOf(PEN.asLong())
                                .equals(
                                        field(
                                                VillageOverviewScreen.class,
                                                mc.screen,
                                                "selectedBuilding")),
                        "Rename lost the pen selection");
                var data = (JsonObject) field(VillageOverviewScreen.class, mc.screen, "data");
                boolean updated =
                        data.getAsJsonArray("buildings").asList().stream()
                                .map(e -> e.getAsJsonObject())
                                .anyMatch(
                                        b ->
                                                b.get("id").getAsLong() == PEN.asLong()
                                                        && b.has("customName")
                                                        && PEN_NAME.equals(
                                                                b.get("customName").getAsString()));
                if (!updated) return;
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS custom building name saved on the server and received in the book");
                click(mc.screen, "village.pen.open");
                advance(Step.EDIT_PEN);
            }
            case EDIT_PEN -> {
                require(mc.screen instanceof PenScreen, "Pen screen failed to open");
                click(mc.screen, "+5");
                click(mc.screen, "village.pen.save");
                advance(Step.SAVED);
            }
            case SAVED -> {
                if (ticks < 16) return;
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () -> {
                                    var village =
                                            VillageSavedData.get(server.overworld())
                                                    .villages
                                                    .get(VILLAGE);
                                    require(
                                            village.buildings.get(PEN.asLong()).animalLimit == 17,
                                            "Server did not save new herd limit");
                                    server.getPlayerList()
                                            .getPlayer(id)
                                            .setItemInHand(
                                                    InteractionHand.MAIN_HAND,
                                                    ModItems.WIKI_BOOK.toStack());
                                });
                mc.screen.onClose();
                advance(Step.WIKI_ITEM);
            }
            case WIKI_ITEM -> {
                if (!mc.player.getMainHandItem().is(ModItems.WIKI_BOOK.get())) return;
                mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                require(
                        mc.screen instanceof WikiScreen,
                        "Using the handbook did not open the wiki");
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS handbook, profession search, herd policy saved on server and standalone book");
                if (recorded != null) {
                    mc.setScreen(recorded);
                    advance(Step.WAIT_REPORT);
                    return;
                }
                advance(Step.DONE);
                mc.stop();
            }
            case WAIT_REPORT -> {
                if (!ready(mc.screen, "village.perf.last")) return;
                click(mc.screen, "village.perf.last");
                advance(Step.CHECK_REPORT);
            }
            case CHECK_REPORT -> {
                if (ticks < 8) return;
                var report =
                        ((net.minecraft.nbt.CompoundTag)
                                        field(recorded.getClass(), recorded, "live"))
                                .getCompound("last");
                require(
                        report.getInt("samples") > 0
                                && report.getDouble("interval") > 0
                                && report.getIntArray("graph").length == 60,
                        "Incomplete minute profile");
                screenshot(mc, "village-performance-report.png");
                Townsfolk.LOGGER.info(
                        "RESIDENT_UI_PASS minute profile persisted while the monitor was closed");
                advance(Step.DONE);
                mc.stop();
            }
            case DONE -> {}
        }
    }

    private static void prepare(ServerPlayer player) {
        var level = player.serverLevel();
        CityLifePreview.clean(level);
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying = false;
        player.onUpdateAbilities();
        var hall = new BlockPos(0, 64, 3);
        level.getChunkAt(START);
        for (var entity :
                level.getEntitiesOfClass(
                        TownsfolkEntity.class,
                        new net.minecraft.world.phys.AABB(START).inflate(72),
                        f -> VILLAGE.equals(f.getVillageId()) && !RESIDENT.equals(f.getUUID())))
            entity.discard();
        for (int x = -12; x <= 15; x++)
            for (int z = -8; z <= 16; z++) {
                var floor =
                        z == 0 || x == 0
                                ? Blocks.OAK_PLANKS
                                : z > 6 && Math.abs(x) <= 8 ? Blocks.STONE : Blocks.GRASS_BLOCK;
                level.setBlock(new BlockPos(x, 63, z), floor.defaultBlockState(), 3);
            }
        player.teleportTo(level, -.5, 64, .5, -90, 0);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        Village village = new Village(VILLAGE, "Греймур", hall);
        village.claim(player.getUUID(), "Fixture owner");
        village.buildings.put(
                FARM.asLong(),
                new Building(
                        BuildingType.FARM,
                        FARM,
                        FARM,
                        Direction.NORTH,
                        new BoundingBox(FARM),
                        false));
        village.buildings.put(
                PEN.asLong(),
                new Building(
                        BuildingType.COWSHED,
                        PEN,
                        PEN,
                        Direction.NORTH,
                        new BoundingBox(PEN),
                        false));
        var entry = new BlockPos(-7, 64, 7);
        var shell =
                new Building(
                        BuildingType.APARTMENT_BLOCK,
                        entry,
                        entry,
                        Direction.NORTH,
                        new BoundingBox(-8, 63, 7, 8, 72, 16),
                        true);
        shell.rename("Сталинка");
        village.buildings.put(entry.asLong(), shell);
        for (int i = 0; i < 9; i++) {
            int y = 64 + 3 * (i / 3), x = -7 + 5 * (i % 3);
            var door = new BlockPos(x + 2, y, 9);
            var room =
                    new Building(
                            BuildingType.HOUSE_MEDIUM,
                            door,
                            door,
                            Direction.NORTH,
                            new BoundingBox(x, y, 9, x + 4, y + 2, 15),
                            true);

            if (i < 2) {
                BlockPos head = door.south(3);
                var state =
                        Blocks.RED_BED
                                .defaultBlockState()
                                .setValue(BedBlock.FACING, Direction.NORTH);
                level.setBlock(head.south(), state.setValue(BedBlock.PART, BedPart.FOOT), 3);
                level.setBlock(head, state.setValue(BedBlock.PART, BedPart.HEAD), 3);
                room.beds.add(head);
                room.rename(i == 1 ? FLAT_NAME : "Старая квартира");
            }
            village.buildings.put(door.asLong(), room);
        }
        village.officialsSpawned = true;
        village.lastOfficialCheck = Integer.MAX_VALUE;
        village.buildings.put(
                hall.asLong(),
                new Building(
                        BuildingType.TOWN_HALL,
                        hall,
                        hall,
                        Direction.NORTH,
                        new BoundingBox(hall),
                        true));
        for (int i = 0; i < SERVICES.length; i++) {
            BlockPos entrance = new BlockPos(-8 + i * 8, 64, -6);
            var service =
                    new Building(
                            SERVICES[i],
                            entrance,
                            entrance,
                            Direction.SOUTH,
                            BoundingBox.fromCorners(
                                    entrance.offset(-2, -1, -2), entrance.offset(2, 3, 0)),
                            true);
            var station = entrance.north(2);
            level.setBlock(
                    station,
                    (i == 0 ? Blocks.BOOKSHELF : i == 1 ? Blocks.BREWING_STAND : Blocks.LECTERN)
                            .defaultBlockState(),
                    3);
            service.workstations.add(station);
            level.setBlock(station.west(), Blocks.BARREL.defaultBlockState(), 3);
            service.containers.add(station.west());
            if (i == 1) {
                var state =
                        Blocks.RED_BED
                                .defaultBlockState()
                                .setValue(BedBlock.FACING, Direction.NORTH);
                level.setBlock(
                        station.east().south(), state.setValue(BedBlock.PART, BedPart.FOOT), 3);
                level.setBlock(station.east(), state.setValue(BedBlock.PART, BedPart.HEAD), 3);
                service.beds.add(station.east());
            }
            village.buildings.put(entrance.asLong(), service);
        }
        // The fixture is a manually surveyed village. Otherwise a periodic scan correctly removes
        // these short-lived buildings because this test world has no item frames.
        village.buildings.replaceAll(
                (id, b) -> {
                    var nbt = b.save();
                    nbt.put("markedAreas", BuildingZones.saveAreas(b.areas()));
                    nbt.put("entrances", BuildingZones.saveEntrances(b.entrances()));
                    return Building.load(nbt);
                });
        BuildingZones.refreshOwnership(village);
        VillageSavedData.get(level).villages.put(VILLAGE, village);
        var folk = (TownsfolkEntity) level.getEntity(RESIDENT);
        boolean fresh = folk == null;
        if (fresh) {
            folk = ModEntities.TOWNSFOLK.get().create(level);
            folk.setUUID(RESIDENT);
        }
        folk.moveTo(START.getX() + .5, 64, START.getZ() + .5, 90, 0);
        folk.setOnGround(true);
        // A disabled guard is correctly excluded from the available shift roster.
        folk.setNoAi(!WATCH);
        folk.setProfession(WATCH ? Profession.GUARD : Profession.FARMER);
        folk.setFemale(false);
        folk.setFolkName(NAME);
        folk.setSurname("Серов");
        folk.setVillageId(VILLAGE);
        folk.recover();
        folk.setHealth(folk.getMaxHealth());
        folk.feed(20);
        folk.think(Thought.NEEDS_TOOL, 600);
        if (fresh) level.addFreshEntity(folk);
        village.residentsCache = List.of(folk);
        village.bedOwners.put(OLD_BED.asLong(), RESIDENT);
        folk.setHomeBed(OLD_BED);
        village.noteResident(folk);
        if (WATCH) {
            WatchStreetFixture.build(level, village, folk);
        }
        require(
                folk.getNavigation().moveTo(folk.getNavigation().createPath(END, 0), .5),
                "Could not create fixture route");
    }

    private static JsonObject dossier(Screen screen) throws ReflectiveOperationException {
        require(screen instanceof VillageOverviewScreen, "Ledger route closed the book");
        require(
                (int) field(VillageOverviewScreen.class, screen, "tab") == 2,
                "Requesting a route left the resident dossier");
        require(
                RESIDENT.toString()
                        .equals(field(VillageOverviewScreen.class, screen, "selectedResident")),
                "Dossier lost selection");
        var data = (JsonObject) field(VillageOverviewScreen.class, screen, "data");
        for (var entry : data.getAsJsonArray("residents")) {
            var row = entry.getAsJsonObject();
            if (RESIDENT.toString().equals(row.get("id").getAsString())) return row;
        }
        throw new AssertionError("Resident missing from the ledger");
    }

    /** Display a large family without changing the saved roster used by the rest of the tour. */
    private static void wideBranch(JsonObject branch) {
        var cards = branch.getAsJsonArray("cards");
        var focus = cards.get(0).getAsJsonObject();
        String mother = new UUID(776, 100).toString(), father = new UUID(776, 101).toString();
        String wife = new UUID(776, 107).toString();
        focus.addProperty("mother", mother);
        focus.addProperty("father", father);
        focus.addProperty("born", 41);
        var names =
                List.of(
                        "Людмила",
                        "Александр",
                        "Владимир",
                        "Ирина",
                        "Елена",
                        "Николай",
                        "Денис",
                        "Ольга",
                        "Михаил",
                        "Нина");
        var roles =
                List.of(
                        "mother",
                        "father",
                        "brother",
                        "sister",
                        "sister",
                        "brother",
                        "brother",
                        "wife",
                        "son",
                        "daughter");
        for (int i = 0; i < names.size(); i++) {
            var p = new JsonObject();
            boolean female = List.of(0, 3, 4, 7, 9).contains(i);
            p.addProperty("id", new UUID(776, 100 + i).toString());
            p.addProperty("role", roles.get(i));
            p.addProperty("name", names.get(i) + (female ? " Серова" : " Серов"));
            p.addProperty("female", female);
            p.addProperty("skin", i % 4);
            p.add(
                    "label",
                    com.eli.townsfolk.text.Text.json(
                            (i >= 8
                                            ? Profession.CHILD
                                            : i % 2 == 0 ? Profession.FARMER : Profession.CHEF)
                                    .displayName(female)));
            p.addProperty("born", i < 2 ? i + 1 : i >= 8 ? 60 + i : 30 + i * 3);
            if (i >= 2 && i < 7 || i >= 8) {
                p.addProperty("mother", i >= 8 ? wife : mother);
                p.addProperty("father", i >= 8 ? RESIDENT.toString() : father);
            }
            cards.add(p);
        }
    }

    private static JsonObject treeReport(Screen screen) throws ReflectiveOperationException {
        var residents = field(VillageOverviewScreen.class, screen, "residents");
        var tree = field(residents.getClass(), residents, "tree");
        return (JsonObject) field(tree.getClass(), tree, "report");
    }

    private static void search(Screen screen, String query) throws ReflectiveOperationException {
        var box = (EditBox) field(VillageOverviewScreen.class, screen, "search");
        require(box.visible, "Search is hidden");
        press(screen, box.getX() + 7, box.getY() + box.getHeight() / 2., "search");
        require(box.isFocused(), "Search field did not gain focus");
        box.setValue(query);
    }

    private static void firstRow(Screen screen, String query) throws ReflectiveOperationException {
        var box = (EditBox) field(VillageOverviewScreen.class, screen, "search");
        require(box.getValue().equals(query), "The ledger lost the search query");
        int top = (int) field(VillageOverviewScreen.class, screen, "top");
        press(screen, box.getX() + 9, top + 10, "filtered row for " + query);
    }

    // The wallet is the green indicator at the right of BookResidents.identity, not a native
    // Button.
    private static void clickWallet(Screen screen) throws ReflectiveOperationException {
        int width = (int) field(VillageOverviewScreen.class, screen, "logicalW");
        int left = 8 + Math.clamp((width - 16) * 23 / 100, 158, 310) + 6;
        int panel = (width - 8 - left) * 48 / 100;
        int inset = Math.clamp(panel / 34, 7, 13);
        int portrait = Math.clamp((panel - inset * 2) / 8, 29, 44);
        press(screen, left + panel - inset - 12, 39 + inset + portrait + 16, "wallet");
    }

    private static boolean renderedCard(Screen screen, String tab)
            throws ReflectiveOperationException {
        require(
                screen instanceof TownsfolkInfoScreen
                        && tab.equals(field(TownsfolkInfoScreen.class, screen, "tab").toString()),
                "Resident tab did not open: " + tab);
        return field(TownsfolkInfoScreen.class, screen, "ui") != null;
    }

    private static boolean ready(Screen screen, String key) {
        String label = Component.translatable(key).getString();
        return screen != null
                && screen.children().stream()
                        .anyMatch(
                                w ->
                                        w instanceof Button b
                                                && b.visible
                                                && b.active
                                                && b.getMessage().getString().equals(label));
    }

    private static void screenshot(Minecraft mc, String name) {
        net.minecraft.client.Screenshot.grab(
                mc.gameDirectory, name, mc.getMainRenderTarget(), message -> {});
    }

    // The test world is grassy, including whole chunks sent at login. Checking the actual
    // frame catches the old black map even when the icons and route still render correctly.
    private static void checkTerrain(Minecraft mc, String name) {
        screenshot(mc, name);
        try (var image = net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int grass = 0;
            for (int y = 0; y < image.getHeight(); y += 4)
                for (int x = 0; x < image.getWidth(); x += 4) {
                    int pixel = image.getPixelRGBA(x, y);
                    if (Math.abs(ABGR32.red(pixel) - 116) <= 2
                            && Math.abs(ABGR32.green(pixel) - 163) <= 2
                            && Math.abs(ABGR32.blue(pixel) - 51) <= 2) grass++;
                }
            require(
                    grass > image.getWidth() * image.getHeight() / 3200,
                    "Missing grass terrain in " + name);
            Townsfolk.LOGGER.info("RESIDENT_UI_PASS {} contains {} grass samples", name, grass);
        }
    }

    private static void click(Screen screen, String key) throws ReflectiveOperationException {
        clickLabel(screen, Component.translatable(key).getString());
    }

    private static void clickLabel(Screen screen, String text) throws ReflectiveOperationException {
        Button button =
                screen.children().stream()
                        .filter(Button.class::isInstance)
                        .map(Button.class::cast)
                        .filter(
                                b ->
                                        b.visible
                                                && b.active
                                                && b.getMessage().getString().equals(text))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new AssertionError(
                                                "Missing or disabled " + text + " on " + screen));
        press(
                screen,
                button.getX() + button.getWidth() / 2.,
                button.getY() + button.getHeight() / 2.,
                text);
    }

    private static void press(Screen screen, double x, double y, String control)
            throws ReflectiveOperationException {
        boolean scaled =
                screen instanceof VillageOverviewScreen
                        || screen instanceof WatchOptionsScreen
                        || screen instanceof HomePickerScreen
                        || screen instanceof TownsfolkInfoScreen
                        || screen instanceof com.eli.townsfolk.client.screen.PerformanceScreen
                        || screen instanceof com.eli.townsfolk.client.screen.GazetteScreen
                        || screen.getClass().getSimpleName().equals("VillageDebugScreen");
        double scale = scaled ? (float) field(screen.getClass(), screen, "scale") : 1;
        require(screen.mouseClicked(x * scale, y * scale, 0), "Screen ignored click on " + control);
        if (Minecraft.getInstance().screen == screen) screen.mouseReleased(x * scale, y * scale, 0);
    }

    // The preview and ledger expose no public getters for the rendered selection, route or
    // empty-state label.
    private static Object field(Class<?> owner, Object instance, String name)
            throws ReflectiveOperationException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(instance);
    }

    private static void advance(Step next) throws ReflectiveOperationException {
        step = next;
        ticks = 0;
        previousFrame =
                Minecraft.getInstance().screen instanceof VillageOverviewScreen screen
                        ? field(VillageOverviewScreen.class, screen, "frame")
                        : null;
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
