package com.eli.townsfolk.block;

import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.world.LoadedChunks;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Defines the placed washing line fixture. */
public final class WashingLineBlock extends WallDecorBlock {
    public static final MapCodec<WashingLineBlock> CODEC = simpleCodec(WashingLineBlock::new);
    public static final BooleanProperty HUNG = BooleanProperty.create("hung");
    public static final BooleanProperty SPAN = BooleanProperty.create("span");
    private static final int MAX_SPAN = 8;
    private static final VoxelShape[] LINE = plate(1.6, 11.8, 15.4);
    private static final VoxelShape[] CLOTHES = plate(2.75, 2, 15.4);

    public WashingLineBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(
                this.stateDefinition
                        .any()
                        .setValue(FACING, Direction.NORTH)
                        .setValue(HUNG, Boolean.FALSE)
                        .setValue(SPAN, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(FACING, HUNG, SPAN);
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter world, BlockPos pos, CollisionContext collisionContext) {
        if (!state.hasProperty(FACING)) return Shapes.empty();
        var facing = state.getValue(FACING);
        var shape = (state.getValue(HUNG) ? CLOTHES : LINE)[facing.get2DDataValue()];
        return state.getValue(SPAN)
                ? shape.move(facing.getStepX() * .44, 0, facing.getStepZ() * .44)
                : shape;
    }

    @Override
    protected VoxelShape getCollisionShape(
            BlockState state, BlockGetter world, BlockPos pos, CollisionContext collisionContext) {
        return Shapes.empty();
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction side = context.getClickedFace();
        if (side.getAxis().isHorizontal()) {
            var span =
                    defaultBlockState().setValue(SPAN, true).setValue(FACING, side.getClockWise());
            if (span.canSurvive(context.getLevel(), context.getClickedPos())) return span;
        }
        return super.getStateForPlacement(context);
    }

    /** Sections may be hung one at a time between two supports. Never load a distant chunk. */
    private int support(LevelReader level, BlockPos pos, Direction dir) {
        for (int i = 1; i <= MAX_SPAN; i++) {
            BlockPos p = pos.relative(dir, i);
            if (!LoadedChunks.contains(level, p)) return -1;
            var state = level.getBlockState(p);
            if (state.isAir()
                    || state.is(this)
                            && state.getValue(SPAN)
                            && state.getValue(FACING).getAxis() != dir.getAxis()) continue;
            if (state.is(BlockTags.FENCES)
                    || state.is(BlockTags.WALLS)
                    || state.isFaceSturdy(level, p, dir.getOpposite())) return i;
            break;
        }
        return 0;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        if (!state.getValue(SPAN)) return super.canSurvive(state, level, pos);
        Direction dir = state.getValue(FACING).getClockWise();
        int a = support(level, pos, dir), b = support(level, pos, dir.getOpposite());
        if (a < 0 || b < 0) return level.getBlockState(pos).is(this);
        return a > 0 && b > 0 && a + b <= MAX_SPAN + 1;
    }

    @Override
    protected BlockState updateShape(
            BlockState state,
            Direction side,
            BlockState neighbor,
            LevelAccessor level,
            BlockPos pos,
            BlockPos other) {
        if (state.getValue(SPAN) && !state.canSurvive(level, pos))
            return Blocks.AIR.defaultBlockState();
        return super.updateShape(state, side, neighbor, level, pos, other);
    }

    @Override
    protected void onPlace(
            BlockState state, Level level, BlockPos pos, BlockState previous, boolean moved) {
        super.onPlace(state, level, pos, previous, moved);
        if (!level.isClientSide && !previous.is(this)) level.scheduleTick(pos, this, 1);
    }

    @Override
    protected void randomTick(
            BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        // Player-placed lines from old worlds have neither a village record nor a scheduled tick.
        if (!level.getBlockTicks().hasScheduledTick(pos, this)) level.scheduleTick(pos, this, 1);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(SPAN) && !state.canSurvive(level, pos)) {
            level.destroyBlock(pos, true);
            return;
        }
        var village = VillageManager.get(level).villageAt(pos);
        long time = Math.floorMod(level.getDayTime(), 24000L);
        int morning = village == null ? 1000 : village.workStart;
        setHung(level, pos, !level.isRaining() && time > morning && time < 11000);
        level.scheduleTick(pos, this, 100 + random.nextInt(20));
    }

    public static void setHung(Level level, BlockPos pos, boolean enabled) {
        BlockState blockState = level.getBlockState(pos);
        if (blockState.getBlock() instanceof WashingLineBlock) {
            if (blockState.getValue(HUNG) != enabled) {
                level.setBlock(pos, blockState.setValue(HUNG, enabled), 3);
            }
        }
    }
}
