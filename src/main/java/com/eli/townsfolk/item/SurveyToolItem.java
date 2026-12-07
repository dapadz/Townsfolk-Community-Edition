package com.eli.townsfolk.item;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Handles the player's interactions with blocks while defining a building. */
public final class SurveyToolItem extends Item {
    public SurveyToolItem(Properties properties) {
        super(properties);
    }

    // Consume on both sides before the clicked door, gate or container can activate.
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (context.getPlayer() instanceof ServerPlayer player
                && !SurveySession.pick(player, context)) open(player);
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(
            Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer) open(serverPlayer);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    private static void open(ServerPlayer player) {
        if (!SurveySession.open(player))
            player.displayClientMessage(Text.t("townsfolk.survey.no_permission"), true);
    }

    /**
     * The world preview and the server must agree on the block and the direction into the building.
     */
    public static Building.Entrance candidateEntrance(
            Level level,
            BlockPos clicked,
            Direction clickedFace,
            Direction playerDirection,
            List<BoundingBox> areas) {
        var state = level.getBlockState(clicked);
        BlockPos pos = clicked;
        if (state.getBlock() instanceof DoorBlock) {
            if (state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER) pos = clicked.below();
        } else if (!(state.getBlock() instanceof FenceGateBlock)) {
            pos = clicked.relative(clickedFace);
        }
        var entrance = new Building.Entrance(pos.immutable(), playerDirection.getOpposite());
        if (areas.stream().anyMatch(area -> area.isInside(entrance.outside()))
                && areas.stream().noneMatch(area -> area.isInside(entrance.inside()))) {
            return new Building.Entrance(entrance.pos(), playerDirection);
        }
        return entrance;
    }

    public static boolean withinLimit(BoundingBox area) {
        BlockPos min = new BlockPos(area.minX(), area.minY(), area.minZ());
        BlockPos max = new BlockPos(area.maxX(), area.maxY(), area.maxZ());
        return min.closerThan(max, 256);
    }

    static boolean allowedArea(Village village, BoundingBox area) {
        return village.territory.distanceSquared(
                                new BlockPos(area.minX(), area.minY(), area.minZ()),
                                village.townHallFrame)
                        <= 64 * 64
                && village.territory.distanceSquared(
                                new BlockPos(area.maxX(), area.maxY(), area.maxZ()),
                                village.townHallFrame)
                        <= 64 * 64;
    }

    @Override
    public void appendHoverText(
            ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Text.t("tooltip.townsfolk.survey.corners"));
        tooltip.add(Text.t("tooltip.townsfolk.survey.save"));
        tooltip.add(Text.t("tooltip.townsfolk.survey.edit"));
    }
}
