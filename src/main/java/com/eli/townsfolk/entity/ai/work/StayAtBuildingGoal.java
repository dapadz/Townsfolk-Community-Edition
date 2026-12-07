package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal.Flag;

/** Keeps a worker close to the assigned building when no more specific task is active. */
public final class StayAtBuildingGoal extends TownsfolkGoal {
    private final BuildingType type;
    private final double speed;
    private BlockPos target;
    private int cooldown;

    public StayAtBuildingGoal(TownsfolkEntity resident, BuildingType buildingType, double speed) {
        super(resident);
        this.type = buildingType;
        this.speed = speed;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (this.cooldown-- > 0) {
            return false;
        }

        if (this.isDaytime() && !this.folk.isSleeping() && this.folk.getTradingPlayer() == null) {
            Village village = this.village();
            if (village == null) {
                return false;
            } else {
                Building building =
                        com.eli.townsfolk.village.building.ProfessionBuildings.workplace(this.folk);
                if (building == null) {
                    return false;
                } else {
                    BlockPos target =
                            building.type == BuildingType.TOWN_HALL
                                    ? building.outsidePos()
                                    : building.insidePos();
                    if (this.folk.blockPosition().distSqr(target) < 36.0) {
                        this.cooldown = 100;
                        return false;
                    } else {
                        this.target = target;
                        this.cooldown = 40;
                        return true;
                    }
                }
            }
        } else {
            return false;
        }
    }

    @Override
    public boolean canContinueToUse() {
        return this.target != null
                && !this.folk.getNavigation().isDone()
                && this.folk.getTradingPlayer() == null;
    }

    @Override
    public void start() {
        this.walkTo(this.target, this.speed);
    }

    @Override
    public void stop() {
        this.target = null;
        this.cooldown = 60;
    }
}
