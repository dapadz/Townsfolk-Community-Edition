package com.eli.townsfolk.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Defines the workstation used for milling ingredients. */
public final class MillstoneBlock extends Block {
    public static final MapCodec<MillstoneBlock> CODEC = simpleCodec(MillstoneBlock::new);
    private static final VoxelShape SHAPE =
            Shapes.or(
                    Block.box(1, 0, 2, 15, 4, 14),
                    Block.box(0, 4, 1, 16, 7, 15),
                    Block.box(1, 7, 1, 15, 12.3, 15),
                    Block.box(2.5, 12.3, 7, 9, 14.6, 9),
                    Block.box(2.5, 14.6, 7.25, 3.5, 16, 8.75));

    public MillstoneBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<MillstoneBlock> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }
}
