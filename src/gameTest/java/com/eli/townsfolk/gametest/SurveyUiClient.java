package com.eli.townsfolk.gametest;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.block.PosterBlock;
import com.eli.townsfolk.client.SurveyOverlay;
import com.eli.townsfolk.client.screen.GazetteScreen;
import com.eli.townsfolk.client.screen.MissionBoardScreen;
import com.eli.townsfolk.client.screen.survey.SurveyEditorScreen;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.item.SurveySession;
import com.eli.townsfolk.network.survey.SurveyEdit;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** runSurveyUiClient drives the actual tool, translated screen controls and integrated server. */
@EventBusSubscriber(modid = "townsfolk", value = Dist.CLIENT)
public final class SurveyUiClient {
    private static final String WORLD = "Survey controls";
    private static final UUID VILLAGE = new UUID(776, 19);
    private static final BlockPos A = new BlockPos(5, 63, 5), B = new BlockPos(11, 65, 11);
    private static final BlockPos PITCH = new BlockPos(-1, 63, 7),
            BOARD = new BlockPos(-2, 64, 5),
            POSTER = new BlockPos(0, 65, 5);
    private static final BlockPos GATE = new BlockPos(8, 64, 11), BARREL = new BlockPos(6, 64, 6);
    private static final InteractionHand HAND = InteractionHand.MAIN_HAND;
    private static final AtomicInteger completed = new AtomicInteger();

    private enum Step {
        START,
        LOGIN,
        OPEN,
        TYPE,
        FIRST,
        INSPECT,
        RESUME,
        SECOND,
        AREAS,
        EDIT,
        DRAG,
        UNDO,
        TOP,
        HEIGHT_PICK,
        HEIGHT_MENU,
        RESTORE,
        ADD_GATE,
        GATE_PICK,
        DOORS,
        CHECK,
        ROUTES,
        RUN_CHECK,
        PREVIEW,
        PREVIEW_SHOT,
        RECHECK,
        SAVE,
        VERIFY,
        REOPEN,
        CATALOG,
        FIND,
        FOUND,
        EXISTING,
        NAME,
        RENAMED,
        REVIEW_EDIT,
        CHECK_EDIT,
        FINISH,
        PITCHES,
        MARK,
        MARK_WORLD,
        MARK_REVIEW,
        MARK_SAVE,
        BOARD_PREPARE,
        BOARD_OPEN,
        TODAY,
        WEEK,
        QUESTS,
        TAKE,
        DROP,
        PAPER,
        PIN,
        REPLY,
        BACK,
        READ_POSTER,
        VERIFY_POSTER,
        END,
        DONE
    }

    private static Step step = Step.START;
    private static int ticks, shots;
    private static CompletableFuture<Void> task = CompletableFuture.completedFuture(null);

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) throws ReflectiveOperationException {
        if (!Boolean.getBoolean("townsfolk.verifySurvey") || step == Step.DONE) return;
        Minecraft mc = Minecraft.getInstance();
        // Re-seeding an existing farm can unlock recipes. Keep those unrelated toasts out of
        // captures.
        if (mc.level != null) mc.getToasts().clear();
        if (++ticks > 1800)
            throw new AssertionError("Survey timed out at " + step + ", screen=" + mc.screen);
        if (!task.isDone()) return;
        task.join();
        if (mc.getOverlay() != null || ticks < 12) return;
        if (mc.screen != null
                && (mc.screen instanceof SurveyEditorScreen
                        || mc.screen.getClass().getSimpleName().equals("SurveyPickerScreen"))
                && mc.screen.children().stream().noneMatch(Button.class::isInstance)) return;
        switch (step) {
            case START -> {
                if (mc.screen == null) return;
                mc.options.pauseOnLostFocus = false;
                mc.options.tutorialStep = TutorialSteps.NONE;
                var language = mc.getLanguageManager();
                language.setSelected("ru_ru");
                language.onResourceManagerReload(mc.getResourceManager());
                var window = mc.getWindow();
                double dpi = (double) window.getWidth() / Math.max(1, window.getScreenWidth());
                window.setWindowed((int) Math.round(1600 / dpi), (int) Math.round(960 / dpi));
                mc.options.guiScale().set(2);
                mc.resizeDisplay();
                advance(Step.LOGIN);
                if (mc.getLevelSource().levelExists(WORLD)) {
                    mc.createWorldOpenFlows()
                            .openWorld(
                                    WORLD,
                                    () -> {
                                        throw new AssertionError("Could not open survey fixture");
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
                var server = mc.getSingleplayerServer();
                if (server == null || mc.level == null || mc.player == null) return;
                UUID id = mc.player.getUUID();
                task = server.submit(() -> prepare(server.getPlayerList().getPlayer(id)));
                advance(Step.OPEN);
            }
            case OPEN -> {
                if (mc.screen != null
                        || mc.player == null
                        || mc.gameMode == null
                        || mc.level == null
                        || !mc.player.getMainHandItem().is(ModItems.SURVEY_TOOL.get())
                        || !mc.level.getBlockState(GATE).is(Blocks.OAK_FENCE_GATE)) return;
                mc.gameMode.useItem(mc.player, HAND);
                advance(Step.TYPE);
            }
            case TYPE -> {
                if (mc.screen == null
                        || !mc.screen.getClass().getSimpleName().equals("SurveyPickerScreen"))
                    return;
                screenshot(mc, "01-picker");
                click(mc, BuildingType.FARM.displayName.getString());
                advance(Step.FIRST);
            }
            case FIRST -> {
                if (mc.screen != null) return;
                pick(mc, A);
                advance(Step.INSPECT);
            }
            case INSPECT -> {
                if (ticks < 20) return;
                screenshot(mc, "02-world");
                mc.gameMode.useItem(mc.player, HAND);
                advance(Step.RESUME);
            }
            case RESUME -> {
                if (!(mc.screen instanceof SurveyEditorScreen)) return;
                CompoundTag data = (CompoundTag) field(mc.screen, "data");
                require(
                        data.contains("corner") && data.getLong("corner") == A.asLong(),
                        "Menu lost corner A");
                screenshot(mc, "02b-pending");
                click(mc, tr("back_to_world"));
                advance(Step.SECOND);
            }
            case SECOND -> {
                pick(mc, B);
                advance(Step.AREAS);
            }
            case AREAS, HEIGHT_MENU, DOORS -> {
                require(mc.screen == null, "Picking a block unexpectedly opened " + mc.screen);
                mc.gameMode.useItem(mc.player, HAND);
                advance(
                        step == Step.AREAS
                                ? Step.EDIT
                                : step == Step.HEIGHT_MENU ? Step.RESTORE : Step.CHECK);
            }
            case EDIT -> {
                if (!(mc.screen instanceof SurveyEditorScreen)) return;
                if (!confirmedBox(mc, A, B)) return;
                Townsfolk.LOGGER.info(
                        "SURVEY_UI_PASS menu preserved first corner and resumed world selection");
                screenshot(mc, "03-areas");
                click(mc, tr("edit_plan"));
                advance(Step.DRAG);
            }
            case DRAG -> {
                screenshot(mc, "03b-edit");
                // The selected area is centered when edit mode opens. Drag it one block east.
                var screen = mc.screen;
                Object plan = field(screen, "plan"), box = field(plan, "view");
                double scale = (float) field(screen, "scale");
                double x = ((int) field(box, "x") + (int) field(box, "w") / 2.) * scale;
                double y = ((int) field(box, "y") + (int) field(box, "h") / 2.) * scale;
                double dx = (double) field(plan, "scale") * scale;
                require(
                        screen.mouseClicked(x, y, 0)
                                && screen.mouseDragged(x + dx, y, 0, dx, 0)
                                && screen.mouseReleased(x + dx, y, 0),
                        "Map did not accept a bounds correction");
                advance(Step.UNDO);
            }
            case UNDO -> {
                if (!confirmedBox(mc, A.east(), B.east())) return;
                click(mc, tr("undo"));
                advance(Step.TOP);
            }
            case TOP -> {
                if (!confirmedBox(mc, A, B)) return;
                Townsfolk.LOGGER.info(
                        "SURVEY_UI_PASS changed X/Z and restored the original world corners with undo");
                click(mc, tr("top", B.getY()));
                advance(Step.HEIGHT_PICK);
            }
            case HEIGHT_PICK -> {
                pick(mc, GATE);
                advance(Step.HEIGHT_MENU);
            }
            case RESTORE -> {
                if (!(mc.screen instanceof SurveyEditorScreen) || !confirmedBox(mc, A, B.below()))
                    return;
                click(mc, tr("undo"));
                advance(Step.ADD_GATE);
            }
            case ADD_GATE -> {
                if (!confirmedBox(mc, A, B)) return;
                Townsfolk.LOGGER.info(
                        "SURVEY_UI_PASS changed only the upper Y by world click and restored it");
                click(mc, "+ " + tr("add_door"));
                advance(Step.GATE_PICK);
            }
            case GATE_PICK -> {
                if (mc.screen != null) return;
                pick(mc, GATE);
                advance(Step.DOORS);
            }
            case CHECK -> {
                if (!(mc.screen instanceof SurveyEditorScreen)) return;
                require(
                        !mc.level.getBlockState(GATE).getValue(FenceGateBlock.OPEN),
                        "Survey toggled the gate");
                screenshot(mc, "04-doors");
                click(mc, "3  " + tr("paths"));
                advance(Step.ROUTES);
            }
            case ROUTES -> {
                require(SurveyOverlay.routes && SurveyOverlay.borders, "World overlays disabled");
                click(mc, tr("paths"));
                advance(Step.RUN_CHECK);
            }
            case RUN_CHECK -> {
                require(
                        !SurveyOverlay.routes && SurveyOverlay.borders,
                        "Route and border toggles coupled");
                screenshot(mc, "04b-routes");
                click(mc, tr("walk_all"));
                advance(Step.PREVIEW);
            }
            case PREVIEW -> {
                if (mc.screen != null) return;
                var field = SurveyOverlay.class.getDeclaredField("trails");
                field.setAccessible(true);
                if (((java.util.Deque<?>) field.get(null)).isEmpty()) return;
                require(SurveyOverlay.routes, "Preview did not enable route display");
                mc.player.setYRot(0);
                mc.player.setXRot(35);
                advance(Step.PREVIEW_SHOT);
            }
            case PREVIEW_SHOT -> {
                screenshot(mc, "04c-preview");
                Townsfolk.LOGGER.info(
                        "SURVEY_UI_PASS checked unsaved building, received paths, independent route toggle");
                mc.gameMode.useItem(mc.player, HAND);
                advance(Step.RECHECK);
            }
            case RECHECK -> {
                if (!(mc.screen instanceof SurveyEditorScreen)) return;
                click(mc, tr("check"));
                advance(Step.SAVE);
            }
            case SAVE -> {
                require(mc.screen instanceof SurveyEditorScreen, "Check closed the tool menu");
                CompoundTag data = (CompoundTag) field(mc.screen, "data");
                if (!data.contains("feedback")) return;
                require(
                        data.getString("feedback").isEmpty(),
                        "Server rejected fixture: " + data.getString("feedback"));
                require(
                        data.getInt("plots") > 0
                                && data.getLongArray("storagePositions").length == 1,
                        "Check did not find farm plots and barrel");
                screenshot(mc, "05-review");
                click(mc, tr("save"));
                advance(Step.VERIFY);
            }
            case VERIFY -> {
                if (mc.screen != null || completed.get() < shots) return;
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task = server.submit(() -> verify(server.getPlayerList().getPlayer(id)));
                advance(Step.REOPEN);
            }
            case REOPEN -> {
                Townsfolk.LOGGER.info(
                        "SURVEY_UI_PASS tool, type, world corners, gate, review and saved farm");
                mc.options.guiScale().set(3);
                mc.resizeDisplay();
                mc.gameMode.useItem(mc.player, HAND);
                advance(Step.CATALOG);
            }
            case CATALOG -> {
                if (mc.screen == null
                        || !mc.screen.getClass().getSimpleName().equals("SurveyPickerScreen"))
                    return;
                click(mc, tr("open_existing"));
                advance(Step.FIND);
            }
            case FIND -> {
                search(mc).setValue("ферм");
                advance(Step.FOUND);
            }
            case FOUND -> {
                click(mc, BuildingType.FARM.displayName.getString());
                advance(Step.EXISTING);
            }
            case EXISTING -> {
                if (!(mc.screen instanceof SurveyEditorScreen) || !confirmedBox(mc, A, B)) return;
                require(
                        ((CompoundTag) field(mc.screen, "data")).contains("edit"),
                        "Picker opened a blank draft");
                click(mc, Component.translatable("village.book.rename").getString());
                advance(Step.NAME);
            }
            case NAME -> {
                search(mc).setValue("Северная ферма");
                mc.screen.keyPressed(257, 0, 0);
                advance(Step.RENAMED);
            }
            case RENAMED -> {
                if (!(mc.screen instanceof SurveyEditorScreen) || !confirmedBox(mc, A, B)) return;
                require(
                        ((CompoundTag) field(mc.screen, "data"))
                                .getString("name")
                                .equals("Северная ферма"),
                        "Rename failed");
                screenshot(mc, "06-existing");
                click(mc, tr("check"));
                advance(Step.REVIEW_EDIT);
            }
            case REVIEW_EDIT -> {
                if (!confirmedBox(mc, A, B)) return;
                click(mc, tr("save"));
                advance(Step.CHECK_EDIT);
            }
            case CHECK_EDIT -> {
                if (mc.screen != null || completed.get() < shots) return;
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                task =
                        server.submit(
                                () -> {
                                    var player = server.getPlayerList().getPlayer(id);
                                    verify(player);
                                    var farms =
                                            VillageSavedData.get(player.serverLevel())
                                                    .villages
                                                    .get(VILLAGE)
                                                    .buildingsOf(BuildingType.FARM);
                                    require(
                                            farms.size() == 1
                                                    && farms.getFirst()
                                                            .customName()
                                                            .equals("Северная ферма"),
                                            "Resurvey duplicated the farm or lost its name");
                                });
                advance(Step.FINISH);
            }
            case FINISH -> {
                Townsfolk.LOGGER.info(
                        "SURVEY_UI_PASS found, renamed and resaved an existing building at a second GUI scale");
                mc.options.guiScale().set(2);
                mc.resizeDisplay();
                UUID id = mc.player.getUUID();
                var server = mc.getSingleplayerServer();
                task =
                        server.submit(
                                () -> {
                                    var player = server.getPlayerList().getPlayer(id);
                                    var level = player.serverLevel();
                                    var village = VillageSavedData.get(level).villages.get(VILLAGE);
                                    var plaza =
                                            BuildingZones.register(
                                                            level,
                                                            village,
                                                            BuildingType.TOWN_SQUARE,
                                                            null,
                                                            List.of(
                                                                    BoundingBox.fromCorners(
                                                                            PITCH.offset(-3, 0, -3),
                                                                            PITCH.offset(3, 0, 3))),
                                                            List.of())
                                                    .building();
                                    require(plaza != null, "Square was rejected");
                                    player.teleportTo(level, -.5, 64, 8.5, 180, 25);
                                    SurveySession.handle(
                                            player,
                                            new SurveyEdit(
                                                    "edit", VILLAGE, plaza.framePos.asLong(), 0));
                                    require(
                                            SurveySession.active(player),
                                            "Square editor not opened");
                                });
                advance(Step.PITCHES);
            }
            case PITCHES -> {
                if (!(mc.screen instanceof SurveyEditorScreen)) return;
                click(mc, "4  " + tr("stalls"));
                advance(Step.MARK);
            }
            case MARK -> {
                click(mc, tr("stall_place"));
                advance(Step.MARK_WORLD);
            }
            case MARK_WORLD -> {
                if (mc.screen != null) return;
                pick(mc, PITCH);
                advance(Step.MARK_REVIEW);
            }
            case MARK_REVIEW -> {
                mc.gameMode.useItem(mc.player, HAND);
                advance(Step.MARK_SAVE);
            }
            case MARK_SAVE -> {
                if (!(mc.screen instanceof SurveyEditorScreen)) return;
                CompoundTag data = (CompoundTag) field(mc.screen, "data");
                require(data.getLongArray("stallSpots").length == 1, "Pitch missing from plan");
                screenshot(mc, "07-square");
                click(mc, tr("check"));
                advance(Step.BOARD_PREPARE);
            }
            case BOARD_PREPARE -> {
                click(mc, tr("save"));
                advance(Step.BOARD_OPEN);
            }
            case BOARD_OPEN -> {
                if (mc.screen != null) return;
                UUID id = mc.player.getUUID();
                var server = mc.getSingleplayerServer();
                task =
                        server.submit(
                                () -> {
                                    var player = server.getPlayerList().getPlayer(id);
                                    var level = player.serverLevel();
                                    var village = VillageSavedData.get(level).villages.get(VILLAGE);
                                    require(
                                            village.buildingsOf(BuildingType.TOWN_SQUARE)
                                                    .getFirst()
                                                    .stallSpots
                                                    .equals(List.of(PITCH.above())),
                                            "Pitch lost on save");
                                    level.setBlockAndUpdate(
                                            BOARD,
                                            ModBlocks.MISSION_BOARD.get().defaultBlockState());
                                    level.setBlockAndUpdate(
                                            POSTER.north(), Blocks.OAK_PLANKS.defaultBlockState());
                                    require(
                                            PosterBlock.paste(
                                                    level,
                                                    POSTER,
                                                    Direction.SOUTH,
                                                    PosterBlock.NOTICE),
                                            "Poster not placed");
                                    player.setItemInHand(
                                            HAND, net.minecraft.world.item.ItemStack.EMPTY);
                                    var mission = new com.eli.townsfolk.village.mission.Mission();
                                    mission.title = Component.literal("Хлеб для ратуши");
                                    mission.want = net.minecraft.world.item.Items.BREAD;
                                    mission.count = 3;
                                    mission.reward = 200;
                                    mission.expires = Calendar.day(level) + 3;
                                    village.missions.clear();
                                    village.missions.add(mission);
                                });
                Townsfolk.LOGGER.info(
                        "SURVEY_UI_PASS marked and saved square through in-world clicks");
                advance(Step.TODAY);
            }
            case TODAY -> {
                if (!mc.player.getMainHandItem().isEmpty() || mc.level.getBlockState(BOARD).isAir())
                    return;
                pick(mc, BOARD);
                advance(Step.WEEK);
            }
            case WEEK -> {
                if (!(mc.screen instanceof MissionBoardScreen)) return;
                click(mc, Component.translatable("village.bulletin.week").getString());
                advance(Step.QUESTS);
            }
            case QUESTS -> {
                screenshot(mc, "08-board");
                click(mc, Component.translatable("village.bulletin.quests").getString());
                advance(Step.TAKE);
            }
            case TAKE -> {
                click(
                        mc,
                        Component.translatable("text.townsfolk.missionboardscreen.take.56806a")
                                .getString());
                advance(Step.DROP);
            }
            case DROP -> {
                click(
                        mc,
                        Component.translatable("text.townsfolk.missionboardscreen.return.24f096")
                                .getString());
                advance(Step.PAPER);
            }
            case PAPER -> {
                click(mc, Component.translatable("village.bulletin.play").getString());
                advance(Step.PIN);
            }
            case PIN -> {
                require(mc.screen instanceof GazetteScreen, "Missing newspaper");
                screenshot(mc, "09-gazette");
                click(mc, Component.translatable("village.gazette.read_reply").getString());
                advance(Step.REPLY);
            }
            case REPLY -> {
                require((boolean) field(mc.screen, "reply"), "Missing reader reply");
                screenshot(mc, "10-reply");
                click(mc, Component.translatable("village.gazette.next").getString() + " →");
                advance(Step.BACK);
            }
            case BACK -> {
                require(((int) field(mc.screen, "selected")) == 1, "Newspaper ignored page turn");
                mc.screen.onClose();
                advance(Step.READ_POSTER);
            }
            case READ_POSTER -> {
                require(
                        mc.screen instanceof MissionBoardScreen
                                && field(mc.screen, "tab").equals("quests"),
                        "Board lost selected page");
                mc.screen.onClose();
                advance(Step.VERIFY_POSTER);
            }
            case VERIFY_POSTER -> {
                pick(mc, POSTER);
                advance(Step.END);
            }
            case END -> {
                if (!(mc.screen instanceof GazetteScreen) || completed.get() < shots) return;
                Townsfolk.LOGGER.info(
                        "SURVEY_UI_PASS board, quest actions, gazette, return and direct poster");
                advance(Step.DONE);
                mc.stop();
            }
            case DONE -> {}
        }
    }

    private static EditBox search(Minecraft mc) {
        return mc.screen.children().stream()
                .filter(EditBox.class::isInstance)
                .map(EditBox.class::cast)
                .findFirst()
                .orElseThrow();
    }

    private static void pick(Minecraft mc, BlockPos pos) {
        require(
                mc.screen == null && !mc.level.getBlockState(pos).isAir(),
                "Missing world target " + pos);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, .49, 0), Direction.UP, pos, false);
        require(
                mc.gameMode.useItemOn(mc.player, HAND, hit).consumesAction(),
                "Tool ignored " + pos);
    }

    private static boolean confirmedBox(Minecraft mc, BlockPos min, BlockPos max)
            throws ReflectiveOperationException {
        CompoundTag data = (CompoundTag) field(mc.screen, "data");
        return data.contains("feedback")
                && ((List<?>) field(mc.screen, "areas"))
                        .equals(List.of(BoundingBox.fromCorners(min, max)));
    }

    private static String tr(String key, Object... args) {
        return Component.translatable("village.survey." + key, args).getString();
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        var field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void click(Minecraft mc, String text) throws ReflectiveOperationException {
        var screen = mc.screen;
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
        double scale = (float) field(screen, "scale");
        double x = (button.getX() + button.getWidth() / 2.) * scale;
        double y = (button.getY() + button.getHeight() / 2.) * scale;
        require(screen.mouseClicked(x, y, 0), "Screen ignored " + text);
        if (mc.screen == screen) screen.mouseReleased(x, y, 0);
    }

    private static void screenshot(Minecraft mc, String name) {
        shots++;
        Screenshot.grab(
                mc.gameDirectory,
                "survey-" + name + ".png",
                mc.getMainRenderTarget(),
                message -> {
                    Townsfolk.LOGGER.info("SURVEY_UI {}", message.getString());
                    completed.incrementAndGet();
                });
    }

    private static void prepare(ServerPlayer player) {
        var level = player.serverLevel();
        level.getChunkAt(A);
        level.setDayTime(1000);
        // Keep repeat runs independent even after a previous client timeout.
        for (String key :
                List.of(
                        "TownsfolkSurveyEditor",
                        "TownsfolkSurveyBase",
                        "TownsfolkSurveyDrafts",
                        "TownsfolkSurveyUndo",
                        "TownsfolkSurveyRedo")) player.getPersistentData().remove(key);
        for (int x = -6; x <= 22; x++)
            for (int z = -6; z <= 22; z++) {
                BlockPos p = new BlockPos(x, 63, z);
                level.setBlock(
                        p,
                        ((x == 8 && z > 5) || z == 13 ? Blocks.DIRT_PATH : Blocks.GRASS_BLOCK)
                                .defaultBlockState(),
                        3);
                if (x < 5 || x > 11 || z < 5 || z > 11) continue;
                if (x == 5 || x == 11 || z == 5 || z == 11) {
                    level.setBlock(
                            p.above(),
                            (p.above().equals(GATE) ? Blocks.OAK_FENCE_GATE : Blocks.OAK_FENCE)
                                    .defaultBlockState(),
                            3);
                } else if (x == 8 && z == 6) {
                    level.setBlock(p.below(), Blocks.CLAY.defaultBlockState(), 3);
                    level.setBlock(p, Blocks.WATER.defaultBlockState(), 3);
                } else if (x != 8 && !p.above().equals(BARREL)) {
                    level.setBlock(
                            p,
                            Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7),
                            3);
                    var crop = x == 10 ? Blocks.CARROTS : Blocks.WHEAT;
                    level.setBlock(
                            p.above(),
                            crop.defaultBlockState().setValue(CropBlock.AGE, x == 9 ? 4 : 7),
                            3);
                }
            }
        for (BlockPos tree :
                List.of(new BlockPos(3, 64, 4), new BlockPos(14, 64, 8), new BlockPos(1, 64, 11))) {
            for (int dy = 0; dy < 4; dy++)
                level.setBlock(tree.above(dy), Blocks.OAK_LOG.defaultBlockState(), 3);
            for (int dx = -2; dx <= 2; dx++)
                for (int dz = -2; dz <= 2; dz++) {
                    int r = dx * dx + dz * dz;
                    if (r > 5) continue;
                    for (int dy = 3; dy <= (r > 1 ? 4 : 5); dy++)
                        level.setBlock(
                                tree.offset(dx, dy, dz),
                                Blocks.OAK_LEAVES
                                        .defaultBlockState()
                                        .setValue(LeavesBlock.PERSISTENT, true),
                                3);
                }
        }
        for (int x : new int[] {7, 9})
            level.setBlock(new BlockPos(x, 65, 11), Blocks.LANTERN.defaultBlockState(), 3);
        level.setBlock(B, Blocks.LANTERN.defaultBlockState(), 3);
        level.setBlock(BARREL, Blocks.BARREL.defaultBlockState(), 3);
        player.teleportTo(level, 8.5, 64, 8.5, -45, 0);
        player.setItemInHand(HAND, ModItems.SURVEY_TOOL.toStack());
        BlockPos hall = new BlockPos(17, 64, 11);
        Village village = new Village(VILLAGE, "Mossmere", hall);
        village.claim(player.getUUID(), "Fixture owner");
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
        require(
                BuildingZones.register(
                                        level,
                                        village,
                                        BuildingType.TOWN_HALL,
                                        hall.asLong(),
                                        List.of(
                                                BoundingBox.fromCorners(
                                                        hall.offset(-1, -1, -1),
                                                        hall.offset(2, 2, 2))),
                                        List.of(new Building.Entrance(hall, Direction.NORTH)))
                                .building()
                        != null,
                "Could not mark hall");
        level.removeBlock(BOARD, false);
        level.removeBlock(POSTER, false);
        level.removeBlock(POSTER.north(), false);
        VillageSavedData.get(level).villages.put(VILLAGE, village);
    }

    private static void verify(ServerPlayer player) {
        var village = VillageSavedData.get(player.serverLevel()).villages.get(VILLAGE);
        var farm =
                village.buildings.values().stream()
                        .filter(b -> b.type == BuildingType.FARM)
                        .findFirst()
                        .orElseThrow();
        require(!SurveySession.active(player), "Save left an active survey");
        require(
                farm.areas().equals(List.of(BoundingBox.fromCorners(A, B))),
                "Saved corners differ from world selection");
        require(
                farm.entrances().size() == 1 && farm.entrances().getFirst().pos().equals(GATE),
                "Wrong entrance");
        require(
                !player.serverLevel().getBlockState(GATE).getValue(FenceGateBlock.OPEN),
                "Server activated the gate");
        require(
                !farm.workstations.isEmpty() && farm.containers.contains(BARREL),
                "Saved farm lost equipment");
    }

    private static void advance(Step next) {
        Townsfolk.LOGGER.info("Survey test step {}", next);
        ticks = 0;
        step = next;
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
