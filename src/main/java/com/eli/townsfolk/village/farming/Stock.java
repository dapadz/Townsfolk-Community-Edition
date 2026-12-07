package com.eli.townsfolk.village.farming;

import java.util.UUID;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;

/**
 * Distinguishes unclaimed animals, shared village livestock and private companions by their
 * ownership markers.
 */
public final class Stock {
    public static final UUID VILLAGE = UUID.fromString("7bcf5e00-7f01-4a1c-9b2e-000000000001");

    private Stock() {}

    public static void claim(Mob mob) {
        if (mob instanceof AbstractHorse horse) {
            horse.setTamed(true);
            horse.setOwnerUUID(VILLAGE);
        } else if (mob instanceof TamableAnimal tamableAnimal) {
            tamableAnimal.setTame(true, true);
            tamableAnimal.setOwnerUUID(VILLAGE);
            tamableAnimal.setOrderedToSit(false);
            tamableAnimal.setInSittingPose(false);
        }
    }

    public static boolean unowned(Mob mob) {
        UUID id = ownerOf(mob);
        return id == null || VILLAGE.equals(id);
    }

    public static boolean isVillageStock(Mob mob) {
        return VILLAGE.equals(ownerOf(mob));
    }

    public static UUID ownerOf(Mob mob) {
        if (mob instanceof AbstractHorse horse) {
            return horse.getOwnerUUID();
        } else {
            return mob instanceof TamableAnimal tamableAnimal ? tamableAnimal.getOwnerUUID() : null;
        }
    }
}
