package com.eli.townsfolk.component;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentPredicate;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Registers typed item data used by the mod's items and gameplay records. */
public class ModComponents {
    public static final DeferredRegister<DataComponentType<?>> COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, "townsfolk");
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>>
            VILLAGE_MADE =
                    COMPONENTS.register(
                            "village_made",
                            () ->
                                    DataComponentType.<Boolean>builder()
                                            .persistent(Codec.BOOL)
                                            .networkSynchronized(ByteBufCodecs.BOOL.cast())
                                            .build());
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Long>> UNIT_COST =
            COMPONENTS.register(
                    "unit_cost",
                    () ->
                            DataComponentType.<Long>builder()
                                    .persistent(Codec.LONG)
                                    .networkSynchronized(ByteBufCodecs.VAR_LONG.cast())
                                    .build());

    /** Only the producer who put these goods away can move them back to a sales counter. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>>
            RESTOCK_OWNER =
                    COMPONENTS.register(
                            "restock_owner",
                            () ->
                                    DataComponentType.<String>builder()
                                            .persistent(Codec.STRING)
                                            .networkSynchronized(ByteBufCodecs.STRING_UTF8.cast())
                                            .build());

    private static final Component LORE_LINE =
            Component.translatable("lore.townsfolk.village_made")
                    .withStyle(ChatFormatting.DARK_GREEN, ChatFormatting.ITALIC);

    public static ItemStack mark(ItemStack stack) {
        if (!stack.isEmpty() && !isMarked(stack)) {
            stack.set(VILLAGE_MADE.get(), Boolean.TRUE);
            ItemLore itemLore = stack.get(DataComponents.LORE);
            ArrayList<Component> list = new ArrayList<>();
            if (itemLore != null) {
                list.addAll(itemLore.lines());
            }

            if (!list.contains(LORE_LINE)) {
                list.add(LORE_LINE);
            }

            stack.set(DataComponents.LORE, new ItemLore(list));
            return stack;
        } else {
            return stack;
        }
    }

    /** Once purchased for a workplace, ingredients no longer belong to its sales counter. */
    public static void unmark(ItemStack stack) {
        stack.remove(VILLAGE_MADE.get());
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null || !lore.lines().contains(LORE_LINE)) return;
        var lines = lore.lines().stream().filter(line -> !LORE_LINE.equals(line)).toList();
        if (lines.isEmpty()) stack.remove(DataComponents.LORE);
        else stack.set(DataComponents.LORE, new ItemLore(lines));
    }

    public static boolean isMarked(ItemStack stack) {
        return Boolean.TRUE.equals(stack.get(VILLAGE_MADE.get()));
    }

    public static DataComponentPredicate requireMarked() {
        return DataComponentPredicate.builder().expect(VILLAGE_MADE.get(), Boolean.TRUE).build();
    }
}
