package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import java.util.EnumSet;
import net.minecraft.network.chat.Component;

/** Walk to the registry. VillageHiring signs contracts after the entity tick. */
public final class ApplyForWorkGoal extends TownsfolkGoal {
    private long retryAt;
    private int misses;

    public ApplyForWorkGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        Village village = village();
        return village != null && village.hiring.walksToHall(folk.getUUID());
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void start() {
        SitGoal.standUp(folk);
        retryAt = 0;
        misses = 0;
        resetStuck();
        folk.setWorkStatus(Text.t("village.hiring.walking"));
    }

    @Override
    public void tick() {
        Village village = village();
        if (village == null) return;
        Building hall = village.townHall();
        if (hall == null) return;
        if (hall.contains(folk.blockPosition())) {
            roadNavigation().stop();
            return;
        }
        long now = level().getGameTime();
        if (now < retryAt) return;
        if ((roadNavigation().isInProgress() || roadNavigation().finishInteractionApproach())
                && !checkStuck(120)) return;
        retryAt = now + 30 + Math.floorMod(folk.getId(), 15);
        if (walkInto(hall, .68)) {
            resetStuck();
            misses = 0;
        } else if (!NavigationTargets.deferred(folk) && ++misses >= 2) {
            village.hiring.cancel(folk.getUUID(), now);
        }
    }

    @Override
    public void stop() {
        roadNavigation().stop();
        folk.setWorkStatus(Component.empty());
    }
}
