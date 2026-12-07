package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.culture.ParishMeals;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;

/** Optional paid assistants. A priest without a helper can make the same relief trip. */
public final class ParishWorkGoal extends TownsfolkGoal {
    private enum Duty {
        VISIT,
        MEAL,
        CARE,
        WELCOME
    }

    private final Profession role;
    private Duty duty;
    private Building site;
    private TownsfolkEntity guest;
    private ParishMeals.Order order;
    private BlockPos target;
    private long next;
    private int duration;

    public ParishWorkGoal(TownsfolkEntity folk) {
        super(folk);
        role = folk.getProfession();
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean available() {
        return village() != null
                && folk.getProfession() == role
                && phase() == Schedule.Activity.WORK
                && !folk.isHungry()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !folk.isSleeping()
                && !Events.excusedFromWork(folk);
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < next || !available()) return false;
        next = now + 120;
        site = ProfessionBuildings.workplace(folk);
        if (site == null) return false;
        var parish = village().parish;
        if (role == Profession.GROUNDSKEEPER) {
            duty = Duty.CARE;
            target = parish.maintenance(level(), site);
            return target != null;
        }
        if (role == Profession.PRIEST && !ParishMeals.carries(folk)) {
            for (var helper : village().residents()) {
                if (helper.getProfession() != Profession.CHURCH_ATTENDANT
                        || !helper.isAlive()
                        || helper.isSleeping()
                        || helper.isHungry()
                        || helper.isJailed()
                        || helper.isUnderArrest()
                        || Events.excusedFromWork(helper)) continue;
                var job = village().farms.get(helper.getUUID());
                if (job != null && job.building() == site.framePos.asLong()) return false;
            }
        }
        guest = parish.meals.recipient(folk);
        if (guest != null) {
            if (ParishMeals.carries(folk)) {
                target = guest.blockPosition();
                duty = Duty.VISIT;
                return true;
            }
            order = parish.meals.order(level(), site, folk);
            if (order != null) {
                duty = Duty.MEAL;
                target = order.chest();
                return true;
            }
        }
        guest = null;
        if (role == Profession.PRIEST) return false;
        duty = Duty.WELCOME;
        target = site.frontPos(level());
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return target != null
                && available()
                && village().buildings.get(site.framePos.asLong()) == site
                && (guest == null || guest.isAlive() && guest.getVillage() == village());
    }

    @Override
    public void start() {
        startTrip();
        duration = 0;
        folk.setWorking(true);
        folk.setWorkStatus(
                Text.t(
                        switch (duty) {
                            case MEAL -> "village.parish.order";
                            case VISIT -> "village.parish.deliver";
                            case CARE -> "village.parish.care";
                            case WELCOME -> "village.parish.welcome";
                        }));
    }

    @Override
    public void tick() {
        if (target == null) return;
        if (duty == Duty.VISIT) target = guest.blockPosition();
        boolean reached =
                duty == Duty.VISIT
                        ? folk.distanceToSqr(guest) <= 9 && folk.hasLineOfSight(guest)
                        : duty == Duty.WELCOME
                                ? site.ownsPointsAt(folk.blockPosition()) && isNear(target, 3)
                                : NavigationTargets.atInteraction(folk, target, null, 2.8);
        if (!reached) {
            if (!continueTrip(
                    () -> approachForTrip(target, duty == Duty.WELCOME ? site : null, 2.5, .58))) {
                folk.setWorkStatus(WorkState.BLOCKED.label());
                next = level().getGameTime() + 300;
                target = null;
            }
            return;
        }
        nav().stop();
        lookAt(target);
        if (++duration < (duty == Duty.WELCOME ? 100 : 15)) return;
        var parish = village().parish;
        boolean done =
                switch (duty) {
                    case MEAL -> parish.meals.collect(level(), site, folk, order);
                    case VISIT -> parish.meals.give(level(), site, folk, guest);
                    case CARE -> parish.tend(level(), target, folk, true);
                    case WELCOME -> {
                        for (var visitor : village().residents())
                            if (visitor != folk
                                    && !visitor.isSleeping()
                                    && site.ownsPointsAt(visitor.blockPosition())
                                    && visitor.getHappiness() < 55
                                    && visitor.distanceToSqr(folk) <= 25
                                    && folk.hasLineOfSight(visitor)) visitor.addHappiness(1);
                        yield true;
                    }
                };
        if (done) {
            swing();
            if (duty != Duty.WELCOME) folk.addXp(3);
        }
        next = level().getGameTime() + (done && duty == Duty.MEAL ? 5 : 120);
        target = null;
    }

    @Override
    public void stop() {
        nav().stop();
        folk.setWorking(false);
        if (!folk.getWorkState().problem)
            folk.setWorkStatus(net.minecraft.network.chat.Component.empty());
        guest = null;
        target = null;
        site = null;
        order = null;
    }
}
