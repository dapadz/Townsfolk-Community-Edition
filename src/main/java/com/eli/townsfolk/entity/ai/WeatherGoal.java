package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.block.WashingLineBlock;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.Decorations;
import com.eli.townsfolk.village.work.Schedule;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Adjusts outdoor activity in response to adverse weather. */
public final class WeatherGoal extends TownsfolkGoal {
    private @Nullable Building refuge;
    private @Nullable BlockPos spot;
    private @Nullable BlockPos washing;
    private int check;
    private int repath;
    private int tries;
    private int gathering;

    public WeatherGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean gettingWet() {
        if (this.level() instanceof ServerLevel level) {
            if (!level.isRaining()) {
                return false;
            }

            BlockPos position = this.folk.blockPosition();
            return level.canSeeSky(position) && level.getBiome(position).value().hasPrecipitation();
        } else {
            return false;
        }
    }

    private boolean weathersIt() {
        return this.level() instanceof ServerLevel level
                ? this.folk.isChild() && !level.isThundering()
                : true;
    }

    @Override
    public boolean canUse() {
        if (--this.check > 0) {
            return false;
        }

        this.check = 40;
        if (this.folk.isSleeping()
                || this.folk.isJailed()
                || this.folk.isUnderArrest()
                || this.folk.isIll()) {
            return false;
        }

        if (this.folk.isPassenger()) {
            return false;
        }

        if (this.gettingWet() && !this.weathersIt()) {
            this.washing = this.findWashing();
            this.refuge = this.findRefuge();
            if (this.refuge == null && this.washing == null) {
                return false;
            }

            this.spot = this.refuge == null ? null : this.shelterSpot(this.refuge);
            return true;
        } else {
            return false;
        }
    }

    @Override
    public boolean canContinueToUse() {
        if (this.folk.isSleeping() || this.folk.isJailed() || this.folk.isUnderArrest()) {
            return false;
        }

        if (this.washing != null) {
            return true;
        }

        if (this.refuge != null && this.spot != null) {
            if (--this.check > 0) {
                return true;
            }

            this.check = 60;
            return this.gettingWet() || !this.refuge.contains(this.folk.blockPosition());
        } else {
            return false;
        }
    }

    private @Nullable BlockPos findWashing() {
        if (this.level() instanceof ServerLevel level) {
            Village village = this.village();
            if (village != null && !this.folk.isChild()) {
                Building building = village.homeOf(this.folk.getUUID());
                if (building == null) {
                    return null;
                }

                BlockPos pos = Decorations.lineFor(level, village, building);
                if (pos != null && level.isLoaded(pos)) {
                    BlockState blockState = level.getBlockState(pos);
                    if (!(blockState.getBlock() instanceof WashingLineBlock)) {
                        return null;
                    } else if (!blockState.getValue(WashingLineBlock.HUNG)) {
                        return null;
                    } else {
                        return pos.distSqr(this.folk.blockPosition()) > 2304.0 ? null : pos;
                    }
                } else {
                    return null;
                }
            } else {
                return null;
            }
        } else {
            return null;
        }
    }

    private @Nullable Building findRefuge() {
        Village village = this.village();
        if (village == null) {
            return null;
        }

        BlockPos position = this.folk.blockPosition();
        if (this.folk.getProfession() != Profession.CHILD
                && this.folk.getPurse() >= 20
                && this.phase() != Schedule.Activity.SLEEP) {
            Building nearest = village.nearest(BuildingType.TAVERN, position);
            if (nearest != null
                    && nearest.enclosed
                    && nearest.doorPos != null
                    && nearest.center().distSqr(position) < 2304.0) {
                return nearest;
            }
        }

        Building building = village.homeOf(this.folk.getUUID());
        if (building != null && building.doorPos == null) {
            building = null;
        }

        if (building != null && building.enclosed && building.center().distSqr(position) < 4096.0) {
            return building;
        }

        Building site = null;
        double bestDistance = Double.MAX_VALUE;

        for (Building building2 : village.buildings.values()) {
            if (building2.enclosed
                    && building2.doorPos != null
                    && building2.type != BuildingType.STORAGE
                    && building2.type != BuildingType.JAIL
                    && building2.type != BuildingType.ARMOURY) {
                double distanceSquared = building2.center().distSqr(position);
                if (distanceSquared < bestDistance) {
                    bestDistance = distanceSquared;
                    site = building2;
                }
            }
        }

        return site != null && bestDistance < 4096.0 ? site : building;
    }

    private BlockPos shelterSpot(Building building) {
        BlockPos center = building.center();
        if (Math.abs(center.getY() - building.doorPos.getY()) > 2) {
            center = building.insidePos();
        }

        return center;
    }

    @Override
    public void start() {
        this.repath = 0;
        this.tries = 0;
        this.gathering = 0;
        this.resetStuck();
        SitGoal.standUp(this.folk);
        if (this.washing != null) {
            this.folk.setWorkStatus(
                    Text.t("text.townsfolk.weathergoal.getting_the_washing_in.5e9abe"));
            this.walkTo(this.washing, 0.75);
        } else {
            this.folk.setWorkStatus(Text.t("text.townsfolk.weathergoal.out_of_the_rain.e6d8ed"));
            this.walkTo(this.spot, 0.75);
        }
    }

    @Override
    public void tick() {
        if (this.washing != null) {
            this.tickWashing();
        } else if (this.refuge != null && this.spot != null) {
            boolean enabled = this.refuge.contains(this.folk.blockPosition());
            if (!enabled || !this.isNear(this.spot, 4.0) && this.tries <= 3) {
                if (--this.repath <= 0 || this.checkStuck(60)) {
                    this.repath = 40;
                    if (this.folk.getNavigation().isDone()) {
                        this.tries++;
                    }

                    if (this.tries > 6) {
                        this.refuge = null;
                        this.spot = null;
                        return;
                    }

                    this.walkTo(this.tries > 3 ? this.refuge.insidePos() : this.spot, 0.75);
                    this.resetStuck();
                }
            } else {
                this.folk.getNavigation().stop();
                if (this.folk.tickCount % 200 == 0) {
                    this.folk.addHappiness(1);
                }
            }
        }
    }

    private void tickWashing() {
        BlockPos washing = this.washing;
        if (washing != null) {
            if (this.isNear(washing, 2.5)) {
                this.folk.getNavigation().stop();
                this.lookAt(washing);
                if (this.gathering == 0) {
                    this.swing();
                }

                if (++this.gathering >= 30) {
                    WashingLineBlock.setHung(this.level(), washing, false);
                    this.level()
                            .playSound(
                                    (Player) null,
                                    washing,
                                    SoundEvents.WOOL_BREAK,
                                    SoundSource.BLOCKS,
                                    0.5F,
                                    1.1F);
                    this.folk.addHappiness(1);
                    this.washing = null;
                    this.gathering = 0;
                    this.resetStuck();
                    if (this.spot != null) {
                        this.folk.setWorkStatus(
                                Text.t("text.townsfolk.weathergoal.out_of_the_rain.e6d8ed"));
                        this.walkTo(this.spot, 0.75);
                    }
                }
            } else {
                if (--this.repath <= 0 || this.checkStuck(60)) {
                    this.repath = 40;
                    if (this.folk.getNavigation().isDone()) {
                        this.tries++;
                    }

                    if (this.tries > 4 || !this.walkTo(washing, 0.75)) {
                        this.washing = null;
                        this.resetStuck();
                        if (this.spot != null) {
                            this.walkTo(this.spot, 0.75);
                        }

                        return;
                    }

                    this.resetStuck();
                }
            }
        }
    }

    @Override
    public void stop() {
        this.folk.getNavigation().stop();
        this.folk.setWorkStatus(Component.empty());
        this.refuge = null;
        this.spot = null;
        this.washing = null;
        this.gathering = 0;
    }

    public static List<TownsfolkEntity> soaked(ServerLevel level, Village village) {
        ArrayList<TownsfolkEntity> list = new ArrayList<>();
        if (!level.isRaining()) {
            return list;
        }

        for (TownsfolkEntity resident : village.residents()) {
            BlockPos position = resident.blockPosition();
            if (level.isLoaded(position) && level.canSeeSky(position)) {
                list.add(resident);
            }
        }

        return list;
    }
}
