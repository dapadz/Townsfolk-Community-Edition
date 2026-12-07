package com.eli.townsfolk.entity.ai.trade;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.economy.VillageEconomy.Quote;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * Only buyers already standing at the counter count. A stalled path can delay a neighbour by at
 * most two seconds.
 */
public final class CounterQueue {
    private Component previous, waiting;
    private int ticks;

    public boolean pause(TownsfolkEntity buyer, Quote order) {
        var village = buyer.getVillage();
        if (village == null
                || order == null
                || buyer.getHunger() < 20
                || ticks >= 40
                || !order.chest().closerToCenterThan(buyer.position(), 4.5)) {
            resume(buyer);
            return false;
        }
        int place = village.economy.queuePlace((ServerLevel) buyer.level(), buyer.getUUID(), order);
        if (place == 1 && (ticks == 0 || ticks >= 12)) {
            resume(buyer);
            return false;
        }
        if (waiting == null) previous = buyer.getWorkStatus();
        waiting = Text.t("village.lodging.queue", place);
        buyer.setWorkStatus(waiting);
        buyer.getNavigation().stop();
        buyer.getLookControl()
                .setLookAt(
                        order.chest().getX() + .5,
                        order.chest().getY() + .5,
                        order.chest().getZ() + .5);
        ticks++;
        return true;
    }

    private void resume(TownsfolkEntity buyer) {
        if (waiting != null && waiting.equals(buyer.getWorkStatus())) buyer.setWorkStatus(previous);
        previous = waiting = null;
    }

    public void reset(TownsfolkEntity buyer) {
        resume(buyer);
        ticks = 0;
    }
}
