package com.eli.townsfolk.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Provides seating positions for church visitors. */
public final class PewBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<PewBlock> CODEC = simpleCodec(PewBlock::new);
    private static final VoxelShape SEAT_X = Block.box(0, 0, 2.5, 16, 7.5, 13.5);
    private static final VoxelShape SEAT_Z = Block.box(2.5, 0, 0, 13.5, 7.5, 16);
    private static final VoxelShape ARMS_X =
            Shapes.or(
                    SEAT_X,
                    Block.box(0, 7.5, 2.5, 2.2, 10.9, 13.5),
                    Block.box(13.8, 7.5, 2.5, 16, 10.9, 13.5));
    private static final VoxelShape ARMS_Z =
            Shapes.or(
                    SEAT_Z,
                    Block.box(2.5, 7.5, 0, 13.5, 10.9, 2.2),
                    Block.box(2.5, 7.5, 13.8, 13.5, 10.9, 16));
    private static final VoxelShape BACK_N =
            Shapes.or(ARMS_X, Block.box(0, 7.5, 2.35, 16, 14.35, 4.65));
    private static final VoxelShape BACK_S =
            Shapes.or(ARMS_X, Block.box(0, 7.5, 11.35, 16, 14.35, 13.65));
    private static final VoxelShape BACK_W =
            Shapes.or(ARMS_Z, Block.box(2.35, 7.5, 0, 4.65, 14.35, 16));
    private static final VoxelShape BACK_E =
            Shapes.or(ARMS_Z, Block.box(11.35, 7.5, 0, 13.65, 14.35, 16));

    public PewBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext blockPlaceContext) {
        return this.defaultBlockState()
                .setValue(FACING, blockPlaceContext.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public VoxelShape getShape(
            BlockState state, BlockGetter world, BlockPos pos, CollisionContext collisionContext) {
        return switch (state.getValue(FACING)) {
            case SOUTH -> BACK_S;
            case WEST -> BACK_W;
            case EAST -> BACK_E;
            default -> BACK_N;
        };
    }

    @Override
    public VoxelShape getCollisionShape(
            BlockState state, BlockGetter world, BlockPos pos, CollisionContext collisionContext) {
        return state.getValue(FACING).getAxis() == Direction.Axis.Z ? SEAT_X : SEAT_Z;
    }

    @Override
    public boolean useShapeForLightOcclusion(BlockState state) {
        return true;
    }
}
