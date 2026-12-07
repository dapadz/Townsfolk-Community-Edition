package com.eli.townsfolk.item;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** Implements the item behavior shared by bottled products. */
public final class BottledGoodsItem extends Item {
    public BottledGoodsItem(Properties properties) {
        super(properties);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity user) {
        ItemStack result = super.finishUsingItem(stack, level, user);
        if (!level.isClientSide
                && !(user instanceof Player player && player.getAbilities().instabuild)) {
            if (this == ModItems.HERBAL_REMEDY.get()) user.heal(4);
            ItemStack bottle = new ItemStack(Items.GLASS_BOTTLE);
            if (result.isEmpty()) return bottle;
            if (!(user instanceof Player player) || !player.getInventory().add(bottle))
                user.spawnAtLocation(bottle);
        }
        return result;
    }
}
