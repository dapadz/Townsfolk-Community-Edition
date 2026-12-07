package com.eli.townsfolk.entity.ai.trade;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.economy.Bank;
import com.eli.townsfolk.village.health.Hospital;
import java.util.EnumSet;
import net.minecraft.network.chat.Component;

/**
 * A planned treatment can require cash before the patient rests. Routine deposits wait for
 * daylight.
 */
public final class BankVisitGoal extends TownsfolkGoal {
    private static final double REACH = 2.5;
    private final boolean medical;
    private final Component status = Text.t("village.bank.visit");
    private Bank.Desk desk;
    private long retryAt;

    public BankVisitGoal(TownsfolkEntity folk, boolean medical) {
        super(folk);
        this.medical = medical;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean available() {
        return !folk.isChild()
                && !folk.isSleeping()
                && !folk.isUnderArrest()
                && !folk.isJailed()
                && !folk.services.onDelivery
                && folk.getTradingPlayer() == null
                && !folk.isLeaving()
                && !Hospital.urgent(folk)
                && village() != null
                && (medical
                        ? Hospital.medicalCost(folk) > folk.spendable()
                        : !Hospital.onLeave(folk));
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < retryAt) return false;
        retryAt = now + (medical ? 40 : 200) + Math.floorMod(folk.getId(), 31);
        if (!available() || !medical && Math.floorMod(level().getDayTime(), 24000L) >= 12000L)
            return false;
        desk = Bank.visitDesk(folk, medical, REACH);
        if (desk == null && NavigationTargets.deferred(folk)) retryAt = now + 10;
        return desk != null;
    }

    @Override
    public void start() {
        startTrip();
        folk.setWorkStatus(status);
        if (desk.route() != null)
            continueTrip(() -> roadNavigation().followInteraction(desk.route(), .65));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return desk != null && available();
    }

    @Override
    public void tick() {
        if (desk == null) return;
        if (NavigationTargets.atInteraction(folk, desk.lectern(), desk.bank(), REACH)) {
            if (Bank.visitCounter(folk, medical, desk, REACH))
                retryAt = level().getGameTime() + (medical ? 100 : 4000);
            desk = null;
        } else if (!continueTrip(() -> approachForTrip(desk.lectern(), desk.bank(), REACH, .65)))
            desk = null;
    }

    @Override
    public void stop() {
        roadNavigation().stop();
        if (folk.getWorkStatus().equals(status)) folk.setWorkStatus(Component.empty());
        desk = null;
    }
}
