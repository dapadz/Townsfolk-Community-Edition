package com.eli.townsfolk.block;

import com.eli.townsfolk.network.mission.MissionDataPayload;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.mission.Mission;
import com.eli.townsfolk.village.mission.Missions;
import com.google.gson.JsonArray;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/** Provides access to missions offered by a village. */
public final class MissionBoardBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<MissionBoardBlock> CODEC = simpleCodec(MissionBoardBlock::new);
    private static final VoxelShape NORTH_SOUTH =
            Shapes.or(Block.box(1, 0, 6.5, 15, 14, 9.5), Block.box(0, 13.5, 4.1, 16, 16, 11.9));
    private static final VoxelShape EAST_WEST =
            Shapes.or(Block.box(6.5, 0, 1, 9.5, 14, 15), Block.box(4.1, 13.5, 0, 11.9, 16, 16));

    public MissionBoardBlock(Properties properties) {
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
        return state.getValue(FACING).getAxis() == Axis.Z ? NORTH_SOUTH : EAST_WEST;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult blockHitResult) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }

        if (level instanceof ServerLevel worldLevel && player instanceof ServerPlayer viewer) {
            Village village = villageAt(worldLevel, pos);
            if (village == null) {
                player.displayClientMessage(
                        Text.literal(
                                        Text.t(
                                                "text.townsfolk.missionboardblock.this_board_belongs_to_no_village.67cdd3"))
                                .withStyle(ChatFormatting.GRAY),
                        false);
                return InteractionResult.CONSUME;
            } else {
                MissionDataPayload.send(viewer, worldLevel, village, pos);
                return InteractionResult.CONSUME;
            }
        } else {
            return InteractionResult.PASS;
        }
    }

    public static @Nullable Village villageAt(ServerLevel level, BlockPos pos) {
        VillageManager manager = VillageManager.get(level);
        Village village = manager.villageAt(pos);
        return village != null ? village : manager.nearestVillage(pos, 96.0);
    }

    public static JsonArray pack(Mission mission, Player player, long day) {
        return Text.row(
                mission.kind.name(),
                mission.title,
                Missions.owed(mission) / 100,
                mission.progress(player),
                mission.takenBy == null ? "" : mission.takenByName,
                mission.takenBy != null && mission.takenBy.equals(player.getUUID()),
                Math.max(0L, mission.expires - day + 1L),
                mission.repute,
                mission.detail,
                mission.standing,
                mission.id.toString());
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType pathComputationType) {
        return false;
    }
}
