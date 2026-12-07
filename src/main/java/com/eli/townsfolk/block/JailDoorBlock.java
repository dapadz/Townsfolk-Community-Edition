package com.eli.townsfolk.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.BlockSetType.PressurePlateSensitivity;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Implements access to the doors used for confinement. */
public class JailDoorBlock extends DoorBlock {
    public static final MapCodec<JailDoorBlock> CODEC = simpleCodec(JailDoorBlock::new);
    public static final BlockSetType JAIL =
            new BlockSetType(
                    "townsfolk_jail",
                    false,
                    false,
                    true,
                    PressurePlateSensitivity.MOBS,
                    SoundType.METAL,
                    SoundEvents.IRON_DOOR_CLOSE,
                    SoundEvents.IRON_DOOR_OPEN,
                    SoundEvents.IRON_TRAPDOOR_CLOSE,
                    SoundEvents.IRON_TRAPDOOR_OPEN,
                    SoundEvents.STONE_PRESSURE_PLATE_CLICK_OFF,
                    SoundEvents.STONE_PRESSURE_PLATE_CLICK_ON,
                    SoundEvents.STONE_BUTTON_CLICK_OFF,
                    SoundEvents.STONE_BUTTON_CLICK_ON);

    public JailDoorBlock(Properties properties) {
        super(JAIL, properties);
    }

    @Override
    public MapCodec<? extends DoorBlock> codec() {
        return CODEC;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult blockHitResult) {
        if (player instanceof FakePlayer) {
            return InteractionResult.PASS;
        }

        state = state.cycle(OPEN);
        level.setBlock(pos, state, 10);
        this.playSound(player, level, pos, state.getValue(OPEN));
        level.gameEvent(
                player, state.getValue(OPEN) ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private void playSound(Player player, Level level, BlockPos pos, boolean enabled) {
        SoundEvent event = enabled ? JAIL.doorOpen() : JAIL.doorClose();
        level.playSound(
                player,
                pos,
                event,
                SoundSource.BLOCKS,
                1.0F,
                level.getRandom().nextFloat() * 0.1F + 0.9F);
    }

    public static boolean setOpen(Level level, BlockPos pos, boolean enabled) {
        BlockState blockState = level.getBlockState(pos);
        if (blockState.getBlock() instanceof JailDoorBlock jailDoorBlock) {
            if (blockState.getValue(OPEN) == enabled) {
                return true;
            }

            level.setBlock(pos, blockState.setValue(OPEN, enabled), 10);
            jailDoorBlock.playSound(null, level, pos, enabled);
            return true;
        } else {
            return false;
        }
    }

    public static DoorHingeSide hinge(BlockState state) {
        return state.getValue(HINGE);
    }
}
