package com.eli.townsfolk.entity.ai.guard;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.animal.horse.AbstractHorse;

/** Handles combat while the guard is riding a mount. */
public final class MountedAttackGoal extends TownsfolkGoal {
    private static final double CHARGE_TO = 1.6;
    private static final double GIVE_UP = 40.0;
    private int swingCooldown;
    private int repath;
    private int chasing;
    private long pauseUntil;

    public MountedAttackGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.folk.getProfession() == Profession.GUARD && !this.folk.isChild()) {
            if (this.folk.getVehicle() instanceof AbstractHorse horse && horse.isAlive()) {
                LivingEntity target = this.folk.getTarget();
                if (target == null
                        || !target.isAlive()
                        || target instanceof net.minecraft.world.entity.monster.Creeper
                        || GuardKit.useBow(folk, target)) {
                    return false;
                } else {
                    return this.folk.tickCount < this.pauseUntil
                            ? false
                            : target.distanceToSqr(this.folk) < 1600.0 && this.chasing < 600;
                }
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    @Override
    public boolean canContinueToUse() {
        return this.canUse();
    }

    @Override
    public void start() {
        GuardKit.ready(folk, false);
        this.repath = 0;
        this.swingCooldown = 0;
        this.chasing = 0;
        this.folk.setWorkStatus(
                Text.t("text.townsfolk.mountedattackgoal.riding_down_s.f8d532", this.name()));
    }

    private Component name() {
        LivingEntity target = this.folk.getTarget();
        return target == null
                ? Text.t("text.townsfolk.mountedattackgoal.trouble.bee38f")
                : target.getType().getDescription();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        LivingEntity target = this.folk.getTarget();
        if (target != null && this.folk.getVehicle() instanceof AbstractHorse horse) {
            this.folk.getLookControl().setLookAt(target, 30.0F, 30.0F);
            horse.getLookControl().setLookAt(target, 30.0F, 30.0F);
            double offset = this.folk.getBbWidth() * 2.0 + target.getBbWidth() + 1.6;
            double distanceSquared = this.folk.distanceToSqr(target);
            this.chasing++;
            if (this.swingCooldown > 0) {
                this.swingCooldown--;
            }

            if (distanceSquared <= offset * offset
                    && this.folk.getSensing().hasLineOfSight(target)) {
                this.chasing = 0;
                if (this.swingCooldown <= 0) {
                    this.folk.swing(InteractionHand.MAIN_HAND);
                    if (this.folk.doHurtTarget(target))
                        GuardKit.wear(folk, net.minecraft.world.entity.EquipmentSlot.MAINHAND, 1);
                    this.swingCooldown = 20;
                }
            }

            if (--this.repath <= 0) {
                this.repath = 8;
                BlockPos position = target.blockPosition();
                if (distanceSquared > 2.5600000000000005) {
                    horse.getNavigation()
                            .moveTo(
                                    position.getX() + 0.5,
                                    position.getY(),
                                    position.getZ() + 0.5,
                                    2.6);
                } else {
                    horse.getNavigation().stop();
                }
            }
        }
    }

    @Override
    public void stop() {
        GuardKit.prepareForSupply(folk);
        if (this.folk.getVehicle() instanceof AbstractHorse horse) {
            horse.getNavigation().stop();
        }

        if (this.chasing >= 600) {
            this.folk.setTarget(null);
            this.pauseUntil = this.folk.tickCount + 600;
        }

        this.chasing = 0;
        this.folk.setWorkStatus(Component.empty());
    }
}
