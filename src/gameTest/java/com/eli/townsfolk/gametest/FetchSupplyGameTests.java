package com.eli.townsfolk.gametest;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class FetchSupplyGameTests {
    private record Fixture(
            Village village,
            TownsfolkEntity folk,
            TownsfolkEntity seller,
            BlockPos chest,
            FetchSupplyGoal goal) {}

    private static Fixture setup(GameTestHelper helper) {
        for (int x = 1; x < 10; x++)
            for (int z = 1; z < 10; z++)
                for (int y = 1; y < 6; y++) {
                    helper.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
                }
        BlockPos chest = helper.absolutePos(new BlockPos(4, 2, 4));
        Village village = new Village(UUID.randomUUID(), "Fetch regression", chest);
        village.officialsSpawned = true;
        village.lastOfficialCheck = Integer.MAX_VALUE;
        VillageSavedData.get(helper.getLevel()).villages.put(village.id, village);
        Building store =
                new Building(
                        BuildingType.LUMBERYARD,
                        chest,
                        chest,
                        Direction.NORTH,
                        BoundingBox.fromCorners(chest.offset(-1, -1, -1), chest.offset(1, 2, 1)),
                        false);
        store.containers.add(chest);
        village.buildings.put(chest.asLong(), store);
        village.invalidateCaches();
        helper.getLevel().setBlock(chest, Blocks.BARREL.defaultBlockState(), 3);
        StorageAccess.container(helper.getLevel(), chest)
                .setItem(0, ModComponents.mark(new ItemStack(Items.OAK_LOG, 8)));
        TownsfolkEntity folk = ModEntities.TOWNSFOLK.get().create(helper.getLevel());
        folk.moveTo(chest.getX() + 1.5, chest.getY(), chest.getZ() + .5, 0, 0);
        folk.setNoAi(true);
        folk.setOnGround(true);
        folk.setVillageId(village.id);
        helper.getLevel().addFreshEntity(folk);
        TownsfolkEntity seller = ModEntities.TOWNSFOLK.get().create(helper.getLevel());
        seller.moveTo(chest.getX() - .5, chest.getY(), chest.getZ() + .5, 0, 0);
        seller.setNoAi(true);
        seller.setVillageId(village.id);
        seller.setProfession(Profession.LUMBERJACK);
        helper.getLevel().addFreshEntity(seller);
        village.residentsCache = java.util.List.of(folk, seller);
        village.noteResident(seller);
        village.farms.assignHire(seller.getUUID(), store.framePos.asLong());
        folk.credit(200);
        FetchSupplyGoal.request(folk, stack -> stack.is(Items.OAK_LOG), 2, false);
        return new Fixture(village, folk, seller, chest, new FetchSupplyGoal(folk));
    }

    private static void cleanup(GameTestHelper helper, Fixture fixture) {
        fixture.goal.stop();
        fixture.folk.discard();
        fixture.seller.discard();
        VillageSavedData.get(helper.getLevel()).villages.remove(fixture.village.id);
    }

    @GameTest(template = "service_test", batch = "fetch_supply")
    public static void completedFetchSurvivesExtraSelectorTick(GameTestHelper helper) {
        Fixture fixture = setup(helper);
        try {
            GoalSelector selector = new GoalSelector(() -> helper.getLevel().getProfiler());
            selector.addGoal(0, fixture.goal);
            selector.tick();
            helper.assertTrue(
                    WorkSupplies.count(fixture.folk.inventory, s -> s.is(Items.OAK_LOG)) == 2,
                    "Fetch did not transfer requested supplies");
            helper.assertTrue(
                    !fixture.goal.canContinueToUse(), "Completed fetch is still eligible");
            // Mob can tick every-tick goals again before GoalSelector runs its cleanup.
            selector.tickRunningGoals(false);
            selector.tick();
            helper.assertTrue(
                    selector.getAvailableGoals().stream().noneMatch(g -> g.isRunning()),
                    "Completed fetch did not stop");
            fixture.goal.tick();
            helper.assertTrue(
                    StorageAccess.container(helper.getLevel(), fixture.chest).getItem(0).getCount()
                                    == 6
                            && WorkSupplies.count(fixture.folk.inventory, s -> s.is(Items.OAK_LOG))
                                    == 2,
                    "Extra ticks transferred supplies twice");
            helper.assertTrue(
                    fixture.seller.getPurse() > 0
                            && fixture.folk.getPurse() + fixture.seller.getPurse() == 200,
                    "The seller did not receive exactly what the buyer spent");
        } finally {
            cleanup(helper, fixture);
        }
        helper.succeed();
    }

    @GameTest(template = "service_test", batch = "fetch_supply")
    public static void fetchCancelsWhenResidentLosesVillage(GameTestHelper helper) {
        Fixture fixture = setup(helper);
        try {
            helper.assertTrue(fixture.goal.canUse(), "Fetch did not find the stocked supplier");
            fixture.goal.start();
            fixture.folk.setVillageId(null);
            fixture.goal.tick();
            helper.assertTrue(
                    !fixture.goal.canContinueToUse(), "Fetch continued without a village");
            helper.assertTrue(
                    StorageAccess.container(helper.getLevel(), fixture.chest).getItem(0).getCount()
                                    == 8
                            && WorkSupplies.count(fixture.folk.inventory, s -> s.is(Items.OAK_LOG))
                                    == 0,
                    "Cancelled fetch changed inventory");
        } finally {
            cleanup(helper, fixture);
        }
        helper.succeed();
    }
}
