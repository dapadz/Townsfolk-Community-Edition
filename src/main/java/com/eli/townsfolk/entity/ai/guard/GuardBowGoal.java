package com.eli.townsfolk.entity.ai.guard;

import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.economy.MunicipalSupply;
import com.eli.townsfolk.village.security.VillageWatch;
import java.util.EnumSet;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Fire only across a clear lane. A trained archer can switch to a real reserve sword. */
public final class GuardBowGoal extends Goal {
    private static final int DRAW_TICKS = 22;
    private final TownsfolkEntity guard;
    private int draw, seen, replan;

    public GuardBowGoal(TownsfolkEntity guard) {
        this.guard = guard;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        LivingEntity target = guard.getTarget();
        return target != null && target.isAlive() && GuardKit.useBow(guard, target);
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        if (guard.isPassenger()) guard.stopRiding();
        GuardKit.ready(guard, true);
        guard.setWorkStatus(Text.t("village.watch.fight"));
        draw = seen = replan = 0;
    }

    @Override
    public void stop() {
        guard.stopUsingItem();
        GuardKit.prepareForSupply(guard);
        guard.getNavigation().stop();
        guard.setWorkStatus(Component.empty());
    }

    @Override
    public void tick() {
        LivingEntity enemy = guard.getTarget();
        if (enemy == null || !GuardKit.bow(guard.getMainHandItem())) return;
        double distance = guard.distanceToSqr(enemy);
        boolean visible = guard.getSensing().hasLineOfSight(enemy);
        seen = visible ? seen + 1 : 0;
        guard.getLookControl().setLookAt(enemy, 40, 40);
        double minimum = enemy instanceof Creeper ? 64 : 16;
        if (--replan <= 0) {
            replan = 8;
            if (distance < minimum) {
                Vec3 back =
                        guard.position()
                                .subtract(enemy.position())
                                .multiply(1, 0, 1)
                                .normalize()
                                .scale(5);
                guard.getNavigation()
                        .moveTo(guard.getX() + back.x, guard.getY(), guard.getZ() + back.z, 1.15);
            } else if (distance > 196 || !visible && !(enemy instanceof Creeper)) {
                guard.getNavigation().moveTo(enemy, 1.05);
            } else guard.getNavigation().stop();
        }
        if (!visible || distance > 24 * 24) {
            guard.stopUsingItem();
            draw = 0;
            return;
        }
        if (seen < 4) return;
        if (!guard.isUsingItem()) {
            guard.startUsingItem(InteractionHand.MAIN_HAND);
            draw = 0;
        } else if (++draw >= DRAW_TICKS) {
            if (!clearShot(enemy)) {
                // Step out from behind the shield line instead of shooting through a colleague.
                guard.getMoveControl().strafe(0, .45F);
                draw -= 5;
                return;
            }
            guard.stopUsingItem();
            loose(enemy);
            draw = 0;
        }
    }

    private boolean clearShot(LivingEntity enemy) {
        Vec3 start = guard.getEyePosition();
        Vec3 end = enemy.position().add(0, enemy.getBbHeight() * .45, 0);
        return guard.level()
                .getEntitiesOfClass(
                        LivingEntity.class,
                        new AABB(start, end).inflate(.5),
                        other ->
                                other != guard
                                        && other != enemy
                                        && other.isAlive()
                                        && !VillageWatch.threat(other)
                                        && other.getBoundingBox()
                                                .inflate(.35)
                                                .clip(start, end)
                                                .isPresent())
                .isEmpty();
    }

    private void loose(LivingEntity enemy) {
        if (!(guard.level() instanceof ServerLevel level)) return;
        ItemStack ammo = guard.takeFromInventory(MunicipalSupply.AMMO, 1);
        if (ammo.isEmpty()) return;
        Arrow arrow = new Arrow(level, guard, ammo, guard.getMainHandItem());
        double dx = enemy.getX() - guard.getX(), dz = enemy.getZ() - guard.getZ();
        double dy = enemy.getY(.45) - arrow.getY();
        float spread = Math.max(.6F, 4.5F - guard.getStat(Stat.AGILITY) * .32F);
        arrow.setBaseDamage(arrow.getBaseDamage() + guard.getLevel() * .15);
        arrow.shoot(dx, dy + Math.hypot(dx, dz) * .14, dz, 2.0F, spread);
        if (!level.addFreshEntity(arrow)) {
            guard.addToInventory(ammo);
            return;
        }
        if (guard.getVillage() != null) guard.getVillage().defense.shot(level);
        GuardKit.wear(guard, EquipmentSlot.MAINHAND, 1);
        level.playSound(
                null,
                guard.blockPosition(),
                SoundEvents.ARROW_SHOOT,
                SoundSource.NEUTRAL,
                1,
                1F / (guard.getRandom().nextFloat() * .4F + .8F));
        guard.swing(InteractionHand.MAIN_HAND);
    }
}
