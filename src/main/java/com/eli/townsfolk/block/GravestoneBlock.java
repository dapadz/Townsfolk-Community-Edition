package com.eli.townsfolk.block;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.culture.Parish;
import com.eli.townsfolk.world.LoadedChunks;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/** Provides the world interaction for viewing a memorial. */
public final class GravestoneBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final IntegerProperty STYLE = IntegerProperty.create("style", 0, 5);
    public static final MapCodec<GravestoneBlock> CODEC = simpleCodec(GravestoneBlock::new);
    private static final VoxelShape NORTH_SOUTH =
            Shapes.or(Block.box(1, 0, 3, 15, 2, 13), Block.box(2, 2, 5.5, 14, 14, 10.5));
    private static final VoxelShape EAST_WEST =
            Shapes.or(Block.box(3, 0, 1, 13, 2, 15), Block.box(5.5, 2, 2, 10.5, 14, 14));
    private static final VoxelShape CROSS_NS =
            Shapes.or(NORTH_SOUTH, Block.box(6, 14, 7, 10, 16, 10));
    private static final VoxelShape CROSS_EW =
            Shapes.or(EAST_WEST, Block.box(7, 14, 6, 10, 16, 10));

    public GravestoneBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(
                this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(STYLE, 0));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(FACING, STYLE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext blockPlaceContext) {
        return this.defaultBlockState()
                .setValue(FACING, blockPlaceContext.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter world, BlockPos pos, CollisionContext collisionContext) {
        Direction value = state.getValue(FACING);
        if (state.getValue(STYLE) == 2) return value.getAxis() == Axis.Z ? CROSS_NS : CROSS_EW;
        return value.getAxis() == Axis.Z ? NORTH_SOUTH : EAST_WEST;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GravestoneEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player viewer,
            BlockHitResult blockHitResult) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }

        if (level.getBlockEntity(pos) instanceof GravestoneEntity gravestoneEntity) {
            if (viewer instanceof ServerPlayer player && !gravestoneEntity.who().isEmpty()) {
                Parish.openStone(player, gravestoneEntity);
                return InteractionResult.CONSUME;
            }
            if (gravestoneEntity.who().isEmpty()) {
                viewer.displayClientMessage(
                        Text.literal(
                                        Text.t(
                                                "text.townsfolk.gravestoneblock.an_unmarked_grave.d19fa2"))
                                .withStyle(ChatFormatting.GRAY),
                        false);
                return InteractionResult.CONSUME;
            }

            viewer.displayClientMessage(
                    Text.literal(
                                    Text.t(
                                            "text.townsfolk.gravestoneblock.here_lies_s.11a0db",
                                            gravestoneEntity.who()))
                            .withStyle(ChatFormatting.WHITE),
                    false);
            if (gravestoneEntity.ageDays() >= 0) {
                viewer.displayClientMessage(
                        Text.t("text.townsfolk.grave.age", gravestoneEntity.ageDays())
                                .withStyle(ChatFormatting.GRAY),
                        false);
            }
            if (gravestoneEntity.day() >= 0L) {
                viewer.displayClientMessage(
                        Text.t(
                                        "text.townsfolk.grave.date",
                                        Calendar.describe(gravestoneEntity.day()))
                                .withStyle(ChatFormatting.GRAY),
                        false);
            }

            if (!Text.isEmpty(gravestoneEntity.epitaph())) {
                viewer.displayClientMessage(
                        Text.literal(gravestoneEntity.epitaph())
                                .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC),
                        false);
            }

            return InteractionResult.CONSUME;
        } else {
            return InteractionResult.PASS;
        }
    }

    public static boolean canStandAt(LevelAccessor levelAccessor, BlockPos pos) {
        if (!levelAccessor.getBlockState(pos).canBeReplaced()) {
            return false;
        }

        if (!levelAccessor.getBlockState(pos.above()).canBeReplaced()) {
            return false;
        }

        BlockState blockState = levelAccessor.getBlockState(pos.below());
        return blockState.isFaceSturdy(levelAccessor, pos.below(), Direction.UP);
    }

    @Override
    protected void onRemove(
            BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moving) {
        if (!level.isClientSide && !state.is(replacement.getBlock())) {
            BlockPos foot = pos.relative(state.getValue(FACING));
            if (LoadedChunks.contains(level, foot)
                    && level.getBlockState(foot).is(ModBlocks.GRAVE_BED.get())
                    && level.getBlockState(foot).getValue(FACING) == state.getValue(FACING))
                level.removeBlock(foot, false);
        }
        super.onRemove(state, level, pos, replacement, moving);
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType pathComputationType) {
        return false;
    }
}
