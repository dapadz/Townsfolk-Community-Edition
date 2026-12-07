package com.eli.townsfolk.entity.ai.nav;

import com.eli.townsfolk.TownsfolkTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.JumpControl;
import net.minecraft.world.level.block.FenceGateBlock;

/** Vanilla MoveControl attempts a jump even when only a side panel occupies the current block. */
public final class PassageJumpControl extends JumpControl {
    private final Mob walker;

    public PassageJumpControl(Mob walker) {
        super(walker);
        this.walker = walker;
    }

    @Override
    public void jump() {
        if (walker.onGround()
                && walker.getMoveControl().getWantedY() <= walker.getY() + walker.maxUpStep()) {
            var feet = walker.level().getBlockState(walker.blockPosition());
            // A narrow post can occupy the same cell even during a pathless step back into the
            // aisle.
            if (feet.is(TownsfolkTags.VINEYARD_ROWS)) return;
            if (walker.getNavigation().isInProgress()
                    && (Passages.verticalPanel(feet) || feet.getBlock() instanceof FenceGateBlock))
                return;
        }
        super.jump();
    }
}
