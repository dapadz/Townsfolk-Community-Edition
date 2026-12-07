package com.eli.townsfolk.item;

import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.item.Item.TooltipContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** Identifies the building type designated by an emblem in an item frame. */
public class EmblemItem extends Item {
    public final BuildingType type;

    public EmblemItem(BuildingType buildingType, Properties properties) {
        super(properties);
        this.type = buildingType;
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext tooltipContext,
            List<Component> messages,
            TooltipFlag tooltipFlag) {
        messages.add(
                Component.translatable("tooltip.townsfolk.emblem.place")
                        .withStyle(ChatFormatting.GRAY));
        messages.add(
                Component.translatable("tooltip.townsfolk.building." + this.type.key())
                        .withStyle(ChatFormatting.DARK_GREEN));
        String text = "tooltip.townsfolk.workstation." + this.type.key();
        if (BuildingScanner.needsWorkstations(this.type)) {
            messages.add(Component.translatable(text).withStyle(ChatFormatting.GOLD));
        }

        if (this.type.isHousing()) {
            messages.add(
                    Component.translatable("tooltip.townsfolk.emblem.all_beds")
                            .withStyle(ChatFormatting.AQUA));
        }
    }
}
