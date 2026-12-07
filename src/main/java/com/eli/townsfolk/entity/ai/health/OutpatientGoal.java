package com.eli.townsfolk.entity.ai.health;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.health.Hospital;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;

/** A queue belongs to the hospital itself. Chairs and a reception lectern are optional. */
public final class OutpatientGoal extends TownsfolkGoal {
    private Building clinic;
    private BlockPos seat, desk;
    private long deadline, started;
    private boolean checkup;

    public OutpatientGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private static boolean open(TownsfolkEntity patient) {
        long time = Math.floorMod(patient.level().getDayTime(), 24000L);
        return time >= 750
                && time < 11500
                && !patient.isHungry()
                && !patient.isJailed()
                && !patient.isUnderArrest()
                && patient.getTradingPlayer() == null
                && !patient.isLeaving();
    }

    static boolean due(TownsfolkEntity patient) {
        var record = patient.patientRecord;
        long now = patient.level().getGameTime();
        return Hospital.needsCare(patient)
                && Hospital.ward(patient) == null
                && !Hospital.urgent(patient)
                && open(patient)
                && now >= record.retryAfter
                && Hospital.medicalCost(patient) <= patient.spendable()
                && !record.requesting(now)
                && (record.repeat(now)
                        || Hospital.stage(patient) == 2
                                && (patient.services.lastTreatment == Long.MIN_VALUE
                                        || now - patient.services.lastTreatment >= 1200));
    }

    private boolean preventive() {
        if (Hospital.onLeave(folk)) return false;
        if (folk.patientRecord.postReview(level().getGameTime())) return true;
        if (folk.getProfession() != Profession.PENSIONER) return false;
        long day = Calendar.day(level());
        return folk.patientRecord.checkup != day
                && Calendar.dayOfWeek(day) == Math.floorMod(folk.getUUID().hashCode(), 7);
    }

    private boolean staffed(Building site) {
        return village().residents().stream()
                .anyMatch(
                        other ->
                                other != folk
                                        && Hospital.availableNurse(other)
                                        && (!checkup
                                                || other.getProfession() == Profession.PHYSICIAN)
                                        && Hospital.attached(village(), site, other));
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < folk.patientRecord.retryAfter || village() == null || !open(folk)) return false;
        checkup = preventive();
        if (!checkup && !due(folk)) return false;
        clinic =
                village().buildingsOf(BuildingType.HOSPITAL).stream()
                        .filter(
                                site ->
                                        BuildingScanner.contentsLoaded(level(), site)
                                                && ProfessionBuildings.equipped(level(), site)
                                                && staffed(site))
                        .min(
                                Comparator.comparingDouble(
                                        site -> site.center().distSqr(folk.blockPosition())))
                        .orElse(null);
        if (clinic == null) {
            folk.patientRecord.retryAfter = now + 600;
            return false;
        }
        desk = ProfessionBuildings.station(level(), clinic, state -> state.is(Blocks.LECTERN));
        seat = SitGoal.freeChair(folk, clinic);
        if (desk == null && seat == null) desk = clinic.insidePos();
        return true;
    }

    @Override
    public void start() {
        if (folk.isSleeping()) folk.stopSleeping();
        SitGoal.standUp(folk);
        if (seat != null) folk.setClaimedSeat(seat);
        started = level().getGameTime();
        deadline = started + 1800;
        startTrip();
        folk.setWorkStatus(
                Text.t(
                        folk.patientRecord.postReview(started)
                                ? "village.health.followup"
                                : checkup
                                        ? "village.health.checkup"
                                        : "village.health.outpatient"));
    }

    @Override
    public boolean canContinueToUse() {
        if (clinic == null
                || village() == null
                || !open(folk)
                || level().getGameTime() >= deadline
                || village().buildings.get(clinic.framePos.asLong()) != clinic
                || Hospital.urgent(folk)
                || Hospital.medicalCost(folk) > folk.spendable()) return false;
        return checkup
                ? preventive()
                : Hospital.needsCare(folk)
                        && (folk.services.lastTreatment == Long.MIN_VALUE
                                || folk.services.lastTreatment < started);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        var record = folk.patientRecord;
        long now = level().getGameTime();
        if (seat != null && desk != null && record.queue != null && record.requesting(now)) {
            SitGoal.standUp(folk);
            seat = null;
            startTrip();
        }
        BlockPos target = seat == null ? desk : seat;
        if (target == null) {
            deadline = now;
            return;
        }
        double reach = seat == null ? 2.4 : 1.4;
        if (NavigationTargets.atInteraction(folk, target, clinic, reach)) {
            roadNavigation().stop();
            if (seat != null) SitGoal.tryTakeSeat(folk, seat, TownsfolkEntity.Action.SIT);
            if (record.queue == null) {
                record.queue = clinic.framePos;
                record.waitingSince = now;
                folk.setWorkStatus(Text.t("village.health.wait"));
            }
        } else if (!continueTrip(() -> approachForTrip(target, clinic, reach, .6))) {
            if (seat == null) deadline = now;
            else {
                SitGoal.standUp(folk);
                seat = null;
                if (desk == null) desk = clinic.insidePos();
                startTrip();
            }
        }
    }

    @Override
    public void stop() {
        var record = folk.patientRecord;
        record.queue = null;
        record.waitingSince = 0;
        record.retryAfter = level().getGameTime() + (record.quotePending() ? 80 : 600);
        SitGoal.standUp(folk);
        folk.setWorkStatus(Component.empty());
        roadNavigation().stop();
        clinic = null;
    }
}
