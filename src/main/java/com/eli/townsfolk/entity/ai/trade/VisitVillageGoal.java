package com.eli.townsfolk.entity.ai.trade;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageArrivals;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Shops;
import java.util.ArrayList;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal.Flag;

/** Manages a visitor's stay in the settlement. */
public final class VisitVillageGoal extends TownsfolkGoal {
    private BlockPos target;
    private int repath;
    private boolean departing;

    public VisitVillageGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE));
    }

    private Village visiting() {
        return VillageManager.get(this.level()).byId(this.folk.getVisitVillageId());
    }

    @Override
    public boolean canUse() {
        return this.folk.getTradingPlayer() != null
                ? false
                : this.visiting() != null || this.folk.isLeaving();
    }

    @Override
    public boolean canContinueToUse() {
        return this.canUse();
    }

    @Override
    public void start() {
        this.repath = 0;
        this.departing = false;
        if (!this.folk.isLeaving()) this.pickTarget();
    }

    private void pickTarget() {
        Village village = this.visiting();
        if (!this.folk.isLeaving() && village != null) {
            if (this.folk.getCaravanId() != null && this.level() instanceof ServerLevel level) {
                BlockPos pos = village.gatheringPoint(level, Calendar.Gathering.BELL);
                if (pos != null) {
                    this.target =
                            pos.offset(
                                    this.folk.getRandom().nextInt(9) - 4,
                                    0,
                                    this.folk.getRandom().nextInt(9) - 4);
                    return;
                }
            }

            float roll = this.folk.getRandom().nextFloat();
            if (roll < 0.25F) {
                ServerLevel worldLevel = this.level();
                if (worldLevel instanceof ServerLevel) {
                    ArrayList<Building> list = new ArrayList<>();

                    for (Building building : village.buildings.values()) {
                        if (!com.eli.townsfolk.village.hospitality.LeisurePlaces.venue(
                                        building.type)
                                && Shops.isShopType(building.type)
                                && !building.containers.isEmpty()) {
                            list.add(building);
                        }
                    }

                    if (!list.isEmpty()) {
                        Building site = list.get(this.folk.getRandom().nextInt(list.size()));
                        this.target = site.insidePos();
                        return;
                    }
                }
            }

            boolean enabled = this.level().getDayTime() % 24000L >= 11000L;
            if (!enabled && roll < 0.75F && this.level() instanceof ServerLevel level2) {
                BlockPos position = village.gatheringPoint(level2, Calendar.Gathering.BELL);
                if (position != null) {
                    this.target =
                            position.offset(
                                    this.folk.getRandom().nextInt(9) - 4,
                                    0,
                                    this.folk.getRandom().nextInt(9) - 4);
                    return;
                }
            }

            Building hall = village.townHall();
            BlockPos square = hall == null ? village.center() : hall.outsidePos();
            this.target =
                    square.offset(
                            this.folk.getRandom().nextInt(9) - 4,
                            0,
                            this.folk.getRandom().nextInt(9) - 4);
        } else {
            BlockPos pos2 = village != null ? village.center() : this.folk.blockPosition();
            double offset = this.folk.getX() - pos2.getX();
            double offset2 = this.folk.getZ() - pos2.getZ();
            double distance = Math.max(1.0, Math.sqrt(offset * offset + offset2 * offset2));
            this.target =
                    new BlockPos(
                            (int) (this.folk.getX() + offset / distance * 24.0),
                            this.folk.blockPosition().getY(),
                            (int) (this.folk.getZ() + offset2 / distance * 24.0));
            this.target = VillageArrivals.outdoors(this.level(), village, this.target);
        }
    }

    @Override
    public void tick() {
        if (this.folk.isLeaving()) {
            if (!this.departing || --this.repath <= 0) {
                this.departing = true;
                this.pickTarget();
                this.repath = this.target != null && this.walkTo(this.target, 0.56) ? 60 : 20;
            }
        } else if (--this.repath <= 0) {
            this.repath = 200 + this.folk.getRandom().nextInt(200);
            if (this.target == null || this.isNear(this.target, 4.0)) {
                this.pickTarget();
                this.walkTo(this.target, 0.5);
            } else {
                this.walkTo(this.target, 0.56);
            }
        }
    }

    @Override
    public void stop() {
        this.target = null;
    }
}
