package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.VillagePayroll;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import java.util.EnumSet;

/** Staff report to their assigned workplace between service calls. */
public final class DutyGoal extends TownsfolkGoal {
    private Building workplace;
    private net.minecraft.core.BlockPos desk;
    private int retry, dutyTicks, travelTicks;

    public DutyGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE));
    }

    private boolean available() {
        return phase() == Schedule.Activity.WORK
                && !folk.isIll()
                && !folk.isHungry()
                && !folk.isSleeping()
                && !folk.isChatting()
                && !folk.isJailed()
                && !folk.isUnderArrest();
    }

    @Override
    public boolean canUse() {
        if (--retry > 0) return false;
        retry = 60;
        if (!VillagePayroll.service(folk.getProfession()) || !available()) return false;
        workplace = ProfessionBuildings.workplace(folk);
        return workplace != null;
    }

    @Override
    public void start() {
        dutyTicks = 0;
        travelTicks = 0;
        desk =
                workplace.type == com.eli.townsfolk.village.building.BuildingType.HOSPITAL
                        ? ProfessionBuildings.station(
                                level(),
                                workplace,
                                s ->
                                        s.is(net.minecraft.world.level.block.Blocks.CRAFTING_TABLE)
                                                || s.is(
                                                        net.minecraft.world.level.block.Blocks
                                                                .CARTOGRAPHY_TABLE))
                        : null;
        startTrip();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        Village village = village();
        return dutyTicks < 400
                && travelTicks < 3600
                && available()
                && village != null
                && village.buildings.get(workplace.framePos.asLong()) == workplace;
    }

    @Override
    public void tick() {
        if (desk != null
                && !com.eli.townsfolk.entity.ai.nav.NavigationTargets.atInteraction(
                        folk, desk, workplace, 2.5)) {
            if (++travelTicks < 600
                    && continueTrip(() -> approachForTrip(desk, workplace, 2.5, .6))) return;
            desk = null;
            startTrip();
        }
        if (workplace.contains(folk.blockPosition())) {
            if (desk != null) lookAt(desk);
            roadNavigation().stop();
            dutyTicks++;
            folk.workState =
                    VillagePayroll.equipped(folk, workplace) ? WorkState.DUTY : WorkState.SUPPLIES;
        } else {
            travelTicks++;
            if (!continueTrip(() -> walkInto(workplace, .6))) {
                ProfessionBuildings.workplaceStatus(folk, WorkState.BLOCKED);
                travelTicks = 3600;
            }
        }
    }

    @Override
    public void stop() {
        roadNavigation().stop();
        if (!folk.workState.problem) folk.workState = WorkState.IDLE;
        retry = 40;
    }
}
