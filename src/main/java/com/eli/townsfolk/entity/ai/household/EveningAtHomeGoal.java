package com.eli.townsfolk.entity.ai.household;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.social.SocialiseGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.community.VillageMeetingPlace;
import com.eli.townsfolk.village.work.ResidentRoutine;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import org.jspecify.annotations.Nullable;

/** Brings residents home for household activities before sleep. */
public final class EveningAtHomeGoal extends TownsfolkGoal {
    private @Nullable Building home;
    private @Nullable BlockPos chair;
    private @Nullable BlockPos spot;
    private int stay;
    private int retry;

    public EveningAtHomeGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        if (this.isEvening() && !this.folk.isSleeping()) {
            if (!ResidentRoutine.essentialDuty(folk)) {
                Village village = this.village();
                if (village == null) {
                    return false;
                } else {
                    BlockPos homeBed = this.folk.getHomeBed();
                    if (homeBed == null) {
                        return false;
                    } else {
                        this.home = village.homeForBed(this.folk.getUUID(), homeBed);
                        if (this.home == null) {
                            this.retry = 600;
                            return false;
                        } else if (this.folk.getRandom().nextFloat() > this.homeliness(village)) {
                            this.retry = 300;
                            return false;
                        } else {
                            this.chair = SitGoal.freeChair(this.folk, this.home);
                            this.spot =
                                    this.chair != null
                                            ? this.chair
                                            : VillageMeetingPlace.atHome(
                                                    level(), home, folk.getHomeBed());
                            this.stay = 700 + this.folk.getRandom().nextInt(700);
                            return true;
                        }
                    }
                }
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    private float homeliness(Village village) {
        if (!village.hasVenue()) {
            return 0.9F;
        }

        float factor = this.folk.isChild() ? 0.6F : 0.45F;
        if (this.folk.getPurse() < 100) {
            factor += 0.3F;
        }

        if (this.folk.getHappiness() > 80) {
            factor -= 0.1F;
        }

        return Math.min(0.95F, factor);
    }

    @Override
    public boolean canContinueToUse() {
        return this.stay > 0
                && this.home != null
                && !this.folk.isSleeping()
                && this.isEvening()
                && !ResidentRoutine.goHome(this.folk)
                && !ResidentRoutine.essentialDuty(folk);
    }

    @Override
    public void start() {
        this.resetStuck();
        this.walkTo(this.spot, 0.55);
    }

    @Override
    public void tick() {
        this.stay--;
        if (this.home != null && this.spot != null) {
            boolean enabled =
                    this.chair != null
                            && SitGoal.tryTakeSeat(
                                    this.folk, this.chair, TownsfolkEntity.Action.SIT);
            if (!enabled
                    && (this.chair != null
                            || !home.ownsPointsAt(folk.blockPosition())
                            || !isNear(spot, 2.4)
                            || VillageMeetingPlace.inPassage(folk))) {
                if (this.folk.getNavigation().isDone() || this.checkStuck(100)) {
                    if (!this.walkTo(this.spot, 0.55) || this.stuckTicks > 300) {
                        if (this.chair != null) {
                            this.chair = null;
                            this.spot =
                                    VillageMeetingPlace.atHome(level(), home, folk.getHomeBed());
                            this.resetStuck();
                            this.walkTo(this.spot, 0.55);
                            return;
                        }

                        this.stay = 0;
                    }

                    this.resetStuck();
                }
            } else {
                if (!enabled) {
                    this.folk.getNavigation().stop();
                }

                if (this.stay % 120 == 0) {
                    this.folk.addHappiness(enabled ? 3 : 2);
                    this.mingle();
                }

                if (!enabled && this.stay % 260 == 0) {
                    this.chair = SitGoal.freeChair(this.folk, this.home);
                    this.spot =
                            this.chair != null
                                    ? this.chair
                                    : VillageMeetingPlace.atHome(level(), home, folk.getHomeBed());
                    this.walkTo(this.spot, 0.45);
                }
            }
        }
    }

    private void mingle() {
        if (home == null || !folk.canStartChat() || !SocialiseGoal.free(folk)) return;
        var company =
                level().getEntitiesOfClass(
                                TownsfolkEntity.class,
                                folk.getBoundingBox().inflate(3),
                                peer ->
                                        peer.getVillage() == village()
                                                && peer.canStartChat()
                                                && SocialiseGoal.free(peer)
                                                && peer.activeGoal(EveningAtHomeGoal.class)
                                                && home.ownsPointsAt(peer.blockPosition())
                                                && (peer.isRelatedTo(folk)
                                                        || peer.getUUID().equals(folk.getSpouse())
                                                        || peer.friendship(folk.getUUID()) > 0
                                                                && folk.friendship(peer.getUUID())
                                                                        > 0)
                                                && SocialiseGoal.together(folk, peer, 3));
        if (company.isEmpty()) return;
        var peer = company.get(folk.getRandom().nextInt(company.size()));
        folk.getLookControl().setLookAt(peer, 30, 30);
        peer.getLookControl().setLookAt(folk, 30, 30);
        folk.setChat(peer.getUUID(), 100);
        peer.setChat(folk.getUUID(), 100);
        folk.addFriendship(peer.getUUID(), 1);
        peer.addFriendship(folk.getUUID(), 1);
        village().meetings.invite(level(), folk, peer);
        level().sendParticles(
                        ParticleTypes.HAPPY_VILLAGER,
                        folk.getX(),
                        folk.getY() + 1.8,
                        folk.getZ(),
                        1,
                        .3,
                        .2,
                        .3,
                        0);
    }

    @Override
    public void stop() {
        SitGoal.standUp(this.folk);
        this.folk.getNavigation().stop();
        this.home = null;
        this.chair = null;
        this.spot = null;
        this.retry = 200;
    }
}
