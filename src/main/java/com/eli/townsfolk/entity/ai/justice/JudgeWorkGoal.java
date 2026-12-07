package com.eli.townsfolk.entity.ai.justice;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

/** Work at the assigned lectern. Each hearing takes one action and is revalidated by the docket. */
public final class JudgeWorkGoal extends AbstractWorkGoal {
    public JudgeWorkGoal(TownsfolkEntity folk) {
        super(folk, Profession.JUDGE);
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        if (!ProfessionBuildings.equipped(level(), workplace)) {
            folk.setWorkStatus(ProfessionBuildings.missing(workplace));
            return null;
        }
        return ProfessionBuildings.station(level(), workplace, s -> s.is(Blocks.LECTERN));
    }

    @Override
    protected boolean depositWhenIdle() {
        return false;
    }

    @Override
    protected boolean requiresExactApproach(BlockPos target) {
        return true;
    }

    @Override
    protected int xpPerAction() {
        return 0;
    }

    @Override
    protected int duration() {
        folk.setWorkStatus(
                Text.t(
                        village() != null && village().justice.hasHearings()
                                ? "village.justice.review"
                                : "village.justice.records"));
        return 50;
    }

    @Override
    protected void performAction(BlockPos pos) {
        if (village() != null
                && workplace != null
                && village().justice.review(level(), folk, workplace)) folk.addXp(10);
    }
}
