package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.AABB;

/** Keep both leaves of a short vestibule available until the last pedestrian is clear. */
public class SwingingOpenDoorGoal extends Goal {
    private final TownsfolkEntity folk;
    private final Set<BlockPos> opened = new LinkedHashSet<>();

    public SwingingOpenDoorGoal(TownsfolkEntity folk) {
        this.folk = folk;
    }

    private BlockPos nextDoor() {
        return folk.isJailed() || folk.isUnderArrest()
                ? null
                : ((RoadPathNavigation) folk.getNavigation()).nearbyDoorOnPath();
    }

    @Override
    public boolean canUse() {
        return !opened.isEmpty() || nextDoor() != null;
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        BlockPos next = nextDoor();
        if (next != null) {
            var state = folk.level().getBlockState(next);
            if (DoorBlock.isWoodenDoor(state)
                    && !state.getValue(DoorBlock.OPEN)
                    && !state.getValue(DoorBlock.POWERED)) {
                ((DoorBlock) state.getBlock()).setOpen(folk, folk.level(), state, next, true);
                folk.swing(InteractionHand.MAIN_HAND);
                opened.add(next);
            }
        }
        opened.removeIf(this::closeIfClear);
    }

    @Override
    public void stop() {
        opened.removeIf(this::closeIfClear);
    }

    private boolean closeIfClear(BlockPos pos) {
        if (!LoadedChunks.contains(folk.level(), pos)) return true;
        var state = folk.level().getBlockState(pos);
        if (!DoorBlock.isWoodenDoor(state)
                || !state.getValue(DoorBlock.OPEN)
                || state.getValue(DoorBlock.POWERED)) return true;
        if (!folk.level()
                .getEntitiesOfClass(
                        LivingEntity.class,
                        new AABB(pos).inflate(.45, 1, .45),
                        e -> e.isAlive() && !e.isSpectator())
                .isEmpty()) return false;
        if (pos.closerToCenterThan(folk.position(), 2.3)
                && ((RoadPathNavigation) folk.getNavigation()).approachingDoor(pos)) return false;
        ((DoorBlock) state.getBlock()).setOpen(folk, folk.level(), state, pos, false);
        return true;
    }
}
