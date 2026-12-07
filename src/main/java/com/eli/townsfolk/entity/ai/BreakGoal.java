package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.social.SocialiseGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import org.jspecify.annotations.Nullable;

/** Pauses normal work during the resident's scheduled break. */
public final class BreakGoal extends TownsfolkGoal {
    private @Nullable BlockPos spot;
    private @Nullable BlockPos chair;
    private @Nullable Building venue;
    private int retry;
    private int linger;
    private @Nullable Component lunch;

    private boolean colleagues(TownsfolkEntity peer) {
        if (village() == null) return false;
        var a = village().farms.get(folk.getUUID());
        var b = village().farms.get(peer.getUUID());
        return a != null && b != null && a.building() == b.building();
    }

    private void lunchWith(TownsfolkEntity peer) {
        if (lunch != null || folk.getHunger() >= 78 || !colleagues(peer)) return;
        var serving =
                folk.takeFromInventory(
                        stack ->
                                EatGoal.carriedMeal(stack)
                                        && !com.eli.townsfolk.component.ModComponents.isMarked(
                                                stack),
                        1);
        if (serving.isEmpty()) return;
        var food = serving.get(net.minecraft.core.component.DataComponents.FOOD);
        folk.feed(food == null ? 3 : food.nutrition());
        com.eli.townsfolk.village.community.ResidentHabits.ate(folk, serving);
        lunch = Text.t("village.lodging.colleague", peer.getFolkName());
        folk.setWorkStatus(lunch);
        level().sendParticles(
                        new net.minecraft.core.particles.ItemParticleOption(
                                ParticleTypes.ITEM, serving),
                        folk.getX(),
                        folk.getEyeY() - .2,
                        folk.getZ(),
                        5,
                        .15,
                        .1,
                        .15,
                        .05);
        playSound(net.minecraft.sounds.SoundEvents.GENERIC_EAT, .5F, 1F);
    }

    public BreakGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        if (this.phase() != Schedule.Activity.BREAK || this.folk.isHungry()) {
            return false;
        }

        if (!this.folk.isSleeping() && !this.folk.isChatting()) {
            Profession profession = this.folk.getProfession();
            if (profession != Profession.TAVERN_KEEPER
                    && profession != Profession.CHEF
                    && profession != Profession.BARD
                    && (profession != Profession.GUARD
                            || !com.eli.townsfolk.village.work.ResidentRoutine.guardOnDuty(folk))) {
                Village village = this.village();
                if (village == null) {
                    return false;
                }

                this.retry = 60;
                this.spot = this.gatheringSpot(village);
                if (this.spot == null) {
                    return false;
                }

                this.linger =
                        Schedule.remaining(
                                this.folk.level().getDayTime(), village.workStart, village.workEnd);
                return true;
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    private @Nullable BlockPos gatheringSpot(Village village) {
        this.chair = null;
        BlockPos chair = this.nearbyChair(village);
        if (chair != null) {
            this.chair = chair;
            return chair;
        }

        // Getting food is EatGoal's job. A break without a seat can be taken here.
        this.venue = null;
        return this.folk.blockPosition();
    }

    private @Nullable BlockPos nearbyChair(Village village) {
        if (this.folk.getRandom().nextFloat() > 0.85F) {
            return null;
        }

        Building venue = null;
        double bestDistance = Double.MAX_VALUE;

        for (Building building : village.buildings.values()) {
            if (!building.seats.isEmpty()
                    && (!Village.isFamilyHome(building.type)
                            || village.homeOf(folk.getUUID()) == building)
                    && building.type != BuildingType.KITCHEN
                    && building.type != BuildingType.GUARD_KITCHEN
                    && !com.eli.townsfolk.village.hospitality.LeisurePlaces.venue(building.type)) {
                double distanceSquared = building.center().distSqr(this.folk.blockPosition());
                if (distanceSquared < bestDistance && distanceSquared < 256.0) {
                    bestDistance = distanceSquared;
                    venue = building;
                }
            }
        }

        if (venue != null) {
            BlockPos pos = SitGoal.freeChair(this.folk, venue);
            if (pos != null) {
                this.venue = venue;
                return pos;
            }
        }

        return null;
    }

    @Override
    public boolean canContinueToUse() {
        return this.phase() == Schedule.Activity.BREAK
                && this.linger > 0
                && this.spot != null
                && !this.folk.isSleeping()
                && !this.folk.isHungry();
    }

    @Override
    public void start() {
        this.resetStuck();
        this.folk.setWorking(false);
        if (this.chair != null) this.walkTo(this.chair, 0.58);
        else this.folk.getNavigation().stop();
    }

    @Override
    public void tick() {
        this.linger--;
        if (this.spot != null) {
            boolean enabled =
                    this.chair != null
                            && SitGoal.tryTakeSeat(
                                    this.folk, this.chair, TownsfolkEntity.Action.SIT);
            boolean enabled2 = enabled || this.chair == null && this.isNearFlat(this.spot, 4.0);
            if (!enabled && this.chair != null && this.isNearFlat(this.chair, 1.4)) {
                this.walkTo(this.chair, 0.4);
            }

            if (enabled2) {
                if (!enabled) {
                    this.folk.getNavigation().stop();
                }

                if (folk.getChatPartner() != null
                        && level().getEntity(folk.getChatPartner()) instanceof TownsfolkEntity peer
                        && SocialiseGoal.together(folk, peer, 3)) {
                    folk.getLookControl().setLookAt(peer, 30, 25);
                    lunchWith(peer);
                } else if (lunch != null && lunch.equals(folk.getWorkStatus()))
                    folk.setWorkStatus(Component.empty());
                if (this.linger % 120 == 0) {
                    if (folk.canStartChat()
                            && SocialiseGoal.free(folk)
                            && !com.eli.townsfolk.village.community.VillageMeetingPlace
                                    .busyApproach(folk)) {
                        var companions =
                                level().getEntitiesOfClass(
                                                TownsfolkEntity.class,
                                                folk.getBoundingBox().inflate(3),
                                                p ->
                                                        p != folk
                                                                && p.isChild() == folk.isChild()
                                                                && p.getVillage() == village()
                                                                && p.canStartChat()
                                                                && p.activeGoal(BreakGoal.class)
                                                                && SocialiseGoal.free(p)
                                                                && SocialiseGoal.together(
                                                                        folk, p, 3)
                                                                && !com.eli.townsfolk.village
                                                                        .community
                                                                        .VillageMeetingPlace
                                                                        .busyApproach(p));
                        companions.sort(
                                java.util.Comparator.comparingInt(p -> colleagues(p) ? 0 : 1));
                        for (var peer : companions) {
                            folk.setChat(peer.getUUID(), 100);
                            peer.setChat(folk.getUUID(), 100);
                            folk.addFriendship(peer.getUUID(), 1);
                            peer.addFriendship(folk.getUUID(), 1);
                            if (village() != null) village().meetings.invite(level(), folk, peer);
                            break;
                        }
                    }
                    this.folk.addHappiness(2);
                    this.level()
                            .sendParticles(
                                    ParticleTypes.HAPPY_VILLAGER,
                                    this.folk.getX(),
                                    this.folk.getY() + 1.8,
                                    this.folk.getZ(),
                                    2,
                                    0.3,
                                    0.2,
                                    0.3,
                                    0.0);
                }

                if (this.linger % 300 == 0) {
                    Village town = this.village();
                    if (town != null) {
                        this.spot = this.gatheringSpot(town);
                    }

                    if (this.chair != null) this.walkTo(this.chair, 0.45);
                }
            } else {
                if (this.folk.getNavigation().isDone() || this.checkStuck(80)) {
                    if (this.spot == null
                            || !this.walkTo(this.spot, 0.58)
                            || this.stuckTicks > 240) {
                        this.spot = null;
                        this.retry = 200;
                    }

                    this.resetStuck();
                }
            }
        }
    }

    @Override
    public void stop() {
        if (lunch != null && lunch.equals(folk.getWorkStatus()))
            folk.setWorkStatus(Component.empty());
        lunch = null;
        SitGoal.standUp(this.folk);
        this.folk.getNavigation().stop();
        this.spot = null;
        this.chair = null;
        this.venue = null;
        this.retry = 40;
    }
}
