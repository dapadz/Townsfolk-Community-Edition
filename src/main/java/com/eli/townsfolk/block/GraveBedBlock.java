package com.eli.townsfolk.block;

import com.eli.townsfolk.village.culture.Parish;
import com.eli.townsfolk.world.LoadedChunks;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Low, non-harvestable border. Decorations never become a renewable source of flowers or candles.
 */
public final class GraveBedBlock extends HorizontalDirectionalBlock {
    public static final IntegerProperty CARE = IntegerProperty.create("care", 0, 3);
    public static final MapCodec<GraveBedBlock> CODEC = simpleCodec(GraveBedBlock::new);
    private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 3, 15);
    private static final VoxelShape FLOWERS = Shapes.or(SHAPE, Block.box(3, 3, 3, 14, 9, 14));

    public GraveBedBlock(Properties properties) {
        super(properties);
        registerDefaultState(
                stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(CARE, 0));
    }

    static int light(BlockState state) {
        return state.getValue(CARE) == 2 ? 8 : 0;
    }

    @Override
    protected MapCodec<GraveBedBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, CARE);
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return state.getValue(CARE) == 1 || state.getValue(CARE) == 2 ? FLOWERS : SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (state.getValue(CARE) != 2) return;
        var face = state.getValue(FACING);
        var side = face.getClockWise();
        double x = pos.getX() + .5 + (side.getStepX() * 3 - face.getStepX() * 5) / 16.0;
        double z = pos.getZ() + .5 + (side.getStepZ() * 3 - face.getStepZ() * 5) / 16.0;
        level.addParticle(ParticleTypes.SMALL_FLAME, x, pos.getY() + .58, z, 0, 0, 0);
        if (random.nextInt(5) == 0)
            level.addParticle(ParticleTypes.SMOKE, x, pos.getY() + .65, z, 0, .01, 0);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        var head = pos.relative(state.getValue(FACING).getOpposite());
        if (player instanceof ServerPlayer server
                && LoadedChunks.contains(level, head)
                && level.getBlockEntity(head) instanceof GravestoneEntity stone)
            Parish.openStone(server, stone);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
