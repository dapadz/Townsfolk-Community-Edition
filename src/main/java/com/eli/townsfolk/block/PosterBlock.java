package com.eli.townsfolk.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Implements placement of decorative posters. */
public final class PosterBlock extends WallDecorBlock {
    public static final MapCodec<PosterBlock> CODEC = simpleCodec(PosterBlock::new);
    public static final int ARTS = 6;
    public static final int FESTIVAL = 0;
    public static final int MARKET = 1;
    public static final int NOTICE = 2;
    public static final int WANTED = 3;
    public static final int HIRING = 4;
    public static final int LOST = 5;
    public static final IntegerProperty ART = IntegerProperty.create("art", 0, 5);
    public static final BooleanProperty VILLAGE = BooleanProperty.create("village");
    private static final VoxelShape[] PAPER = plate(2.15, 0, 16);

    public PosterBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(
                this.stateDefinition
                        .any()
                        .setValue(FACING, Direction.NORTH)
                        .setValue(ART, NOTICE)
                        .setValue(VILLAGE, Boolean.FALSE));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(FACING, ART, VILLAGE);
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter world, BlockPos pos, CollisionContext collisionContext) {
        return !state.hasProperty(FACING)
                ? Shapes.empty()
                : PAPER[state.getValue(FACING).get2DDataValue()];
    }

    @Override
    protected VoxelShape getCollisionShape(
            BlockState state, BlockGetter world, BlockPos pos, CollisionContext collisionContext) {
        return Shapes.empty();
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level worldLevel,
            BlockPos pos,
            Player viewer,
            BlockHitResult blockHitResult) {
        if (state.getValue(VILLAGE) || !viewer.isShiftKeyDown()) {
            if (worldLevel instanceof net.minecraft.server.level.ServerLevel level
                    && viewer instanceof net.minecraft.server.level.ServerPlayer player) {
                var village = MissionBoardBlock.villageAt(level, pos);
                com.eli.townsfolk.network.mission.MissionDataPayload.send(
                        player,
                        level,
                        village,
                        pos,
                        com.eli.townsfolk.village.book.Bulletin.posterTab(state.getValue(ART)));
            }
            return InteractionResult.sidedSuccess(worldLevel.isClientSide);
        }

        if (!worldLevel.isClientSide) {
            int amount = (state.getValue(ART) + 1) % ARTS;
            worldLevel.setBlock(pos, state.setValue(ART, amount), 3);
            worldLevel.playSound(
                    (Player) null, pos, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 0.6F, 1.0F);
        }

        return InteractionResult.sidedSuccess(worldLevel.isClientSide);
    }

    public static boolean paste(Level level, BlockPos pos, Direction direction, int count) {
        BlockState blockState = level.getBlockState(pos);
        if (!blockState.isAir()
                && (!(blockState.getBlock() instanceof PosterBlock)
                        || !blockState.getValue(VILLAGE))) {
            return false;
        }

        BlockState state =
                ModBlocks.POSTER
                        .get()
                        .defaultBlockState()
                        .setValue(FACING, direction)
                        .setValue(ART, Math.floorMod(count, ARTS))
                        .setValue(VILLAGE, Boolean.TRUE);
        if (!state.canSurvive(level, pos)) {
            return false;
        }

        level.setBlock(pos, state, 3);
        return true;
    }

    public static void strip(Level level, BlockPos pos) {
        BlockState blockState = level.getBlockState(pos);
        if (blockState.getBlock() instanceof PosterBlock && blockState.getValue(VILLAGE)) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
    }
}
