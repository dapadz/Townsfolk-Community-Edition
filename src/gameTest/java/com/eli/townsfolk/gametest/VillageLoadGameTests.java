package com.eli.townsfolk.gametest;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.*;

/** Synthetic crowded village, kept identical for baseline and upgrade comparisons. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageLoadGameTests {
    private static void run(GameTestHelper h, int count) {
        for (int x = 0; x < 13; x++)
            for (int z = 0; z < 13; z++)
                for (int y = 1; y < 6; y++)
                    h.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
        Village village =
                new Village(
                        UUID.randomUUID(), "Load " + count, h.absolutePos(new BlockPos(6, 2, 6)));
        village.officialsSpawned = true;
        village.lastOfficialCheck = Integer.MAX_VALUE;
        VillageSavedData.get(h.getLevel()).villages.put(village.id, village);
        List<TownsfolkEntity> people = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            TownsfolkEntity f = ModEntities.TOWNSFOLK.get().create(h.getLevel());
            BlockPos p = h.absolutePos(new BlockPos(i % 10 + 1, 2, i / 10 + 1));
            f.setFolkName("Житель " + i);
            f.setVillageId(village.id);
            f.moveTo(p.getX() + .5, p.getY(), p.getZ() + .5, 0, 0);
            h.getLevel().addFreshEntity(f);
            people.add(f);
        }
        village.residentsCache = people;
        long[] started = {0};
        h.runAtTickTime(20, () -> started[0] = System.nanoTime());
        h.runAtTickTime(
                120,
                () -> {
                    double ms = (System.nanoTime() - started[0]) / 100_000_000.0;
                    Townsfolk.LOGGER.info(
                            "VILLAGE_LOAD residents={} mean_ms_per_simulated_tick={}", count, ms);
                    h.assertTrue(
                            people.stream().allMatch(TownsfolkEntity::isAlive),
                            "Residents died during load scenario");
                    people.forEach(TownsfolkEntity::discard);
                    VillageSavedData.get(h.getLevel()).villages.remove(village.id);
                    h.succeed();
                });
    }

    @GameTest(template = "service_test", batch = "load25", timeoutTicks = 150)
    public static void village25(GameTestHelper h) {
        run(h, 25);
    }

    @GameTest(template = "service_test", batch = "load50", timeoutTicks = 150)
    public static void village50(GameTestHelper h) {
        run(h, 50);
    }

    @GameTest(template = "service_test", batch = "load100", timeoutTicks = 150)
    public static void village100(GameTestHelper h) {
        run(h, 100);
    }

    @GameTest(template = "service_test", batch = "population_index")
    public static void roleChangeAndRelocationInvalidateLookupsImmediately(GameTestHelper h) {
        var data = VillageSavedData.get(h.getLevel());
        var a = new Village(UUID.randomUUID(), "A", h.absolutePos(new BlockPos(2, 2, 2)));
        var b = new Village(UUID.randomUUID(), "B", h.absolutePos(new BlockPos(9, 2, 9)));
        data.villages.put(a.id, a);
        data.villages.put(b.id, b);
        try {
            var resident = ModEntities.TOWNSFOLK.get().create(h.getLevel());
            resident.setVillageId(a.id);
            a.residentsCache = List.of(resident);
            h.assertTrue(a.countProfession(Profession.UNEMPLOYED) == 1, "Missing initial role");
            resident.setProfession(Profession.BARD);
            h.assertTrue(
                    a.countProfession(Profession.BARD) == 1
                            && a.countProfession(Profession.UNEMPLOYED) == 0,
                    "Stale population after a role change");
            resident.setVillageId(b.id);
            a.residentsCache = List.of();
            b.residentsCache = List.of(resident);
            h.assertTrue(
                    resident.getVillage() == b
                            && a.countProfession(Profession.BARD) == 0
                            && b.countProfession(Profession.BARD) == 1,
                    "Stale village on the tick of a move");
        } finally {
            data.villages.remove(a.id);
            data.villages.remove(b.id);
        }
        h.succeed();
    }

    private static Building.Entrance door(GameTestHelper h, int x, int y, int z, Direction facing) {
        BlockPos at = h.absolutePos(new BlockPos(x, y, z));
        var state = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, facing);
        h.getLevel().setBlock(at, state, 2);
        h.getLevel().setBlock(at.above(), state.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 2);
        return new Building.Entrance(at, facing);
    }

    /**
     * Isolate the planner from movement and crowd collisions. Each probe must reach the assigned
     * flat through an entrance and the stairs, even across budget resets.
     */
    @GameTest(template = "service_test", batch = "load_flats50", timeoutTicks = 120)
    public static void simultaneousEveningRoutesThroughTwoEntrances(GameTestHelper h) {
        var level = h.getLevel();
        for (int x = 0; x <= 12; x++)
            for (int z = 0; z <= 12; z++) {
                h.setBlock(new BlockPos(x, 1, z), x == 1 ? Blocks.DIRT_PATH : Blocks.STONE);
                for (int y = 2; y <= 7; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                if (x == 2)
                    for (int y = 2; y <= 4; y++) h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                if (x >= 7 && x <= 11 && z >= 1 && z <= 11) {
                    h.setBlock(new BlockPos(x, 4, z), Blocks.STONE);
                    if (z == 3 || z == 8)
                        for (int y = 5; y <= 6; y++)
                            h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
            }
        for (int step = 0; step < 3; step++)
            h.setBlock(
                    new BlockPos(4 + step, 2 + step, 5),
                    Blocks.OAK_STAIRS
                            .defaultBlockState()
                            .setValue(StairBlock.FACING, Direction.EAST));
        var village =
                new Village(UUID.randomUUID(), "Commute", h.absolutePos(new BlockPos(0, 2, 0)));
        var entries = List.of(door(h, 2, 2, 3, Direction.WEST), door(h, 2, 2, 7, Direction.WEST));
        var shell =
                BuildingZones.register(
                        level,
                        village,
                        BuildingType.APARTMENT_BLOCK,
                        null,
                        List.of(
                                BoundingBox.fromCorners(
                                        h.absolutePos(new BlockPos(2, 1, 1)),
                                        h.absolutePos(new BlockPos(11, 7, 11)))),
                        entries);
        h.assertTrue(shell.building() != null, "Shell registration failed " + shell.failure());
        var landing = h.absolutePos(new BlockPos(7, 5, 5));
        shell.building().waypoints = List.of(landing);
        var targets = new ArrayList<BlockPos>();
        for (int z : new int[] {3, 8}) {
            var entrance = door(h, 9, 5, z, z == 3 ? Direction.SOUTH : Direction.NORTH);
            var area =
                    BoundingBox.fromCorners(
                            h.absolutePos(new BlockPos(7, 5, z == 3 ? 1 : 8)),
                            h.absolutePos(new BlockPos(11, 7, z == 3 ? 3 : 11)));
            var flat =
                    BuildingZones.register(
                            level,
                            village,
                            BuildingType.HOUSE_MEDIUM,
                            null,
                            List.of(area),
                            List.of(entrance));
            h.assertTrue(
                    flat.building() != null && flat.building().isApartment(),
                    "Missing apartment " + flat.failure());
            targets.add(entrance.inside());
        }
        VillageSavedData.get(level).villages.put(village.id, village);
        var planners = new ArrayList<RoadPathNavigation>();
        for (int i = 0; i < 50; i++) {
            var resident = ModEntities.TOWNSFOLK.get().create(level);
            var start = h.absolutePos(new BlockPos(1, 2, 1 + i % 11));
            resident.moveTo(start.getX() + .5, start.getY() - .0625, start.getZ() + .5, 0, 0);
            resident.setOnGround(true);
            resident.setVillageId(village.id);
            planners.add((RoadPathNavigation) resident.getNavigation());
        }
        class Wave {
            int done, deferred, ticks, wave;
            long total, peak;

            void step() {
                long started = System.nanoTime();
                ticks++;
                while (done < planners.size()) {
                    var target = targets.get(done % targets.size());
                    var nav = planners.get(done);
                    var path = nav.planInteraction(Set.of(target));
                    if (nav.searchDeferred()) {
                        deferred++;
                        break;
                    }
                    h.assertTrue(
                            path != null && path.canReach() && path.getTarget().equals(target),
                            "Unreachable apartment for probe " + done);
                    boolean entered = false, upstairs = false;
                    for (int i = 0; i < path.getNodeCount(); i++) {
                        var node = path.getNode(i).asBlockPos();
                        if (node.equals(landing)) upstairs = true;
                        if (entries.stream().anyMatch(e -> e.pos().equals(node))) entered = true;
                    }
                    h.assertTrue(entered && upstairs, "Route missed the entrance or landing");
                    done++;
                }
                long elapsed = System.nanoTime() - started;
                total += elapsed;
                peak = Math.max(peak, elapsed);
                if (done == planners.size()) {
                    Townsfolk.LOGGER.info(
                            "VILLAGE_ROUTES wave={} paths={} ticks={} deferred={} total_ms={} peak_batch_ms={}",
                            wave,
                            done,
                            ticks,
                            deferred,
                            total / 1_000_000d,
                            peak / 1_000_000d);
                    if (++wave == 2) {
                        VillageSavedData.get(level).villages.remove(village.id);
                        h.succeed();
                    }
                    done = deferred = ticks = 0;
                    total = peak = 0;
                }
            }
        }
        h.onEachTick(new Wave()::step);
    }

    @GameTest(template = "service_test", batch = "lunch50", timeoutTicks = 220)
    public static void fiftyResidentsBreakWithoutAQueueForUnpaidFood(GameTestHelper h) {
        var level = h.getLevel();
        long time = level.getDayTime();
        level.setDayTime(6010);
        for (int x = 0; x < 13; x++)
            for (int z = 0; z < 13; z++) {
                for (int y = 2; y <= 5; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                h.setBlock(new BlockPos(x, 1, z), z == 7 ? Blocks.DIRT_PATH : Blocks.STONE);
            }
        var v = new Village(UUID.randomUUID(), "Lunch", h.absolutePos(new BlockPos(0, 2, 0)));
        v.officialsSpawned = true;
        v.lastOfficialCheck = Integer.MAX_VALUE;
        VillageSavedData.get(level).villages.put(v.id, v);
        BlockPos door = h.absolutePos(new BlockPos(6, 2, 9));
        var kitchen =
                new Building(
                        BuildingType.KITCHEN,
                        door,
                        door,
                        Direction.NORTH,
                        BoundingBox.fromCorners(
                                h.absolutePos(new BlockPos(3, 1, 9)),
                                h.absolutePos(new BlockPos(9, 4, 12))),
                        true);
        BlockPos shelf = new BlockPos(6, 2, 10);
        h.setBlock(shelf, Blocks.BARREL);
        h.setBlock(new BlockPos(7, 2, 10), Blocks.SMOKER);
        BuildingScanner.refreshFully(level, kitchen);
        v.buildings.put(door.asLong(), kitchen);
        var store = StorageAccess.container(level, h.absolutePos(shelf));
        store.setItem(0, ModComponents.mark(new ItemStack(Items.BREAD, 64)));
        var people = new ArrayList<TownsfolkEntity>();
        for (int i = 0; i < 50; i++) {
            var f = ModEntities.TOWNSFOLK.get().create(level);
            boolean seller = i == 49;
            f.setProfession(seller ? Profession.CHEF : Profession.UNEMPLOYED);
            f.setVillageId(v.id);
            BlockPos pos = seller ? door : h.absolutePos(new BlockPos(1 + i % 10, 2, 1 + i / 10));
            f.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
            f.setNoAi(seller);
            if (seller) v.farms.assignHire(f.getUUID(), door.asLong());
            else {
                f.clearPurse();
                f.feed(i < 25 ? -14 : -18);
                if (i < 25) f.inventory.setItem(0, new ItemStack(Items.BREAD, 3));
            }
            level.addFreshEntity(f);
            people.add(f);
            v.noteResident(f);
        }
        v.residentsCache = List.copyOf(people);
        v.coffers = 10000;
        boolean[] unpaidTrip = {false};
        for (int tick = 5; tick < 160; tick += 5)
            h.runAtTickTime(
                    tick,
                    () -> {
                        if (people.subList(25, 49).stream()
                                .anyMatch(f -> f.activeGoal(EatGoal.class))) unpaidTrip[0] = true;
                    });
        h.runAtTickTime(
                160,
                () -> {
                    try {
                        h.assertTrue(
                                people.subList(0, 25).stream()
                                        .allMatch(
                                                f ->
                                                        !f.isHungry()
                                                                && f.inventory.countItem(
                                                                                Items.BREAD)
                                                                        == 2),
                                "Residents with a packed lunch failed to eat exactly one portion at "
                                        + level.getDayTime()
                                        + " "
                                        + people.subList(0, 25).stream()
                                                .filter(
                                                        f ->
                                                                f.isHungry()
                                                                        || f.inventory.countItem(
                                                                                        Items.BREAD)
                                                                                != 2)
                                                .limit(4)
                                                .map(
                                                        f ->
                                                                f.position()
                                                                        + " ticks="
                                                                        + f.tickCount
                                                                        + " hunger="
                                                                        + f.getHunger()
                                                                        + " bread="
                                                                        + f.inventory.countItem(
                                                                                Items.BREAD)
                                                                        + " eating="
                                                                        + f.activeGoal(
                                                                                EatGoal.class)
                                                                        + " held="
                                                                        + f.getMainHandItem()
                                                                        + " status="
                                                                        + f.getWorkStatus()
                                                                                .getString())
                                                .toList());
                        h.assertTrue(
                                !unpaidTrip[0] && store.countItem(Items.BREAD) == 64,
                                "Penniless adults queued for unaffordable meals or ate at the town's expense");
                    } finally {
                        people.forEach(TownsfolkEntity::discard);
                        VillageSavedData.get(level).villages.remove(v.id);
                        level.setDayTime(time);
                    }
                    h.succeed();
                });
    }
}
