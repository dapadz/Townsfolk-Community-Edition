package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.PetSitGoal;
import com.eli.townsfolk.village.security.VillageWatch;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Creeper;

/** Controls privately owned pets and mounts. City dogs follow a separate duty roster. */
public final class ResidentCompanions {
    private ResidentCompanions() {}

    public static void tick(TownsfolkEntity owner, long now) {
        if (owner.level().isClientSide) return;
        if (owner.lookup(owner.getPetId()) instanceof PathfinderMob pet) {
            double distance = pet.distanceToSqr(owner);
            boolean asleep =
                    owner.isSleeping() || ResidentRoutine.phase(owner) == Schedule.Activity.SLEEP;
            boolean rest = asleep && distance < 36;
            if (pet instanceof TamableAnimal animal) {
                if (now % 100 == 0) PetSitGoal.attach(animal);
                if (animal.isOrderedToSit() != rest) animal.setOrderedToSit(rest);
                if (animal.isInSittingPose() != rest) animal.setInSittingPose(rest);
            }
            if (asleep) {
                if (distance > 36 && pet.getNavigation().isDone())
                    pet.getNavigation().moveTo(owner, 1);
            } else if (distance > 1024) {
                pet.moveTo(owner.getX(), owner.getY(), owner.getZ(), pet.getYRot(), pet.getXRot());
            } else if (distance > 6 && pet.getNavigation().isDone())
                pet.getNavigation().moveTo(owner, 1.15);
            if (now % 200 == 0 && distance < 64) owner.addHappiness(1);
            var target = owner.getTarget();
            if (target != null
                    && pet.getTarget() == null
                    && distance < 576
                    && (owner.getProfession() != Profession.GUARD
                            || VillageWatch.threat(target) && !(target instanceof Creeper)))
                pet.setTarget(target);
        }
        if (!owner.services.onDelivery
                && owner.lookup(owner.getMountId()) instanceof AbstractHorse horse
                && owner.getVehicle() != horse
                && horse.distanceToSqr(owner) > 9
                && horse.getNavigation().isDone()) {
            horse.getNavigation().moveTo(owner, 1.1);
        }
    }
}
