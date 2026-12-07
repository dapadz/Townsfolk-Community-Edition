package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.TownsfolkEntity;
import java.util.EnumSet;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.player.Player;

/** Turns a trading resident toward the player using the trade interface. */
public final class FaceTradingPlayerGoal extends TownsfolkGoal {
    public FaceTradingPlayerGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.LOOK, Flag.MOVE, Flag.JUMP));
    }

    @Override
    public boolean canUse() {
        Player tradingPlayer = this.folk.getTradingPlayer();
        if (tradingPlayer != null && tradingPlayer.isAlive()) {
            if (this.folk.distanceToSqr(tradingPlayer) > 25.0) {
                this.folk.setTradingPlayer(null);
                return false;
            } else {
                return true;
            }
        } else {
            return false;
        }
    }

    @Override
    public void start() {
        this.folk.getNavigation().stop();
    }

    @Override
    public void tick() {
        Player tradingPlayer = this.folk.getTradingPlayer();
        if (tradingPlayer != null) {
            this.folk.getLookControl().setLookAt(tradingPlayer);
        }
    }
}
