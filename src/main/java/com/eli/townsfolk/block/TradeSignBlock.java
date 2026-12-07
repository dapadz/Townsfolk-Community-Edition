package com.eli.townsfolk.block;

import com.eli.townsfolk.village.building.Decorations;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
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

/** Identifies a trading location through a placed sign. */
public final class TradeSignBlock extends WallDecorBlock {
    public static final MapCodec<TradeSignBlock> CODEC = simpleCodec(TradeSignBlock::new);
    public static final int TRADES = 12;
    public static final int TAVERN = 0;
    public static final int BAKERY = 1;
    public static final int FORGE = 2;
    public static final int BUTCHERY = 3;
    public static final int MARKET = 4;
    public static final int LIBRARY = 5;
    public static final int APOTHECARY = 6;
    public static final int GENERAL = 7;
    public static final int FISHMONGER = 8;
    public static final int STABLE = 9;
    public static final int SHEPHERD = 10;
    public static final int CHURCH = 11;
    public static final IntegerProperty TRADE = IntegerProperty.create("trade", 0, 11);
    public static final BooleanProperty VILLAGE = BooleanProperty.create("village");
    private static final VoxelShape[] BOARD = plate(2.5, .8, 16);

    public TradeSignBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(
                this.stateDefinition
                        .any()
                        .setValue(FACING, Direction.NORTH)
                        .setValue(TRADE, 0)
                        .setValue(VILLAGE, Boolean.FALSE));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(FACING, TRADE, VILLAGE);
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter world, BlockPos pos, CollisionContext collisionContext) {
        return !state.hasProperty(FACING)
                ? Shapes.empty()
                : BOARD[state.getValue(FACING).get2DDataValue()];
    }

    @Override
    protected VoxelShape getCollisionShape(
            BlockState state, BlockGetter world, BlockPos pos, CollisionContext collisionContext) {
        return Shapes.empty();
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        var state = super.getStateForPlacement(context);
        if (state == null || !(context.getLevel() instanceof ServerLevel level)) return state;
        var pos = context.getClickedPos();
        var village = MissionBoardBlock.villageAt(level, pos);
        var site = village == null ? null : Decorations.signSite(village, pos, -1);
        return site == null ? state : state.setValue(TRADE, Decorations.signFor(site.type));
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
                if (village == null)
                    player.displayClientMessage(
                            com.eli.townsfolk.text.Text.t("village.bulletin.unbound"), true);
                else
                    com.eli.townsfolk.network.mission.MissionDataPayload.send(
                            player, level, village, pos, "sign");
            }
            return InteractionResult.sidedSuccess(worldLevel.isClientSide);
        }

        if (!worldLevel.isClientSide) {
            int amount = (state.getValue(TRADE) + 1) % 12;
            worldLevel.setBlock(pos, state.setValue(TRADE, amount), 3);
            worldLevel.playSound(
                    (Player) null,
                    pos,
                    SoundEvents.WOODEN_BUTTON_CLICK_ON,
                    SoundSource.BLOCKS,
                    0.5F,
                    1.2F);
        }

        return InteractionResult.sidedSuccess(worldLevel.isClientSide);
    }

    public static boolean hang(Level level, BlockPos pos, Direction direction, int count) {
        BlockState blockState = level.getBlockState(pos);
        BlockState state =
                ModBlocks.TRADE_SIGN
                        .get()
                        .defaultBlockState()
                        .setValue(FACING, direction)
                        .setValue(TRADE, Math.floorMod(count, 12))
                        .setValue(VILLAGE, Boolean.TRUE);
        if (blockState.getBlock() instanceof TradeSignBlock) {
            if (!blockState.getValue(VILLAGE)) return false;
            if (blockState == state) {
                return true;
            }

            level.setBlock(pos, state, 3);
            return true;
        } else {
            if (!blockState.isAir()) {
                return false;
            }

            if (!state.canSurvive(level, pos)) {
                return false;
            }

            level.setBlock(pos, state, 3);
            return true;
        }
    }
}
