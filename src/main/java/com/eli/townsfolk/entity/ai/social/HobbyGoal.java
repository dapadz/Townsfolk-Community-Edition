package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Hobby;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import org.jspecify.annotations.Nullable;

/** Gives a resident time to pursue a personal interest outside work. */
public final class HobbyGoal extends TownsfolkGoal {
    private @Nullable BlockPos spot;
    private @Nullable BlockPos chair;
    private @Nullable TownsfolkEntity companion;
    private int stay;
    private int retry;

    public HobbyGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        if (this.folk.isChild()
                || this.folk.isSleeping()
                || this.folk.isHungry()
                || this.folk.isChatting()) {
            return false;
        }

        if (this.phase().isSocial() && !this.isNighttime()) {
            Village village = this.village();
            if (village == null) {
                return false;
            } else if (this.folk.getRandom().nextFloat() > 0.35F) {
                this.retry = 600;
                return false;
            } else {
                this.spot = this.destination(village);
                if (this.spot == null) {
                    this.retry = 900;
                    return false;
                } else {
                    this.companion = this.findCompanion(village);
                    this.chair = SitGoal.freeChairNearby(this.folk, 8, this.spot);
                    this.stay = 500 + this.folk.getRandom().nextInt(700);
                    return true;
                }
            }
        } else {
            return false;
        }
    }

    private @Nullable BlockPos destination(Village village) {
        Hobby hobby = this.folk.getHobby();
        if (hobby.place != null) {
            Building nearest = village.nearest(hobby.place, this.folk.blockPosition());
            if (nearest != null
                    && !com.eli.townsfolk.village.hospitality.LeisurePlaces.venue(nearest.type)) {
                return nearest.type.enclosed ? nearest.insidePos() : nearest.center();
            }
        }

        BlockPos favouritePlace = this.folk.getFavouritePlace();
        if (favouritePlace != null) {
            Building building = village.buildings.get(favouritePlace.asLong());
            if (building != null
                    && !com.eli.townsfolk.village.hospitality.LeisurePlaces.venue(building.type)) {
                return building.type.enclosed ? building.insidePos() : building.center();
            }
        }

        return village.center();
    }

    private @Nullable TownsfolkEntity findCompanion(Village village) {
        UUID favouritePerson = this.folk.getFavouritePerson();
        if (favouritePerson == null) {
            return null;
        }

        for (TownsfolkEntity resident : village.residents()) {
            if (resident != this.folk
                    && resident.isAlive()
                    && favouritePerson.equals(resident.getUUID())
                    && resident.distanceToSqr(this.folk) < 4096.0) {
                return resident;
            }
        }

        return null;
    }

    @Override
    public boolean canContinueToUse() {
        return this.stay > 0
                && this.spot != null
                && !this.folk.isSleeping()
                && !this.folk.isHungry()
                && this.phase().isSocial();
    }

    @Override
    public void start() {
        this.resetStuck();
        this.folk.setWorkStatus(this.folk.getHobby().blurb);
        this.walkTo(this.chair != null ? this.chair : this.spot, 0.5);
    }

    @Override
    public void tick() {
        this.stay--;
        if (this.spot != null) {
            boolean enabled =
                    this.chair != null
                            && SitGoal.tryTakeSeat(
                                    this.folk, this.chair, TownsfolkEntity.Action.SIT);
            if (!enabled && !this.isNear(this.spot, 5.0)) {
                if (this.folk.getNavigation().isDone() || this.checkStuck(100)) {
                    if (!this.walkTo(this.chair != null ? this.chair : this.spot, 0.5)
                            || this.stuckTicks > 240) {
                        if (this.chair != null) {
                            this.chair = null;
                            this.resetStuck();
                            this.walkTo(this.spot, 0.5);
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

                if (this.companion != null
                        && !companion.isSleeping()
                        && SocialiseGoal.together(folk, companion, 5)) {
                    this.lookAt(this.companion.blockPosition());
                    if (this.stay % 200 == 0) {
                        this.folk.addFriendship(this.companion.getUUID(), 1);
                        this.companion.addFriendship(this.folk.getUUID(), 1);
                        this.folk.addHappiness(2);
                    }
                }

                if (this.stay % 120 == 0) {
                    this.folk.addHappiness(3);
                    this.level()
                            .sendParticles(
                                    ParticleTypes.HAPPY_VILLAGER,
                                    this.folk.getX(),
                                    this.folk.getY() + 1.6,
                                    this.folk.getZ(),
                                    2,
                                    0.3,
                                    0.3,
                                    0.3,
                                    0.0);
                }
            }
        }
    }

    @Override
    public void stop() {
        SitGoal.standUp(this.folk);
        this.folk.getNavigation().stop();
        this.folk.setWorkStatus(Component.empty());
        this.spot = null;
        this.chair = null;
        this.companion = null;
        this.retry = 1200;
    }
}
