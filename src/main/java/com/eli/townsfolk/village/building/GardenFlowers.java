package com.eli.townsfolk.village.building;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import org.jspecify.annotations.Nullable;

/** Identifies flower choices used in village planting and decoration. */
public final class GardenFlowers {
    private GardenFlowers() {}

    public static ItemStack dye(ServerLevel level, ItemStack flower) {
        var input = CraftingInput.of(1, 1, List.of(flower.copyWithCount(1)));
        return level.getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, input, level)
                .map(holder -> holder.value().assemble(input, level.registryAccess()))
                .filter(result -> result.getItem() instanceof DyeItem)
                .orElse(ItemStack.EMPTY);
    }

    /**
     * Nearby flowers are mother plants. Harvest only the dedicated flower crop, never the border.
     */
    public static @Nullable Item variety(ServerLevel level, Building garden, BlockPos plot) {
        Item result = null;
        double distance = 25;
        for (BlockPos pos : garden.workstations) {
            if (pos.distSqr(plot) > distance
                    || !garden.ownsPointsAt(pos)
                    || !LoadedChunks.contains(level, pos)) continue;
            var state = level.getBlockState(pos);
            Item sample = null;
            if (state.is(BlockTags.SMALL_FLOWERS)) {
                var item = state.getBlock().asItem();
                if (!dye(level, new ItemStack(item)).isEmpty()) sample = item;
            } else if (state.is(TownsfolkTags.FLOWER_DISPLAYS)) {
                sample = displayedFlower(level, pos);
            }
            if (sample != null) {
                result = sample;
                distance = pos.distSqr(plot);
            }
        }
        return result;
    }

    // Lili’s Pottery uses the vanilla Items list. It is a read-only sample, never a supply
    // container.
    private static @Nullable Item displayedFlower(ServerLevel level, BlockPos pos) {
        var pot = level.getBlockEntity(pos);
        if (pot == null) return null;
        var registry = level.registryAccess();
        for (Tag entry : pot.saveCustomOnly(registry).getList("Items", Tag.TAG_COMPOUND)) {
            var stack = ItemStack.parseOptional(registry, (CompoundTag) entry);
            if (stack.is(ItemTags.SMALL_FLOWERS) && !dye(level, stack).isEmpty())
                return stack.getItem();
        }
        return null;
    }
}
