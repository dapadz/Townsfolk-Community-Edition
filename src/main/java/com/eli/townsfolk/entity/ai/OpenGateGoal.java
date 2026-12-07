package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * A gate is part of the current walk. Taking MOVE or LOOK here would cancel the job and its path.
 */
public final class OpenGateGoal extends Goal {
    private final TownsfolkEntity folk;
    private final Map<BlockPos, Long> opened = new LinkedHashMap<>();
    private BlockPos nextGate;

    public OpenGateGoal(TownsfolkEntity folk) {
        this.folk = folk;
    }

    @Override
    public boolean canUse() {
        nextGate = upcomingGate();
        return nextGate != null;
    }

    @Override
    public boolean canContinueToUse() {
        return !opened.isEmpty();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private @Nullable BlockPos upcomingGate() {
        if (folk.isPassenger() || folk.isSleeping() || folk.isJailed() || folk.isUnderArrest())
            return null;
        var path = folk.getNavigation().getPath();
        if (path == null || path.isDone()) return null;
        int next = path.getNextNodeIndex();
        for (int i = next; i < Math.min(next + 3, path.getNodeCount()); i++) {
            BlockPos pos = path.getNodePos(i);
            if (!pos.closerToCenterThan(folk.position(), 2.3)
                    || !LoadedChunks.contains(folk.level(), pos)) continue;
            BlockState state = folk.level().getBlockState(pos);
            if (Passages.canOpenGate(state) && !state.getValue(FenceGateBlock.OPEN)) return pos;
        }
        return null;
    }

    @Override
    public void start() {
        open(nextGate);
        nextGate = null;
    }

    private void open(BlockPos pos) {
        if (pos != null && openIfClosed(folk, pos)) {
            long hold = folk.getClaimedAnimal() == null ? 12 : 60;
            opened.put(pos, folk.level().getGameTime() + hold);
            folk.swing(InteractionHand.MAIN_HAND);
        }
    }

    public static boolean openIfClosed(TownsfolkEntity folk, BlockPos gate) {
        if (!LoadedChunks.contains(folk.level(), gate)) return false;
        BlockState state = folk.level().getBlockState(gate);
        if (!Passages.canOpenGate(state) || state.getValue(FenceGateBlock.OPEN)) return false;
        if (!toggle(folk, gate, state, true)) return false;
        folk.setHeldGate(gate);
        return true;
    }

    @Override
    public void tick() {
        long now = folk.level().getGameTime();
        if ((now & 1) != 0) return;
        // Two close gates may both be in use, e.g. in a double entrance.
        open(upcomingGate());
        if (opened.entrySet()
                .removeIf(entry -> now >= entry.getValue() && closeIfClear(folk, entry.getKey()))) {
            folk.setHeldGate(opened.isEmpty() ? null : opened.keySet().iterator().next());
        }
    }

    @Override
    public void stop() {
        // If interrupted in a crowd, retain the last gate for the entity's cleanup tick.
        if (!opened.isEmpty()) {
            opened.keySet().removeIf(pos -> closeIfClear(folk, pos));
            folk.setHeldGate(opened.isEmpty() ? null : opened.keySet().iterator().next());
            opened.clear();
        }
    }

    /** Return false while closure must wait. Also used for the persisted gate after reload. */
    public static boolean closeIfClear(TownsfolkEntity opener, BlockPos gate) {
        var level = opener.level();
        if (level.isClientSide) return true;
        if (!LoadedChunks.contains(level, gate)) return false;
        BlockState state = level.getBlockState(gate);
        if (!Passages.canOpenGate(state) || !state.getValue(FenceGateBlock.OPEN)) return true;
        AABB passage = new AABB(gate).inflate(.12, .5, .12);
        for (LivingEntity walker :
                level.getEntitiesOfClass(
                        LivingEntity.class, passage.inflate(2.5), LivingEntity::isAlive)) {
            if (walker.getBoundingBox().intersects(passage)) return false;
            if (!(walker instanceof TownsfolkEntity resident)
                    || !gate.closerToCenterThan(walker.position(), 2.5)) continue;
            var path = resident.getNavigation().getPath();
            if (path == null) continue;
            int next = path.getNextNodeIndex();
            for (int i = next; i < Math.min(next + 3, path.getNodeCount()); i++) {
                if (gate.equals(path.getNodePos(i))) return false;
            }
        }
        return toggle(opener, gate, state, false);
    }

    private static boolean toggle(
            TownsfolkEntity folk, BlockPos pos, BlockState state, boolean open) {
        var gate = (FenceGateBlock) state.getBlock();
        var level = folk.level();
        if (!level.setBlock(pos, state.setValue(FenceGateBlock.OPEN, open), 10)) return false;
        level.playSound(
                null, pos, open ? gate.openSound : gate.closeSound, SoundSource.BLOCKS, 1, 1);
        level.gameEvent(folk, open ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, pos);
        return true;
    }
}
