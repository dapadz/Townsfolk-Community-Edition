package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.village.work.Schedule;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/** Delivers announcements to people in the village. */
public final class TownCrierGoal extends TownsfolkGoal {
    private static final double AT_BELL = 3.0;
    private @Nullable BlockPos bell;
    private int retry;
    private int ticks;
    private int line;
    private int gap;
    private boolean rang;
    private boolean done;
    private int tries;
    private List<Component> text = new ArrayList<>();

    public TownCrierGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        this.retry = 60;
        if (this.folk.getProfession() != Profession.MAYOR) {
            return false;
        }

        if (!this.folk.isSleeping()
                && !this.folk.isIll()
                && !this.folk.isJailed()
                && !this.folk.isUnderArrest()) {
            if (this.level() instanceof ServerLevel level) {
                Village village = this.village();
                if (village != null && this.folk.isResident()) {
                    long day = Calendar.day(this.level());
                    if (village.crierDay == day) {
                        return false;
                    } else if (Events.current(this.folk) != null) {
                        return false;
                    } else {
                        Schedule.Activity phase = this.phase();
                        if (phase != Schedule.Activity.MORNING && phase != Schedule.Activity.WORK) {
                            return false;
                        } else {
                            int count = (int) Math.floorMod(this.level().getDayTime(), 24000L);
                            if (count < 23000 && count > village.workStart + 900) {
                                return false;
                            } else {
                                this.bell = village.bellPos(level);
                                if (this.bell == null) {
                                    village.crierDay = day;
                                    this.retry = 600;
                                    return false;
                                } else {
                                    this.text = this.proclamation(village, day);
                                    return !this.text.isEmpty();
                                }
                            }
                        }
                    }
                } else {
                    return false;
                }
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    private List<Component> proclamation(Village village, long time) {
        ArrayList<Component> list = new ArrayList<>();
        list.add(Text.t("text.townsfolk.towncriergoal.oyez_s.06e6bc", Calendar.describe(time)));
        var messages = Events.agenda(this.level(), village);
        list.addAll(messages);
        if (Market.isMarketDay(time + 1)) {
            list.add(
                    Text.t("text.townsfolk.towncriergoal.market_tomorrow_bring_your_money.004c34"));
        }

        Calendar.Festival festival = Calendar.nextFestival(time);
        int count = Calendar.daysUntil(time, festival);
        if (count > 0 && count <= 3) {
            list.add(
                    Text.t(
                            "text.townsfolk.towncriergoal.s_in_s_s.ce851f",
                            festival.displayName,
                            count,
                            (count == 1
                                    ? Text.t("text.townsfolk.towncriergoal.day.6815ba")
                                    : Text.t("text.townsfolk.towncriergoal.days.c58722"))));
        }

        if (village.notoriety > 0) {
            list.add(
                    Text.t(
                            "text.townsfolk.towncriergoal.this_village_still_has_a_name_to_live_down.2aef9e"));
        }

        ArrayList<String> list2 = new ArrayList<>();

        for (TownsfolkEntity resident : village.residents()) {
            if (resident.isIll()) {
                list2.add(resident.getFullName());
            }
        }

        if (list2.size() == 1) {
            list.add(
                    Text.t(
                            "text.townsfolk.towncriergoal.s_is_abed_with_a_fever_and_would_be_glad_o.99f76e",
                            list2.get(0)));
        } else if (list2.size() > 1) {
            list.add(
                    Text.t(
                            "text.townsfolk.towncriergoal.s_of_us_are_abed_with_a_fever_look_in_on_y.2099ff",
                            list2.size()));
        }

        if (messages.isEmpty() && list.size() == 1) {
            list.add(
                    Text.t(
                            "text.townsfolk.towncriergoal.nothing_before_the_village_today_carry_on.a2b36e"));
        }

        return list;
    }

    @Override
    public boolean canContinueToUse() {
        return !this.done
                && this.bell != null
                && !this.folk.isSleeping()
                && !this.folk.isIll()
                && !this.folk.isJailed()
                && this.ticks < 1200;
    }

    @Override
    public void start() {
        this.ticks = 0;
        this.line = 0;
        this.gap = 0;
        this.tries = 0;
        this.rang = false;
        this.done = false;
        this.resetStuck();
        this.folk.setWorkStatus(
                Text.t("text.townsfolk.towncriergoal.crying_the_day_s_business.3e367b"));
        SitGoal.standUp(this.folk);
        this.walkTo(this.bell, 0.7);
    }

    @Override
    public void tick() {
        this.ticks++;
        if (this.bell != null) {
            if (!this.isNear(this.bell, 3.0)) {
                if (this.folk.getNavigation().isDone() || this.checkStuck(80)) {
                    this.tries++;
                    if (this.tries > 8 || !this.walkTo(this.bell, 0.7)) {
                        this.proclaimFromHere();
                        this.done = true;
                    }

                    this.resetStuck();
                }
            } else {
                this.folk.getNavigation().stop();
                this.lookAt(this.bell);
                if (!this.rang) {
                    this.rang = true;
                    this.gap = 40;
                    if (this.level() instanceof ServerLevel level) {
                        Village village = this.village();
                        if (village != null) {
                            VillageManager.get(level).ringBell(village);
                            village.crierDay = Calendar.day(this.level());
                            village.lastAgendaDay = Calendar.day(this.level());
                        }
                    }

                    this.swing();
                } else if (--this.gap <= 0) {
                    Village town = this.village();
                    if (town == null) {
                        this.done = true;
                    } else if (this.line >= this.text.size()) {
                        this.folk.addXp(6 + this.folk.getStat(Stat.CHARISMA) / 3);
                        this.folk.addHappiness(3);
                        this.done = true;
                    } else {
                        VillageManager.get(this.level()).announce(town, this.text.get(this.line));
                        this.line++;
                        this.gap = 60;
                        this.folk.setAction(TownsfolkEntity.Action.BLESS);
                        this.swing();
                        this.level()
                                .sendParticles(
                                        ParticleTypes.NOTE,
                                        this.folk.getX(),
                                        this.folk.getY() + 2.1,
                                        this.folk.getZ(),
                                        1,
                                        0.3,
                                        0.1,
                                        0.3,
                                        0.6);
                        this.level()
                                .playSound(
                                        (Player) null,
                                        this.folk.blockPosition(),
                                        SoundEvents.VILLAGER_CELEBRATE,
                                        SoundSource.NEUTRAL,
                                        0.7F,
                                        0.9F + this.folk.getRandom().nextFloat() * 0.2F);

                        for (TownsfolkEntity resident :
                                this.level()
                                        .getEntitiesOfClass(
                                                TownsfolkEntity.class,
                                                this.folk.getBoundingBox().inflate(14.0, 5.0, 14.0),
                                                currentResident ->
                                                        currentResident != this.folk
                                                                && currentResident.isAlive()
                                                                && !currentResident.isSleeping())) {
                            resident.getLookControl().setLookAt(this.folk, 30.0F, 30.0F);
                        }
                    }
                }
            }
        }
    }

    private void proclaimFromHere() {
        Village village = this.village();
        if (village != null && this.level() instanceof ServerLevel level) {
            VillageManager manager = VillageManager.get(level);

            for (Component message : this.text) {
                manager.announce(village, message);
            }

            village.crierDay = Calendar.day(this.level());
            village.lastAgendaDay = Calendar.day(this.level());
        }
    }

    @Override
    public void stop() {
        this.folk.setAction(TownsfolkEntity.Action.IDLE);
        this.folk.getNavigation().stop();
        this.folk.setWorkStatus(Component.empty());
        this.bell = null;
        this.text = new ArrayList<>();
        this.done = false;
        if (this.retry < 200) {
            this.retry = 200;
        }
    }
}
