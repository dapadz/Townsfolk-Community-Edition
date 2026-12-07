package com.eli.townsfolk.entity.ai.health;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Hobby;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.social.AttendSchoolGoal;
import com.eli.townsfolk.entity.ai.social.StudyGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.work.ResidentRoutine;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;

/** Hospital visits, helping relatives and a quiet first outing after an illness. */
public final class CareVisitGoal extends TownsfolkGoal {
    private static final String LAST = "townsfolk:care_day";
    private static final String VISITED = "townsfolk:received_care";
    private static final String WALK = "townsfolk:recovery_walk";

    private enum Scene {
        VISIT,
        ACCOMPANY,
        GRANDCHILD,
        RECOVERY
    }

    private Scene scene;
    private TownsfolkEntity peer;
    private Building park;
    private BlockPos destination;
    private long next, until;
    private int stay;
    private boolean met;
    private Component status = Component.empty();

    public CareVisitGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean available() {
        return !folk.isHungry()
                && !folk.isSleeping()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isAttending()
                && !folk.isWanted()
                && !folk.services.onDelivery
                && !folk.isWorking()
                && !folk.isSworn()
                && !folk.isChatting()
                && folk.getTradingPlayer() == null
                && !folk.isPassenger()
                && !Hospital.needsCare(folk)
                && village() != null
                && !ResidentRoutine.goHome(folk)
                && !ResidentRoutine.essentialDuty(folk)
                && !isNighttime();
    }

    private boolean visited(TownsfolkEntity person, String key) {
        var tag = person.getPersistentData();
        return tag.contains(key) && tag.getLong(key) >= Calendar.day(level());
    }

    private boolean grandchild(TownsfolkEntity child) {
        return child.isChild()
                && (folk.getChildren().contains(child.getMotherId())
                        || folk.getChildren().contains(child.getFatherId()));
    }

    private boolean resting(TownsfolkEntity other) {
        return Hospital.needsCare(other)
                && (other.isSleeping()
                        || Hospital.ward(other) != null
                        || other.patientRecord.queue != null);
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < next) return false;
        next = now + 140 + Math.floorMod(folk.getId(), 67);
        if (!available() || folk.isChild()) return false;
        peer = null;
        park = null;
        if (Hospital.onLeave(folk)) {
            if (visited(folk, WALK)) return false;
            scene = Scene.RECOVERY;
            if (!level().isRaining())
                park = village().nearest(BuildingType.PARK, folk.blockPosition());
            if (park != null && park.center().distSqr(folk.blockPosition()) > 32 * 32) park = null;
            destination = park == null ? folk.blockPosition() : park.insidePos();
            return true;
        }
        if (visited(folk, LAST)) return false;
        int best = 0;
        for (var other : village().residents()) {
            if (other == folk
                    || !other.isAlive()
                    || other.isRemoved()
                    || other.isJailed()
                    || other.isUnderArrest()
                    || visited(other, VISITED)
                    || folk.distanceToSqr(other) > 160 * 160) continue;
            boolean parent =
                    other.isChild()
                            && (folk.getUUID().equals(other.getMotherId())
                                    || folk.getUUID().equals(other.getFatherId()));
            boolean sick = resting(other);
            boolean babysit =
                    !sick
                            && folk.getProfession() == Profession.PENSIONER
                            && grandchild(other)
                            && !other.isSleeping()
                            && !other.isIll()
                            && !other.activeGoal(AttendSchoolGoal.class)
                            && (other.activeGoal(StudyGoal.class)
                                    || other.getHomeBed() != null
                                            && other.getHomeBed().distSqr(other.blockPosition())
                                                    < 36);
            if (!sick && !babysit || !phase().isSocial() && !parent) continue;
            int rank =
                    parent
                            ? 6
                            : other.getUUID().equals(folk.getSpouse())
                                    ? 5
                                    : babysit
                                            ? 1
                                            : folk.isRelatedTo(other)
                                                    ? 4
                                                    : folk.friendship(other.getUUID()) >= 40
                                                            ? 2
                                                            : 0;
            if (rank <= best) continue;
            best = rank;
            peer = other;
            scene = parent ? Scene.ACCOMPANY : babysit ? Scene.GRANDCHILD : Scene.VISIT;
        }
        if (peer == null) return false;
        destination = peer.blockPosition();
        return true;
    }

    @Override
    public void start() {
        startTrip();
        until = level().getGameTime() + 1200;
        stay = 0;
        met = false;
        status =
                Text.t(
                        "village.leave." + scene.name().toLowerCase(java.util.Locale.ROOT),
                        peer == null ? "" : peer.getFolkName());
        folk.setWorkStatus(status);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (level().getGameTime() >= until || stay >= 240 || !available()) return false;
        if (scene == Scene.RECOVERY)
            return Hospital.onLeave(folk)
                    && (park == null || village().buildings.get(park.framePos.asLong()) == park);
        return peer != null
                && peer.isAlive()
                && !peer.isRemoved()
                && peer.getVillage() == village()
                && !peer.isJailed()
                && (phase().isSocial() || scene == Scene.ACCOMPANY)
                && (met || !visited(peer, VISITED))
                && (scene == Scene.GRANDCHILD
                        ? !peer.isSleeping() && !peer.activeGoal(AttendSchoolGoal.class)
                        : resting(peer));
    }

    @Override
    public void tick() {
        if (peer != null && destination.distSqr(peer.blockPosition()) > 4) {
            destination = peer.blockPosition();
            nav().stop();
            startTrip();
        }
        boolean arrived =
                peer != null
                        ? folk.distanceToSqr(peer) < 7 && folk.hasLineOfSight(peer)
                        : park == null
                                || park.ownsPointsAt(folk.blockPosition())
                                        && isNear(destination, 2.4);
        if (!arrived) {
            if (!continueTrip(() -> approachForTrip(destination, park, 2.2, .56))) stay = 240;
            return;
        }
        nav().stop();
        if (peer != null) folk.getLookControl().setLookAt(peer, 30, 20);
        if (++stay == 30) {
            met = true;
            folk.getPersistentData().putLong(peer == null ? WALK : LAST, Calendar.day(level()));
            folk.addHappiness(2);
            if (peer != null) {
                peer.getPersistentData().putLong(VISITED, Calendar.day(level()));
                peer.addHappiness(4);
                peer.addFriendship(folk.getUUID(), 3);
                folk.addFriendship(peer.getUUID(), 2);
                if (scene != Scene.GRANDCHILD) gift();
            }
        }
        if (met
                && (scene == Scene.GRANDCHILD
                        || folk.getHobby() == Hobby.READING
                        || folk.getBaseStat(Stat.INTELLIGENCE) >= 13)) {
            folk.setAction(TownsfolkEntity.Action.STUDY);
            if (stay == 160 && scene == Scene.GRANDCHILD) peer.study(2);
        }
    }

    private void gift() {
        if (peer.inventoryFull()) return;
        ItemStack present =
                folk.takeFromInventory(
                        s ->
                                !ModComponents.isMarked(s)
                                        && (EatGoal.carriedMeal(s)
                                                || s.is(ItemTags.SMALL_FLOWERS)
                                                        && !HouseholdStorage.forRestock(s)),
                        1);
        if (present.isEmpty()) return;
        ItemStack leftover = peer.addToInventory(present);
        if (!leftover.isEmpty()) folk.addToInventory(leftover);
        else swing();
    }

    @Override
    public void stop() {
        if (folk.getAction() == TownsfolkEntity.Action.STUDY)
            folk.setAction(TownsfolkEntity.Action.IDLE);
        if (folk.getWorkStatus().equals(status)) folk.setWorkStatus(Component.empty());
        nav().stop();
        next = level().getGameTime() + 240;
        peer = null;
        park = null;
    }
}
