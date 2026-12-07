package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.raid.Raid;
import org.jspecify.annotations.Nullable;

/** Interrupts civilian routines to seek shelter from danger. */
public final class ShelterGoal extends TownsfolkGoal {
    private @Nullable Building refuge;
    private @Nullable BlockPos spot;
    private int check;
    private int repath;
    private int tries;

    public ShelterGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean underAttack() {
        if (!(this.level() instanceof ServerLevel level)) {
            return false;
        } else {
            Raid nearbyRaid = level.getRaids().getNearbyRaid(this.folk.blockPosition(), 16384);
            return nearbyRaid != null && !nearbyRaid.isOver();
        }
    }

    @Override
    public boolean canUse() {
        if (--this.check > 0) {
            return false;
        }

        this.check = 20;
        if (this.folk.isSleeping() || this.folk.isJailed() || this.folk.isUnderArrest()) {
            return false;
        }

        if (!this.underAttack()) {
            return false;
        }

        this.refuge = this.findRefuge();
        if (this.refuge == null) {
            return false;
        }

        this.spot = this.refuge.center();
        if (Math.abs(this.spot.getY() - this.refuge.doorPos.getY()) > 2) {
            this.spot = this.refuge.insidePos();
        }

        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.refuge != null
                && !this.folk.isSleeping()
                && !this.folk.isJailed()
                && !this.folk.isUnderArrest()) {
            if (--this.check > 0) {
                return true;
            }

            this.check = 40;
            return this.underAttack();
        } else {
            return false;
        }
    }

    private @Nullable Building findRefuge() {
        Village village = this.folk.getVillage();
        if (village == null && this.level() instanceof ServerLevel level) {
            village = VillageManager.get(level).byId(this.folk.getVisitVillageId());
            if (village == null) {
                village = VillageManager.get(level).nearestVillage(this.folk.blockPosition(), 96.0);
            }
        }

        if (village == null) {
            return null;
        }

        Building building = village.homeOf(this.folk.getUUID());
        if (building != null && building.enclosed) {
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
                double distanceSquared = building2.center().distSqr(this.folk.blockPosition());
                if (distanceSquared < bestDistance) {
                    bestDistance = distanceSquared;
                    site = building2;
                }
            }
        }

        return site;
    }

    @Override
    public void start() {
        this.repath = 0;
        this.tries = 0;
        this.resetStuck();
        this.folk.setWorkStatus(
                Text.t("text.townsfolk.sheltergoal.sheltering_from_the_raid.901789"));
        SitGoal.standUp(this.folk);
        this.walkTo(this.spot, 0.8);
    }

    @Override
    public void tick() {
        if (this.refuge != null && this.spot != null) {
            boolean enabled = this.refuge.contains(this.folk.blockPosition());
            if (!enabled || !this.isNear(this.spot, 4.0) && this.tries <= 3) {
                if (--this.repath <= 0 || this.checkStuck(60)) {
                    this.repath = 40;
                    if (this.folk.getNavigation().isDone()) {
                        this.tries++;
                    }

                    this.walkTo(this.tries > 3 ? this.refuge.insidePos() : this.spot, 0.8);
                    this.resetStuck();
                }
            } else {
                this.folk.getNavigation().stop();
            }
        }
    }

    @Override
    public void stop() {
        this.folk.getNavigation().stop();
        this.folk.setWorkStatus(Component.empty());
        this.refuge = null;
        this.spot = null;
    }
}
