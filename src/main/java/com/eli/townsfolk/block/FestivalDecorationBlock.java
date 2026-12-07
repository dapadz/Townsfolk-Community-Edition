package com.eli.townsfolk.block;

import com.eli.townsfolk.village.economy.Market;
import com.mojang.serialization.MapCodec;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Cosmetic only. Nothing here can be harvested as food, lamps, banners or presents. */
public final class FestivalDecorationBlock extends HorizontalDirectionalBlock {
    public enum Theme implements StringRepresentable {
        MARKET,
        NEW_YEAR,
        EASTER,
        SPRING_FAIR,
        MIDSUMMER,
        HARVEST,
        ALL_SOULS,
        CHRISTMAS;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum Kind implements StringRepresentable {
        GARLAND,
        BANNER,
        PROP,
        POST,
        FINIAL;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final MapCodec<FestivalDecorationBlock> CODEC =
            simpleCodec(FestivalDecorationBlock::new);
    public static final EnumProperty<Theme> THEME = EnumProperty.create("theme", Theme.class);
    public static final EnumProperty<Kind> KIND = EnumProperty.create("kind", Kind.class);
    private static final VoxelShape PROP = Block.box(2, 0, 2, 14, 14, 14);
    private static final VoxelShape POST = Block.box(5, 0, 5, 11, 16, 11);
    private static final VoxelShape ACROSS_X = Block.box(0, 2, 5, 16, 16, 11);
    private static final VoxelShape ACROSS_Z = Block.box(5, 2, 0, 11, 16, 16);

    public FestivalDecorationBlock(Properties properties) {
        super(properties);
        registerDefaultState(
                stateDefinition
                        .any()
                        .setValue(FACING, Direction.NORTH)
                        .setValue(THEME, Theme.MARKET)
                        .setValue(KIND, Kind.PROP));
    }

    @Override
    protected MapCodec<FestivalDecorationBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, KIND, THEME);
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Kind kind = state.getValue(KIND);
        if (kind == Kind.PROP) return PROP;
        if (kind == Kind.POST || kind == Kind.FINIAL) return POST;
        return state.getValue(FACING).getAxis() == Direction.Axis.Z ? ACROSS_X : ACROSS_Z;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        Market.checkOwner(level, pos, state);
    }

    static int light(BlockState state) {
        return switch (state.getValue(KIND)) {
            case BANNER, POST -> 0;
            case FINIAL -> 8;
            case GARLAND -> 9;
            case PROP ->
                    switch (state.getValue(THEME)) {
                        case ALL_SOULS, MIDSUMMER, NEW_YEAR, CHRISTMAS -> 8;
                        default -> 0;
                    };
        };
    }
}
