package com.eli.townsfolk.item;

import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.item.Item.TooltipContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Opens the village book for the settlement the player is visiting. */
public class VillageLedgerItem extends Item {
    public VillageLedgerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(
            Level level, Player player, InteractionHand hand) {
        ItemStack itemInHand = player.getItemInHand(hand);
        if (level instanceof ServerLevel worldLevel) {
            Village village =
                    VillageManager.get(worldLevel).nearestVillage(player.blockPosition(), 160.0);
            if (village == null) {
                player.displayClientMessage(
                        Component.translatable("message.townsfolk.ledger.none"), false);
            } else if (player instanceof ServerPlayer viewer) {
                com.eli.townsfolk.server.BookSync.sendNow(viewer, village, true);
            }
        }

        return InteractionResultHolder.sidedSuccess(itemInHand, level.isClientSide);
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext tooltipContext,
            List<Component> messages,
            TooltipFlag tooltipFlag) {
        messages.add(
                Component.translatable("tooltip.townsfolk.ledger").withStyle(ChatFormatting.GRAY));
    }
}
