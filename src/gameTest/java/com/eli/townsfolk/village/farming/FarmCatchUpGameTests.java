package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.food.NativeDrinks;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class FarmCatchUpGameTests {
    private record Fixture(
            GameTestHelper h,
            Village village,
            Building site,
            TownsfolkEntity worker,
            Container chest)
            implements AutoCloseable {
        boolean work() {
            return FarmCatchUp.perform(h.getLevel(), village, worker, site, List.of(chest));
        }

        @Override
        public void close() {
            worker.discard();
            VillageSavedData.get(h.getLevel()).villages.remove(village.id);
        }
    }

    private static Fixture setup(GameTestHelper h, Profession role) {
        var level = h.getLevel();
        var gate = new BlockPos(2, 2, 6);
        boolean pen = Husbandry.livestock(role.workplace);
        for (int x = 1; x <= 11; x++)
            for (int z = 1; z <= 11; z++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                if (pen
                        && x >= 2
                        && x <= 10
                        && z >= 2
                        && z <= 10
                        && (x == 2 || x == 10 || z == 2 || z == 10))
                    h.setBlock(new BlockPos(x, 2, z), Blocks.OAK_FENCE);
            }
        if (pen) {
            h.setBlock(
                    gate,
                    Blocks.OAK_FENCE_GATE
                            .defaultBlockState()
                            .setValue(FenceGateBlock.FACING, Direction.WEST));
            if (AnimalCare.available()) {
                h.setBlock(
                        new BlockPos(5, 2, 5),
                        BuiltInRegistries.BLOCK.get(
                                ResourceLocation.parse("farm_and_charm:water_trough")));
                h.setBlock(
                        new BlockPos(6, 2, 6),
                        BuiltInRegistries.BLOCK.get(
                                ResourceLocation.parse("farm_and_charm:feeding_trough")));
            }
        }
        var barrel = new BlockPos(4, 2, 4);
        h.setBlock(barrel, Blocks.BARREL);
        var anchor = h.absolutePos(gate);
        var bounds =
                BoundingBox.fromCorners(
                        h.absolutePos(new BlockPos(2, 1, 2)),
                        h.absolutePos(new BlockPos(10, 4, 10)));
        var farm = new Building(role.workplace, anchor, anchor, Direction.WEST, bounds, false);
        farm.mark(List.of(bounds), List.of(new Building.Entrance(anchor, Direction.WEST)));
        var village = new Village(UUID.randomUUID(), "Returning farm", anchor);
        VillageSavedData.get(level).villages.put(village.id, village);
        village.buildings.put(anchor.asLong(), farm);
        BuildingScanner.refreshFully(level, farm);
        var worker = ModEntities.TOWNSFOLK.get().create(level);
        worker.moveTo(anchor.getX() + 1.5, anchor.getY(), anchor.getZ() + .5);
        worker.setProfession(role);
        worker.setVillageId(village.id);
        level.addFreshEntity(worker);
        village.noteResident(worker);
        village.farms.assignHire(worker.getUUID(), anchor.asLong());
        return new Fixture(
                h, village, farm, worker, (Container) level.getBlockEntity(h.absolutePos(barrel)));
    }

    @GameTest(template = "service_test", batch = "farm_catchup", skyAccess = true)
    public static void oneSavedShiftGrowsHarvestsAndReplantsOnce(GameTestHelper h) {
        // The test structures are installed in the same tick as the test. Wait for the
        // light engine before checking growth and replanting, even during a night batch.
        h.setBlock(new BlockPos(6, 2, 5), Blocks.GLOWSTONE);
        h.runAfterDelay(4, () -> growWheat(h));
    }

    private static void growWheat(GameTestHelper h) {
        try (var f = setup(h, Profession.FARMER)) {
            var level = h.getLevel();
            var plot = new BlockPos(6, 2, 6);
            h.setBlock(plot.below(), Blocks.FARMLAND);
            h.setBlock(plot, ((CropBlock) Blocks.WHEAT).getStateForAge(6));
            h.assertTrue(
                    level.getRawBrightness(h.absolutePos(plot), 0) >= 9,
                    "Test plot has not received light");
            f.worker.inventory.setItem(0, new ItemStack(Items.WHEAT_SEEDS));
            BuildingScanner.refreshFully(level, f.site);
            var saved = new CompoundTag();
            saved.putLong("site", f.site.framePos.asLong());
            saved.putString("role", Profession.FARMER.key());
            saved.putUUID("worker", f.worker.getUUID());
            saved.putLong("left", -1);
            saved.putInt("credit", 1);
            var entries = new ListTag();
            entries.add(saved);
            var shifts = f.village.shifts;
            shifts.load(entries);
            shifts.joinedAt(level, f.village, f.worker, 12_000);
            h.assertTrue(!shifts.save().isEmpty(), "Returning worker was not eligible");
            // GameTestServer disables random ticks. Change the rule only for synchronous
            // checks on this thread. Never yield to the server with random ticks enabled.
            var ticks = level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING);
            int original = ticks.get();
            try {
                ticks.set(0, null);
                h.assertFalse(f.work(), "A missed shift grew wheat with random ticks disabled");
                ticks.set(3, null);
                shifts.tick(level, f.village, 4);
            } finally {
                ticks.set(original, null);
            }
            var state = level.getBlockState(h.absolutePos(plot));
            h.assertTrue(
                    state.is(Blocks.WHEAT)
                            && state.getValue(CropBlock.AGE) == 0
                            && f.chest.countItem(Items.WHEAT) == 1,
                    "A saved opportunity did not grow and harvest wheat: "
                            + state
                            + " storage "
                            + f.chest.countItem(Items.WHEAT));
            shifts.load(shifts.save());
            shifts.joinedAt(level, f.village, f.worker, 36_000);
            shifts.tick(level, f.village, 8);
            h.assertTrue(
                    shifts.save().isEmpty()
                            && level.getBlockState(h.absolutePos(plot)) == state
                            && f.chest.countItem(Items.WHEAT) == 1,
                    "The same opportunity was spent twice");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "farm_catchup", skyAccess = true)
    public static void twoFarmersOnlyAdvanceTheFieldOnce(GameTestHelper h) {
        h.setBlock(new BlockPos(6, 2, 5), Blocks.GLOWSTONE);
        h.runAfterDelay(
                4,
                () -> {
                    try (var f = setup(h, Profession.FARMER)) {
                        var level = h.getLevel();
                        var plot = new BlockPos(6, 2, 6);
                        h.setBlock(plot.below(), Blocks.FARMLAND);
                        h.setBlock(plot, ((CropBlock) Blocks.WHEAT).getStateForAge(1));
                        BuildingScanner.refreshFully(level, f.site);
                        var second = ModEntities.TOWNSFOLK.get().create(level);
                        second.setProfession(Profession.FARMER);
                        second.setVillageId(f.village.id);
                        f.village.noteResident(second);
                        f.village.farms.assignHire(second.getUUID(), f.site.framePos.asLong());
                        var ticks = level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING);
                        int original = ticks.get();
                        try {
                            ticks.set(3, null);
                            boolean one = f.work();
                            boolean two =
                                    FarmCatchUp.perform(
                                            level, f.village, second, f.site, List.of(f.chest));
                            h.assertTrue(
                                    one != two
                                            && level.getBlockState(h.absolutePos(plot))
                                                            .getValue(CropBlock.AGE)
                                                    == 2,
                                    "A second farmer added extra growing time");
                        } finally {
                            ticks.set(original, null);
                            second.discard();
                        }
                    }
                    h.succeed();
                });
    }

    @GameTest(template = "service_test", batch = "farm_catchup", skyAccess = true)
    public static void pausedReservedAndFullFieldsKeepTheCrop(GameTestHelper h) {
        try (var f = setup(h, Profession.FARMER)) {
            var level = h.getLevel();
            var plot = new BlockPos(6, 2, 6);
            var pos = h.absolutePos(plot);
            var ripe = ((CropBlock) Blocks.WHEAT).getStateForAge(7);
            h.setBlock(plot.below(), Blocks.FARMLAND);
            h.setBlock(plot, ripe);
            BuildingScanner.refreshFully(level, f.site);
            f.site.agriculture.set(0, AgriculturalFields.Mode.PAUSE, "");
            h.assertFalse(f.work(), "A paused field was harvested");
            f.site.agriculture.set(0, AgriculturalFields.Mode.HARVEST, "");
            var helper = UUID.randomUUID();
            f.village.farms.claim(pos, helper, level.getGameTime());
            h.assertFalse(f.work(), "A live helper's reserved crop was taken");
            f.village.farms.release(helper);
            for (int i = 0; i < f.chest.getContainerSize(); i++)
                f.chest.setItem(i, new ItemStack(Items.STONE, 64));
            h.assertTrue(
                    !f.work() && level.getBlockState(pos) == ripe, "Full storage destroyed wheat");
            f.chest.clearContent();
            h.assertTrue(
                    f.work()
                            && level.getBlockState(pos).isAir()
                            && f.chest.countItem(Items.WHEAT) == 1,
                    "Harvest-only field was replanted or its produce was lost");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "farm_catchup")
    public static void realFoodAndPailsLimitDairyOutput(GameTestHelper h) {
        try (var f = setup(h, Profession.CATTLE_KEEPER)) {
            var level = h.getLevel();
            var cow = h.spawnWithNoFreeWill(EntityType.COW, 7, 2, 6);
            f.chest.setItem(0, new ItemStack(Items.WHEAT, 2));
            if (AnimalCare.available()) {
                h.assertFalse(f.work(), "Keeper fed and milked with an empty trough and no water");
                f.chest.setItem(1, new ItemStack(Items.WATER_BUCKET));
                h.assertTrue(
                        f.work()
                                && AnimalCare.status(level, f.site).water() > 0
                                && f.chest.countItem(Items.WATER_BUCKET) == 0
                                && f.chest.countItem(Items.MILK_BUCKET) == 0,
                        "Water missing or its last pail was used for milk");
            }
            f.chest.setItem(2, new ItemStack(Items.BUCKET));
            h.assertTrue(
                    f.work()
                            && AnimalCare.ready(level, f.site, cow)
                            && f.chest.countItem(Items.WHEAT) == 1
                            && f.chest.countItem(Items.MILK_BUCKET) == 1,
                    "A paid meal did not yield one bucket of milk");
            f.chest.setItem(3, new ItemStack(Items.BUCKET));
            h.assertTrue(
                    !f.work()
                            && f.chest.countItem(Items.WHEAT) == 1
                            && f.chest.countItem(Items.MILK_BUCKET) == 1,
                    "The same cow was fed or milked twice in one cooldown");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "farm_catchup")
    public static void woolOnlyMovesIfTheFleeceFits(GameTestHelper h) {
        try (var f = setup(h, Profession.SHEPHERD)) {
            var sheep = h.spawnWithNoFreeWill(EntityType.SHEEP, 7, 2, 6);
            sheep.setColor(DyeColor.BLUE);
            f.worker.inventory.setItem(0, new ItemStack(Items.WHEAT, 2));
            if (AnimalCare.available())
                f.worker.inventory.setItem(1, new ItemStack(Items.WATER_BUCKET));
            for (int i = 0; i < f.chest.getContainerSize(); i++)
                f.chest.setItem(i, new ItemStack(Items.STONE, 64));
            h.assertTrue(
                    f.work()
                            && !sheep.isSheared()
                            && f.worker.inventory.countItem(Items.WHEAT) == 1,
                    "Full stores lost wool or stopped the paid meal");
            f.chest.clearContent();
            h.assertTrue(
                    f.work() && sheep.isSheared() && f.chest.countItem(Items.BLUE_WOOL) == 1,
                    "Shearing did not deliver the sheep's actual wool");
            h.assertTrue(
                    !f.work() && f.chest.countItem(Items.BLUE_WOOL) == 1,
                    "A sheared sheep yielded a second fleece");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "farm_catchup")
    public static void layingResetsTheLiveBirdAndCannotRepeat(GameTestHelper h) {
        try (var f = setup(h, Profession.POULTRY_KEEPER)) {
            var hen = h.spawnWithNoFreeWill(EntityType.CHICKEN, 7, 2, 6);
            hen.eggTime = 1;
            f.chest.setItem(0, new ItemStack(Items.WHEAT_SEEDS, 2));
            if (AnimalCare.available()) f.chest.setItem(1, new ItemStack(Items.WATER_BUCKET));
            h.assertTrue(
                    f.work()
                            && hen.eggTime >= 6000
                            && f.chest.countItem(Items.EGG) == 1
                            && f.chest.countItem(Items.WHEAT_SEEDS) == 1,
                    "The egg did not use a meal and a laying interval");
            int reset = hen.eggTime;
            h.assertTrue(
                    !f.work() && hen.eggTime == reset && f.chest.countItem(Items.EGG) == 1,
                    "The same laying interval produced two eggs");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "farm_catchup")
    public static void vineyardReconcilesTrellisAndStorageTogether(GameTestHelper h) {
        try (var f = setup(h, Profession.VINE_GROWER)) {
            var level = h.getLevel();
            var plot = new BlockPos(6, 2, 6);
            var pos = h.absolutePos(plot);
            boolean vinery = DrinkProduction.prefersWineStation();
            if (vinery) {
                var lattice =
                        BuiltInRegistries.BLOCK.get(ResourceLocation.parse("vinery:oak_lattice"));
                h.setBlock(
                        plot, lattice.defaultBlockState().setValue(BlockStateProperties.AGE_4, 4));
                var entity = level.getBlockEntity(pos);
                var tag = entity.saveWithoutMetadata(level.registryAccess());
                tag.putString("Grape", "jungle_red");
                tag.putInt("Age", 4);
                entity.loadCustomOnly(tag, level.registryAccess());
            } else {
                h.setBlock(plot.below(), Blocks.FARMLAND);
                h.setBlock(plot, ModBlocks.GRAPE_CROP.get().getStateForAge(7));
            }
            BuildingScanner.refreshFully(level, f.site);
            var fruit =
                    vinery
                            ? DrinkProduction.item("vinery:jungle_grapes_red")
                            : ModItems.GRAPES.get();
            h.assertTrue(
                    f.work()
                            && f.chest.countItem(fruit) == (vinery ? 1 : 3)
                            && ModComponents.isMarked(f.chest.getItem(0)),
                    "Harvest was not delivered to vineyard storage");
            h.assertTrue(
                    NativeDrinks.number(level.getBlockState(pos), "age") == (vinery ? 1 : 0),
                    "Grapes remained ripe");
            if (vinery) {
                var tag = level.getBlockEntity(pos).saveWithoutMetadata(level.registryAccess());
                h.assertTrue(
                        tag.getInt("Age") == 1 && tag.getString("Grape").equals("jungle_red"),
                        "Trellis lost its variety");
            }
        }
        h.succeed();
    }
}
