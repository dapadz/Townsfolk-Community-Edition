package com.eli.townsfolk.entity.ai.venue;

import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.hospitality.VenueInterior;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.WorkState;
import java.lang.ref.WeakReference;
import java.util.EnumSet;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/** Only the bouncer actually on the premises can intervene. No teleportation or remote arrests. */
public final class BouncerWorkGoal extends TownsfolkGoal {
    public enum Response {
        WARN,
        EXIT,
        EJECT,
        HOME
    }

    private static final Map<Building, WeakReference<BouncerWorkGoal>> WATCH = new WeakHashMap<>();
    private Building hall;
    private TownsfolkEntity guest;
    private Response response;
    private long retryAt, deadline, nextScan;
    private boolean close, finished;
    private BlockPos post;

    public BouncerWorkGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private static BouncerWorkGoal duty(Building hall) {
        var entry = WATCH.get(hall);
        return entry == null ? null : entry.get();
    }

    public static boolean call(
            ServerLevel level, Building hall, TownsfolkEntity guest, Response reason) {
        var watch = duty(hall);
        if (watch == null
                || watch.hall != hall
                || watch.level() != level
                || !watch.fit()
                || watch.folk.isNoAi()
                || !VenueInterior.floor(level, hall).contains(watch.folk.blockPosition())
                || watch.guest != null && watch.response != Response.WARN) return false;
        watch.guest = guest;
        watch.response = reason;
        watch.close = false;
        watch.deadline = level.getGameTime() + 120;
        watch.nav().stop();
        watch.startTrip();
        return true;
    }

    public static boolean approaching(Building hall, TownsfolkEntity guest) {
        var watch = duty(hall);
        return watch != null
                && watch.guest == guest
                && !watch.close
                && watch.fit()
                && watch.deadline > guest.level().getGameTime();
    }

    private boolean fit() {
        return folk.isAlive()
                && folk.getProfession() == Profession.BOUNCER
                && village() != null
                && !ResidentRoutine.dayOff(folk)
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isSleeping()
                && !ResidentRoutine.criticalHunger(folk)
                && folk.getTradingPlayer() == null;
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < retryAt || !fit()) return false;
        retryAt = now + 60;
        hall = ProfessionBuildings.workplace(folk);
        return hall != null
                && hall.type.isVenue()
                && ResidentRoutine.venueOpen(level().getDayTime(), village(), hall.type);
    }

    @Override
    public boolean canContinueToUse() {
        if (finished
                || !fit()
                || village().buildings.get(hall.framePos.asLong()) != hall
                || !hall.type.isVenue()) return false;
        var assignment = village().farms.get(folk.getUUID());
        if (assignment != null && assignment.building() != hall.framePos.asLong()) return false;
        return response == Response.HOME
                || ResidentRoutine.venueOpen(level().getDayTime(), village(), hall.type);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        finished = false;
        post = null;
        SitGoal.standUp(folk);
        startTrip();
    }

    @Override
    public void tick() {
        if (guest != null) {
            respond();
            return;
        }
        var inside = VenueInterior.floor(level(), hall);
        if (!inside.contains(folk.blockPosition())) {
            folk.setWorking(false);
            if (!continueTrip(() -> walkInto(hall, .65))) finished = true;
            return;
        }
        if (duty(hall) != this) WATCH.put(hall, new WeakReference<>(this));
        // Keep the passage clear. Pick a post near the marked entrance, not directly on the
        // threshold.
        if (post == null) {
            post =
                    inside.stream()
                            .filter(
                                    p ->
                                            level().getBlockState(p).isAir()
                                                    && p.distSqr(hall.doorPos) >= 5
                                                    && p.distSqr(hall.doorPos) <= 25
                                                    && hall.entrances().stream()
                                                            .noneMatch(e -> e.pos().distSqr(p) < 4))
                            .min(java.util.Comparator.comparingDouble(p -> p.distSqr(hall.doorPos)))
                            .orElse(folk.blockPosition());
            startTrip();
        }
        if (!isNearFlat(post, 1.1) && continueTrip(() -> walkTo(post, .57))) return;
        nav().stop();
        if (level().getGameTime() < nextScan) return;
        nextScan = level().getGameTime() + 30;
        folk.setWorking(true);
        folk.setWorkStatus(Text.t("village.leisure.watch"));
        folk.workState = WorkState.DUTY;
        lookAt(hall.insidePos());
    }

    private void respond() {
        if (!guest.isAlive()
                || guest.isUnderArrest()
                || guest.isJailed()
                || guest.isWanted()
                || guest.isSleeping()
                || guest.level() != level()
                || guest.isRemoved()) {
            finish(false);
            return;
        }
        if (response != Response.HOME
                && !VenueInterior.floor(level(), hall)
                        .contains(
                                guest.getClaimedSeat() == null
                                        ? guest.blockPosition()
                                        : guest.getClaimedSeat())) {
            finish(false);
            return;
        }
        if (response == Response.HOME
                && guest.getHomeBed() != null
                && guest.blockPosition().closerThan(guest.getHomeBed(), 3)) {
            finish(false);
            return;
        }
        if (level().getGameTime() >= deadline) {
            finish(true);
            return;
        }
        folk.setWorking(true);
        folk.getLookControl().setLookAt(guest, 30F, 30F);
        if (!close) {
            folk.setWorkStatus(Text.t("village.leisure.intervene", guest.getFullName()));
            if (folk.distanceToSqr(guest) <= 9 && folk.hasLineOfSight(guest)) {
                close = true;
                nav().stop();
                folk.addXp(3);
                if (response == Response.WARN) {
                    guest.addHappiness(-1);
                    finish(false);
                    return;
                }
                deadline = level().getGameTime() + (response == Response.HOME ? 1000 : 240);
            }
        }
        if (close)
            folk.setWorkStatus(
                    Text.t(
                            response == Response.HOME
                                    ? "village.leisure.walk_home"
                                    : "village.leisure.show_exit",
                            guest.getFullName()));
        if (folk.distanceToSqr(guest) < 6.25 && folk.hasLineOfSight(guest)) {
            nav().stop();
            return;
        }
        if (nav().isDone() || checkStuck(60) || level().getGameTime() % 30 == 0) {
            walkToInteraction(guest.blockPosition(), null, 2.2, .75);
            resetStuck();
        }
    }

    private void finish(boolean interrupted) {
        if (interrupted
                && response == Response.EJECT
                && TownsfolkConfig.crimeEnabled()
                && village() != null
                && guest.isAlive()
                && !guest.isRemoved()
                && !guest.isWanted()
                && hall.contains(guest.blockPosition()))
            village()
                    .justice
                    .reportCrime(level(), guest, Crime.DISORDER, null, 0, guest.blockPosition());
        guest = null;
        response = null;
        post = null;
        nav().stop();
        startTrip();
        nextScan = 0;
    }

    @Override
    public void stop() {
        if (duty(hall) == this) WATCH.remove(hall);
        if (guest != null) finish(true);
        nav().stop();
        folk.setWorking(false);
        folk.setWorkStatus(Component.empty());
        retryAt = level().getGameTime() + 40;
        hall = null;
    }
}
