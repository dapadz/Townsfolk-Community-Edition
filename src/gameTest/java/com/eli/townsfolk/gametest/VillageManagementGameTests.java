package com.eli.townsfolk.gametest;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.book.VillageTerrain;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.VillageAnnouncements;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.production.Mineshaft;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class VillageManagementGameTests {
    private static Village village(GameTestHelper h) {
        for (int x = 0; x < 13; x++)
            for (int z = 0; z < 13; z++)
                for (int y = 1; y < 6; y++)
                    h.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
        Village v =
                new Village(UUID.randomUUID(), "Проверка", h.absolutePos(new BlockPos(6, 2, 6)));
        v.officialsSpawned = true;
        v.lastOfficialCheck = Integer.MAX_VALUE;
        VillageSavedData.get(h.getLevel()).villages.put(v.id, v);
        return v;
    }

    private static Building building(GameTestHelper h, Village v, BuildingType type, int x, int z) {
        BlockPos p = h.absolutePos(new BlockPos(x, 2, z));
        Building b =
                new Building(
                        type,
                        p,
                        p,
                        Direction.NORTH,
                        BoundingBox.fromCorners(p.offset(-1, -1, -1), p.offset(1, 2, 1)),
                        false);
        v.buildings.put(p.asLong(), b);
        v.invalidateCaches();
        return b;
    }

    private static TownsfolkEntity folk(
            GameTestHelper h, Village v, int x, int z, Profession profession) {
        TownsfolkEntity f = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        BlockPos p = h.absolutePos(new BlockPos(x, 2, z));
        f.moveTo(p.getX() + .5, p.getY(), p.getZ() + .5, 0, 0);
        f.setNoAi(true);
        f.setOnGround(true);
        f.setVillageId(v.id);
        f.setProfession(profession);
        h.getLevel().addFreshEntity(f);
        return f;
    }

    private static void done(GameTestHelper h, Village v, TownsfolkEntity f) {
        f.discard();
        VillageSavedData.get(h.getLevel()).villages.remove(v.id);
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "management")
    public static void twoWarehousesChooseStockAndRoom(GameTestHelper h) {
        Village v = village(h);
        Building a = building(h, v, BuildingType.STORAGE, 3, 3),
                b = building(h, v, BuildingType.STORAGE, 9, 3);
        for (Building store : List.of(a, b)) {
            h.getLevel().setBlock(store.framePos, Blocks.BARREL.defaultBlockState(), 3);
            store.containers.add(store.framePos);
        }
        var first = StorageAccess.container(h.getLevel(), a.framePos);
        var second = StorageAccess.container(h.getLevel(), b.framePos);
        second.setItem(0, new ItemStack(Items.BREAD, 8));
        TownsfolkEntity f = folk(h, v, 4, 5, Profession.FARMER);
        h.assertTrue(
                b.framePos.equals(StorageAccess.food(f, s -> s.is(Items.BREAD), Set.of())),
                "Empty nearest warehouse hid food in second");
        for (int i = 0; i < first.getContainerSize(); i++)
            first.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        f.inventory.setItem(0, new ItemStack(Items.OAK_LOG, 5));
        h.assertTrue(
                b.framePos.equals(StorageAccess.deposit(f, Set.of())),
                "Full first warehouse hid room in second");
        ItemStack remote = f.buyFromStorage(v, s -> s.is(Items.BREAD), 1, true);
        h.assertTrue(
                remote.isEmpty() && second.getItem(0).getCount() == 8, "Removed supplies remotely");
        done(h, v, f);
    }

    @GameTest(template = "service_test", batch = "management")
    public static void minersKeepSecondMineAssignmentAcrossReload(GameTestHelper h) {
        Village v = village(h);
        Building a = building(h, v, BuildingType.MINE, 3, 3),
                b = building(h, v, BuildingType.MINE, 9, 3);
        TownsfolkEntity f = folk(h, v, 4, 5, Profession.MINER);
        v.farms.assign(f.getUUID(), b.framePos.asLong());
        h.assertTrue(v.farms.select(v, f, null) == b, "Second mine ignored");
        Village copy = Village.load(v.save());
        h.assertTrue(
                copy.farms.select(copy, f, null).framePos.equals(b.framePos),
                "Assignment lost on reload");
        v.buildings.remove(b.framePos.asLong());
        v.invalidateCaches();
        h.assertTrue(
                v.farms.select(v, f, null) == a && !v.farms.pinned(f.getUUID()),
                "Removed mine did not release assignment");
        done(h, v, f);
    }

    @GameTest(template = "service_test", batch = "management")
    public static void changingToGuardReleasesCivilianBed(GameTestHelper h) {
        Village v = village(h);
        Building home = building(h, v, BuildingType.HOUSE_SMALL, 3, 3);
        TownsfolkEntity f = folk(h, v, 4, 5, Profession.FARMER);
        BlockPos bed = home.framePos;
        home.beds.add(bed);
        v.bedOwners.put(bed.asLong(), f.getUUID());
        f.setHomeBed(bed);
        f.setProfession(Profession.GUARD);
        h.assertTrue(
                f.getHomeBed() == null && !v.bedOwners.containsValue(f.getUUID()),
                "Guard retained civilian bed");
        h.assertTrue(v.claimBed(f) == null, "Guard acquired civilian bed without barracks");
        done(h, v, f);
    }

    @GameTest(template = "service_test", batch = "management")
    public static void doubleChestIsCountedOnce(GameTestHelper h) {
        Village v = village(h);
        Building store = building(h, v, BuildingType.STORAGE, 5, 5);
        BlockPos a = store.framePos, b = a.east();
        h.getLevel()
                .setBlock(
                        a,
                        Blocks.CHEST
                                .defaultBlockState()
                                .setValue(ChestBlock.FACING, Direction.NORTH),
                        3);
        h.getLevel()
                .setBlock(
                        b,
                        Blocks.CHEST
                                .defaultBlockState()
                                .setValue(ChestBlock.FACING, Direction.NORTH),
                        3);
        store.containers.addAll(List.of(a, b, a));
        StorageAccess.container(h.getLevel(), a).setItem(0, new ItemStack(Items.BREAD, 7));
        h.assertTrue(
                v.countInStorage(h.getLevel(), s -> s.is(Items.BREAD)) == 7,
                "Double chest counted more than once");
        VillageSavedData.get(h.getLevel()).villages.remove(v.id);
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "management")
    public static void payrollKeepsDebtAndPaysOnce(GameTestHelper h) {
        Village v = village(h);
        TownsfolkEntity f = folk(h, v, 4, 5, Profession.TEACHER);
        v.coffers = 0;
        int purse = f.getPurse();
        v.payroll.invoice(f, 300);
        h.assertTrue(v.payroll.account(f.getUUID()).debt == 300, "Empty treasury erased debt");
        v.coffers = 200;
        v.payroll.settle(h.getLevel());
        h.assertTrue(
                f.getPurse() == purse + 200 && v.payroll.account(f.getUUID()).debt == 100,
                "Partial settlement incorrect");
        v.payroll.settle(h.getLevel());
        h.assertTrue(f.getPurse() == purse + 200, "Repeated settlement created money");
        done(h, v, f);
    }

    private static final class RecordingPlayer extends net.minecraft.server.level.ServerPlayer {
        final java.util.List<net.minecraft.network.chat.Component> messages =
                new java.util.ArrayList<>();

        RecordingPlayer(GameTestHelper h) {
            super(
                    h.getLevel().getServer(),
                    h.getLevel(),
                    new com.mojang.authlib.GameProfile(UUID.randomUUID(), "test"),
                    net.minecraft.server.level.ClientInformation.createDefault());
        }

        @Override
        public void displayClientMessage(
                net.minecraft.network.chat.Component message, boolean overlay) {
            messages.add(message);
        }
    }

    @GameTest(template = "service_test", batch = "management")
    public static void bothPlayersReceiveEveryVillageEventOnce(GameTestHelper h) {
        Village v = village(h);
        Building district = building(h, v, BuildingType.FARM, 140, 0);
        v.territory.accept(district);
        RecordingPlayer one = new RecordingPlayer(h),
                two = new RecordingPlayer(h),
                outside = new RecordingPlayer(h);
        one.setPos(v.center().getX(), v.center().getY(), v.center().getZ());
        two.setPos(district.framePos.getX(), district.framePos.getY(), district.framePos.getZ());
        outside.setPos(v.center().getX() + 1000, 64, v.center().getZ());
        for (String event : List.of("wedding", "birth", "merchant"))
            VillageAnnouncements.send(
                    List.of(one, two, outside, two),
                    v,
                    net.minecraft.network.chat.Component.translatable("test." + event),
                    false);
        h.assertTrue(
                one.messages.size() == 3 && two.messages.size() == 3 && outside.messages.isEmpty(),
                "Events lost, duplicated or sent outside village");
        h.assertTrue(
                two.messages.getFirst().getContents()
                        instanceof net.minecraft.network.chat.contents.TranslatableContents,
                "Server flattened translated event");
        VillageSavedData.get(h.getLevel()).villages.remove(v.id);
        h.succeed();
    }

    private static final class TreeProbe
            extends com.eli.townsfolk.entity.ai.work.LumberjackWorkGoal {
        TreeProbe(TownsfolkEntity f) {
            super(f);
        }

        BlockPos discover(Building b) {
            this.workplace = b;
            return findTarget();
        }
    }

    @GameTest(template = "service_test", batch = "resources")
    public static void lumberjackFindsTreeAboveOldHeightLimit(GameTestHelper h) {
        Village v = village(h);
        Building yard = building(h, v, BuildingType.LUMBERYARD, 4, 4);
        TownsfolkEntity f = folk(h, v, 5, 5, Profession.LUMBERJACK);
        BlockPos ground = h.absolutePos(new BlockPos(8, 1, 7));
        h.getLevel().setBlock(ground, Blocks.DIRT.defaultBlockState(), 3);
        for (int y = 1; y <= 28; y++)
            h.getLevel().setBlock(ground.above(y), Blocks.OAK_LOG.defaultBlockState(), 3);
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                h.getLevel()
                        .setBlock(
                                ground.offset(x, 29, z),
                                Blocks.OAK_LEAVES
                                        .defaultBlockState()
                                        .setValue(LeavesBlock.DISTANCE, 1),
                                3);
        BlockPos found = new TreeProbe(f).discover(yard);
        h.assertTrue(found != null, "Tall tree above 24-block limit was invisible");
        v.protectedTrees.add(ground.above().asLong());
        v.unfinishedFells.clear();
        f.setClaimedTree(null);
        h.assertTrue(new TreeProbe(f).discover(yard) == null, "Protected tree was selected");
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                for (int y = 1; y <= 29; y++)
                    h.getLevel()
                            .setBlock(ground.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
        done(h, v, f);
    }

    @GameTest(template = "service_test", batch = "resources")
    public static void mineFindsStoneAndRejectsWater(GameTestHelper h) {
        Village v = village(h);
        Building mine = building(h, v, BuildingType.MINE, 6, 6);
        BlockPos face = Mineshaft.at(mine, 1);
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = 0; dz < 3; dz++)
                h.getLevel().setBlock(face.offset(dx, 2, dz), Blocks.STONE.defaultBlockState(), 3);
        h.getLevel().setBlock(face, Blocks.STONE.defaultBlockState(), 3);
        h.assertTrue(
                Mineshaft.face(h.getLevel(), v, mine).block() != null,
                "Mine did not find stone face: "
                        + Mineshaft.face(h.getLevel(), v, mine)
                        + ", sky="
                        + h.getLevel().canSeeSky(face.above())
                        + ", rock="
                        + Mineshaft.workable(h.getLevel(), v, mine, face));
        h.getLevel().setBlock(face.east(), Blocks.WATER.defaultBlockState(), 3);
        h.assertTrue(
                Mineshaft.face(h.getLevel(), v, mine).blocked(), "Mine ignored dangerous water");
        VillageSavedData.get(h.getLevel()).villages.remove(v.id);
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "management")
    public static void thirdWarehouseAndReservedRations(GameTestHelper h) {
        Village v = village(h);
        TownsfolkEntity f = folk(h, v, 6, 6, Profession.FARMER);
        var stores = new java.util.ArrayList<Building>();
        for (int x : new int[] {3, 6, 9}) {
            Building b = building(h, v, BuildingType.STORAGE, x, 3);
            h.getLevel().setBlock(b.framePos, Blocks.BARREL.defaultBlockState(), 3);
            b.containers.add(b.framePos);
            StorageAccess.container(h.getLevel(), b.framePos)
                    .setItem(0, new ItemStack(Items.BREAD, 8));
            stores.add(b);
        }
        StorageAccess.blocked(f, stores.get(0).framePos);
        StorageAccess.blocked(f, stores.get(1).framePos);
        h.assertTrue(
                stores.get(2)
                        .framePos
                        .equals(StorageAccess.food(f, s -> s.is(Items.BREAD), Set.of())),
                "Blocked stores hid third candidate");
        f.inventory.setItem(0, new ItemStack(Items.BREAD, 3));
        h.assertTrue(
                StorageAccess.deposit(f, Set.of()) == null,
                "Reserved rations caused endless delivery trips");
        f.inventory.setItem(1, new ItemStack(Items.OAK_LOG, 2));
        h.assertTrue(
                stores.get(2).framePos.equals(StorageAccess.deposit(f, Set.of())),
                "Third store rejected deliverable goods");
        done(h, v, f);
    }

    @GameTest(template = "service_test", batch = "management")
    public static void terrainDoesNotLoadUnknownChunks(GameTestHelper h) {
        int x = 800000, z = 800000;
        h.assertTrue(
                !h.getLevel().hasChunk(x * 2, z * 2), "Fixture unexpectedly loaded remote chunk");
        int[] pixels = VillageTerrain.sample(h.getLevel(), x, z);
        h.assertTrue(
                java.util.Arrays.stream(pixels).allMatch(c -> c == 0),
                "Unknown terrain invented colours");
        h.assertTrue(!h.getLevel().hasChunk(x * 2, z * 2), "Map forced a remote chunk load");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "management")
    public static void absentResidentsKeepTheirProportionalPay(GameTestHelper h) {
        Village v = village(h);
        TownsfolkEntity loaded = folk(h, v, 4, 5, Profession.TEACHER);
        UUID absent = UUID.randomUUID();
        int purse = loaded.getPurse();
        v.payroll.account(loaded.getUUID()).debt = 300;
        v.payroll.account(absent).debt = 300;
        v.coffers = 400;
        v.payroll.settle(h.getLevel());
        h.assertTrue(
                loaded.getPurse() == purse + 200
                        && v.payroll.account(absent).pending == 200
                        && v.coffers == 0,
                "Absent resident lost proportional share");
        v.payroll.load(v.payroll.save());
        TownsfolkEntity returned = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        returned.setUUID(absent);
        returned.setNoAi(true);
        returned.setVillageId(v.id);
        returned.setProfession(Profession.TEACHER);
        returned.moveTo(loaded.getX() + 1, loaded.getY(), loaded.getZ(), 0, 0);
        h.getLevel().addFreshEntity(returned);
        int before = returned.getPurse();
        v.payroll.tick(returned);
        v.payroll.tick(returned);
        h.assertTrue(
                returned.getPurse() == before + 200
                        && v.payroll.account(absent).pending == 0
                        && v.payroll.account(absent).debt == 100,
                "Reserved pay duplicated or disappeared on reload");
        returned.discard();
        done(h, v, loaded);
    }
}
