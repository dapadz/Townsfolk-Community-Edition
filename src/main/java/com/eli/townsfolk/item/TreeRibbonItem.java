package com.eli.townsfolk.item;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.item.Item.TooltipContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** Marks a tree for the village's forestry system. */
public class TreeRibbonItem extends Item {
    public TreeRibbonItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext useOnContext) {
        Level level = useOnContext.getLevel();
        BlockPos clickedPos = useOnContext.getClickedPos();
        if (!level.getBlockState(clickedPos).is(BlockTags.LOGS)) {
            return InteractionResult.PASS;
        } else if (!(level instanceof ServerLevel worldLevel)) {
            return InteractionResult.SUCCESS;
        } else {
            Player player = useOnContext.getPlayer();
            BlockPos pos = clickedPos;

            for (int index = 0;
                    index < 32 && level.getBlockState(pos.below()).is(BlockTags.LOGS);
                    index++) {
                pos = pos.below();
            }

            var villages = VillageManager.get(worldLevel).villagesAt(pos);
            if (villages.isEmpty()) {
                if (player != null) {
                    player.displayClientMessage(
                            Text.literal(
                                            Text.t(
                                                    "text.townsfolk.treeribbonitem.this_tree_is_not_in_any_village.c4ab4c"))
                                    .withStyle(ChatFormatting.GRAY),
                            true);
                }

                return InteractionResult.FAIL;
            } else {
                Village village = villages.get(0);
                boolean enabled = !village.isProtectedTree(pos);

                for (Village town : villages) {
                    if (enabled) {
                        town.protectedTrees.add(pos.asLong());
                    } else {
                        for (int index2 = -1; index2 <= 1; index2++) {
                            for (int index3 = -1; index3 <= 1; index3++) {
                                for (int index4 = -1; index4 <= 1; index4++) {
                                    town.protectedTrees.remove(
                                            pos.offset(index2, index4, index3).asLong());
                                }
                            }
                        }
                    }
                }

                VillageSavedData.get(worldLevel).setDirty();
                worldLevel.sendParticles(
                        enabled ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.SMOKE,
                        clickedPos.getX() + 0.5,
                        clickedPos.getY() + 0.5,
                        clickedPos.getZ() + 0.5,
                        10,
                        0.4,
                        0.4,
                        0.4,
                        0.02);
                worldLevel.playSound(
                        (Player) null,
                        clickedPos,
                        enabled ? SoundEvents.WOOL_PLACE : SoundEvents.WOOL_BREAK,
                        SoundSource.PLAYERS,
                        0.9F,
                        1.1F);
                if (player != null) {
                    player.displayClientMessage(
                            Text.literal(
                                            enabled
                                                    ? Text.t(
                                                            "text.townsfolk.treeribbonitem.tree_marked_the_lumberjacks_of_s_will_leav.8c7af4",
                                                            village.name)
                                                    : Text.t(
                                                            "text.townsfolk.treeribbonitem.ribbon_untied_this_tree_may_be_felled_agai.4fe96c"))
                                    .withStyle(
                                            enabled ? ChatFormatting.GREEN : ChatFormatting.YELLOW),
                            true);
                }

                return InteractionResult.CONSUME;
            }
        }
    }

    @Override
    public void inventoryTick(
            ItemStack stack, Level level, Entity entity, int count, boolean enabled) {
        if (level instanceof ServerLevel worldLevel && entity instanceof ServerPlayer player) {
            boolean enabled2 = enabled || player.getOffhandItem() == stack;
            if (enabled2 && level.getGameTime() % 20L == 0L) {
                Village village = VillageManager.get(worldLevel).villageAt(player.blockPosition());
                if (village != null && !village.protectedTrees.isEmpty()) {
                    boolean enabled3 = false;
                    int total = 0;
                    var iterator = village.protectedTrees.iterator();

                    while (iterator.hasNext() && total < 48) {
                        BlockPos pos = BlockPos.of(iterator.next());
                        if (!(pos.distSqr(player.blockPosition()) > 1024.0)
                                && worldLevel.isLoaded(pos)) {
                            if (!worldLevel.getBlockState(pos).is(BlockTags.LOGS)) {
                                iterator.remove();
                                enabled3 = true;
                            } else {
                                total++;
                                worldLevel.sendParticles(
                                        player,
                                        ParticleTypes.HAPPY_VILLAGER,
                                        false,
                                        pos.getX() + 0.5,
                                        pos.getY() + 1.2,
                                        pos.getZ() + 0.5,
                                        3,
                                        0.35,
                                        0.4,
                                        0.35,
                                        0.0);
                            }
                        }
                    }

                    if (enabled3) {
                        VillageSavedData.get(worldLevel).setDirty();
                    }
                }
            }
        }
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext tooltipContext,
            List<Component> messages,
            TooltipFlag tooltipFlag) {
        messages.add(
                Component.translatable("tooltip.townsfolk.tree_ribbon")
                        .withStyle(ChatFormatting.GRAY));
    }
}
