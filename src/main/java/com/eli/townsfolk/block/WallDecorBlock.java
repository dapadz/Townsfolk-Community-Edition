package com.eli.townsfolk.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Defines attachment and placement rules for wall decorations. */
public abstract class WallDecorBlock extends HorizontalDirectionalBlock {
    protected WallDecorBlock(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(
            net.minecraft.world.item.ItemStack stack,
            net.minecraft.world.item.Item.TooltipContext context,
            java.util.List<net.minecraft.network.chat.Component> lines,
            net.minecraft.world.item.TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        lines.add(
                com.eli.townsfolk.text.Text.t(
                                this instanceof WashingLineBlock
                                        ? "village.bulletin.washing"
                                        : "village.bulletin.help")
                        .withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    protected static VoxelShape[] plate(double distance, double distance2, double distance3) {
        double offset = distance / 16.0;
        double offset2 = distance2 / 16.0;
        double offset3 = distance3 / 16.0;
        VoxelShape[] voxelShapes = new VoxelShape[4];
        voxelShapes[Direction.SOUTH.get2DDataValue()] =
                Shapes.box(0.0, offset2, 0.0, 1.0, offset3, offset);
        voxelShapes[Direction.WEST.get2DDataValue()] =
                Shapes.box(1.0 - offset, offset2, 0.0, 1.0, offset3, 1.0);
        voxelShapes[Direction.NORTH.get2DDataValue()] =
                Shapes.box(0.0, offset2, 1.0 - offset, 1.0, offset3, 1.0);
        voxelShapes[Direction.EAST.get2DDataValue()] =
                Shapes.box(0.0, offset2, 0.0, offset, offset3, 1.0);
        return voxelShapes;
    }

    public static BlockPos wallBehind(BlockState state, BlockPos pos) {
        return !state.hasProperty(FACING)
                ? pos
                : pos.relative(state.getValue(FACING).getOpposite());
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader levelReader, BlockPos pos) {
        BlockPos position = wallBehind(state, pos);
        return levelReader
                .getBlockState(position)
                .isFaceSturdy(levelReader, position, state.getValue(FACING));
    }

    @Override
    protected BlockState updateShape(
            BlockState state,
            Direction direction,
            BlockState blockState,
            LevelAccessor levelAccessor,
            BlockPos pos,
            BlockPos position) {
        return direction == state.getValue(FACING).getOpposite()
                        && !state.canSurvive(levelAccessor, pos)
                ? Blocks.AIR.defaultBlockState()
                : state;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext blockPlaceContext) {
        BlockState state = this.defaultBlockState();
        Direction clickedFace = blockPlaceContext.getClickedFace();
        Direction[] directions =
                clickedFace.getAxis().isHorizontal()
                        ? new Direction[] {
                            clickedFace, blockPlaceContext.getHorizontalDirection().getOpposite()
                        }
                        : new Direction[] {
                            blockPlaceContext.getHorizontalDirection().getOpposite()
                        };

        for (Direction direction : directions) {
            BlockState blockState = state.setValue(FACING, direction);
            if (blockState.canSurvive(
                    blockPlaceContext.getLevel(), blockPlaceContext.getClickedPos())) {
                return blockState;
            }
        }

        for (Direction direction2 : Plane.HORIZONTAL) {
            BlockState state2 = state.setValue(FACING, direction2);
            if (state2.canSurvive(
                    blockPlaceContext.getLevel(), blockPlaceContext.getClickedPos())) {
                return state2;
            }
        }

        return null;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }
}
