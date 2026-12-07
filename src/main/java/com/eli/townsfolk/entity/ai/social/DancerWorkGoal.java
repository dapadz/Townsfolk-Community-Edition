package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.economy.TavernAccount;
import com.eli.townsfolk.village.hospitality.Hospitality;
import com.eli.townsfolk.village.work.ResidentRoutine;
import java.util.EnumSet;
import net.minecraft.core.particles.ParticleTypes;

/** Coordinates dancing at a performance venue. */
public final class DancerWorkGoal extends TownsfolkGoal {
    private Building tavern;
    private int retry, ticks;

    public DancerWorkGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (--retry > 0) return false;
        retry = 100;
        if (village() == null
                || folk.isSleeping()
                || folk.isIll()
                || folk.isJailed()
                || folk.isUnderArrest()
                || folk.getHunger() < 12
                || Events.excusedFromWork(folk)) return false;
        tavern = com.eli.townsfolk.village.building.ProfessionBuildings.workplace(this.folk);
        return tavern != null
                && performingHours()
                && !level().getEntitiesOfClass(TownsfolkEntity.class, tavern.aabb(), this::guest)
                        .isEmpty();
    }

    private boolean performingHours() {
        return village() != null
                && village().buildings.get(tavern.framePos.asLong()) == tavern
                && tavern.venuePolicy.events()
                && ResidentRoutine.venueOpen(level().getDayTime(), village(), tavern.type);
    }

    @Override
    public void start() {
        ticks = 0;
        startTrip();
    }

    @Override
    public boolean canContinueToUse() {
        return performingHours()
                && !ResidentRoutine.dayOff(folk)
                && !folk.isSleeping()
                && folk.getHunger() >= 8
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && ticks < 1200;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        ticks++;
        if (!tavern.contains(folk.blockPosition())) {
            if (!continueTrip(() -> walkInto(tavern, .65))) ticks = 1200;
            return;
        }
        folk.getNavigation().stop();
        folk.setAction(TownsfolkEntity.Action.DANCE);
        folk.setWorkStatus(Text.t("text.townsfolk.services.dancing"));
        if (ticks % 200 == 0) {
            for (TownsfolkEntity guest :
                    level().getEntitiesOfClass(TownsfolkEntity.class, tavern.aabb(), this::guest)) {
                guest.addHappiness(2);
                tavern.tavern.performance(level(), tavern, folk, guest, 2);
                level().sendParticles(
                                ParticleTypes.NOTE,
                                guest.getX(),
                                guest.getY() + 2,
                                guest.getZ(),
                                1,
                                .2,
                                .1,
                                .2,
                                0);
            }
            folk.addXp(4);
        }
    }

    private boolean guest(TownsfolkEntity folk) {
        return folk != this.folk
                && folk.isAlive()
                && !folk.isSleeping()
                && TavernAccount.rate(folk.getProfession()) == 0
                && tavern.contains(Hospitality.place(folk));
    }

    @Override
    public void stop() {
        folk.setAction(TownsfolkEntity.Action.IDLE);
        folk.getNavigation().stop();
        retry = 100;
    }
}
