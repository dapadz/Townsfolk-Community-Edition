package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.social.SocialiseGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import org.jspecify.annotations.Nullable;

/** Guides a learner through a work shift with a mentor. */
public final class ApprenticeGoal extends TownsfolkGoal {
    private static final double SEARCH = 40.0;
    private static final double AT_ELBOW = 3.5;
    private @Nullable TownsfolkEntity master;
    private int retry;
    private int ticks;
    private int repath;
    private int tries;

    public ApprenticeGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        this.retry = 80;
        if (!this.folk.isChild() || this.folk.getProfession() != Profession.CHILD) {
            return false;
        }

        if (this.folk.isSleeping()
                || this.folk.isIll()
                || this.folk.isJailed()
                || this.folk.isUnderArrest()) {
            return false;
        }

        if (this.folk.isHungry()) {
            return false;
        }

        if (this.folk.getGrowth() < 12000) {
            return false;
        }

        Schedule.Activity phase = this.phase();
        if (phase != Schedule.Activity.WORK) {
            return false;
        }

        if (Events.current(this.folk) != null) {
            return false;
        }

        Village village = this.village();
        if (village != null && this.folk.isResident()) {
            this.master = this.findMaster(village);
            if (this.master == null) {
                this.retry = 400;
                return false;
            } else {
                return true;
            }
        } else {
            return false;
        }
    }

    private @Nullable TownsfolkEntity findMaster(Village village) {
        UUID masterId = this.folk.getMasterId();
        var entitiesOfClass =
                this.level()
                        .getEntitiesOfClass(
                                TownsfolkEntity.class,
                                this.folk.getBoundingBox().inflate(40.0, 24.0, 40.0),
                                resident ->
                                        resident != this.folk
                                                && resident.isAlive()
                                                && !resident.isChild()
                                                && !resident.isSleeping()
                                                && resident.isResident()
                                                && !resident.isJailed()
                                                && !resident.isUnderArrest()
                                                && !resident.isIll()
                                                && resident.getVillage() == village
                                                && !ResidentRoutine.dayOff(resident)
                                                && teachable(occupation(resident)));
        if (entitiesOfClass.isEmpty()) {
            return null;
        }

        if (masterId != null) {
            for (TownsfolkEntity currentResident : entitiesOfClass) {
                if (currentResident.getUUID().equals(masterId)) {
                    return currentResident;
                }
            }
        }

        ArrayList<TownsfolkEntity> list = new ArrayList<>();

        for (TownsfolkEntity resident2 : entitiesOfClass) {
            UUID uUID = resident2.getUUID();
            if (uUID.equals(this.folk.getMotherId()) || uUID.equals(this.folk.getFatherId())) {
                list.add(resident2);
            }
        }

        var residents = list.isEmpty() ? entitiesOfClass : list;
        ArrayList<TownsfolkEntity> list2 = new ArrayList<>();

        for (TownsfolkEntity resident3 : residents) {
            if (this.folk.hasRoomFor(occupation(resident3))) {
                list2.add(resident3);
            }
        }

        if (!list2.isEmpty()) {
            residents = list2;
        }

        TownsfolkEntity resident4 = null;
        double bestDistance = Double.MAX_VALUE;

        for (TownsfolkEntity resident5 : residents) {
            double distanceSquared = this.folk.distanceToSqr(resident5);
            if (distanceSquared < bestDistance) {
                bestDistance = distanceSquared;
                resident4 = resident5;
            }
        }

        if (resident4 != null) {
            this.folk.apprenticeTo(resident4.getUUID(), occupation(resident4));
        }

        return resident4;
    }

    private static Profession occupation(TownsfolkEntity mentor) {
        Village town = mentor.getVillage();
        return town != null && mentor.getProfession() == Profession.PENSIONER
                ? town.pensions.formerTrade(mentor.getUUID())
                : mentor.getProfession();
    }

    private static boolean teachable(Profession profession) {
        return profession.assignable && profession.workplace != null
                ? profession != Profession.GUARD
                : false;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.master == null
                || !this.master.isAlive()
                || this.master.isSleeping()
                || this.master.isIll()) {
            return false;
        } else if (this.folk.isSleeping()
                || this.folk.isIll()
                || this.folk.isHungry()
                || this.folk.isJailed()) {
            return false;
        } else if (!this.folk.isChild()) {
            return false;
        } else if (this.phase() != Schedule.Activity.WORK
                || ResidentRoutine.dayOff(master)
                || occupation(master) != folk.getApprenticeTrade()) {
            return false;
        } else {
            return Events.current(this.folk) != null
                    ? false
                    : this.folk.distanceToSqr(this.master) < 3200.0 && this.ticks < 6000;
        }
    }

    @Override
    public void start() {
        this.ticks = 0;
        this.repath = 0;
        this.tries = 0;
        this.resetStuck();
        if (this.master != null) {
            this.folk.setWorkStatus(
                    Text.t(
                            "text.townsfolk.apprenticegoal.learning_the_s_s_trade.8cb199",
                            occupation(this.master).displayName));
            this.folk.getNavigation().moveTo(this.master, 0.7);
        }
    }

    @Override
    public void tick() {
        this.ticks++;
        if (this.master != null) {
            this.folk.getLookControl().setLookAt(this.master, 30.0F, 30.0F);
            boolean coaching =
                    master.getProfession() == Profession.PENSIONER
                            && !master.isChatting()
                            && !master.isHungry()
                            && master.getNavigation().isDone()
                            && master.getTarget() == null;
            if (SocialiseGoal.together(folk, master, 3.5) && (master.isWorking() || coaching)) {
                this.tries = 0;
                this.folk.getNavigation().stop();
                if (this.ticks % 100 == 0) {
                    this.folk.learnTrade(100);
                    this.folk.addXp(1);
                    this.folk.think(Thought.APPRENTICE, 120);
                }

                if (this.ticks % 200 == 0) {
                    this.swing();
                    this.folk.addHappiness(1);
                    this.master.addHappiness(1);
                    this.folk.addFriendship(this.master.getUUID(), 1);
                    this.level()
                            .sendParticles(
                                    ParticleTypes.HAPPY_VILLAGER,
                                    this.folk.getX(),
                                    this.folk.getY() + 1.2,
                                    this.folk.getZ(),
                                    2,
                                    0.2,
                                    0.2,
                                    0.2,
                                    0.0);
                }

                if (this.folk.isTimeServed()
                        && this.ticks % 400 == 0
                        && this.folk.getRandom().nextFloat() < 0.3F) {
                    this.level()
                            .sendParticles(
                                    ParticleTypes.END_ROD,
                                    this.folk.getX(),
                                    this.folk.getY() + 1.4,
                                    this.folk.getZ(),
                                    4,
                                    0.2,
                                    0.2,
                                    0.2,
                                    0.01);
                }
            } else {
                if (--this.repath <= 0
                        || this.folk.getNavigation().isDone()
                        || this.checkStuck(100)) {
                    this.repath = 30;
                    if (this.folk.getNavigation().isDone()) {
                        this.tries++;
                    }

                    if (this.tries > 8 || !this.folk.getNavigation().moveTo(this.master, 0.7)) {
                        this.master = null;
                        this.retry = 400;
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
        this.master = null;
        if (this.retry < 100) {
            this.retry = 100;
        }
    }
}
