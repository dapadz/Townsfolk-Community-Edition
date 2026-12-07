package com.eli.townsfolk.village.work;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class ShiftLifecycleGameTests {
    @GameTest(template = "service_test", batch = "production_storage")
    public static void rejectReplacedStorageAndDoubleChestsAcrossBoundary(GameTestHelper h) {
        var level = h.getLevel();
        var p = h.absolutePos(new BlockPos(4, 2, 4));
        var bakery =
                new Building(
                        BuildingType.BAKERY,
                        p,
                        p,
                        Direction.NORTH,
                        BoundingBox.fromCorners(p, p.offset(0, 3, 3)),
                        true);
        bakery.containers.add(p);
        level.setBlock(p, Blocks.BARREL.defaultBlockState(), 2);
        h.assertTrue(
                MissedShifts.usableStorage(level, bakery, p), "Did not recognize a real barrel");
        level.setBlock(p, Blocks.FURNACE.defaultBlockState(), 2);
        h.assertTrue(
                !MissedShifts.usableStorage(level, bakery, p),
                "Treating a replacement furnace as stock");
        var left =
                Blocks.CHEST
                        .defaultBlockState()
                        .setValue(ChestBlock.FACING, Direction.NORTH)
                        .setValue(ChestBlock.TYPE, ChestType.LEFT);
        var other = p.relative(ChestBlock.getConnectedDirection(left));
        level.setBlock(p, left, 2);
        level.setBlock(other, left.setValue(ChestBlock.TYPE, ChestType.RIGHT), 2);
        h.assertTrue(
                !MissedShifts.usableStorage(level, bakery, p),
                "Accepted a double chest from another room");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "production_rejoin")
    public static void unloadSaveRejoinDoesNotManufactureAnotherDay(GameTestHelper h) {
        var level = h.getLevel();
        var base = new BlockPos(2, 2, 2);
        h.setBlock(base, Blocks.BARREL);
        h.setBlock(base.east(), Blocks.FURNACE);
        var pos = h.absolutePos(base);
        var town = new Village(UUID.randomUUID(), "Bakery test", pos);
        var saved = VillageSavedData.get(level);
        saved.villages.put(town.id, town);
        var bakery =
                new Building(
                        BuildingType.BAKERY,
                        pos,
                        pos,
                        Direction.NORTH,
                        BoundingBox.fromCorners(pos, pos.offset(3, 3, 3)),
                        true);
        bakery.mark(bakery.areas(), bakery.entrances());
        town.buildings.put(pos.asLong(), bakery);
        bakery.containers.add(pos);
        bakery.workstations.add(pos.east());
        var chest = (Container) level.getBlockEntity(pos);
        chest.setItem(0, new ItemStack(ModItems.FLOUR.get(), 12));
        chest.setItem(1, new ItemStack(Items.COAL, 4));
        var departed = ModEntities.TOWNSFOLK.get().create(level);
        departed.moveTo(pos.getX() + 1.5, pos.getY(), pos.getZ() + 1.5);
        departed.setProfession(Profession.BAKER);
        departed.setVillageId(town.id);
        level.addFreshEntity(departed);
        UUID id = departed.getUUID();
        town.farms.assign(id, pos.asLong());
        // ServerLevel stops tracking a newly hidden section before calling setRemoved.
        MissedShifts.onUnload(new EntityLeaveLevelEvent(departed, level));
        h.assertTrue(town.shifts.save().size() == 1, "No time recorded at the end of tracking");
        town.shifts.remove(id);
        departed.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        var pending = town.shifts.save();
        h.assertTrue(pending.size() == 1, "Chunk unload did not register the absent baker");
        var entry = pending.getCompound(0);
        entry.putInt("time", 1000);
        entry.putLong("day", 0);
        var worker = ModEntities.TOWNSFOLK.get().create(level);
        worker.setUUID(id);
        worker.setProfession(Profession.BAKER);
        worker.setVillageId(town.id);
        worker.moveTo(pos.getX() + 1.5, pos.getY(), pos.getZ() + 1.5);
        // Keep the game clock shared with other tests untouched.
        town.shifts.remove(id);
        level.addFreshEntity(worker);
        town.shifts.load(pending);
        town.shifts.joinedAt(level, town, worker, entry.getLong("left") + 10000);
        var ready = town.shifts.save();
        h.assertTrue(
                ready.size() == 1 && ready.getCompound(0).getInt("credit") == 2,
                "Incorrect bakery credit");
        town.shifts.load(ready);
        // Only the real first tick of this worker should start the saved batches.
        h.runAfterDelay(
                12,
                () -> {
                    h.assertTrue(
                            chest.countItem(Items.BREAD) == 6
                                    && chest.countItem(Items.COAL) == 2
                                    && chest.countItem(ModItems.FLOUR.get()) == 6,
                            "Failed to commit exactly two paid batches");
                    town.shifts.joinedAt(level, town, worker, level.getGameTime() + 24000);
                    h.assertTrue(town.shifts.save().isEmpty(), "Consumed work was credited twice");
                    worker.discard();
                    saved.villages.remove(town.id);
                    h.succeed();
                });
    }
}
