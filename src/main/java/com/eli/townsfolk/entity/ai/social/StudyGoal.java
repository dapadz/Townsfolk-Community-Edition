package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Hobby;
import com.eli.townsfolk.entity.Personality;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.hospitality.Library;
import com.eli.townsfolk.village.hospitality.VenueInterior;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.WorkState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** A leisure visit. No school time, shelf inventory or work vacancy is consumed. */
public final class StudyGoal extends TownsfolkGoal {
    private static final String LAST = "townsfolk:reading_day", USUAL = "townsfolk:reading_room";
    private Building library;
    private BlockPos chair, shelf;
    private final ArrayList<BlockPos> shelves = new ArrayList<>();
    private int choosing, read, duration;
    private boolean picked, secondBook;
    private long retry, deadline;
    private Component status = Component.empty();

    public StudyGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean free() {
        return !folk.isHungry()
                && !folk.isSleeping()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isWanted()
                && !Hospital.onLeave(folk)
                && folk.getTradingPlayer() == null
                && phase().isSocial()
                && (!folk.isChild() || isEvening())
                && !ResidentRoutine.goHome(folk)
                && !ResidentRoutine.essentialDuty(folk)
                && Events.current(folk) == null
                && Celebrations.invitation(folk) == null;
    }

    private boolean joining(Building b) {
        if (!folk.isChild()) return false;
        for (var id : new java.util.UUID[] {folk.getMotherId(), folk.getFatherId()}) {
            if (id != null
                    && folk.lookup(id) instanceof TownsfolkEntity adult
                    && adult.activeGoal(StudyGoal.class)
                    && adult.getPersistentData().getLong(USUAL) == b.framePos.asLong()) return true;
        }
        return false;
    }

    private int interest(Building b) {
        if (joining(b)) return 100;
        int chance = Library.interest(folk.getBaseStat(Stat.INTELLIGENCE));
        if (folk.getHobby() == Hobby.READING) chance += 25;
        if (folk.getPersonality() == Personality.SHY
                || folk.getPersonality() == Personality.CURIOUS) chance += 10;
        if (level().isRaining()) chance += 9;
        if (switch (folk.getProfession()) {
            case TEACHER, SCHOLAR, ENCHANTER, WRITER, PENSIONER -> true;
            default -> false;
        }) chance += 8;
        if (folk.getPersistentData().contains(USUAL)
                && folk.getPersistentData().getLong(USUAL) == b.framePos.asLong()) chance += 6;
        return Math.min(chance, 94);
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < retry) return false;
        retry = now + 90;
        var town = village();
        if (town == null || !free() || folk.isChatting()) return false;
        var memory = folk.getPersistentData();
        if (memory.contains(LAST) && memory.getLong(LAST) == Calendar.day(level())) return false;
        retry = now + (folk.isChild() ? 400 : 1000);
        library =
                town.buildingsOf(BuildingType.LIBRARY).stream()
                        .filter(
                                b ->
                                        b.enclosed
                                                && b.library.open(
                                                        level().getDayTime(), folk.isChild())
                                                && b.workstations.stream()
                                                        .anyMatch(
                                                                pos -> Library.books(level(), pos)))
                        .min(
                                Comparator.comparingDouble(
                                        b ->
                                                joining(b)
                                                        ? -1
                                                        : b.center().distSqr(folk.blockPosition())))
                        .orElse(null);
        if (library == null || folk.getRandom().nextInt(100) >= interest(library)) return false;
        shelves.clear();
        library.workstations.stream()
                .filter(p -> Library.books(level(), p))
                .sorted(Comparator.comparingDouble(p -> p.distSqr(folk.blockPosition())))
                .limit(8)
                .forEach(shelves::add);
        return !shelves.isEmpty();
    }

    @Override
    public void start() {
        read = 0;
        secondBook = false;
        duration = 540 + folk.getRandom().nextInt(541);
        deadline = level().getGameTime() + duration + 1800;
        nextShelf();
    }

    private void status(String key) {
        status = Text.t("village.library." + key);
        folk.setWorkStatus(status);
    }

    private void nextShelf() {
        SitGoal.standUp(folk);
        chair = null;
        choosing = 0;
        picked = false;
        if (shelves.isEmpty()) {
            duration = 0;
            return;
        }
        shelf = shelves.removeFirst();
        status("choose");
        startTrip();
    }

    @Override
    public boolean canContinueToUse() {
        return library != null
                && village() != null
                && village().buildings.get(library.framePos.asLong()) == library
                && library.enclosed
                && library.library.open(level().getDayTime(), folk.isChild())
                && free()
                && read < duration
                && level().getGameTime() < deadline;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private boolean approach(BlockPos target, double reach) {
        return continueTrip(
                () -> {
                    var floor = VenueInterior.floor(level(), library);
                    var path =
                            NavigationTargets.interactionPath(
                                    folk, target, library, reach, floor::contains);
                    return path != null && roadNavigation().followInteraction(path, .56);
                });
    }

    @Override
    public void tick() {
        var floor = VenueInterior.floor(level(), library);
        boolean inside = floor.contains(folk.blockPosition());
        if (!picked) {
            if (!Library.books(level(), shelf)) {
                nextShelf();
                return;
            }
            if (!inside || !NavigationTargets.atInteraction(folk, shelf, library, 2.4)) {
                if (!approach(shelf, 2.4)) nextShelf();
                return;
            }
            nav().stop();
            lookAt(shelf);
            if (++choosing < 32) return;
            playSound(SoundEvents.BOOK_PAGE_TURN, .35F, 1F);
            picked = true;
            chair =
                    SitGoal.freeChairs(folk, library).stream()
                            .filter(floor::contains)
                            .min(Comparator.comparingDouble(p -> p.distSqr(folk.blockPosition())))
                            .orElse(null);
            folk.setClaimedSeat(chair);
            startTrip();
        }
        if (chair != null
                && !((inside || folk.isPassenger())
                        && floor.contains(chair)
                        && SitGoal.settle(folk, chair, TownsfolkEntity.Action.STUDY))) {
            if (floor.contains(chair)
                    && SitGoal.isSeat(state(chair))
                    && !NavigationTargets.atInteraction(folk, chair, library, 1.5)
                    && approach(chair, 1.5)) return;
            chair = null;
            SitGoal.standUp(folk);
            startTrip();
        }
        if (chair == null && !inside) {
            if (!approach(shelf, 2.4)) duration = 0;
            return;
        }
        nav().stop();
        folk.setAction(TownsfolkEntity.Action.STUDY);
        folk.workState = WorkState.REST;
        if (read == 0 || choosing > 0) {
            choosing = 0;
            status("reading");
            folk.getPersistentData().putLong(USUAL, library.framePos.asLong());
        }
        if (++read == 100) {
            folk.getPersistentData().putLong(LAST, Calendar.day(level()));
            folk.addHappiness(folk.getHobby() == Hobby.READING ? 4 : 2);
        }
        if (read % 120 == 0) playSound(SoundEvents.BOOK_PAGE_TURN, .25F, 1F);
        if (read % 240 == 0) {
            folk.study(3);
            // Quiet company also works for a parent and child reading side by side.
            for (var peer :
                    level().getEntitiesOfClass(
                                    TownsfolkEntity.class,
                                    folk.getBoundingBox().inflate(3),
                                    other ->
                                            other != folk
                                                    && other.activeGoal(StudyGoal.class)
                                                    && library.ownsPointsAt(other.blockPosition())
                                                    && other.getAction()
                                                            == TownsfolkEntity.Action.STUDY)) {
                folk.addFriendship(peer.getUUID(), 1);
                break;
            }
        }
        if (!secondBook
                && read == 480
                && duration > 800
                && !shelves.isEmpty()
                && folk.getRandom().nextBoolean()) {
            secondBook = true;
            nextShelf();
        }
    }

    @Override
    public void stop() {
        SitGoal.standUp(folk);
        nav().stop();
        if (folk.getWorkStatus().equals(status)) folk.setWorkStatus(Component.empty());
        library = null;
        chair = shelf = null;
        shelves.clear();
        retry = level().getGameTime() + 500;
    }
}
