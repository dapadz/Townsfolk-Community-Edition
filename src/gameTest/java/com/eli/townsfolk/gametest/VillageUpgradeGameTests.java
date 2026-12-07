package com.eli.townsfolk.gametest;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SwingingOpenDoorGoal;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.VillageEvent;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageUpgradeGameTests {
    private static void room(GameTestHelper h) {
        for (int x = 0; x < 13; x++)
            for (int z = 0; z < 13; z++)
                for (int y = 1; y <= 5; y++)
                    h.setBlock(
                            new BlockPos(x, y, z),
                            (y == 1 || y == 5 || x == 0 || x == 12 || z == 0 || z == 12)
                                    ? Blocks.STONE
                                    : Blocks.AIR);
    }

    private static TownsfolkEntity folk(GameTestHelper h, int x, int z) {
        TownsfolkEntity f = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        BlockPos p = h.absolutePos(new BlockPos(x, 2, z));
        f.setFolkName("Иван");
        f.setSurname("Соколов");
        f.setNoAi(true);
        f.moveTo(p.getX() + .5, p.getY(), p.getZ() + .5, 0, 0);
        h.getLevel().addFreshEntity(f);
        return f;
    }

    @GameTest(template = "service_test", batch = "decorated_door", timeoutTicks = 200)
    public static void carpetAndDecorativeTrapdoorsAtDoor(GameTestHelper h) {
        room(h);
        for (int x = 1; x < 12; x++)
            for (int y = 2; y < 5; y++) h.setBlock(new BlockPos(x, y, 6), Blocks.STONE);
        var door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        h.setBlock(new BlockPos(6, 2, 6), door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        h.setBlock(new BlockPos(6, 3, 6), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        h.setBlock(new BlockPos(6, 2, 5), Blocks.RED_CARPET);
        h.setBlock(new BlockPos(6, 2, 7), Blocks.RED_CARPET);
        h.setBlock(
                new BlockPos(5, 2, 5),
                Blocks.OAK_TRAPDOOR
                        .defaultBlockState()
                        .setValue(TrapDoorBlock.OPEN, true)
                        .setValue(TrapDoorBlock.FACING, Direction.WEST));
        TownsfolkEntity f = folk(h, 6, 3);
        f.setNoAi(false);
        f.goalSelector.removeAllGoals(g -> true);
        f.targetSelector.removeAllGoals(g -> true);
        f.goalSelector.addGoal(0, new SwingingOpenDoorGoal(f));
        BlockPos target = h.absolutePos(new BlockPos(6, 2, 9));
        h.runAtTickTime(
                5,
                () -> {
                    var path = f.getNavigation().createPath(target, 0);
                    h.assertTrue(
                            path != null && path.canReach(), "No path through decorated doorway");
                    f.getNavigation().moveTo(path, .8);
                });
        h.succeedWhen(
                () -> {
                    h.assertTrue(
                            f.getZ() > h.absolutePos(new BlockPos(6, 2, 7)).getZ() + .5,
                            "Resident did not walk through door: "
                                    + f.position()
                                    + ", route "
                                    + f.getNavigation().getPath());
                    f.discard();
                });
    }

    @GameTest(template = "service_test")
    public static void geometryRejectsRealObstacles(GameTestHelper h) {
        room(h);
        BlockPos p = h.absolutePos(new BlockPos(6, 2, 5));
        h.setBlock(new BlockPos(6, 2, 5), Blocks.RED_CARPET);
        h.assertTrue(Double.isFinite(Passages.floor(h.getLevel(), p, .6, 1.8)), "Carpet rejected");
        h.setBlock(
                new BlockPos(6, 2, 5),
                Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.HALF, Half.BOTTOM));
        h.assertTrue(
                Double.isFinite(Passages.floor(h.getLevel(), p, .6, 1.8)),
                "Low closed trapdoor rejected");
        h.setBlock(new BlockPos(6, 2, 5), Blocks.STONE);
        h.assertTrue(
                !Double.isFinite(Passages.floor(h.getLevel(), p, .6, 1.8)), "Solid block accepted");
        h.setBlock(new BlockPos(6, 2, 5), Blocks.AIR);
        h.setBlock(new BlockPos(6, 3, 5), Blocks.STONE);
        h.assertTrue(
                !Double.isFinite(Passages.floor(h.getLevel(), p, .6, 1.8)), "Low ceiling accepted");
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void timeCommandsCannotResetCalendar(GameTestHelper h) {
        var clock = VillageClock.get(h.getLevel());
        clock.setDay(120);
        h.getLevel().setDayTime(0);
        h.assertTrue(
                com.eli.townsfolk.village.Calendar.day(h.getLevel()) == 120,
                "time set reset calendar");
        h.getLevel().setDayTime(1000000);
        h.assertTrue(
                com.eli.townsfolk.village.Calendar.day(h.getLevel()) == 120,
                "time add advanced calendar");
        h.succeed();
    }

    @GameTest(template = "service_test")
    public static void farmersBalanceAndRespectManualAssignments(GameTestHelper h) {
        room(h);
        Village v = new Village(UUID.randomUUID(), "Фермы", h.absolutePos(new BlockPos(0, 2, 0)));
        Building a =
                new Building(
                        BuildingType.FARM,
                        h.absolutePos(new BlockPos(1, 2, 1)),
                        h.absolutePos(new BlockPos(1, 2, 1)),
                        Direction.NORTH,
                        BoundingBox.fromCorners(
                                h.absolutePos(new BlockPos(1, 1, 1)),
                                h.absolutePos(new BlockPos(5, 3, 5))),
                        false);
        Building b =
                new Building(
                        BuildingType.FARM,
                        h.absolutePos(new BlockPos(7, 2, 7)),
                        h.absolutePos(new BlockPos(7, 2, 7)),
                        Direction.NORTH,
                        BoundingBox.fromCorners(
                                h.absolutePos(new BlockPos(7, 1, 7)),
                                h.absolutePos(new BlockPos(11, 3, 11))),
                        false);
        v.buildings.put(a.framePos.asLong(), a);
        v.buildings.put(b.framePos.asLong(), b);
        for (Building farm : List.of(a, b)) {
            BlockPos p = farm.framePos.below();
            h.getLevel().setBlock(p, Blocks.FARMLAND.defaultBlockState(), 3);
            farm.workstations.add(p);
        }
        List<TownsfolkEntity> people = new ArrayList<>();
        Map<Long, Integer> counts = new HashMap<>();
        for (int i = 0; i < 6; i++) {
            TownsfolkEntity f = folk(h, 2, 2);
            people.add(f);
            f.setProfession(Profession.FARMER);
            Building picked = v.farms.select(v, f, null);
            counts.merge(picked.framePos.asLong(), 1, Integer::sum);
        }
        h.assertTrue(
                counts.get(a.framePos.asLong()) == 3 && counts.get(b.framePos.asLong()) == 3,
                "Farmers did not balance");
        var f = people.getFirst();
        v.farms.assign(f.getUUID(), b.framePos.asLong());
        h.assertTrue(v.farms.select(v, f, b.framePos.asLong()) == b, "Manual assignment ignored");
        people.forEach(TownsfolkEntity::discard);
        h.succeed();
    }

    private static net.minecraft.world.entity.decoration.ItemFrame markedHouse(
            GameTestHelper h, int x, BuildingType type) {
        for (int dx = 0; dx <= 6; dx++)
            for (int z = 0; z <= 6; z++)
                for (int y = 1; y <= 5; y++)
                    h.setBlock(
                            new BlockPos(x + dx, y, z),
                            (dx == 0 || dx == 6 || z == 0 || z == 6 || y == 1 || y == 5)
                                    ? Blocks.STONE
                                    : Blocks.AIR);
        var door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH);
        h.setBlock(new BlockPos(x + 3, 2, 0), door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        h.setBlock(new BlockPos(x + 3, 3, 0), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        var frame =
                new net.minecraft.world.entity.decoration.ItemFrame(
                        h.getLevel(), h.absolutePos(new BlockPos(x + 3, 4, -1)), Direction.NORTH);
        frame.setItem(com.eli.townsfolk.item.ModItems.EMBLEMS.get(type).toStack());
        h.getLevel().addFreshEntity(frame);
        return frame;
    }

    @GameTest(template = "village_strip", batch = "territory", timeoutTicks = 200)
    public static void realEmblemsAttachBeyondTownHallRadius(GameTestHelper h) {
        java.util.Set<net.minecraft.world.level.ChunkPos> chunks = new java.util.HashSet<>();
        BlockPos from = h.absolutePos(new BlockPos(-1, 2, -2)),
                to = h.absolutePos(new BlockPos(150, 2, 8));
        for (int x = from.getX() >> 4; x <= to.getX() >> 4; x++)
            for (int z = from.getZ() >> 4; z <= to.getZ() >> 4; z++) {
                var chunk = new net.minecraft.world.level.ChunkPos(x, z);
                chunks.add(chunk);
                h.getLevel().setChunkForced(x, z, true);
                h.getLevel().getChunk(x, z);
            }
        h.runAtTickTime(
                10,
                () -> {
                    var hallFrame = markedHouse(h, 0, BuildingType.TOWN_HALL);
                    Village v =
                            new Village(UUID.randomUUID(), "Расширение", hallFrame.blockPosition());
                    v.officialsSpawned = true;
                    v.lastOfficialCheck = Integer.MAX_VALUE;
                    Building hall = BuildingScanner.scan(h.getLevel(), hallFrame);
                    h.assertTrue(hall != null, "Hall not recognized");
                    v.buildings.put(hall.framePos.asLong(), hall);
                    v.territory.accept(hall);
                    VillageSavedData.get(h.getLevel()).villages.put(v.id, v);
                    var first = markedHouse(h, 80, BuildingType.HOUSE_SMALL);
                    var second = markedHouse(h, 140, BuildingType.HOUSE_SMALL);
                    VillageManager manager = VillageManager.get(h.getLevel());
                    manager.inspectEmblem(first.blockPosition(), new UUID(0, 0));
                    h.runAtTickTime(
                            20,
                            () -> {
                                h.assertTrue(
                                        v.buildings.containsKey(first.blockPosition().asLong()),
                                        "First outlying house not attached");
                                manager.inspectEmblem(second.blockPosition(), new UUID(0, 0));
                            });
                    h.runAtTickTime(
                            30,
                            () -> {
                                h.assertTrue(
                                        v.buildings.containsKey(second.blockPosition().asLong()),
                                        "Second house beyond 96 blocks not attached");
                                h.assertTrue(
                                        v.isInside(second.blockPosition()),
                                        "New district is outside territory");
                                first.discard();
                                manager.rescan(v);
                                h.assertTrue(
                                        v.isInside(second.blockPosition()),
                                        "Demolition shrank village");
                                Village saved = Village.load(v.save());
                                h.assertTrue(
                                        saved.isInside(second.blockPosition()),
                                        "Territory lost after reload");
                                hallFrame.discard();
                                second.discard();
                                VillageSavedData.get(h.getLevel()).villages.remove(v.id);
                                for (var chunk : chunks)
                                    h.getLevel().setChunkForced(chunk.x, chunk.z, false);
                                h.succeed();
                            });
                });
    }

    @GameTest(template = "service_test", batch = "housing")
    public static void bedsSurviveAbsenceAndReleaseOnDeath(GameTestHelper h) {
        room(h);
        Village v = new Village(UUID.randomUUID(), "Жильё", h.absolutePos(new BlockPos(0, 2, 0)));
        Building house =
                new Building(
                        BuildingType.HOUSE_SMALL,
                        v.townHallFrame,
                        v.townHallFrame,
                        Direction.NORTH,
                        BoundingBox.fromCorners(
                                h.absolutePos(new BlockPos(0, 1, 0)),
                                h.absolutePos(new BlockPos(12, 5, 12))),
                        true);
        for (int i = 1; i <= 5; i++) {
            var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
            h.setBlock(new BlockPos(i * 2, 2, 3), bed.setValue(BedBlock.PART, BedPart.FOOT));
            h.setBlock(new BlockPos(i * 2, 2, 4), bed.setValue(BedBlock.PART, BedPart.HEAD));
        }
        BuildingScanner.refreshFully(h.getLevel(), house);
        v.buildings.put(house.framePos.asLong(), house);
        VillageSavedData.get(h.getLevel()).villages.put(v.id, v);
        TownsfolkEntity f = folk(h, 3, 6);
        f.setVillageId(v.id);
        BlockPos bed = v.claimBed(f);
        f.setHomeBed(bed);
        h.assertTrue(v.totalBeds() == 5 && v.freeBeds() == 4, "Small house still limits beds");
        h.assertTrue(v.claimBed(f).equals(bed) && v.bedOwners.size() == 1, "Duplicate reservation");
        v.validateBeds(h.getLevel(), Set.of(), 99999);
        h.assertTrue(
                v.bedOwners.containsValue(f.getUUID()), "Absence released a living resident's bed");
        f.hurt(h.getLevel().damageSources().genericKill(), 10000);
        h.assertTrue(!v.bedOwners.containsValue(f.getUUID()), "Death did not release bed");
        h.assertTrue(
                v.history.stream()
                        .anyMatch(
                                e ->
                                        e.kind == VillageEvent.Kind.DEATH
                                                && com.eli.townsfolk.text.Text.encode(e.text)
                                                        .contains("village.upgrade.death")),
                "Death missing profession/cause record");
        f.discard();
        VillageSavedData.get(h.getLevel()).villages.remove(v.id);
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "names")
    public static void savedNamesMigrateWithoutChangingManualNames(GameTestHelper h) {
        room(h);
        TownsfolkEntity f = folk(h, 3, 3);
        net.minecraft.nbt.CompoundTag old = new net.minecraft.nbt.CompoundTag();
        f.save(old);
        old.remove("NamesVersion");
        old.putBoolean("ManualName", false);
        old.putString("FolkName", "Alder");
        old.putString("CustomName", "{\"text\":\"Alder\"}");
        var loaded =
                (TownsfolkEntity)
                        net.minecraft.world.entity.EntityType.loadEntityRecursive(
                                old, h.getLevel(), e -> e);
        h.assertTrue(
                loaded != null && !loaded.getFolkName().equals("Alder"),
                "Generated name not migrated");
        old.putString("CustomName", "{\"text\":\"Мой герой\"}");
        loaded =
                (TownsfolkEntity)
                        net.minecraft.world.entity.EntityType.loadEntityRecursive(
                                old, h.getLevel(), e -> e);
        h.assertTrue(
                loaded != null && loaded.getFolkName().equals("Мой герой"),
                "Manual name overwritten");
        f.discard();
        h.succeed();
    }
}
