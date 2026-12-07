package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageArrivals;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** Manages a resident's exploration trip and return. */
public final class ExplorerGoal extends TownsfolkGoal {
    private static final int RATIONS = 6;
    private ExplorerGoal.Stage stage = ExplorerGoal.Stage.PROVISION;
    private @Nullable BlockPos road;
    private int ticks;
    private int retry;

    public ExplorerGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        } else {
            this.retry = 100;
            if (this.folk.isChild() || this.folk.isSleeping() || this.folk.getHunger() < 20) {
                return false;
            } else if (this.phase() != Schedule.Activity.WORK) {
                return false;
            } else if (Events.excusedFromWork(this.folk)) {
                return false;
            } else {
                Village village = this.village();
                if (village == null) {
                    return false;
                } else {
                    long day = Calendar.day(this.level());
                    if (day - this.folk.getLastExpeditionDay() < 2L) {
                        this.folk.setWorkStatus(
                                Text.t(
                                        "text.townsfolk.explorergoal.resting_after_the_last_expedition.e1470f"));
                        return false;
                    } else {
                        int count = (int) Math.floorMod(this.level().getDayTime(), 24000L);
                        if (count > (village.workStart + village.workEnd) / 2) {
                            this.folk.setWorkStatus(
                                    Text.t(
                                            "text.townsfolk.explorergoal.will_set_out_tomorrow_morning.9ef529"));
                            return false;
                        } else {
                            return true;
                        }
                    }
                }
            }
        }
    }

    @Override
    public boolean canContinueToUse() {
        return !this.folk.isSleeping() && this.ticks < 3000 && this.village() != null;
    }

    @Override
    public void start() {
        this.ticks = 0;
        this.stage = ExplorerGoal.Stage.PROVISION;
        this.road = null;
        this.resetStuck();
    }

    @Override
    public void tick() {
        this.ticks++;
        Village village = this.village();
        if (village != null) {
            switch (this.stage) {
                case PROVISION:
                    int count = this.folk.rationCount();
                    if (count < 6) {
                        ItemStack stack =
                                this.folk.buyFromStorage(
                                        village, TradeTables::isEdible, 6 - count, true);
                        if (!stack.isEmpty()) {
                            this.folk.addToInventory(stack);
                        }
                    }

                    if (this.folk.rationCount() < 3) {
                        this.folk.setWorkStatus(
                                Text.t(
                                        "text.townsfolk.explorergoal.waiting_for_supplies_no_food_in_store.a34135"));
                        this.folk.think(Thought.NEEDS_RATIONS, 300);
                        this.retry = 1200;
                        this.ticks = 99999;
                        return;
                    }

                    if (!this.folk.inventoryHas(currentStack -> currentStack.is(Items.TORCH))) {
                        ItemStack stack2 =
                                this.folk.buyFromStorage(
                                        village, stack3 -> stack3.is(Items.TORCH), 8, false);
                        if (!stack2.isEmpty()) {
                            this.folk.addToInventory(stack2);
                        }
                    }

                    this.road = this.roadOut(village);
                    this.stage = ExplorerGoal.Stage.SET_OUT;
                    this.folk.setWorkStatus(
                            Text.t("text.townsfolk.explorergoal.setting_out_to_explore.548da0"));
                    if (this.road != null) {
                        this.walkTo(this.road, 0.7);
                    }
                    break;
                case SET_OUT:
                    if (this.road == null) {
                        VillageManager.get(this.level()).depart(village, this.folk);
                        return;
                    }

                    boolean enabled =
                            !this.folk.withinBeat(this.folk)
                                    || this.isNear(this.road, 4.0)
                                    || this.ticks > 1600;
                    if (enabled) {
                        VillageManager.get(this.level()).depart(village, this.folk);
                        return;
                    }

                    if (this.folk.getNavigation().isDone() || this.checkStuck(80)) {
                        this.walkTo(this.road, 0.7);
                        this.resetStuck();
                    }
            }
        }
    }

    private @Nullable BlockPos roadOut(Village village) {
        BlockPos center = village.center();
        double offset = this.folk.getX() - center.getX();
        double offset2 = this.folk.getZ() - center.getZ();
        double distance = Math.sqrt(offset * offset + offset2 * offset2);
        if (distance < 1.0) {
            double offset3 = this.folk.getRandom().nextDouble() * Math.PI * 2.0;
            offset = Math.cos(offset3);
            offset2 = Math.sin(offset3);
            distance = 1.0;
        }

        byte value = 72;
        BlockPos position =
                new BlockPos(
                        (int) (center.getX() + offset / distance * value),
                        center.getY(),
                        (int) (center.getZ() + offset2 / distance * value));
        return VillageArrivals.outdoors(this.level(), village, position);
    }

    @Override
    public void stop() {
        this.folk.getNavigation().stop();
        this.road = null;
    }

    private enum Stage {
        PROVISION,
        SET_OUT;
    }
}
