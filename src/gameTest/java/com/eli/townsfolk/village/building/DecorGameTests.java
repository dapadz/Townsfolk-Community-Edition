package com.eli.townsfolk.village.building;

import com.eli.townsfolk.TownsfolkTags;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class DecorGameTests {
    @GameTest(template = "service_test")
    public static void pathsAndGardenSamplesAreReadOnly(GameTestHelper h) {
        var level = h.getLevel();
        for (String id :
                List.of(
                        "minecraft:dirt_path",
                        "chipped:cobblestone_bricks",
                        "hearth_and_timber:splitstone_path",
                        "hearth_and_timber:mossy_splitstone_path")) {
            var key = ResourceLocation.parse(id);
            if (!ModList.get().isLoaded(key.getNamespace())) continue;
            var block = BuiltInRegistries.BLOCK.getOptional(key).orElseThrow();
            h.assertTrue(block.defaultBlockState().is(TownsfolkTags.ROADS), "Missing road " + id);
        }
        BlockPos at = h.absolutePos(new BlockPos(4, 2, 4));
        var garden =
                new Building(
                        BuildingType.FLOWER_GARDEN,
                        at,
                        at,
                        Direction.NORTH,
                        BoundingBox.fromCorners(at.offset(-2, -1, -2), at.offset(2, 2, 2)),
                        false);
        level.setBlockAndUpdate(at.below(), Blocks.GRASS_BLOCK.defaultBlockState());
        var flower =
                ModList.get().isLoaded("bloomingnature")
                        ? BuiltInRegistries.BLOCK
                                .getOptional(ResourceLocation.parse("bloomingnature:bluebell"))
                                .orElseThrow()
                        : Blocks.DANDELION;
        level.setBlockAndUpdate(at, flower.defaultBlockState());
        BuildingScanner.refreshFully(level, garden);
        h.assertTrue(
                GardenFlowers.variety(level, garden, at.east()) == flower.asItem(),
                "Missing garden variety");
        if (ModList.get().isLoaded("lilis_pottery")) {
            var pot =
                    BuiltInRegistries.BLOCK
                            .getOptional(ResourceLocation.parse("lilis_pottery:garden_pot"))
                            .orElseThrow();
            level.setBlockAndUpdate(at, pot.defaultBlockState());
            var entity = level.getBlockEntity(at);
            var contents = entity.saveCustomOnly(level.registryAccess());
            var items = new ListTag();
            var sample = new ItemStack(flower.asItem()).save(level.registryAccess());
            ((net.minecraft.nbt.CompoundTag) sample).putByte("Slot", (byte) 0);
            items.add(sample);
            contents.put("Items", items);
            entity.loadCustomOnly(contents, level.registryAccess());
            var before = entity.saveCustomOnly(level.registryAccess());
            BuildingScanner.refreshFully(level, garden);
            h.assertTrue(
                    GardenFlowers.variety(level, garden, at.east()) == flower.asItem()
                            && before.equals(entity.saveCustomOnly(level.registryAccess()))
                            && !garden.containers.contains(at),
                    "Decorative pot lost its flower, was ignored or became inventory");
        }
        h.succeed();
    }
}
