package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.farming.FarmerWorkGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.community.HarvestReport;
import com.eli.townsfolk.village.farming.AgriculturalFields.Mode;
import com.eli.townsfolk.village.food.KitchenRecipes;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class FarmSurveyGameTests {
    @GameTest(template = "service_test", batch = "farm_survey")
    public static void farmerPicksFruitAndReplantsGrainOnRichSoil(GameTestHelper h) {
        var scene = new Scene(h);
        h.setBlock(new BlockPos(5, 1, 5), Blocks.STONE);
        h.setBlock(new BlockPos(6, 2, 6), Blocks.GLOWSTONE);
        h.setBlock(new BlockPos(6, 4, 5), Blocks.GLOWSTONE);
        // Let light propagate before checking whether the harvested seed can survive here.
        h.runAfterDelay(4, () -> harvestCrops(scene));
    }

    private static void harvestCrops(Scene scene) {
        var h = scene.h;
        var level = h.getLevel();
        var pos = scene.at(6, 2, 5);
        var soil =
                ModList.get().isLoaded("farmersdelight")
                        ? BuiltInRegistries.BLOCK
                                .getOptional(
                                        ResourceLocation.parse("farmersdelight:rich_soil_farmland"))
                                .orElseThrow()
                        : Blocks.FARMLAND;
        level.setBlockAndUpdate(pos.below(), soil.defaultBlockState());
        var farm = scene.farm(scene.box(4, 2, 4, 8, 3, 6));
        var farmer = ModEntities.TOWNSFOLK.get().create(level);
        var stand = scene.at(5, 2, 5);
        farmer.moveTo(stand.getX() + .5, stand.getY(), stand.getZ() + .5, 0, 0);
        farmer.setOnGround(true);
        farmer.setNoAi(true);
        farmer.setProfession(Profession.FARMER);
        farmer.setTool(new ItemStack(Items.IRON_HOE));
        farmer.setVillageId(scene.village.id);
        VillageSavedData.get(level).villages.put(scene.village.id, scene.village);
        level.addFreshEntity(farmer);
        class Field extends FarmerWorkGoal {
            Field() {
                super(farmer);
                workplace = farm;
            }

            void harvest(
                    String id,
                    int ripeAge,
                    int resetAge,
                    String product,
                    String seed,
                    String support) {
                var name = ResourceLocation.parse(id);
                var block = BuiltInRegistries.BLOCK.getOptional(name).orElseThrow();
                var age = (IntegerProperty) block.getStateDefinition().getProperty("age");
                var item = BuiltInRegistries.ITEM.getOptional(name.withPath(product)).orElseThrow();
                var rotten = BuiltInRegistries.ITEM.getOptional(name.withPath("rotten_tomato"));
                for (boolean supported :
                        support.isEmpty() ? List.of(false) : List.of(false, true)) {
                    farmer.inventory.clearContent();
                    if (!seed.isEmpty())
                        farmer.inventory.setItem(
                                0,
                                new ItemStack(
                                        BuiltInRegistries.ITEM
                                                .getOptional(name.withPath(seed))
                                                .orElseThrow()));
                    var ripe = block.defaultBlockState().setValue(age, ripeAge);
                    if (!support.isEmpty())
                        ripe =
                                ripe.setValue(
                                        (BooleanProperty)
                                                block.getStateDefinition().getProperty(support),
                                        supported);
                    boolean giant = support.equals("giant");
                    var rope =
                            supported && !giant
                                    ? BuiltInRegistries.BLOCK
                                            .getOptional(name.withPath("rope"))
                                            .orElseThrow()
                                    : Blocks.AIR;
                    level.setBlockAndUpdate(pos.above(), rope.defaultBlockState());
                    level.setBlockAndUpdate(pos, ripe);
                    h.assertTrue(
                            ripe.equals(level.getBlockState(pos))
                                    && pos.equals(findTarget())
                                    && withinReach(pos),
                            "Farmer missed a ripe crop " + ripe);
                    performAction(pos);
                    h.assertTrue(
                            farmer.inventory.countItem(item) > 0
                                    || product.equals("tomato")
                                            && rotten.isPresent()
                                            && farmer.inventory.countItem(rotten.get()) > 0,
                            "Missing harvest for " + ripe);
                    var expected = giant ? block.defaultBlockState() : ripe.setValue(age, resetAge);
                    h.assertTrue(
                            level.getBlockState(pos).equals(expected),
                            "Wrong replacement for " + ripe + " got " + level.getBlockState(pos));
                    h.assertTrue(
                            level.getBlockState(pos.below()).is(soil)
                                    && level.getBlockState(pos.above()).is(rope),
                            "Harvest changed the soil or support for " + ripe);
                    h.assertTrue(
                            findTarget() == null,
                            "Farmer tried to harvest the same immature plant twice " + ripe);
                }
            }
        }
        try {
            var field = new Field();
            field.harvest("minecraft:wheat", 7, 0, "wheat", "wheat_seeds", "");
            if (ModList.get().isLoaded("farmersdelight")) {
                field.harvest("farmersdelight:tomatoes", 3, 0, "tomato", "", "ropelogged");
                field.harvest("farmersdelight:cabbages", 7, 0, "cabbage", "cabbage_seeds", "");
                field.harvest("farmersdelight:onions", 7, 0, "onion", "onion", "");
            }
            if (ModList.get().isLoaded("farm_and_charm")) {
                field.harvest("farm_and_charm:strawberry_crop", 5, 1, "strawberry", "", "");
                field.harvest("farm_and_charm:tomato_crop", 4, 1, "tomato", "", "supported");
                field.harvest("farm_and_charm:oat_crop", 5, 0, "oat", "oat_seeds", "");
                field.harvest("farm_and_charm:barley_crop", 4, 0, "barley", "barley_seeds", "");
                field.harvest("farm_and_charm:corn_crop", 4, 0, "corn", "kernels", "");
                field.harvest(
                        "farm_and_charm:lettuce_crop", 3, 0, "lettuce", "lettuce_seeds", "giant");
                field.harvest("farm_and_charm:onion_crop", 4, 0, "onion", "onion", "giant");
            }
        } finally {
            farmer.discard();
            VillageSavedData.get(level).villages.remove(scene.village.id);
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "farm_survey")
    public static void cropLayerAndMixedHeightsSurviveAnOldIncompleteIndex(GameTestHelper h) {
        var scene = new Scene(h);
        var wheat = scene.ripe(3, 1, 4, (CropBlock) Blocks.WHEAT);
        var carrots = scene.ripe(5, 1, 4, (CropBlock) Blocks.CARROTS);
        var beetroot = scene.ripe(9, 2, 8, (CropBlock) Blocks.BEETROOTS);
        var gap = scene.ripe(7, 1, 6, (CropBlock) Blocks.WHEAT);
        var outside = scene.ripe(1, 1, 4, (CropBlock) Blocks.WHEAT);
        var farBelow = scene.ripe(10, 1, 9, (CropBlock) Blocks.CARROTS);
        var farm =
                scene.farm(
                        scene.box(2, 2, 3, 5, 2, 5),
                        scene.box(4, 2, 3, 6, 3, 5),
                        scene.box(8, 3, 7, 11, 4, 10));
        var expected = Set.of(wheat, carrots, beetroot);
        h.assertTrue(
                new HashSet<>(farm.workstations).equals(expected) && farm.workstations.size() == 3,
                "Survey lost a raised crop or double counted the overlapping sections");
        for (var soil : expected) {
            h.assertTrue(
                    farm.ownsFarmBed(scene.village, soil)
                            && FarmPlots.mature(h.getLevel().getBlockState(soil.above())),
                    "Mature crop was not part of this farm");
        }
        h.assertTrue(
                !farm.contains(wheat) && !farm.ownsPointsAt(wheat),
                "Survey expanded the actual room");
        for (var soil : List.of(gap, outside, farBelow))
            h.assertTrue(
                    !farm.ownsFarmBed(scene.village, soil),
                    "Farmer could reach through a gap or beyond the selected vertical allowance");
        for (var stale : List.of(List.<BlockPos>of(), List.of(carrots, gap))) {
            farm.workstations.clear();
            farm.workstations.addAll(stale);
            var loaded = Village.load(scene.village.save());
            var restored = loaded.buildings.get(farm.framePos.asLong());
            h.assertTrue(
                    new HashSet<>(restored.farmBeds(h.getLevel())).equals(expected),
                    "A farm from an older save still relied on a stale soil index");
        }
        var newPlot = scene.at(2, 1, 4);
        h.setBlock(new BlockPos(2, 1, 4), Blocks.FARMLAND);
        farm.rememberFarmBed(newPlot);
        farm.rememberFarmBed(newPlot);
        h.assertTrue(
                farm.workstations.stream().filter(newPlot::equals).count() == 1,
                "New plot was missing or duplicated");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "farm_survey")
    public static void nestedAndVerticallyAdjacentFarmsDoNotShareACrop(GameTestHelper h) {
        var scene = new Scene(h);
        var plot = scene.ripe(5, 1, 5, (CropBlock) Blocks.WHEAT);
        var parent = scene.farm(scene.box(2, 1, 2, 8, 4, 8));
        var child = scene.farm(scene.box(4, 2, 4, 6, 3, 6));
        h.assertTrue(
                !parent.workstations.contains(plot)
                        && !parent.ownsFarmBed(scene.village, plot)
                        && child.workstations.contains(plot)
                        && child.ownsFarmBed(scene.village, plot),
                "Nested farm was harvested twice");
        BuildingZones.remove(h.getLevel(), scene.village, child);
        h.assertTrue(
                parent.workstations.contains(plot) && parent.ownsFarmBed(scene.village, plot),
                "Parent did not regain a plot after removal of the nested zone");
        var other = scene.ripe(10, 1, 8, (CropBlock) Blocks.CARROTS);
        var upper = scene.farm(scene.box(9, 2, 7, 11, 2, 9));
        var lower = scene.farm(scene.box(9, 1, 7, 11, 1, 9));
        h.assertTrue(
                !upper.workstations.contains(other)
                        && !upper.ownsFarmBed(scene.village, other)
                        && lower.workstations.contains(other)
                        && lower.ownsFarmBed(scene.village, other),
                "The crop-layer allowance appropriated another farm's soil");
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "farm_survey")
    public static void fieldRulesPreserveCropsAndReserveTheRightSeed(GameTestHelper h) {
        var scene = new Scene(h);
        var level = h.getLevel();
        h.setBlock(new BlockPos(6, 2, 6), Blocks.GLOWSTONE);
        h.runAfterDelay(
                4,
                () -> {
                    var carrot = scene.ripe(5, 1, 5, (CropBlock) Blocks.CARROTS);
                    var wheat = scene.ripe(7, 1, 5, (CropBlock) Blocks.WHEAT);
                    var farm = scene.farm(scene.box(4, 1, 4, 5, 3, 6), scene.box(6, 2, 4, 8, 3, 6));
                    farm.agriculture.set(0, Mode.PAUSE, "");
                    farm.agriculture.set(1, Mode.HARVEST, "");
                    try (var field = new Worker(scene, farm)) {
                        var report = AgriculturalFields.summary(level, scene.village, farm);
                        h.assertTrue(
                                report.size() == 2
                                        && report.get(0).ripe() == 1
                                        && report.get(1).ripe() == 1,
                                "Sections did not count the two crops independently");
                        h.assertTrue(
                                wheat.above().equals(field.target()),
                                "A farmer targeted a paused section");
                        farm.agriculture.set(1, Mode.PAUSE, "");
                        field.act(wheat.above());
                        h.assertTrue(
                                field.target() == null
                                        && FarmPlots.mature(level.getBlockState(wheat.above())),
                                "A paused job was executed after walking");
                        farm.agriculture.set(1, Mode.HARVEST, "");
                        for (int i = 0; i < field.worker.inventory.getContainerSize(); i++)
                            field.worker.inventory.setItem(i, new ItemStack(Items.STONE, 64));
                        field.act(field.target());
                        h.assertTrue(
                                FarmPlots.mature(level.getBlockState(wheat.above())),
                                "The crop was broken with no room for drops");
                        field.worker.inventory.clearContent();
                        field.act(field.target());
                        h.assertTrue(
                                level.isEmptyBlock(wheat.above())
                                        && field.target() == null
                                        && FarmPlots.mature(level.getBlockState(carrot.above())),
                                "Harvest-only replanted or changed the wrong section");
                        farm.agriculture.set(1, Mode.SINGLE, "minecraft:carrot");
                        AgriculturalFields.summary(level, scene.village, farm);
                        h.assertTrue(
                                AgriculturalFields.reserve(farm, new ItemStack(Items.CARROT)) == 1
                                        && AgriculturalFields.reserve(
                                                        farm, new ItemStack(Items.WHEAT_SEEDS))
                                                == 0,
                                "Sowing reserve was not tied to empty beds and the selected crop");
                        field.worker.inventory.setItem(4, new ItemStack(Items.CARROT));
                        h.assertTrue(
                                wheat.above().equals(field.target()),
                                "The fixed crop was not selected");
                        field.act(wheat.above());
                        h.assertTrue(
                                level.getBlockState(wheat.above()).is(Blocks.CARROTS)
                                        && field.worker.inventory.countItem(Items.CARROT) == 0,
                                "A different seed was spent");
                        var mill =
                                BuildingZones.register(
                                                level,
                                                scene.village,
                                                BuildingType.MILL,
                                                null,
                                                List.of(scene.box(1, 1, 4, 3, 3, 6)),
                                                List.of(
                                                        new Building.Entrance(
                                                                scene.at(2, 2, 4),
                                                                Direction.NORTH)))
                                        .building();
                        h.assertTrue(mill != null, "Could not register the source of grain demand");
                        farm.agriculture.set(1, Mode.DEMAND, "");
                        h.assertTrue(
                                field.target() == null
                                        && level.getBlockState(wheat.above()).is(Blocks.CARROTS),
                                "A forecast uprooted a living vegetable");
                        field.worker.inventory.setItem(0, new ItemStack(Items.CARROT));
                        field.worker.inventory.setItem(1, new ItemStack(Items.WHEAT_SEEDS));
                        level.setBlockAndUpdate(
                                wheat.above(), ((CropBlock) Blocks.CARROTS).getStateForAge(7));
                        field.act(field.target());
                        h.assertTrue(
                                level.isEmptyBlock(wheat.above()),
                                "A crop switch immediately replanted the old vegetable");
                        field.act(field.target());
                        h.assertTrue(
                                level.getBlockState(wheat.above()).is(Blocks.WHEAT),
                                "A mill's grain demand was ignored");
                        farm.agriculture.remember(carrot, Items.CARROT);
                        var restored = Building.load(farm.save());
                        h.assertTrue(
                                restored.agriculture.get(1).equals(farm.agriculture.get(1))
                                        && restored.agriculture.missing(carrot) == Items.CARROT,
                                "Seed rules or gap memory lost across a save");
                    }
                    h.succeed();
                });
    }

    @GameTest(template = "service_test", batch = "farm_survey")
    public static void mixedFieldsKeepTheirRowsAndCompostOnlyExcessSeeds(GameTestHelper h) {
        var scene = new Scene(h);
        var level = h.getLevel();
        h.setBlock(new BlockPos(6, 2, 6), Blocks.GLOWSTONE);
        h.runAfterDelay(
                4,
                () -> {
                    for (int x = 5; x <= 7; x++) h.setBlock(new BlockPos(x, 1, 5), Blocks.FARMLAND);
                    h.setBlock(new BlockPos(5, 2, 5), Blocks.WHEAT);
                    h.setBlock(new BlockPos(7, 2, 5), Blocks.CARROTS);
                    var gap = scene.at(6, 1, 5);
                    var bin = scene.at(4, 2, 5);
                    var farm = scene.farm(scene.box(4, 1, 4, 8, 3, 6));
                    try (var field = new Worker(scene, farm)) {
                        field.worker.inventory.setItem(0, new ItemStack(Items.WHEAT_SEEDS, 9));
                        field.worker.inventory.setItem(1, new ItemStack(Items.CARROT, 2));
                        h.assertTrue(
                                field.target() == null,
                                "A mixed row was overwritten by the first item in the bag");
                        farm.agriculture.remember(gap, Items.CARROT);
                        h.assertTrue(
                                gap.above().equals(field.target()),
                                "A known gap did not use the remembered crop");
                        field.act(gap.above());
                        h.assertTrue(
                                level.getBlockState(gap.above()).is(Blocks.CARROTS)
                                        && farm.agriculture.missing(gap) == null,
                                "Gap was replanted with the wrong seed");
                        level.setBlockAndUpdate(bin, Blocks.COMPOSTER.defaultBlockState());
                        BuildingScanner.refreshFully(level, farm);
                        h.assertTrue(
                                bin.equals(field.target()),
                                "No composter job despite excess seeds");
                        field.act(bin);
                        h.assertTrue(
                                field.worker.inventory.countItem(Items.WHEAT_SEEDS) == 8
                                        && field.target() == null,
                                "A composter spent the last planting reserve");
                        level.setBlockAndUpdate(
                                bin,
                                Blocks.COMPOSTER
                                        .defaultBlockState()
                                        .setValue(ComposterBlock.LEVEL, 8));
                        h.assertTrue(bin.equals(field.target()), "Ready compost was ignored");
                        field.act(bin);
                        h.assertTrue(
                                level.getBlockState(bin).getValue(ComposterBlock.LEVEL) == 0
                                        && field.worker.inventory.countItem(Items.BONE_MEAL) == 1,
                                "The same compost could be collected twice");
                    }
                    h.succeed();
                });
    }

    @GameTest(template = "service_test", batch = "farm_survey")
    public static void ricePaddyPreservesWaterAndHarvestsOnlyThePanicle(GameTestHelper h) {
        if (!ModList.get().isLoaded("farmersdelight")) {
            h.succeed();
            return;
        }
        var scene = new Scene(h);
        var level = h.getLevel();
        var water = scene.at(6, 2, 5);
        level.setBlockAndUpdate(water.below(), Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(water, Blocks.WATER.defaultBlockState());
        var farm = scene.farm(scene.box(4, 1, 4, 8, 3, 6));
        h.assertTrue(
                !farm.farmBeds(level).contains(water.below()),
                "An ordinary irrigation canal counted as a bed");
        var id = ResourceLocation.parse("farmersdelight:rice");
        h.assertTrue(
                HarvestReport.configure(level, farm, 0, Mode.SINGLE.ordinal(), id.toString()),
                "Cannot assign rice");
        try (var field = new Worker(scene, farm)) {
            var root = BuiltInRegistries.BLOCK.getOptional(id).orElseThrow();
            var head =
                    (CropBlock)
                            BuiltInRegistries.BLOCK
                                    .getOptional(id.withPath("rice_panicles"))
                                    .orElseThrow();
            var rice = BuiltInRegistries.ITEM.getOptional(id).orElseThrow();
            var panicle =
                    BuiltInRegistries.ITEM.getOptional(id.withPath("rice_panicle")).orElseThrow();
            field.worker.inventory.setItem(0, new ItemStack(rice));
            h.assertTrue(water.equals(field.target()), "Designated rice paddy was ignored");
            field.act(water);
            h.assertTrue(
                    level.getBlockState(water).is(root)
                            && level.getFluidState(water).isSource()
                            && field.worker.inventory.countItem(rice) == 0,
                    "Rice failed to take root in water");
            var age = (IntegerProperty) root.getStateDefinition().getProperty("age");
            level.setBlockAndUpdate(water, root.defaultBlockState().setValue(age, 3));
            level.setBlockAndUpdate(water.above(), head.getStateForAge(head.getMaxAge()));
            h.assertTrue(water.equals(field.target()), "The mature panicle was ignored");
            field.act(water);
            h.assertTrue(
                    level.isEmptyBlock(water.above())
                            && level.getBlockState(water).is(root)
                            && level.getFluidState(water).isSource()
                            && field.worker.inventory.countItem(panicle) == 1,
                    "Rice harvest lost the root, drained water or duplicated produce");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "farm_survey")
    public static void upperTomatoesShareTheLowerClaimAndKeepTheirSupport(GameTestHelper h) {
        if (!ModList.get().isLoaded("farm_and_charm")) {
            h.succeed();
            return;
        }
        var scene = new Scene(h);
        var level = h.getLevel();
        var pos = scene.at(5, 2, 5);
        var id = ResourceLocation.parse("farm_and_charm:tomato_crop");
        var top = BuiltInRegistries.BLOCK.getOptional(id).orElseThrow();
        var bottom =
                BuiltInRegistries.BLOCK.getOptional(id.withPath("tomato_crop_body")).orElseThrow();
        var topAge = (IntegerProperty) top.getStateDefinition().getProperty("age");
        var bottomAge = (IntegerProperty) bottom.getStateDefinition().getProperty("age");
        var stem =
                bottom.defaultBlockState()
                        .setValue(bottomAge, 2)
                        .setValue(
                                (BooleanProperty)
                                        bottom.getStateDefinition().getProperty("supported"),
                                true);
        var head =
                top.defaultBlockState()
                        .setValue(topAge, 4)
                        .setValue(
                                (BooleanProperty) top.getStateDefinition().getProperty("supported"),
                                true);
        level.setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(pos, stem);
        level.setBlockAndUpdate(pos.above(), head);
        var farm = scene.farm(scene.box(4, 1, 4, 8, 3, 6));
        try (var field = new Worker(scene, farm)) {
            var report = AgriculturalFields.summary(level, scene.village, farm).getFirst();
            h.assertTrue(
                    report.total() == 1 && report.ripe() == 1 && pos.equals(field.target()),
                    "A ripe tomato on the upper tier was lost or counted twice");
            field.act(pos);
            h.assertTrue(
                    level.getBlockState(pos).equals(stem)
                            && level.getBlockState(pos.above()).equals(head.setValue(topAge, 1))
                            && field.target() == null,
                    "Harvesting the top destroyed the rope, bottom or regrowth");
            level.setBlockAndUpdate(pos, stem.setValue(bottomAge, 4));
            h.assertTrue(pos.equals(field.target()), "A mature tomato stem was ignored");
            field.act(pos);
            h.assertTrue(
                    level.getBlockState(pos).equals(stem)
                            && level.getBlockState(pos.above()).equals(head.setValue(topAge, 1)),
                    "Harvesting the body destroyed the top");
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "farm_survey", timeoutTicks = 190)
    public static void riceRunsThroughTheInstalledCraftingRecipeAndHotPot(GameTestHelper h) {
        if (!ModList.get().isLoaded("farmersdelight")) {
            h.succeed();
            return;
        }
        var scene = new Scene(h);
        var level = h.getLevel();
        var potPos = scene.at(6, 2, 5);
        var id = ResourceLocation.parse("farmersdelight:cooking_pot");
        var pot = BuiltInRegistries.BLOCK.getOptional(id).orElseThrow();
        var panicle = BuiltInRegistries.ITEM.getOptional(id.withPath("rice_panicle")).orElseThrow();
        var rice = BuiltInRegistries.ITEM.getOptional(id.withPath("rice")).orElseThrow();
        var cooked = BuiltInRegistries.ITEM.getOptional(id.withPath("cooked_rice")).orElseThrow();
        level.setBlockAndUpdate(potPos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(potPos, pot.defaultBlockState());
        var kitchen =
                BuildingZones.register(
                                level,
                                scene.village,
                                BuildingType.KITCHEN,
                                null,
                                List.of(scene.box(4, 1, 4, 8, 3, 6)),
                                List.of(new Building.Entrance(scene.at(5, 2, 4), Direction.NORTH)))
                        .building();
        var mill =
                BuildingZones.register(
                                level,
                                scene.village,
                                BuildingType.MILL,
                                null,
                                List.of(scene.box(1, 1, 4, 3, 3, 6)),
                                List.of(new Building.Entrance(scene.at(2, 2, 4), Direction.NORTH)))
                        .building();
        h.assertTrue(
                kitchen != null && mill != null && kitchen.workstations.contains(potPos),
                "The native pot was not discovered in the kitchen");
        var field = new Worker(scene, kitchen);
        var worker = field.worker;
        worker.setProfession(Profession.MILLER);
        WorkSupplies.keep(worker, WorkSupplies.withCost(new ItemStack(panicle), 500));
        var product = RiceProcessing.mill(level, worker, mill);
        h.assertTrue(
                product.is(rice) && product.getCount() == 1,
                "The single-panicle crafting recipe was not selected");
        var grain =
                WorkSupplies.craft(
                        worker,
                        mill,
                        List.of(new WorkSupplies.Input(RiceProcessing::panicle, 1)),
                        product);
        h.assertTrue(
                grain.is(rice) && worker.services.supplies.countItem(panicle) == 0,
                "Rice was not milled once");
        worker.setProfession(Profession.CHEF);
        WorkSupplies.keep(worker, grain);
        h.assertTrue(
                KitchenRecipes.plan(level, worker, kitchen, p -> false, List.of()) == null,
                "A cold pot was used");
        level.setBlockAndUpdate(potPos.below(), Blocks.MAGMA_BLOCK.defaultBlockState());
        h.assertTrue(
                KitchenRecipes.plan(level, worker, kitchen, p -> false, List.of()) == null,
                "A bowl was created out of thin air");
        WorkSupplies.keep(worker, WorkSupplies.withCost(new ItemStack(Items.BOWL), 100));
        var order = KitchenRecipes.plan(level, worker, kitchen, p -> false, List.of());
        h.assertTrue(
                order != null
                        && potPos.equals(order.pos())
                        && order.result() == cooked
                        && order.prepare(worker, kitchen)
                        && order.perform(level, worker, kitchen),
                "The native pot could not accept rice");
        h.assertTrue(
                worker.services.supplies.countItem(Items.BOWL) == 0
                        && worker.services.supplies.countItem(rice) == 0
                        && worker.inventory.countItem(cooked) == 0
                        && KitchenRecipes.pickup(level, worker, kitchen, p -> false) == null,
                "The pot did not reserve the bowl and grain for the full cooking time");
        // Upgrade in the middle of a batch started by the original rice-only integration.
        var data = level.getBlockEntity(potPos).getPersistentData();
        var legacy = data.getCompound("townsfolk:pot_batch");
        legacy.remove("product");
        legacy.remove("count");
        data.put("townsfolk:rice_batch", legacy);
        data.remove("townsfolk:pot_batch");
        h.runAfterDelay(
                125,
                () -> {
                    try (field) {
                        var collect = KitchenRecipes.pickup(level, worker, kitchen, p -> false);
                        h.assertTrue(
                                collect != null
                                        && potPos.equals(collect.pos())
                                        && collect.perform(level, worker, kitchen)
                                        && !collect.perform(level, worker, kitchen),
                                "Cooked rice could not be collected exactly once");
                        h.assertTrue(
                                worker.inventory.countItem(cooked) == 1
                                        && WorkSupplies.cost(
                                                        WorkSupplies.take(
                                                                worker.inventory,
                                                                stack -> stack.is(cooked),
                                                                1))
                                                == 600,
                                "The chef duplicated the meal or lost a paid ingredient");
                    }
                    h.succeed();
                });
    }

    @GameTest(template = "service_test", batch = "farm_survey")
    public static void editingFarmAreasRetainsOnlyMatchingRulesAndGaps(GameTestHelper h) {
        var scene = new Scene(h);
        var left = scene.box(1, 1, 4, 3, 3, 6);
        var middle = scene.box(4, 1, 4, 6, 3, 6);
        var right = scene.box(7, 1, 4, 9, 3, 6);
        var largerLeft = scene.box(1, 1, 3, 3, 3, 7);
        var farm = scene.farm(left, middle, right);
        farm.agriculture.set(0, Mode.SINGLE, "minecraft:carrot");
        farm.agriculture.set(1, Mode.PAUSE, "");
        farm.agriculture.set(2, Mode.DEMAND, "");
        farm.agriculture.remember(scene.at(5, 1, 5), Items.POTATO);
        farm.agriculture.remember(scene.at(8, 1, 5), Items.CARROT);
        var edited =
                BuildingZones.register(
                                h.getLevel(),
                                scene.village,
                                BuildingType.FARM,
                                farm.framePos.asLong(),
                                List.of(largerLeft, right),
                                List.of())
                        .building();
        h.assertTrue(
                edited != null
                        && edited.agriculture.get(0).equals(farm.agriculture.get(0))
                        && edited.agriculture.get(1).mode() == Mode.DEMAND
                        && edited.agriculture.get(2).mode() == Mode.KEEP,
                "The removed middle section transferred its pause setting to a different area");
        h.assertTrue(
                edited.agriculture.missing(scene.at(5, 1, 5)) == null
                        && edited.agriculture.missing(scene.at(8, 1, 5)) == Items.CARROT,
                "An edit changed the wrong gap record");
        var reordered =
                BuildingZones.register(
                                h.getLevel(),
                                scene.village,
                                BuildingType.FARM,
                                farm.framePos.asLong(),
                                List.of(right, middle, largerLeft),
                                List.of())
                        .building();
        h.assertTrue(
                reordered != null
                        && reordered.agriculture.get(0).mode() == Mode.DEMAND
                        && reordered.agriculture.get(1).mode() == Mode.KEEP
                        && reordered.agriculture.get(2).equals(farm.agriculture.get(0)),
                "New or moved fields inherited unrelated settings");
        h.succeed();
    }

    private static final class Worker extends FarmerWorkGoal implements AutoCloseable {
        private final TownsfolkEntity worker;
        private final Scene scene;

        Worker(Scene scene, Building farm) {
            super(ModEntities.TOWNSFOLK.get().create(scene.h.getLevel()));
            worker = folk;
            this.scene = scene;
            workplace = farm;
            var level = scene.h.getLevel();
            var stand = scene.at(5, 2, 6);
            worker.moveTo(stand.getX() + .5, stand.getY(), stand.getZ() + .5, 0, 0);
            worker.setOnGround(true);
            worker.setNoAi(true);
            worker.setProfession(Profession.FARMER);
            worker.setTool(new ItemStack(Items.IRON_HOE));
            worker.setVillageId(scene.village.id);
            VillageSavedData.get(level).villages.put(scene.village.id, scene.village);
            level.addFreshEntity(worker);
        }

        BlockPos target() {
            return findTarget();
        }

        void act(BlockPos pos) {
            performAction(pos);
        }

        @Override
        public void close() {
            worker.discard();
            VillageSavedData.get(scene.h.getLevel()).villages.remove(scene.village.id);
        }
    }

    private static final class Scene {
        final GameTestHelper h;
        final Village village;

        Scene(GameTestHelper h) {
            this.h = h;
            this.village = new Village(UUID.randomUUID(), "Fields", at(0, 2, 0));
            for (int x = 1; x <= 11; x++)
                for (int z = 2; z <= 10; z++)
                    for (int y = 1; y <= 4; y++) {
                        h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                    }
        }

        BlockPos at(int x, int y, int z) {
            return h.absolutePos(new BlockPos(x, y, z));
        }

        BoundingBox box(int x, int y, int z, int endX, int endY, int endZ) {
            return BoundingBox.fromCorners(at(x, y, z), at(endX, endY, endZ));
        }

        BlockPos ripe(int x, int y, int z, CropBlock crop) {
            var soil =
                    BuiltInRegistries.BLOCK
                            .getOptional(
                                    ResourceLocation.fromNamespaceAndPath(
                                            "farmersdelight", "rich_soil_farmland"))
                            .orElse(Blocks.FARMLAND);
            h.setBlock(new BlockPos(x, y, z), soil);
            h.setBlock(new BlockPos(x, y + 1, z), crop.getStateForAge(crop.getMaxAge()));
            return at(x, y, z);
        }

        Building farm(BoundingBox... areas) {
            var result =
                    BuildingZones.register(
                            h.getLevel(),
                            village,
                            BuildingType.FARM,
                            null,
                            List.of(areas),
                            List.of());
            h.assertTrue(result.building() != null, "Farm registration failed " + result.failure());
            return result.building();
        }
    }
}
