package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.production.IndustryRecipes;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import net.minecraft.world.item.ItemStack;

/** Finds a suitable tool when a resident cannot continue an assigned task. */
public final class AcquireToolGoal extends TownsfolkGoal {
    private final ToolKind kind;
    private long retryAt;

    public AcquireToolGoal(TownsfolkEntity folk, ToolKind kind) {
        super(folk);
        this.kind = kind;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean replacement(ItemStack stack) {
        return kind.matches(stack) && !IndustryRecipes.worn(stack);
    }

    @Override
    public boolean canUse() {
        if (phase() != Schedule.Activity.WORK
                || folk.isSleeping()
                || folk.isIll()
                || folk.isJailed()
                || village() == null
                || level().getGameTime() < retryAt
                || replacement(folk.getTool())) return false;
        retryAt = level().getGameTime() + 120;
        if (folk.inventoryHas(this::replacement)) return true;
        if (folk.hasTool() && RepairEquipmentGoal.canFindService(folk, folk.getTool(), false))
            return false;
        if (!folk.hasTool() || WorkSupplies.room(folk.inventory, folk.getTool())) {
            FetchSupplyGoal.request(folk, this::replacement, 1, false);
        }
        folk.setWorkStatus(Text.t("village.economy.needs_tool", kind.displayName));
        folk.think(Thought.NEEDS_TOOL, 180);
        return false;
    }

    @Override
    public void start() {
        ItemStack replacement = folk.takeFromInventory(this::replacement, 1);
        if (!replacement.isEmpty()) {
            if (village() != null) village().economy.useForWork(folk, replacement);
            folk.setTool(replacement);
            folk.clearThought(Thought.NEEDS_TOOL);
        }
    }

    @Override
    public boolean canContinueToUse() {
        return false;
    }
}
