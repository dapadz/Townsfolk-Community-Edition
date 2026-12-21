package com.eli.townsfolk.gametest.village;

import static com.eli.townsfolk.gametest.village.VillageTestScene.ROOM;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EverydayGoal;
import com.eli.townsfolk.entity.ai.farming.PenFinder;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.book.VillageOverview;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.work.WorkState;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks movement packets, route recovery, workplace entrances and district travel. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class ResidentMovementGameTests {
    @GameTest(template = ROOM, batch = "resident_tracking_packets", timeoutTicks = 300)
    public static void normalResidentWalkUsesRelativePositionPackets(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        var resident = s.folk(Profession.UNEMPLOYED, 2, 7);
        var destination = s.at(10, 2, 7);
        for (int x = 1; x <= 11; x++)
            for (int z = 6; z <= 8; z++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                h.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            }
        resident.goalSelector.removeAllGoals(goal -> true);
        resident.setNoAi(false);
        var start = resident.position();
        var samples = new ArrayList<Vec3>();
        var relative = new int[1];
        var maximumPacketGap = new int[1];
        var lastPositionTick = new int[] {-1};
        var jumps = new ArrayList<Double>();
        var tracker =
                new ServerEntity(
                        s.level,
                        resident,
                        resident.getType().updateInterval(),
                        resident.getType().trackDeltas(),
                        packet -> {
                            if (packet instanceof ClientboundMoveEntityPacket move
                                    && move.hasPosition()) {
                                relative[0]++;
                                if (lastPositionTick[0] >= 0)
                                    maximumPacketGap[0] =
                                            Math.max(
                                                    maximumPacketGap[0],
                                                    resident.tickCount - lastPositionTick[0]);
                                lastPositionTick[0] = resident.tickCount;
                            }
                            if (packet instanceof ClientboundTeleportEntityPacket)
                                jumps.add(
                                        resident.position()
                                                .distanceTo(
                                                        samples.isEmpty()
                                                                ? start
                                                                : samples.getLast()));
                        });
        samples.add(start);
        h.runAfterDelay(
                3,
                () -> {
                    var path = NavigationTargets.path(resident, destination);
                    h.assertTrue(
                            path != null
                                    && path.canReach()
                                    && ((RoadPathNavigation) resident.getNavigation())
                                            .followInteraction(path, .67),
                            "No test path");
                });
        h.onEachTick(
                () -> {
                    tracker.sendChanges();
                    h.assertTrue(
                            resident.position().distanceTo(samples.getLast()) < 1.0,
                            "Resident skipped at least a block in one server tick");
                    samples.add(resident.position());
                });
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        resident.distanceToSqr(Vec3.atCenterOf(destination)) < 1.4,
                                        "Resident did not follow the route: "
                                                + resident.position()
                                                + " to "
                                                + destination
                                                + " from "
                                                + start
                                                + ", relative updates "
                                                + relative[0]
                                                + ", navigation target "
                                                + resident.getNavigation().getTargetPos()))
                .thenExecute(
                        () -> {
                            com.eli.townsfolk.Townsfolk.LOGGER.info(
                                    "RESIDENT_MOVEMENT relative_updates={} max_gap_ticks={} small_corrections={} tracker_interval={}",
                                    relative[0],
                                    maximumPacketGap[0],
                                    jumps,
                                    resident.getType().updateInterval());
                            h.assertTrue(
                                    relative[0] >= 8
                                            && maximumPacketGap[0]
                                                    <= resident.getType().updateInterval() * 2
                                            && jumps.stream().allMatch(distance -> distance < 1.0),
                                    "Packet samples did not match continuous walking");
                        })
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    // A real open paddock has no artificial barrier roof above the street and entrance.
    @GameTest(template = ROOM, skyAccess = true, batch = "guard_pen_walk", timeoutTicks = 600)
    public static void guardWalksOutThroughThePenGate(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        for (int x = -17; x <= 29; x++)
            for (int z = -17; z <= 29; z++) {
                s.level.setBlock(s.at(x, 1, z), Blocks.STONE.defaultBlockState(), 3);
            }
        for (int x = 5; x <= 10; x++)
            for (int z = 5; z <= 10; z++) {
                if (x == 5 || x == 10 || z == 5 || z == 10)
                    h.setBlock(new BlockPos(x, 2, z), Blocks.OAK_FENCE);
            }
        h.setBlock(
                new BlockPos(5, 2, 7),
                Blocks.OAK_FENCE_GATE
                        .defaultBlockState()
                        .setValue(FenceGateBlock.FACING, Direction.WEST));
        Building pen =
                s.register(
                        BuildingType.STABLE, List.of(s.box(5, 1, 5, 10, 4, 10)), s.entrance(5, 7));
        var guard = s.folk(Profession.GUARD, 8, 8);
        h.assertTrue(
                PenFinder.encloses(s.level, pen, guard.blockPosition()),
                "Guard did not start in the fenced paddock: " + PenFinder.middle(s.level, pen));
        s.level.setDayTime(2400);
        guard.setNoAi(false);
        var previous = new Vec3[] {guard.position()};
        var enteredGate = new boolean[1];
        h.onEachTick(
                () -> {
                    h.assertTrue(
                            guard.position().distanceTo(previous[0]) < 1.0,
                            "Guard jumped across the pen in one tick");
                    previous[0] = guard.position();
                    enteredGate[0] |= guard.blockPosition().equals(s.at(5, 2, 7));
                });
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        enteredGate[0]
                                                && guard.blockPosition().getX()
                                                        < s.at(5, 2, 7).getX(),
                                        "Guard did not get out of the paddock through its gate: "
                                                + guard.position()
                                                + ", "
                                                + guard.getWorkStatus().getString()))
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = ROOM, batch = "resident_active_route")
    public static void successfulRouteClearsBlockedStatusAndRefreshesTheMap(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        var resident = s.folk(Profession.FARMER, 3, 5);
        resident.setWorkStatus(com.eli.townsfolk.text.Text.t("village.upgrade.blocked"));
        s.village.noteResident(resident);
        var route = resident.getNavigation().createPath(s.at(9, 2, 6), 0);
        h.assertTrue(
                route != null && resident.getNavigation().moveTo(route, .65),
                "No path across the test floor");
        h.assertTrue(
                resident.getWorkState() == WorkState.TRAVEL
                        && !resident.getWorkStatus().equals(WorkState.BLOCKED.label()),
                "Resident still shows the obstruction on the new route");
        var report =
                VillageOverview.build(s.level, s.village)
                        .getAsJsonArray("residents")
                        .get(0)
                        .getAsJsonObject();
        h.assertTrue(
                "travel".equals(report.get("state").getAsString())
                        && !report.getAsJsonArray("path").isEmpty(),
                "Map used a stale roster entry in place of the moving resident");
        s.cleanUp();
        h.succeed();
    }

    private static BlockPos registerUnloadedFarm(VillageTestScene s) {
        BlockPos distant = s.at(0, 2, 0).offset(2048, 0, 2048);
        Building farm =
                new Building(
                        BuildingType.FARM,
                        distant,
                        distant,
                        Direction.WEST,
                        new BoundingBox(distant),
                        false);
        s.village.buildings.put(distant.asLong(), farm);
        s.village.invalidateCaches();
        return distant;
    }

    @GameTest(template = ROOM, batch = "workplace_diagnostics")
    public static void registeredUnloadedWorkplaceIsDistinctFromMissing(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        TownsfolkEntity farmer = s.folk(Profession.FARMER, 3, 5);
        BlockPos distant = registerUnloadedFarm(s);
        h.assertTrue(
                ProfessionBuildings.workplace(farmer) == null
                        && farmer.getWorkState() == WorkState.UNLOADED,
                "Unavailable farm was reported as missing");
        s.village.farms.assign(farmer.getUUID(), distant.asLong());
        h.assertTrue(
                ProfessionBuildings.workplace(farmer) == null
                        && s.village.farms.pinned(farmer.getUUID()),
                "Unloading the farm erased a pinned assignment");
        s.cleanUp();
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "commute_lifecycle")
    public static void failedCommuteSurvivesExtraSelectorTick(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        try {
            s.level.setDayTime(s.village.workStart - 50);
            var farmer = s.folk(Profession.FARMER, 3, 5);
            s.village.farms.assign(farmer.getUUID(), registerUnloadedFarm(s).asLong());
            var commute = new EverydayGoal(farmer, false);
            var selector = new GoalSelector(() -> s.level.getProfiler());
            selector.addGoal(0, commute);
            selector.tick();
            h.assertTrue(
                    farmer.getPersistentData().contains("townsfolk:commute")
                            && !commute.canContinueToUse(),
                    "Expected the commute to start and fail at the unloaded farm");
            selector.tickRunningGoals(false);
            selector.tick();
            h.assertTrue(
                    farmer.getNavigation().isDone() && farmer.getWorkStatus().getString().isEmpty(),
                    "The failed commute left an active route or status");
        } finally {
            s.cleanUp();
        }
        h.succeed();
    }

    @GameTest(template = ROOM, batch = "workplace_second_entrance", timeoutTicks = 900)
    public static void tailorReachesTheWorkstationThroughTheSecondEntrance(GameTestHelper h) {
        VillageTestScene s = new VillageTestScene(h);
        s.walls();
        s.door(6, 8);
        h.setBlock(new BlockPos(5, 2, 4), Blocks.STONE);
        h.setBlock(new BlockPos(5, 3, 4), Blocks.STONE);
        h.setBlock(new BlockPos(9, 2, 7), Blocks.LOOM);
        h.setBlock(new BlockPos(10, 2, 7), Blocks.BARREL);
        Building shop =
                s.register(
                        BuildingType.TAILOR_SHOP,
                        List.of(s.box(6, 1, 2, 12, 5, 10)),
                        s.entrance(6, 4),
                        s.entrance(6, 8));
        TownsfolkEntity tailor = s.folk(Profession.TAILOR, 2, 4);
        tailor.services.supplies.addItem(new ItemStack(Items.WHITE_WOOL, 4));
        s.village.farms.assign(tailor.getUUID(), shop.framePos.asLong());
        tailor.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        Shops.count(
                                                                s.level,
                                                                shop,
                                                                stack ->
                                                                        stack.is(
                                                                                ModItems
                                                                                        .WOOL_CLOTHES
                                                                                        .get()))
                                                        == 1
                                                && shop.contains(tailor.blockPosition()),
                                        "Tailor did not take the second entrance to the real loom: "
                                                + tailor.getWorkStatus().getString()))
                .thenExecute(s::cleanUp)
                .thenSucceed();
    }

    @GameTest(template = "village_strip", batch = "district_commute", timeoutTicks = 1500)
    public static void residentWalksAcrossLoadedDistrictsToTheirSavedHome(GameTestHelper h) {
        BlockPos start = h.absolutePos(new BlockPos(0, 1, 0)),
                end = h.absolutePos(new BlockPos(155, 2, 12));
        List<ChunkPos> chunks = new ArrayList<>();
        for (int x = start.getX() >> 4; x <= end.getX() >> 4; x++)
            for (int z = start.getZ() >> 4; z <= end.getZ() >> 4; z++) {
                h.getLevel().setChunkForced(x, z, true);
                h.getLevel().getChunk(x, z);
                chunks.add(new ChunkPos(x, z));
            }
        VillageTestScene s = new VillageTestScene(h);
        for (int x = 0; x <= 154; x++)
            for (int z = 3; z <= 6; z++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                h.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            }
        BlockPos bed = s.bed(152, 4);
        Building home =
                s.register(
                        BuildingType.HOUSE_SMALL,
                        List.of(s.box(148, 1, 3, 154, 4, 6)),
                        s.entrance(148, 4));
        TownsfolkEntity resident = s.folk(Profession.UNEMPLOYED, 2, 4);
        h.assertTrue(
                bed.equals(s.village.claimBed(resident))
                        && s.village.homeOf(resident.getUUID()) == home,
                "A bed in a loaded district over 128 blocks away was rejected");
        resident.setHomeBed(bed);
        s.level.setDayTime(13000);
        resident.setNoAi(false);
        h.startSequence()
                .thenWaitUntil(
                        () ->
                                h.assertTrue(
                                        resident.getSleepingPos().filter(bed::equals).isPresent(),
                                        "Resident did not reach their home from the distant district: "
                                                + resident.position()
                                                + ", bed "
                                                + bed
                                                + ", tick "
                                                + s.level.getDayTime()
                                                + ", path "
                                                + resident.getNavigation().getTargetPos()
                                                + ", registered "
                                                + (s.village.homeOf(resident.getUUID()) == home)
                                                + ", status "
                                                + resident.getWorkStatus().getString()
                                                + ", health "
                                                + resident.getHealth()
                                                + ", goals "
                                                + resident.goalSelector.getAvailableGoals().stream()
                                                        .filter(goal -> goal.isRunning())
                                                        .map(
                                                                goal ->
                                                                        goal.getGoal()
                                                                                .getClass()
                                                                                .getSimpleName())
                                                        .toList()))
                .thenExecute(
                        () -> {
                            s.cleanUp();
                            for (ChunkPos chunk : chunks)
                                s.level.setChunkForced(chunk.x, chunk.z, false);
                        })
                .thenSucceed();
    }
}
