package com.eli.townsfolk.gametest.profession;

import static com.eli.townsfolk.gametest.profession.Fixture.TEMPLATE;
import static com.eli.townsfolk.gametest.profession.Fixture.fixture;
import static com.eli.townsfolk.gametest.profession.Fixture.run;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.justice.JailerWorkGoal;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.justice.JailCells;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks cell assignments, arrest for unpaid debts and jail door access. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class JailerGameTests {
    @GameTest(template = TEMPLATE)
    public static void cellsAndNonDuplicateAssignments(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.JAIL);
        for (int x = 3; x <= 9; x++)
            for (int z = 3; z <= 9; z++)
                for (int y = 2; y <= 4; y++)
                    if (x == 3 || x == 9 || z == 3 || z == 9)
                        f.block(x, y, z, Blocks.STONE.defaultBlockState());
        f.block(
                6,
                2,
                3,
                ModBlocks.JAIL_DOOR
                        .get()
                        .defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.SOUTH));
        f.block(
                6,
                3,
                3,
                ModBlocks.JAIL_DOOR
                        .get()
                        .defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.SOUTH)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        f.bed(5, 2, 7);
        f.scan();
        h.assertTrue(
                JailCells.cells(f.level, f.building).size() == 1, "Enclosed cell not discovered");
        TownsfolkEntity a = f.folk(Profession.FARMER, 5, 2, 5),
                b = f.folk(Profession.MINER, 7, 2, 5);
        a.jail(10);
        b.jail(10);
        h.assertTrue(
                JailCells.assign(f.level, f.village, f.building, a) != null,
                "First prisoner has no cell");
        h.assertTrue(
                JailCells.assign(f.level, f.village, f.building, b) == null,
                "Cell allocated twice");
        var assignedCell = JailCells.cells(f.level, f.building).getFirst();
        var corridor = f.at(6, 2, 2);
        a.teleportTo(corridor.getX() + .5, corridor.getY(), corridor.getZ() + .5);
        var custody = new com.eli.townsfolk.entity.ai.justice.JailGoal(a);
        custody.start();
        custody.tick();
        h.assertTrue(
                assignedCell.interior().contains(a.blockPosition()),
                "Convicted prisoner was left in the corridor");
        CompoundTag tag = new CompoundTag();
        a.addAdditionalSaveData(tag);
        h.assertTrue(tag.getCompound("Services").contains("CellBed"), "Cell assignment not saved");
        a.release();
        h.assertTrue(
                JailCells.assign(f.level, f.village, f.building, b) != null,
                "Released cell not reusable");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "cash_default")
    public static void guardUsesPrisonForAnUnpaidFoodLoanExactlyOnce(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.JAIL);
        for (int x = 3; x <= 9; x++)
            for (int z = 3; z <= 9; z++)
                for (int y = 2; y <= 4; y++)
                    if (x == 3 || x == 9 || z == 3 || z == 9)
                        f.block(x, y, z, Blocks.STONE.defaultBlockState());
        var door =
                ModBlocks.JAIL_DOOR
                        .get()
                        .defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.SOUTH);
        f.block(6, 2, 3, door);
        f.block(6, 3, 3, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        f.bed(5, 2, 7);
        f.scan();
        BlockPos frame = f.at(11, 2, 1);
        Building bank =
                new Building(
                        BuildingType.BANK,
                        frame,
                        frame,
                        Direction.WEST,
                        BoundingBox.fromCorners(f.at(10, 1, 1), f.at(12, 4, 4)),
                        true);
        f.block(11, 2, 2, Blocks.BARREL.defaultBlockState());
        f.block(11, 2, 3, Blocks.LECTERN.defaultBlockState());
        BuildingScanner.refreshFully(f.level, bank);
        f.village.buildings.put(frame.asLong(), bank);
        f.village.invalidateCaches();
        var guard = f.folk(Profession.GUARD, 4, 2, 5);
        var borrower = f.folk(Profession.UNEMPLOYED, 5, 2, 5);
        var banker = f.folk(Profession.BANKER, 10, 2, 2);
        borrower.clearPurse();
        long today = Calendar.day(f.level);
        var loan =
                ResourceLoan.cash(borrower.getUUID(), banker.getUUID(), frame.asLong(), today - 7);
        f.village.resourceLoans.put(borrower.getUUID(), loan);
        h.assertTrue(!new JailerWorkGoal(guard).canUse(), "A due date alone triggered prison");
        loan.judged = true;
        run(h, new JailerWorkGoal(guard), 5);
        h.assertTrue(
                loan.sentenced
                        && borrower.isJailed()
                        && borrower.getJailUntil() == today + 2
                        && f.building.beds.contains(borrower.services.cellBed),
                "The guard failed to use the prison for an overdue loan");
        borrower.release();
        h.assertTrue(
                !new JailerWorkGoal(guard).canUse()
                        && !ResourceLoan.load(loan.save()).requiresDetention(today + 2),
                "The same cash debt triggered a second sentence");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void debtArrestAndNonlethalArrow(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.JAIL);
        for (int x = 3; x <= 9; x++)
            for (int z = 3; z <= 9; z++)
                for (int y = 2; y <= 4; y++)
                    if (x == 3 || x == 9 || z == 3 || z == 9)
                        f.block(x, y, z, Blocks.STONE.defaultBlockState());
        f.block(
                6,
                2,
                3,
                ModBlocks.JAIL_DOOR
                        .get()
                        .defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.SOUTH));
        f.block(
                6,
                3,
                3,
                ModBlocks.JAIL_DOOR
                        .get()
                        .defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.SOUTH)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        f.bed(5, 2, 7);
        f.scan();
        TownsfolkEntity jailer = f.folk(Profession.JAILER, 4, 2, 5),
                borrower = f.folk(Profession.MILLER, 5, 2, 5);
        jailer.services.supplies.addItem(new ItemStack(Items.BOW));
        jailer.services.supplies.addItem(new ItemStack(Items.ARROW, 4));
        ResourceLoan loan = new ResourceLoan(borrower.getUUID(), "minecraft:wheat", 3, 10, -8);
        loan.judged = true;
        f.village.resourceLoans.put(borrower.getUUID(), loan);
        run(h, new JailerWorkGoal(jailer), 5);
        h.assertTrue(borrower.isJailed() && loan.sentenced, "Overdue borrower was not sentenced");
        h.assertTrue(
                borrower.getJailUntil() == com.eli.townsfolk.village.Calendar.day(f.level) + 2,
                "Wrong sentence length");
        borrower.services.escaping = true;
        borrower.setHealth(1);
        var arrow =
                new net.minecraft.world.entity.projectile.Arrow(
                        f.level, jailer, new ItemStack(Items.ARROW), new ItemStack(Items.BOW));
        arrow.getPersistentData().putUUID("TownsfolkCustodyTarget", borrower.getUUID());
        borrower.hurt(f.level.damageSources().arrow(arrow, jailer), 20);
        h.assertTrue(
                borrower.isAlive() && borrower.getHealth() == 1, "Custody arrow killed prisoner");
        borrower.release();
        h.assertTrue(!loan.overdue(99), "Same debt can trigger a second sentence");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void jailerCanEnterAndCloseTheServiceDoor(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.JAIL);
        f.block(6, 1, -1, Blocks.STONE.defaultBlockState());
        f.block(
                6,
                2,
                0,
                ModBlocks.JAIL_DOOR
                        .get()
                        .defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.NORTH));
        f.block(
                6,
                3,
                0,
                ModBlocks.JAIL_DOOR
                        .get()
                        .defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.NORTH)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        f.scan();
        TownsfolkEntity jailer = f.folk(Profession.JAILER, 6, 2, -1);
        JailerWorkGoal patrol = new JailerWorkGoal(jailer);
        h.assertTrue(
                patrol.canUse(),
                "Patrol could not start: assigned="
                        + ProfessionBuildings.workplace(jailer)
                        + ", ground="
                        + jailer.onGround()
                        + ", stand="
                        + com.eli.townsfolk.entity.ai.nav.Passages.stand(
                                f.level,
                                f.building.outsidePos(),
                                jailer.getBbWidth(),
                                jailer.getBbHeight())
                        + ", time="
                        + f.level.getDayTime()
                        + ", loaded="
                        + BuildingScanner.contentsLoaded(f.level, f.building.bounds));
        patrol.start();
        patrol.tick();
        h.assertTrue(
                f.level.getBlockState(f.at(6, 2, 0)).getValue(DoorBlock.OPEN),
                "Jailer cannot open service entrance");
        jailer.teleportTo(
                f.at(6, 2, 2).getX() + .5, f.at(6, 2, 2).getY(), f.at(6, 2, 2).getZ() + .5);
        patrol.tick();
        h.assertTrue(
                !f.level.getBlockState(f.at(6, 2, 0)).getValue(DoorBlock.OPEN),
                "Patrol left entrance open");
        patrol.stop();
        f.cleanup();
        h.succeed();
    }
}
