package com.eli.townsfolk.gametest.profession;

import static com.eli.townsfolk.gametest.profession.Fixture.TEMPLATE;
import static com.eli.townsfolk.gametest.profession.Fixture.fixture;
import static com.eli.townsfolk.gametest.profession.Fixture.run;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.household.SleepGoal;
import com.eli.townsfolk.entity.ai.social.FollowNannyGoal;
import com.eli.townsfolk.entity.ai.social.NannyWorkGoal;
import com.eli.townsfolk.entity.ai.work.FirefighterWorkGoal;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks firefighting, childcare and daily school routines. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class CivicWorkGameTests {
    @GameTest(template = TEMPLATE)
    public static void fireUsesAndRefillsWater(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.FIRE_STATION);
        f.block(6, 2, 4, Blocks.WATER.defaultBlockState());
        f.scan();
        f.block(5, 2, 4, Blocks.FIRE.defaultBlockState());
        TownsfolkEntity firefighter = f.folk(Profession.FIREFIGHTER, 4, 2, 4);
        firefighter.services.supplies.addItem(new ItemStack(Items.WATER_BUCKET));
        run(h, new FirefighterWorkGoal(firefighter), 40);
        h.assertTrue(f.level.getBlockState(f.at(5, 2, 4)).isAir(), "Fire remains");
        h.assertTrue(
                firefighter.services.supplies.countItem(Items.BUCKET) == 1,
                "Water was not consumed");
        run(h, new FirefighterWorkGoal(firefighter), 40);
        h.assertTrue(
                firefighter.services.supplies.countItem(Items.WATER_BUCKET) == 1,
                "Water was not refilled");
        h.assertTrue(
                f.level.getBlockState(f.at(5, 2, 4)).isAir(), "Extinguishing flooded the building");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void nannyClaimsChildExclusively(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.SCHOOL);
        TownsfolkEntity nanny = f.folk(Profession.NANNY, 3, 2, 8),
                other = f.folk(Profession.NANNY, 4, 2, 8),
                child = f.folk(Profession.CHILD, 5, 2, 8);
        NannyWorkGoal goal = new NannyWorkGoal(nanny);
        h.assertTrue(goal.canUse(), "Nanny did not claim child");
        h.assertTrue(!new NannyWorkGoal(other).canUse(), "Two nannies claimed same child");
        h.assertTrue(new FollowNannyGoal(child).canUse(), "Child did not follow nanny");
        goal.stop();
        child.fallIll(70, 0);
        h.assertTrue(!new NannyWorkGoal(other).canUse(), "Ill child sent to school");
        f.cleanup();
        h.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "escort", timeoutTicks = 700)
    public static void nannyWalksChildToSchoolAndBackHome(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.SCHOOL);
        f.bed(10, 2, 11);
        BlockPos frame = f.at(11, 2, 10);
        Building home =
                new Building(
                        BuildingType.HOUSE_SMALL,
                        frame,
                        frame,
                        Direction.EAST,
                        BoundingBox.fromCorners(f.at(8, 1, 8), f.at(12, 5, 12)),
                        true);
        home.beds.add(f.at(10, 2, 10));
        f.village.buildings.put(frame.asLong(), home);
        f.emblem(home);
        f.village.invalidateCaches();
        TownsfolkEntity nanny = f.folk(Profession.NANNY, 7, 2, 9),
                child = f.folk(Profession.CHILD, 9, 2, 9);
        child.setHomeBed(f.at(10, 2, 10));
        f.village.bedOwners.put(f.at(10, 2, 10).asLong(), child.getUUID());
        nanny.setNoAi(false);
        child.setNoAi(false);
        boolean[] seen = {false, false, false};
        h.onEachTick(
                () -> {
                    if (child.services.escort != null) seen[seen[1] ? 2 : 0] = true;
                    if (!seen[1]
                            && seen[0]
                            && child.services.escort == null
                            && child.blockPosition().closerThan(f.building.insidePos(), 4)) {
                        seen[1] = true;
                        f.level.setDayTime(35500);
                    }
                });
        h.succeedWhen(
                () -> {
                    h.assertTrue(
                            seen[0]
                                    && seen[1]
                                    && seen[2]
                                    && child.services.escort == null
                                    && child.blockPosition().closerThan(home.insidePos(), 4),
                            "Nanny did not complete both routes: school="
                                    + seen[1]
                                    + ", returning="
                                    + seen[2]
                                    + ", nanny="
                                    + nanny.blockPosition()
                                    + ", child="
                                    + child.blockPosition()
                                    + ", status="
                                    + nanny.getWorkStatus().getString()
                                    + ", childGoals="
                                    + child.goalSelector.getAvailableGoals().stream()
                                            .filter(g -> g.isRunning())
                                            .map(g -> g.getGoal().getClass().getSimpleName())
                                            .toList()
                                    + ", escort="
                                    + child.services.escort
                                    + ", home="
                                    + child.getHomeBed()
                                    + ", time="
                                    + f.level.getDayTime());
                    f.cleanup();
                });
    }

    @GameTest(template = TEMPLATE, batch = "full_day", timeoutTicks = 24100)
    public static void fullDayReturnsToWorkAndSleeps(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.SCHOOL);
        f.level.setDayTime(24000);
        f.block(5, 2, 4, Blocks.LECTERN.defaultBlockState());
        f.bed(8, 2, 8);
        f.scan();
        Building home =
                new Building(
                        BuildingType.HOUSE_SMALL,
                        f.at(12, 2, 6),
                        f.at(12, 2, 6),
                        Direction.EAST,
                        f.building.bounds,
                        true);
        home.beds.add(f.at(8, 2, 7));
        f.village.buildings.put(home.framePos.asLong(), home);
        f.emblem(home);
        f.village.invalidateCaches();
        TownsfolkEntity teacher = f.folk(Profession.TEACHER, 4, 2, 4);
        teacher.setNoAi(false);
        teacher.inventory.addItem(new ItemStack(Items.BREAD, 64));
        teacher.setHomeBed(f.at(8, 2, 7));
        f.village.bedOwners.put(f.at(8, 2, 7).asLong(), teacher.getUUID());
        boolean[] seen = new boolean[4];
        h.onEachTick(
                () -> {
                    long time = f.level.getDayTime() % 24000;
                    if (time >= 1000 && time < 5250 && teacher.isWorking()) seen[0] = true;
                    if (time >= 5300 && time < 6700 && !teacher.isWorking()) seen[1] = true;
                    if (time >= 7000 && time < 11000 && teacher.isWorking()) seen[2] = true;
                    if (time >= 12800
                            && teacher.activeGoal(SleepGoal.class)
                            && teacher.getSleepingPos().filter(f.at(8, 2, 7)::equals).isPresent())
                        seen[3] = true;
                });
        h.runAtTickTime(
                24000,
                () -> {
                    h.assertTrue(
                            seen[0] && seen[1] && seen[2] && seen[3],
                            "Day failed: "
                                    + java.util.Arrays.toString(seen)
                                    + ", "
                                    + teacher.getWorkStatus().getString()
                                    + ", "
                                    + teacher.blockPosition());
                    h.assertTrue(
                            f.village.payroll.account(teacher.getUUID()).earned > 0,
                            "Useful teaching earned no income");
                    f.cleanup();
                    h.succeed();
                });
    }
}
