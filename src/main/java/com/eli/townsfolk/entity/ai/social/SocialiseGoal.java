package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.BreakGoal;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.household.HouseholdStorageGoal;
import com.eli.townsfolk.network.resident.StreetTalkPayload;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.community.Dialogue;
import com.eli.townsfolk.village.community.VillageMeetingPlace;
import com.eli.townsfolk.village.work.ResidentRoutine;
import java.util.EnumSet;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import org.jspecify.annotations.Nullable;

/** Brings available residents together for conversations that can strengthen friendships. */
public final class SocialiseGoal extends TownsfolkGoal {
    private static final double SEARCH = 14.0;
    private @Nullable TownsfolkEntity partner;
    private boolean initiator;
    private boolean done;
    private int talkTimer;
    private int replyAt;
    private Dialogue.@Nullable Exchange exchange;
    private @Nullable Component chatStatus;

    private boolean neighbours(TownsfolkEntity peer) {
        var town = village();
        if (town == null
                || !folk.isResident()
                || !peer.isResident()
                || peer.getVillage() != town
                || town.historyFamily.sameHousehold(folk.getUUID(), peer.getUUID())) return false;
        var a = folk.getHomeBed() == null ? town.rentals.bed(folk.getUUID()) : folk.getHomeBed();
        var b = peer.getHomeBed() == null ? town.rentals.bed(peer.getUUID()) : peer.getHomeBed();
        return a != null && b != null && a.distSqr(b) <= 16 * 16;
    }

    private int approachTimer;
    private int scanCooldown;

    public SocialiseGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /**
     * Actions between residents require an actual encounter. Sleeping patients can still be
     * visited.
     */
    public static boolean together(TownsfolkEntity a, TownsfolkEntity b, double range) {
        return a != b
                && a.isAlive()
                && b.isAlive()
                && a.level() == b.level()
                && Math.abs(a.getY() - b.getY()) <= 1.5
                && a.distanceToSqr(b) <= range * range
                && a.hasLineOfSight(b)
                && b.hasLineOfSight(a);
    }

    public static boolean free(TownsfolkEntity person) {
        return person.isAlive()
                && !person.isSleeping()
                && !person.isWorking()
                && !person.isJailed()
                && !person.isUnderArrest()
                && !person.isIll()
                && !person.isHungry()
                && !person.isAttending()
                && person.getTradingPlayer() == null
                && (person.getProfession() != Profession.GUARD || ResidentRoutine.dayOff(person))
                && !person.isSworn()
                && ResidentRoutine.phase(person).isSocial()
                && !ResidentRoutine.goHome(person)
                && !ResidentRoutine.essentialDuty(person)
                && com.eli.townsfolk.village.community.Events.current(person) == null;
    }

    private boolean compatible(TownsfolkEntity peer) {
        return peer != folk
                && folk.isChild() == peer.isChild()
                && free(peer)
                && !peer.activeGoal(MeetUpGoal.class)
                && !peer.activeGoal(BreakGoal.class)
                && !peer.activeGoal(LeisureVisitGoal.class)
                && !peer.activeGoal(EatGoal.class)
                && !peer.activeGoal(DonateGoal.class)
                && !peer.activeGoal(HouseholdStorageGoal.class)
                && (!folk.isResident() || !peer.isResident() || peer.getVillage() == village());
    }

    @Override
    public boolean canUse() {
        if (free(folk)) {
            if (this.scanCooldown-- > 0) {
                return false;
            }

            this.scanCooldown = 10;
            if (VillageMeetingPlace.busyApproach(folk)) return false;
            TownsfolkEntity partner = this.findCaller();
            if (partner != null) {
                this.partner = partner;
                this.initiator = false;
                return true;
            }

            if (!this.folk.canStartChat()) {
                return false;
            }

            if (this.folk.getRandom().nextFloat()
                    > .15F
                            + com.eli.townsfolk.village.community.ResidentHabits.sociability(folk)
                                    * .004F) {
                return false;
            }

            this.partner = this.findPartner();
            this.initiator = this.partner != null;
            return this.partner != null;
        } else {
            return false;
        }
    }

    private @Nullable TownsfolkEntity findCaller() {
        for (TownsfolkEntity resident :
                this.level()
                        .getEntitiesOfClass(
                                TownsfolkEntity.class,
                                this.folk.getBoundingBox().inflate(6.0),
                                currentResident ->
                                        currentResident != this.folk
                                                && currentResident.isAlive()
                                                && currentResident.isChatting())) {
            if (compatible(resident)
                    && this.folk.getUUID().equals(resident.getChatPartner())
                    && resident.getUUID().equals(folk.getChatPartner())) {
                return resident;
            }
        }

        return null;
    }

    private @Nullable TownsfolkEntity findPartner() {
        var entitiesOfClass =
                this.level()
                        .getEntitiesOfClass(
                                TownsfolkEntity.class,
                                this.folk.getBoundingBox().inflate(SEARCH),
                                peer ->
                                        peer.canStartChat()
                                                && compatible(peer)
                                                && together(folk, peer, SEARCH)
                                                && !peer.activeGoal(SocialiseGoal.class)
                                                && !VillageMeetingPlace.busyApproach(peer));
        if (entitiesOfClass.isEmpty()) {
            return null;
        }

        TownsfolkEntity resident = null;
        int count = Integer.MIN_VALUE;

        for (TownsfolkEntity currentResident : entitiesOfClass) {
            int amount =
                    this.folk.friendship(currentResident.getUUID())
                            - (int) (currentResident.distanceToSqr(this.folk) / 8.0);
            if (currentResident.getProfession() == Profession.VISITOR
                    || currentResident.getProfession() == Profession.MERCHANT) {
                amount += 25;
            }

            if (folk.isResident()
                    && currentResident.isResident()
                    && !folk.isMarried()
                    && !currentResident.isMarried()
                    && folk.isFemale() != currentResident.isFemale()
                    && !folk.isRelatedTo(currentResident)) amount += 12;

            amount += this.folk.getRandom().nextInt(12);
            if (amount > count) {
                count = amount;
                resident = currentResident;
            }
        }

        return resident;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.done) {
            return false;
        } else if (this.partner == null || !free(folk) || !compatible(partner)) {
            return false;
        } else if (folk.isChatting() && !partner.getUUID().equals(folk.getChatPartner())
                || partner.isChatting() && !folk.getUUID().equals(partner.getChatPartner())) {
            return false;
        } else {
            return this.talkTimer > 0
                    ? partner.getUUID().equals(folk.getChatPartner())
                            && folk.getUUID().equals(partner.getChatPartner())
                            && together(folk, partner, 3.5)
                    : this.approachTimer > 0 && this.partner.distanceToSqr(this.folk) < 392.0;
        }
    }

    @Override
    public void start() {
        this.resetStuck();
        this.done = false;
        this.talkTimer = 0;
        this.approachTimer = this.initiator ? 200 : 20;
        if (this.initiator && this.partner != null) {
            this.walkTo(this.partner.blockPosition(), 0.6);
        } else {
            this.folk.getNavigation().stop();
        }
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (this.partner != null) {
            this.folk.getLookControl().setLookAt(this.partner, 30.0F, 30.0F);
            if (this.talkTimer > 0) {
                this.folk.getNavigation().stop();
                this.folk.setAction(TownsfolkEntity.Action.CHAT);
                // Only the initiator runs the shared clock, once the listener has actually joined.
                if (!initiator) return;
                if (!partner.activeGoal(SocialiseGoal.class)
                        || partner.getAction() != TownsfolkEntity.Action.CHAT) {
                    if (--approachTimer <= 0) done = true;
                    return;
                }
                if (exchange == null) {
                    exchange = Dialogue.exchange(folk, partner, chatStatus != null);
                    replyAt = talkTimer / 2;
                    StreetTalkPayload.say(folk, partner, talkTimer - replyAt, exchange.opening());
                } else if (talkTimer == replyAt) {
                    StreetTalkPayload.say(partner, folk, replyAt, exchange.answer());
                }
                this.talkTimer--;
                if (this.talkTimer % 30 == 0) {
                    this.folk.swing(InteractionHand.MAIN_HAND);
                    this.level()
                            .sendParticles(
                                    ParticleTypes.HAPPY_VILLAGER,
                                    this.folk.getX(),
                                    this.folk.getY() + 2.1,
                                    this.folk.getZ(),
                                    1,
                                    0.2,
                                    0.1,
                                    0.2,
                                    0.0);
                }

                if (this.talkTimer % 55 == 0) {
                    this.playSound(
                            SoundEvents.VILLAGER_AMBIENT,
                            0.7F,
                            0.9F + this.folk.getRandom().nextFloat() * 0.3F);
                }

                if (this.talkTimer == 0) {
                    this.done = true;
                    if (this.initiator) {
                        this.finishConversation();
                    }
                }
            } else if (together(folk, partner, 3)) {
                if (VillageMeetingPlace.busyApproach(folk)
                        || VillageMeetingPlace.busyApproach(partner)) {
                    done = true;
                    return;
                }
                this.folk.getNavigation().stop();
                this.talkTimer = initiator ? 120 + this.folk.getRandom().nextInt(80) : 1;
                if (neighbours(partner)) {
                    if (initiator) talkTimer = 60 + folk.getRandom().nextInt(36);
                    chatStatus = Text.t("village.lodging.neighbour", partner.getFolkName());
                    folk.setWorkStatus(chatStatus);
                }
                this.approachTimer = 35;
                if (this.initiator) {
                    this.folk.setChat(this.partner.getUUID(), this.talkTimer + 40);
                    this.partner.setChat(this.folk.getUUID(), this.talkTimer + 40);
                }
            } else if (--this.approachTimer > 0) {
                if (this.initiator && (this.folk.getNavigation().isDone() || this.checkStuck(40))) {
                    if (!this.walkTo(this.partner.blockPosition(), 0.6)) {
                        this.approachTimer = 0;
                    }

                    this.resetStuck();
                }
            }
        }
    }

    private void finishConversation() {
        if (this.partner != null) {
            int count = this.folk.friendship(this.partner.getUUID());
            int amount = 3 + count / 25;
            this.folk.addFriendship(
                    this.partner.getUUID(), 2 + this.folk.getStat(Stat.CHARISMA) / 6);
            this.partner.addFriendship(
                    this.folk.getUUID(), 2 + this.partner.getStat(Stat.CHARISMA) / 6);
            this.folk.addHappiness(amount);
            this.partner.addHappiness(amount);
            this.exchange(this.folk, this.partner);
            this.exchange(this.partner, this.folk);
            if (village() != null) village().meetings.invite(level(), folk, partner);
            boolean enabled =
                    folk.isResident()
                            && partner.isResident()
                            && !folk.isChild()
                            && !partner.isChild()
                            && folk.isFemale() != partner.isFemale()
                            && !folk.isRelatedTo(partner)
                            && count >= 40
                            && partner.friendship(folk.getUUID()) >= 40
                            && folk.grudge(partner.getUUID()) == 0
                            && partner.grudge(folk.getUUID()) == 0
                            && folk.getProfession() != Profession.PRIEST
                            && partner.getProfession() != Profession.PRIEST
                            && ((!folk.isMarried() && !partner.isMarried())
                                    || partner.getUUID().equals(folk.getSpouse()));
            if (enabled) {
                this.level()
                        .sendParticles(
                                ParticleTypes.HEART,
                                this.folk.getX(),
                                this.folk.getY() + 2.0,
                                this.folk.getZ(),
                                2,
                                0.3,
                                0.2,
                                0.3,
                                0.0);
                this.level()
                        .sendParticles(
                                ParticleTypes.HEART,
                                this.partner.getX(),
                                this.partner.getY() + 2.0,
                                this.partner.getZ(),
                                2,
                                0.3,
                                0.2,
                                0.3,
                                0.0);
                this.playSound(SoundEvents.VILLAGER_CELEBRATE, 0.5F, 1.2F);
            }
        }
    }

    private void exchange(TownsfolkEntity resident, TownsfolkEntity currentResident) {
        switch (resident.getProfession()) {
            case BARD:
                currentResident.addHappiness(4);
                this.level()
                        .sendParticles(
                                ParticleTypes.NOTE,
                                currentResident.getX(),
                                currentResident.getY() + 2.2,
                                currentResident.getZ(),
                                2,
                                0.3,
                                0.1,
                                0.3,
                                0.6);
                break;
            case TEACHER:
            case SCHOLAR:
                if (currentResident.isChild()) {
                    currentResident.addXp(12 + resident.getStat(Stat.INTELLIGENCE));
                    this.level()
                            .sendParticles(
                                    ParticleTypes.ENCHANT,
                                    currentResident.getX(),
                                    currentResident.getY() + 1.8,
                                    currentResident.getZ(),
                                    4,
                                    0.3,
                                    0.3,
                                    0.3,
                                    0.2);
                } else {
                    currentResident.addXp(4);
                }
                break;
            case GUARD:
                currentResident.addHappiness(2);
                break;
            case TAVERN_KEEPER:
            case MAYOR:
                currentResident.addHappiness(3);
                break;
            case VISITOR:
            case MERCHANT:
                currentResident.addHappiness(4);
                currentResident.addXp(3);
                break;
            default:
                currentResident.addXp(2);
        }
    }

    @Override
    public void stop() {
        if (chatStatus != null && chatStatus.equals(folk.getWorkStatus()))
            folk.setWorkStatus(Component.empty());
        chatStatus = null;
        exchange = null;
        if (partner != null && folk.getUUID().equals(partner.getChatPartner()))
            partner.setChat(null, 0);
        if (!folk.isChatting()
                || partner != null && partner.getUUID().equals(folk.getChatPartner()))
            folk.setChat(null, 0);
        this.folk.setAction(TownsfolkEntity.Action.IDLE);
        this.folk.getNavigation().stop();
        this.partner = null;
        this.talkTimer = 0;
        this.approachTimer = 0;
    }
}
