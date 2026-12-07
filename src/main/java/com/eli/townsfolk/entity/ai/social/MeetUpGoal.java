package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.venue.TableCompany;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.community.VillageMeetings;
import com.eli.townsfolk.village.community.VillageMeetings.Kind;
import com.eli.townsfolk.village.community.VillageMeetings.Plan;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;

/**
 * A single agenda item has two travellers. Only the host can settle it after uninterrupted company.
 */
public final class MeetUpGoal extends TownsfolkGoal {
    private Village town;
    private Plan plan;
    private TownsfolkEntity peer;
    private int together;
    private static final int WINDOW = 1800;
    private long retryAt;

    public MeetUpGoal(TownsfolkEntity person) {
        super(person);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean free() {
        return phase() == Schedule.Activity.LEISURE
                && SocialiseGoal.free(folk)
                && Celebrations.invitation(folk) == null
                && !folk.activeGoal(EatGoal.class);
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < retryAt || (town = village()) == null) return false;
        retryAt = now + 20;
        plan = town.meetings.planned(folk.getUUID());
        if (plan == null) return false;
        int tick = (int) Math.floorMod(level().getDayTime(), 24000L);
        if (Calendar.day(level()) < plan.day()) return false;
        if (Calendar.day(level()) > plan.day() || tick > plan.start() + WINDOW) {
            town.meetings.cancel(plan);
            return false;
        }
        if (tick < plan.start() || !free() || folk.isChatting()) return false;
        if (!(level().getEntity(plan.other(folk.getUUID())) instanceof TownsfolkEntity guest))
            return false;
        peer = guest;
        return town.meetings.valid(plan, folk, peer);
    }

    @Override
    public void start() {
        together = 0;
        retryAt = 0;
        SitGoal.standUp(folk);
        startTrip();
        folk.setWorkStatus(Text.t("village.meeting.on_way", plan.title(peer.getFullName())));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return town != null
                && peer != null
                && plan != null
                && !peer.isRemoved()
                && peer.isAlive()
                && !peer.isIll()
                && !peer.isSleeping()
                && !peer.isJailed()
                && !peer.isUnderArrest()
                && town.meetings.valid(plan, folk, peer)
                && Math.floorMod(level().getDayTime(), 24000L) <= plan.start() + WINDOW
                && free();
    }

    @Override
    public void tick() {
        VillageMeetings meetings = town.meetings;
        if (level().getGameTime() < retryAt) return;
        boolean arrived = meetings.here(plan, folk);
        boolean peerHere = meetings.here(plan, peer);
        boolean togetherNow = arrived && peerHere && SocialiseGoal.together(folk, peer, 3.5);
        // Two independently valid approaches can be five blocks apart or on opposite
        // sides of a wall. Move towards the meeting point instead of waiting forever.
        if (!arrived || peerHere && !togetherNow) {
            together = 0;
            var room = plan.room() == null ? null : town.buildings.get(plan.room());
            if (!continueTrip(() -> approachForTrip(plan.place(), room, 1.4, .66))) {
                // Congestion at the park entrance is local to this traveller.
                retryAt = level().getGameTime() + 80;
                startTrip();
            }
            return;
        }
        nav().stop();
        if (!togetherNow || !peer.activeGoal(MeetUpGoal.class)) {
            together = 0;
            if (folk.tickCount % 10 == 0)
                folk.setWorkStatus(Text.t("village.meeting.wait", peer.getFullName()));
            return;
        }
        folk.getLookControl().setLookAt(peer, 30, 25);
        if (together++ == 0) {
            folk.setChat(peer.getUUID(), 180);
            folk.setWorkStatus(plan.title(peer.getFullName()));
        }
        folk.setAction(TownsfolkEntity.Action.CHAT);
        if (together % 40 == 0) folk.swing(InteractionHand.MAIN_HAND);
        if (together >= 120
                && plan.host().equals(folk.getUUID())
                && meetings.complete(level(), plan, folk, peer)) {
            if (plan.kind() == Kind.DATE || plan.kind() == Kind.VISIT) {
                var gift = TableCompany.give(folk, peer);
                if (!gift.isEmpty()) {
                    folk.remember(
                            Text.t(
                                    "village.leisure.gift_given",
                                    peer.getFullName(),
                                    gift.getHoverName()));
                    peer.remember(
                            Text.t(
                                    "village.leisure.gift_received",
                                    folk.getFullName(),
                                    gift.getHoverName()));
                    peer.addHappiness(3);
                }
            } else if (plan.kind() == Kind.DINNER) {
                dine(folk);
                dine(peer);
            }
            level().sendParticles(
                            plan.kind() == Kind.DATE
                                    ? ParticleTypes.HEART
                                    : ParticleTypes.HAPPY_VILLAGER,
                            peer.getX(),
                            peer.getEyeY() + .2,
                            peer.getZ(),
                            3,
                            .3,
                            .2,
                            .3,
                            0);
        }
    }

    private void dine(TownsfolkEntity guest) {
        if (guest.getHunger() >= 85) return;
        var food =
                guest.takeFromInventory(
                        s -> EatGoal.carriedMeal(s) && !ModComponents.isMarked(s), 1);
        if (food.isEmpty()) return;
        var nutrition = food.get(DataComponents.FOOD);
        guest.feed(nutrition == null ? 3 : nutrition.nutrition());
        guest.swing(InteractionHand.MAIN_HAND);
    }

    @Override
    public void stop() {
        // An urgent meal, a patient or a brief unload can preempt this goal.
        // Leave the shared plan intact while the two travellers can still meet.
        if (town != null
                && plan != null
                && town.meetings.planned(folk.getUUID()) == plan
                && (Calendar.day(level()) > plan.day()
                        || Math.floorMod(level().getDayTime(), 24000L) > plan.start() + WINDOW
                        || peer == null
                        || peer.isDeadOrDying()
                        || town != village())) {
            town.meetings.cancel(plan);
            if (peer != null) folk.remember(Text.t("village.meeting.missed", peer.getFullName()));
        }
        if (peer != null && peer.getUUID().equals(folk.getChatPartner())) folk.setChat(null, 0);
        nav().stop();
        folk.setAction(TownsfolkEntity.Action.IDLE);
        folk.setWorkStatus(Component.empty());
        peer = null;
        town = null;
        plan = null;
    }
}
