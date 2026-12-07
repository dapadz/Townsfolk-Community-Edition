package com.eli.townsfolk.gametest.village;

import static com.eli.townsfolk.gametest.village.VillageTestScene.ROOM;

import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.item.SurveySession;
import com.eli.townsfolk.network.survey.SurveyEdit;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.book.VillageOverview;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Exercises manual building registration, survey edits and public decorations. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageSurveyGameTests {
    @GameTest(template = ROOM, batch = "marked_buildings")
    public static void markedRoomsOwnTheirPointsAndSurviveWithoutFrames(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        BlockPos hallChest = s.at(8, 2, 4),
                kitchenChest = s.at(4, 2, 4),
                outsideChest = s.at(9, 2, 9);
        for (BlockPos chest : List.of(hallChest, kitchenChest, outsideChest))
            s.level.setBlock(chest, Blocks.BARREL.defaultBlockState(), 3);
        h.setBlock(new BlockPos(4, 2, 5), Blocks.SMOKER);
        Building tavern =
                s.register(
                        BuildingType.TAVERN,
                        List.of(s.box(2, 1, 2, 10, 4, 6), s.box(2, 1, 7, 5, 6, 10)),
                        s.entrance(2, 4),
                        s.entrance(2, 9));
        Building kitchen =
                s.register(
                        BuildingType.KITCHEN, List.of(s.box(3, 1, 3, 6, 4, 6)), s.entrance(3, 4));
        h.assertTrue(
                tavern.containers.equals(List.of(hallChest)),
                "Parent indexed a nested or out-of-zone barrel");
        h.assertTrue(
                kitchen.containers.equals(List.of(kitchenChest))
                        && kitchen.workstations.contains(s.at(4, 2, 5)),
                "Kitchen did not own its actual work blocks");
        h.assertTrue(
                s.village.buildingAt(kitchenChest) == kitchen
                        && s.village.buildingAt(outsideChest) == null,
                "Multi-volume outline is inaccurate");
        h.assertTrue(
                VillageManager.get(s.level).rescan(s.village)
                        && s.village.buildings.get(tavern.framePos.asLong()) == tavern,
                "A manual building was deleted without an emblem");
        s.village.discoverByEmblems = false;
        Village loaded = Village.load(s.village.save());
        Building restored = loaded.buildings.get(tavern.framePos.asLong());
        h.assertTrue(
                restored.manual()
                        && restored.areas().size() == 2
                        && restored.entrances().size() == 2
                        && loaded.buildingAt(kitchenChest).type == BuildingType.KITCHEN
                        && !loaded.discoverByEmblems,
                "Manual geometry or its discovery policy changed after reload");
        var partial =
                BuildingZones.register(
                        s.level,
                        s.village,
                        BuildingType.STORAGE,
                        null,
                        List.of(s.box(8, 1, 4, 12, 4, 10)),
                        List.of(s.entrance(8, 4)));
        h.assertTrue(
                partial.failure() == BuildingZones.Failure.OVERLAP,
                "Ambiguous overlap was accepted");
        h.assertTrue(
                BuildingZones.remove(s.level, s.village, kitchen)
                        && s.village.pointBuilding(kitchenChest) == tavern,
                "Removing a nested room did not return its points to its parent");
        h.assertTrue(
                !BuildingZones.remove(s.level, s.village, s.village.townHall()),
                "Removed the founding town hall");
        s.cleanUp();
        h.succeed();
    }

    private static void surveyClick(ServerPlayer player, BlockPos pos, Direction face) {
        var context =
                new UseOnContext(
                        player,
                        InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false));
        ModItems.SURVEY_TOOL.get().onItemUseFirst(player.getMainHandItem(), context);
    }

    @GameTest(template = ROOM, batch = "survey_apartment")
    public static void apartmentPickedFromCorridorKeepsBedAndBarrel(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        try {
            s.walls();
            var bed = s.bed(11, 7);
            h.setBlock(new BlockPos(10, 2, 6), Blocks.BARREL);
            var shell =
                    s.register(
                            BuildingType.APARTMENT_BLOCK,
                            List.of(s.box(4, 1, 1, 13, 6, 11)),
                            s.entrance(4, 4));
            var player = s.surveyPlayer();
            BlockPos outside = s.at(5, 2, 4);
            player.moveTo(outside.getX() + .5, outside.getY(), outside.getZ() + .5, -90, 0);
            s.village.claim(player.getUUID(), player.getName().getString());
            player.setItemInHand(InteractionHand.MAIN_HAND, ModItems.SURVEY_TOOL.toStack());
            ModItems.SURVEY_TOOL.get().use(s.level, player, InteractionHand.MAIN_HAND);
            SurveySession.handle(player, new SurveyEdit("auto_room", s.village.id, 0, 0));
            surveyClick(player, s.at(6, 3, 4), Direction.WEST);
            h.assertTrue(
                    s.village.buildingsOf(BuildingType.HOUSE_MEDIUM).isEmpty(),
                    "Committed without review");
            SurveySession.handle(player, new SurveyEdit("save", s.village.id, 0, 0));
            var unit = s.village.buildingAt(bed);
            h.assertTrue(
                    unit != null
                            && unit.isApartment()
                            && unit.structure() == shell
                            && unit.beds.contains(bed)
                            && unit.containers.contains(s.at(10, 2, 6))
                            && !unit.contains(outside)
                            && !shell.beds.contains(bed),
                    "Door click failed to separate furniture from common areas");
        } finally {
            s.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "survey_tool")
    public static void surveyToolRegistersAnActualBuildingFromPlayerClicks(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        h.setBlock(new BlockPos(10, 2, 6), Blocks.BARREL);
        var player = s.surveyPlayer();
        try {
            BlockPos outside = s.at(5, 2, 4);
            player.moveTo(outside.getX() + .5, outside.getY(), outside.getZ() + .5, -90, 0);
            s.village.claim(player.getUUID(), player.getName().getString());
            s.village.discoverByEmblems = false;
            var tool = ModItems.SURVEY_TOOL.get();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(tool));
            tool.use(s.level, player, InteractionHand.MAIN_HAND);
            SurveySession.handle(
                    player,
                    new SurveyEdit("type", s.village.id, 0, BuildingType.STORAGE.ordinal()));
            surveyClick(player, s.at(6, 1, 2), Direction.UP);
            tool.use(s.level, player, InteractionHand.MAIN_HAND);
            surveyClick(player, s.at(12, 5, 10), Direction.UP);
            BlockPos door = s.at(6, 2, 4);
            SurveySession.handle(player, new SurveyEdit("entrances", s.village.id, 0, 0));
            surveyClick(player, door.above(), Direction.WEST);
            surveyClick(
                    player,
                    s.at(10, 2, 6),
                    Direction.UP); // view mode must not add another entrance
            tool.use(s.level, player, InteractionHand.MAIN_HAND);
            h.assertTrue(
                    s.village.buildingsOf(BuildingType.STORAGE).isEmpty(),
                    "Reopening the menu committed a draft");
            SurveySession.handle(player, new SurveyEdit("check", s.village.id, 0, 0));
            SurveySession.handle(player, new SurveyEdit("save", s.village.id, 0, 0));
            var stores = s.village.buildingsOf(BuildingType.STORAGE);
            h.assertTrue(
                    stores.size() == 1
                            && stores.getFirst().manual()
                            && stores.getFirst().entrances().size() == 1
                            && stores.getFirst().contains(s.at(10, 2, 6))
                            && stores.getFirst().containers.equals(List.of(s.at(10, 2, 6)))
                            && stores.getFirst().entrances().getFirst().pos().equals(door),
                    "The item click sequence did not register the actual store");
            var map = VillageOverview.build(s.level, s.village);
            h.assertTrue(
                    !map.get("emblemDiscovery").getAsBoolean()
                            && map.getAsJsonArray("buildings").size() == 2,
                    "The village map did not receive the manual building");
        } finally {
            s.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "survey_editor")
    public static void editorCreatesTwoIndependentParksAndSupportsUndo(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        var player = s.surveyPlayer();
        try {
            BlockPos at = s.at(2, 2, 2);
            player.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
            s.village.claim(player.getUUID(), player.getName().getString());
            var tool = ModItems.SURVEY_TOOL.get();
            for (int origin : List.of(2, 8)) {
                player.setItemInHand(InteractionHand.MAIN_HAND, ModItems.VILLAGE_LEDGER.toStack());
                SurveySession.handle(player, new SurveyEdit("new", s.village.id, 0, 0));
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(tool));
                SurveySession.handle(
                        player,
                        new SurveyEdit("type", s.village.id, 0, BuildingType.PARK.ordinal()));
                for (BlockPos corner : List.of(s.at(origin, 1, 4), s.at(origin + 2, 4, 8))) {
                    surveyClick(player, corner, Direction.UP);
                }
                SurveySession.handle(player, new SurveyEdit("remove_area", s.village.id, 0, 0));
                SurveySession.handle(player, new SurveyEdit("undo", s.village.id, 0, 0));
                SurveySession.handle(player, new SurveyEdit("check", s.village.id, 0, 0));
                SurveySession.handle(player, new SurveyEdit("save", s.village.id, 0, 0));
            }
            h.assertTrue(
                    s.village.buildingsOf(BuildingType.PARK).size() == 2,
                    "The editor did not save both parks");
        } finally {
            s.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "survey_switch")
    public static void surveyDraftsSurviveBuildingSwitchesAndKeepIndependentHistory(
            GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        var player = s.surveyPlayer(false);
        try {
            BlockPos at = s.at(2, 2, 2);
            player.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
            s.village.claim(player.getUUID(), player.getName().getString());
            long first =
                    s.register(BuildingType.PARK, List.of(s.box(2, 1, 2, 4, 4, 4)))
                            .framePos
                            .asLong();
            long second =
                    s.register(BuildingType.PARK, List.of(s.box(7, 1, 2, 9, 4, 4)))
                            .framePos
                            .asLong();
            UUID id = s.village.id;
            player.setItemInHand(InteractionHand.MAIN_HAND, ModItems.VILLAGE_LEDGER.toStack());
            SurveySession.handle(player, new SurveyEdit("edit", id, first, 0));
            SurveySession.handle(player, new SurveyEdit("rename", id, first, 0, "Берёзки"));
            SurveySession.handle(player, new SurveyEdit("area_name", id, first, 0, "Аллея"));
            SurveySession.handle(player, SurveyEdit.adjust(id, first, 0, -1, 0, 1, 0));
            SurveySession.handle(player, new SurveyEdit("undo", id, first, 0));
            SurveySession.handle(player, new SurveyEdit("new", id, 0, 0));
            SurveySession.handle(
                    player, new SurveyEdit("type", id, 0, BuildingType.PARK.ordinal()));
            player.setItemInHand(InteractionHand.MAIN_HAND, ModItems.SURVEY_TOOL.toStack());
            surveyClick(player, s.at(3, 1, 8), Direction.UP);
            SurveySession.handle(player, new SurveyEdit("edit", id, second, 0));
            SurveySession.handle(player, new SurveyEdit("rename", id, second, 0, "Discard me"));
            SurveySession.handle(player, new SurveyEdit("discard", id, second, 0));
            h.assertTrue(
                    s.village.buildings.get(first).customName().isEmpty()
                            && s.village.buildings.get(second).customName().isEmpty(),
                    "Editing or switching a draft changed the registered building");
            SurveySession.handle(player, new SurveyEdit("edit", id, first, 0));
            SurveySession.handle(player, new SurveyEdit("redo", id, first, 0));
            SurveySession.handle(player, new SurveyEdit("save", id, first, 0));
            var saved = s.village.buildings.get(first);
            h.assertTrue(
                    saved.customName().equals("Берёзки")
                            && saved.surveyLabels(false).equals(List.of("Аллея"))
                            && saved.contains(s.at(1, 1, 3))
                            && saved.contains(s.at(5, 1, 3)),
                    "Wrong draft or history restored on building switch");
            SurveySession.handle(player, new SurveyEdit("new", id, 0, 0));
            surveyClick(player, s.at(6, 3, 10), Direction.UP);
            SurveySession.handle(player, new SurveyEdit("save", id, 0, 0));
            h.assertTrue(
                    s.village.buildingsOf(BuildingType.PARK).size() == 3
                            && !SurveySession.active(player),
                    "First corner was lost while editing another building");
            SurveySession.handle(player, new SurveyEdit("edit", id, second, 0));
            SurveySession.handle(player, new SurveyEdit("delete", id, first, 0));
            h.assertTrue(
                    s.village.buildings.containsKey(first)
                            && s.village.buildings.containsKey(second),
                    "A stale deletion removed the wrong zone");
            SurveySession.handle(player, new SurveyEdit("rename", id, second, 0, "My draft"));
            s.village.buildings.get(second).rename("Changed in the book");
            SurveySession.handle(player, new SurveyEdit("save", id, second, 0));
            SurveySession.handle(player, new SurveyEdit("delete", id, second, 0));
            h.assertTrue(
                    s.village.buildings.containsKey(second)
                            && s.village
                                    .buildings
                                    .get(second)
                                    .customName()
                                    .equals("Changed in the book")
                            && SurveySession.active(player),
                    "A stale draft overwrote another editor's changes");
            SurveySession.handle(player, new SurveyEdit("discard", id, second, 0));
            SurveySession.handle(player, new SurveyEdit("edit", id, second, 0));
            s.village.claim(UUID.randomUUID(), "New owner");
            SurveySession.handle(player, new SurveyEdit("delete", id, second, 0));
            h.assertTrue(
                    s.village.buildings.containsKey(second),
                    "The previous owner retained editing permission");
            s.village.claim(player.getUUID(), player.getName().getString());
            SurveySession.handle(player, new SurveyEdit("delete", id, second, 0));
            h.assertTrue(
                    !s.village.buildings.containsKey(second) && !SurveySession.active(player),
                    "Delete did not remove the selected zone");
        } finally {
            s.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "survey_geometry")
    public static void surveyWorldModesReplaceBoundariesAndMoveEntrances(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        var player = s.surveyPlayer();
        try {
            BlockPos at = s.at(2, 2, 2);
            player.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, -90, 0);
            s.village.claim(player.getUUID(), player.getName().getString());
            var park = s.register(BuildingType.PARK, List.of(s.box(2, 1, 2, 4, 4, 4)));
            UUID id = s.village.id;
            long frame = park.framePos.asLong();
            player.setItemInHand(InteractionHand.MAIN_HAND, ModItems.VILLAGE_LEDGER.toStack());
            SurveySession.handle(player, new SurveyEdit("edit", id, frame, 0));
            SurveySession.handle(player, new SurveyEdit("replace", id, frame, 0));
            var first = s.at(3, 2, 3);
            h.assertTrue(
                    !SurveySession.pick(
                            player,
                            new UseOnContext(
                                    player,
                                    InteractionHand.MAIN_HAND,
                                    new BlockHitResult(
                                            Vec3.atCenterOf(first), Direction.UP, first, false))),
                    "Ledger was able to mark blocks");
            player.setItemInHand(InteractionHand.MAIN_HAND, ModItems.SURVEY_TOOL.toStack());
            surveyClick(player, s.at(1, 1, 1), Direction.UP);
            SurveySession.handle(player, new SurveyEdit("save", id, frame, 0));
            h.assertTrue(SurveySession.active(player), "Saved an unfinished corner pair");
            SurveySession.handle(player, new SurveyEdit("cancel", id, frame, 0));
            SurveySession.handle(player, new SurveyEdit("replace", id, frame, 0));
            surveyClick(player, first, Direction.UP);
            surveyClick(player, s.at(10, 3, 10), Direction.UP);
            SurveySession.handle(player, new SurveyEdit("bottom", id, frame, 0));
            surveyClick(
                    player,
                    s.at(2, 5, 3),
                    Direction.UP); // inverted height must keep the selection armed
            surveyClick(player, s.at(2, 1, 3), Direction.UP);
            SurveySession.handle(player, new SurveyEdit("top", id, frame, 0));
            surveyClick(player, s.at(2, 5, 3), Direction.UP);
            h.setBlock(new BlockPos(3, 2, 5), Blocks.OAK_FENCE_GATE);
            SurveySession.handle(player, new SurveyEdit("entrances", id, frame, 0));
            surveyClick(player, s.at(3, 2, 5), Direction.WEST);
            SurveySession.handle(player, new SurveyEdit("door_name", id, frame, 0, "Калитка"));
            SurveySession.handle(player, new SurveyEdit("entrances", id, frame, 0));
            surveyClick(
                    player,
                    s.at(3, 2, 5),
                    Direction.WEST); // duplicate must not consume the next pick
            surveyClick(player, s.at(3, 1, 7), Direction.UP);
            SurveySession.handle(player, new SurveyEdit("move", id, frame, 1));
            surveyClick(player, s.at(4, 1, 8), Direction.UP);
            SurveySession.handle(player, new SurveyEdit("reverse", id, frame, 1));
            SurveySession.handle(player, new SurveyEdit("remove_entrance", id, frame, 0));
            SurveySession.handle(player, new SurveyEdit("undo", id, frame, 0));
            SurveySession.handle(player, new SurveyEdit("save", id, frame, 0));
            var saved = s.village.buildings.get(frame);
            h.assertTrue(
                    saved.areas().size() == 1
                            && saved.contains(s.at(3, 1, 3))
                            && saved.contains(s.at(10, 5, 10))
                            && !saved.contains(s.at(2, 1, 2)),
                    "The world selection failed to replace a single area or adjust its height");
            h.assertTrue(
                    saved.entrances().size() == 2
                            && saved.entrances().getFirst().pos().equals(s.at(3, 2, 5))
                            && saved.entrances().get(1).pos().equals(s.at(4, 2, 8))
                            && saved.entrances().get(1).facing() == Direction.EAST
                            && saved.surveyLabels(true).equals(List.of("Калитка", "")),
                    "Gate, moved opening, direction or labels were lost");
        } finally {
            s.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "survey_editor")
    public static void surveySquareStoresOnlyManualTentBases(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        var player = s.surveyPlayer();
        try {
            var id = s.village.id;
            BlockPos point = s.at(5, 2, 6);
            player.moveTo(point.getX() + .5, point.getY(), point.getZ() + .5, 0, 0);
            s.village.claim(player.getUUID(), player.getName().getString());
            player.setItemInHand(InteractionHand.MAIN_HAND, ModItems.SURVEY_TOOL.toStack());
            SurveySession.handle(player, new SurveyEdit("new", id, 0, 0));
            SurveySession.handle(
                    player, new SurveyEdit("type", id, 0, BuildingType.TOWN_SQUARE.ordinal()));
            surveyClick(player, s.at(2, 1, 2), Direction.UP);
            surveyClick(player, s.at(11, 1, 11), Direction.UP);
            SurveySession.handle(player, new SurveyEdit("stall", id, 0, 0));
            // Outside the square, insufficient headroom and an explicit player road.
            surveyClick(player, s.at(1, 1, 1), Direction.UP);
            s.level.setBlockAndUpdate(point.east(3).above(), Blocks.GLASS.defaultBlockState());
            surveyClick(player, point.east(3).below(), Direction.UP);
            s.level.setBlockAndUpdate(point.north(3).below(), Blocks.DIRT_PATH.defaultBlockState());
            surveyClick(player, point.north(3).below(), Direction.UP);
            surveyClick(player, point.below(), Direction.UP);
            // A straight row fits. Adding a perpendicular neighbour would block both axes of the
            // first pitch.
            surveyClick(player, point.east().below(), Direction.UP);
            surveyClick(player, point.south().below(), Direction.UP);
            surveyClick(player, point.east().below(), Direction.UP);
            surveyClick(player, point.south(3).below(), Direction.UP);
            surveyClick(player, point.south(3).below(), Direction.UP);
            SurveySession.handle(player, new SurveyEdit("save", id, 0, 0));
            var square = s.village.buildingsOf(BuildingType.TOWN_SQUARE).getFirst();
            h.assertTrue(
                    square.stallSpots.equals(List.of(point)) && square.waypoints.isEmpty(),
                    "Wrong square marks");
            var loaded =
                    Village.load(s.village.save()).buildingsOf(BuildingType.TOWN_SQUARE).getFirst();
            h.assertTrue(loaded.stallSpots.equals(square.stallSpots), "Lost saved marks");
            long key = square.framePos.asLong();
            SurveySession.handle(player, new SurveyEdit("edit", id, key, 0));
            SurveySession.handle(player, new SurveyEdit("remove_stall", id, key, 0));
            SurveySession.handle(player, new SurveyEdit("undo", id, key, 0));
            SurveySession.handle(player, new SurveyEdit("save", id, key, 0));
            h.assertTrue(
                    s.village.buildings.get(key).stallSpots.equals(List.of(point)),
                    "Undo lost a mark");
            SurveySession.handle(player, new SurveyEdit("edit", id, key, 0));
            SurveySession.handle(player, new SurveyEdit("auto_stalls", id, key, 0));
            SurveySession.handle(player, new SurveyEdit("save", id, key, 0));
            h.assertTrue(
                    s.village.buildings.get(key).stallSpots.isEmpty(),
                    "Automatic mode retained a mark");
        } finally {
            s.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "survey_editor")
    public static void publicPostersAreReadOnlyAndNeverStealManualDecor(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        var player = s.surveyPlayer();
        try {
            var p = s.at(4, 3, 4);
            var wall = p.south();
            var board = s.at(5, 2, 4);
            s.level.setBlockAndUpdate(wall, Blocks.OAK_PLANKS.defaultBlockState());
            s.level.setBlockAndUpdate(
                    board,
                    com.eli.townsfolk.block.ModBlocks.MISSION_BOARD.get().defaultBlockState());
            var quest = new com.eli.townsfolk.village.mission.Mission();
            quest.title = Component.literal("Test");
            quest.expires = Calendar.day(s.level) + 1;
            s.village.missions.add(quest);
            var payload =
                    com.eli.townsfolk.village.book.Bulletin.read(
                            s.level, s.village, player, board, "today");
            h.assertTrue(
                    payload.getAsJsonArray("week").size() == 7
                            && payload.getAsJsonArray("quests").size() == 1
                            && payload.getAsJsonObject("gazette").getAsJsonArray("pins").size()
                                    == 6,
                    "Incomplete board");
            h.assertTrue(
                    payload.getAsJsonArray("quests").get(0).getAsJsonArray().get(6).getAsInt() == 2,
                    "The day before expiry was shown as the last day");
            h.assertTrue(
                    com.eli.townsfolk.block.MissionBoardBlock.pack(quest, player, quest.expires)
                                    .get(6)
                                    .getAsInt()
                            == 1,
                    "The final day should be playable");
            h.assertTrue(
                    com.eli.townsfolk.village.mission.Mission.load(quest.save())
                            .id
                            .equals(quest.id),
                    "Unstable quest id");
            h.assertTrue(
                    com.eli.townsfolk.block.PosterBlock.paste(s.level, p, Direction.NORTH, 2),
                    "No automatic poster");
            s.village.posters.add(p.asLong());
            var poster =
                    com.eli.townsfolk.village.book.Bulletin.read(
                            s.level, s.village, player, p, "gazette");
            h.assertTrue(
                    !poster.has("quests") && !poster.has("news"), "Paper leaked unrelated data");
            var manual = com.eli.townsfolk.block.ModBlocks.POSTER.get().defaultBlockState();
            s.level.setBlockAndUpdate(p, manual);
            h.assertTrue(
                    !com.eli.townsfolk.block.PosterBlock.paste(s.level, p, Direction.NORTH, 1),
                    "Overwrote private poster");
            com.eli.townsfolk.village.building.Decorations.takeDownPosters(s.level, s.village);
            h.assertTrue(s.level.getBlockState(p) == manual, "Removed private replacement");
            s.level.setBlockAndUpdate(
                    p, com.eli.townsfolk.block.ModBlocks.TRADE_SIGN.get().defaultBlockState());
            h.assertTrue(
                    !com.eli.townsfolk.block.TradeSignBlock.hang(s.level, p, Direction.NORTH, 1),
                    "Overwrote private sign");
        } finally {
            s.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "survey_editor")
    public static void markedPorchFindsTheRightShopAndFitsBothNotices(GameTestHelper h) {
        var scene = new VillageTestScene(h);
        try {
            var shop =
                    scene.register(
                            BuildingType.BAKERY,
                            List.of(scene.box(3, 1, 3, 10, 5, 10)),
                            scene.entrance(5, 6));
            for (int z : new int[] {5, 7})
                scene.level.setBlockAndUpdate(
                        scene.at(5, 3, z), Blocks.OAK_PLANKS.defaultBlockState());
            var random = new java.util.Random(1);
            h.assertTrue(
                    com.eli.townsfolk.village.building.Decorations.hangTradeSign(
                            scene.level, scene.village, random),
                    "No wall at the envelope edge, but there is a marked porch");
            h.assertTrue(
                    com.eli.townsfolk.village.building.Decorations.hasTradeSign(scene.level, shop),
                    "Cannot find the sign just placed");
            h.assertTrue(
                    com.eli.townsfolk.village.building.Decorations.signSite(
                                    scene.village, scene.at(4, 3, 5), -1)
                            == shop,
                    "The nearest shop was not recognized");
            int posters =
                    com.eli.townsfolk.village.building.Decorations.putUpPosters(
                            scene.level,
                            scene.village,
                            com.eli.townsfolk.block.PosterBlock.NOTICE,
                            1,
                            random,
                            1);
            h.assertTrue(
                    posters == 1
                            && com.eli.townsfolk.village.building.Decorations.hasTradeSign(
                                    scene.level, shop),
                    "No room for news beside the sign");
        } finally {
            scene.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "survey_editor")
    public static void laundryBetweenPostsFollowsTimeAndLosesSupport(GameTestHelper h) {
        var scene = new VillageTestScene(h);
        try {
            var level = scene.level;
            var point = scene.at(6, 4, 6);
            var line = com.eli.townsfolk.block.ModBlocks.WASHING_LINE.get();
            var state =
                    line.defaultBlockState()
                            .setValue(com.eli.townsfolk.block.WashingLineBlock.SPAN, true);
            h.assertTrue(!state.canSurvive(level, point), "Unanchored rope");
            level.setBlockAndUpdate(point.east(3), Blocks.OAK_FENCE.defaultBlockState());
            level.setBlockAndUpdate(point.west(3), Blocks.OAK_FENCE.defaultBlockState());
            h.assertTrue(state.canSurvive(level, point), "Section between posts rejected");
            for (int i = -2; i <= 2; i++) level.setBlockAndUpdate(point.east(i), state);
            level.setDayTime(6000);
            state.tick(level, point, level.random);
            h.assertTrue(
                    level.getBlockState(point)
                                    .getValue(com.eli.townsfolk.block.WashingLineBlock.HUNG)
                            == !level.isRaining(),
                    "Laundry ignored weather");
            level.setDayTime(15000);
            level.getBlockState(point).tick(level, point, level.random);
            h.assertTrue(
                    !level.getBlockState(point)
                            .getValue(com.eli.townsfolk.block.WashingLineBlock.HUNG),
                    "Laundry stayed overnight");
            level.removeBlock(point.west(3), false);
            h.assertTrue(level.getBlockState(point).isAir(), "Unsupported section left floating");
        } finally {
            scene.cleanUp();
        }
        h.succeed();
    }
}
