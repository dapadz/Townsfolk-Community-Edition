package com.eli.townsfolk.gametest.profession;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Shared village, workplace and resident setup for the profession GameTests. */
final class Fixture {
    static final String TEMPLATE = "service_test";

    final GameTestHelper helper;
    final ServerLevel level;
    final Village village;
    final Building building;
    final Container chest;

    private Fixture(
            GameTestHelper helper,
            ServerLevel level,
            Village village,
            Building building,
            Container chest) {
        this.helper = helper;
        this.level = level;
        this.village = village;
        this.building = building;
        this.chest = chest;
    }

    BlockPos at(int x, int y, int z) {
        return helper.absolutePos(new BlockPos(x, y, z));
    }

    void block(int x, int y, int z, net.minecraft.world.level.block.state.BlockState state) {
        level.setBlock(at(x, y, z), state, 3);
    }

    TownsfolkEntity folk(Profession profession, int x, int y, int z) {
        TownsfolkEntity folk = ModEntities.TOWNSFOLK.get().create(level);
        folk.setNoAi(true);
        folk.setVillageId(village.id);
        folk.setProfession(profession);
        folk.moveTo(at(x, y, z).getX() + .5, at(x, y, z).getY(), at(x, y, z).getZ() + .5, 0, 0);
        folk.credit(2000);
        level.addFreshEntity(folk);
        var people = new ArrayList<>(village.residentsCache);
        people.add(folk);
        village.residentsCache = people;
        return folk;
    }

    void scan() {
        BuildingScanner.refreshFully(level, building);
        village.invalidateCaches();
    }

    void bed(int x, int y, int z) {
        block(
                x,
                y,
                z,
                Blocks.RED_BED
                        .defaultBlockState()
                        .setValue(BedBlock.FACING, Direction.NORTH)
                        .setValue(BedBlock.PART, BedPart.FOOT));
        block(
                x,
                y,
                z - 1,
                Blocks.RED_BED
                        .defaultBlockState()
                        .setValue(BedBlock.FACING, Direction.NORTH)
                        .setValue(BedBlock.PART, BedPart.HEAD));
    }

    void emblem(Building b) {
        var frame =
                new net.minecraft.world.entity.decoration.ItemFrame(
                        level, b.framePos, Direction.NORTH);
        frame.setItem(new ItemStack(ModItems.EMBLEMS.get(b.type).get()));
        CompoundTag tag = new CompoundTag();
        frame.addAdditionalSaveData(tag);
        tag.putBoolean("Fixed", true);
        frame.readAdditionalSaveData(tag);
        frame.addTag(village.id.toString());
        level.addFreshEntity(frame);
    }

    /** Remove the residents, tagged entities and saved village created for this test. */
    void cleanup() {
        var removal = new ArrayList<net.minecraft.world.entity.Entity>();
        for (var entity : level.getAllEntities())
            if (entity != null
                    && (entity instanceof TownsfolkEntity f && village.id.equals(f.getVillageId())
                            || entity.getTags().contains(village.id.toString())))
                removal.add(entity);
        removal.forEach(net.minecraft.world.entity.Entity::discard);
        VillageSavedData.get(level).villages.remove(village.id);
    }

    /** Register a workplace and town hall in the test structure for the duration of a scenario. */
    static Fixture fixture(GameTestHelper h, BuildingType type) {
        ServerLevel level = h.getLevel();
        level.setDayTime(25000);
        for (int x = 0; x < 13; x++)
            for (int z = 0; z < 13; z++)
                for (int y = 1; y <= 5; y++) {
                    boolean wall = x == 0 || z == 0 || x == 12 || z == 12 || y == 1 || y == 5;
                    h.setBlock(new BlockPos(x, y, z), wall ? Blocks.STONE : Blocks.AIR);
                }
        BlockPos anchor = h.absolutePos(new BlockPos(6, 2, 0));
        Village village =
                new Village(
                        UUID.randomUUID(),
                        "Service test",
                        type == BuildingType.TOWN_HALL
                                ? anchor
                                : h.absolutePos(new BlockPos(0, 2, 6)));
        village.officialsSpawned = true;
        village.lastOfficialCheck = Integer.MAX_VALUE;
        // Keep unrelated daily epidemics out of deterministic work scenarios.
        village.lastSocialDay = Calendar.day(level);
        Building b =
                new Building(
                        type,
                        anchor,
                        anchor,
                        Direction.NORTH,
                        BoundingBox.fromCorners(
                                h.absolutePos(new BlockPos(0, 1, 0)),
                                h.absolutePos(new BlockPos(12, 5, 12))),
                        true);
        village.buildings.put(anchor.asLong(), b);
        VillageSavedData.get(level).villages.put(village.id, village);
        h.setBlock(new BlockPos(3, 2, 3), Blocks.CHEST);
        Fixture f =
                new Fixture(
                        h,
                        level,
                        village,
                        b,
                        (Container) level.getBlockEntity(h.absolutePos(new BlockPos(3, 2, 3))));
        f.scan();
        f.emblem(b);
        if (type != BuildingType.TOWN_HALL) {
            BlockPos hallPos = village.townHallFrame;
            Building hall =
                    new Building(
                            BuildingType.TOWN_HALL,
                            hallPos,
                            hallPos,
                            Direction.WEST,
                            BoundingBox.fromCorners(f.at(0, 1, 5), f.at(1, 4, 7)),
                            true);
            village.buildings.put(hallPos.asLong(), hall);
            f.emblem(hall);
            village.invalidateCaches();
        }
        return f;
    }

    /** Run one job directly for up to the supplied tick budget. */
    static void run(GameTestHelper h, Goal goal, int ticks) {
        h.assertTrue(goal.canUse(), "Job could not start");
        goal.start();
        for (int i = 0; i < ticks && goal.canContinueToUse(); i++) goal.tick();
        goal.stop();
    }

    /** Advance only the external block entity using its native ticker and recipes. */
    static <T extends net.minecraft.world.level.block.entity.BlockEntity> void tickMachine(
            Fixture f,
            BlockPos pos,
            net.minecraft.world.level.block.entity.BlockEntityType<T> type,
            java.util.function.BooleanSupplier finished) {
        T machine = type.getBlockEntity(f.level, pos);
        var ticker = f.level.getBlockState(pos).getTicker(f.level, type);
        f.helper.assertTrue(ticker != null && machine != null, "Missing native machine ticker");
        for (int tick = 0; tick < 24000 && !finished.getAsBoolean(); tick++)
            ticker.tick(f.level, pos, f.level.getBlockState(pos), machine);
    }
}
