package com.eli.townsfolk.entity.ai.guard;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.Items;

/** Close combat uses the actual issued weapon, including an archer's reserve sword. */
public final class GuardMeleeGoal extends MeleeAttackGoal {
    private final TownsfolkEntity guard;

    public GuardMeleeGoal(TownsfolkEntity guard) {
        super(guard, 1.15, true);
        this.guard = guard;
    }

    private boolean closeCombat() {
        LivingEntity target = guard.getTarget();
        return target != null
                && !guard.isPassenger()
                && !(target instanceof Creeper)
                && !GuardKit.useBow(guard, target);
    }

    @Override
    public boolean canUse() {
        return closeCombat() && super.canUse();
    }

    @Override
    public boolean canContinueToUse() {
        return closeCombat() && super.canContinueToUse();
    }

    @Override
    public void start() {
        GuardKit.ready(guard, false);
        guard.setWorkStatus(Text.t("village.watch.fight"));
        super.start();
    }

    @Override
    protected boolean canPerformAttack(LivingEntity target) {
        return super.canPerformAttack(target)
                || isTimeToAttack()
                        && guard.getMainHandItem().is(ModItems.SPEAR.get())
                        && guard.distanceToSqr(target) <= 9
                        && guard.getSensing().hasLineOfSight(target);
    }

    @Override
    protected void checkAndPerformAttack(LivingEntity target) {
        if (canPerformAttack(target)) {
            guard.stopUsingItem();
            resetAttackCooldown();
            guard.swing(InteractionHand.MAIN_HAND);
            if (guard.doHurtTarget(target)) GuardKit.wear(guard, EquipmentSlot.MAINHAND, 1);
        } else if (guard.getOffhandItem().is(Items.SHIELD)
                && !guard.isUsingItem()
                && (getTicksUntilNextAttack() > 5 || guard.distanceToSqr(target) > 9)) {
            guard.startUsingItem(InteractionHand.OFF_HAND);
        }
    }

    @Override
    public void stop() {
        guard.stopUsingItem();
        GuardKit.prepareForSupply(guard);
        guard.setWorkStatus(Component.empty());
        super.stop();
    }
}
