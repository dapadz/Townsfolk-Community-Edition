package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal.Flag;

/** Guides a resident back to the settlement after travel. */
public final class ReturnToVillageGoal extends TownsfolkGoal {
    private static final double MAX_DIST = 56.0;
    private BlockPos target;

    public ReturnToVillageGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        Village village = this.village();
        if (village != null && !this.folk.isSleeping()) {
            if (village.isInside(this.folk.blockPosition())) {
                return false;
            }

            this.target =
                    village.buildings.values().stream()
                            .min(
                                    java.util.Comparator.comparingDouble(
                                            b -> b.center().distSqr(this.folk.blockPosition())))
                            .map(b -> b.outsidePos())
                            .orElse(village.center());
            return true;
        } else {
            return false;
        }
    }

    @Override
    public boolean canContinueToUse() {
        return this.target != null
                && !this.isNear(this.target, 12.0)
                && !this.folk.getNavigation().isDone();
    }

    @Override
    public void start() {
        this.walkTo(this.target, 0.68);
    }

    @Override
    public void stop() {
        this.target = null;
    }
}
