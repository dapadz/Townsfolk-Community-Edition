package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;

/**
 * Optional Farmer's Delight integration. All outputs come from registered recipes or from the pot
 * itself.
 */
public final class RiceProcessing {
    private RiceProcessing() {}

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath("farmersdelight", key);
    }

    private static final ResourceLocation RICE = id("rice");
    private static final ResourceLocation PANICLE = id("rice_panicle");

    public static boolean rice(ItemStack stack) {
        return !stack.isEmpty() && RICE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    public static boolean panicle(ItemStack stack) {
        return !stack.isEmpty() && PANICLE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    /**
     * The one-input crafting recipe yields rice. A cutting board's additional straw is not a
     * milling output.
     */
    public static ItemStack mill(ServerLevel level, TownsfolkEntity miller, Building mill) {
        var grain = BuiltInRegistries.ITEM.getOptional(PANICLE).orElse(null);
        if (grain == null
                || Shops.count(level, mill, RiceProcessing::rice) >= 12
                || WorkSupplies.available(miller, mill, RiceProcessing::panicle) == 0)
            return ItemStack.EMPTY;
        var input = CraftingInput.of(1, 1, List.of(new ItemStack(grain)));
        return level.getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, input, level)
                .filter(
                        holder ->
                                holder.value().getRemainingItems(input).stream()
                                        .allMatch(ItemStack::isEmpty))
                .map(holder -> holder.value().assemble(input, level.registryAccess()))
                .filter(RiceProcessing::rice)
                .filter(result -> WorkSupplies.outputRoom(miller, mill, result))
                .orElse(ItemStack.EMPTY);
    }
}
