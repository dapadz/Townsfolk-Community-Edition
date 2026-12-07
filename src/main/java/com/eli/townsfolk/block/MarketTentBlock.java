package com.eli.townsfolk.block;

import com.eli.townsfolk.village.economy.Market;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A two-block booth, never a permanent shop workstation. */
public final class MarketTentBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<MarketTentBlock> CODEC = simpleCodec(MarketTentBlock::new);
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    public static final EnumProperty<MarketStallBlock.Display> DISPLAY = MarketStallBlock.DISPLAY;
    public static final EnumProperty<FestivalDecorationBlock.Theme> THEME =
            FestivalDecorationBlock.THEME;
    private static final VoxelShape COUNTER = frame(Block.box(0, 0, 0, 16, 13.2, 16), 13.2, 16);
    private static final VoxelShape CANOPY = frame(Block.box(0, 6.6, 0, 16, 16, 16), 0, 6.6);

    private static VoxelShape frame(VoxelShape shape, double bottom, double top) {
        for (double x : new double[] {0.5, 13.5}) {
            for (double z : new double[] {2, 12}) {
                shape = Shapes.or(shape, Block.box(x, bottom, z, x + 2, top, z + 2));
            }
        }
        return shape;
    }

    static int light(BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.UPPER ? 9 : 0;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        Market.checkOwner(level, pos, state);
    }

    public MarketTentBlock(Properties properties) {
        super(properties);
        registerDefaultState(
                stateDefinition
                        .any()
                        .setValue(FACING, Direction.NORTH)
                        .setValue(HALF, DoubleBlockHalf.LOWER)
                        .setValue(DISPLAY, MarketStallBlock.Display.EMPTY)
                        .setValue(THEME, FestivalDecorationBlock.Theme.MARKET));
    }

    @Override
    protected MapCodec<MarketTentBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HALF, DISPLAY, THEME);
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER ? COUNTER : CANOPY;
    }

    @Override
    protected BlockState updateShape(
            BlockState state,
            Direction direction,
            BlockState other,
            LevelAccessor level,
            BlockPos pos,
            BlockPos adjacent) {
        boolean lower = state.getValue(HALF) == DoubleBlockHalf.LOWER;
        if (direction == (lower ? Direction.UP : Direction.DOWN)) {
            if (!other.is(this) || other.getValue(HALF) == state.getValue(HALF))
                return Blocks.AIR.defaultBlockState();
        } else if (lower
                && direction == Direction.DOWN
                && !other.isFaceSturdy(level, adjacent, Direction.UP)) {
            return Blocks.AIR.defaultBlockState();
        }
        return state;
    }
}
