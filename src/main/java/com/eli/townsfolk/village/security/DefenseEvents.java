package com.eli.townsfolk.village.security;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.raid.Raider;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import org.jspecify.annotations.Nullable;

/**
 * Event hooks are scoped to marked defenders. Vanilla pets and wild golems keep their own rules.
 */
@EventBusSubscriber(modid = Townsfolk.MODID)
public final class DefenseEvents {
    private DefenseEvents() {}

    private static @Nullable Village owner(ServerLevel level, @Nullable Entity mob) {
        if (!(mob instanceof Wolf || mob instanceof IronGolem)
                || !mob.getPersistentData().hasUUID(CityDefense.OWNER)) return null;
        return VillageManager.get(level).byId(mob.getPersistentData().getUUID(CityDefense.OWNER));
    }

    @SubscribeEvent
    public static void onTarget(LivingChangeTargetEvent event) {
        var target = event.getNewAboutToBeSetTarget();
        if (target == null || !(event.getEntity().level() instanceof ServerLevel level)) return;
        var mob = event.getEntity();
        var town = owner(level, mob);
        if (town != null
                && (!DefenderPatrol.permitted(target)
                        || !town.isInside(target.blockPosition())
                        || !(mob instanceof Mob defender)
                        || !town.defense.canFight(defender))) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onHurt(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof TownsfolkEntity f)
                || f.getProfession() != Profession.GUARD
                || !(f.level() instanceof ServerLevel level)
                || f.getVillage() == null) return;
        if (event.getNewDamage() > 0) f.getVillage().defense.log().hurt(level, f, true, false);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        var victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel level)) return;
        if (victim instanceof TownsfolkEntity resident && resident.getVillage() != null) {
            resident.getVillage().defense.log().loss(level);
        } else if (victim instanceof Raider
                || TownsfolkTags.is(victim, TownsfolkTags.GUARD_TARGETS)) {
            var source = event.getSource().getEntity();
            Village town =
                    source instanceof TownsfolkEntity f && f.getProfession() == Profession.GUARD
                            ? f.getVillage()
                            : owner(level, source);
            if (town != null) town.defense.log().defeat(level, victim);
        }
    }

    @SubscribeEvent
    public static void onRemoval(EntityLeaveLevelEvent event) {
        var mob = event.getEntity();
        if (!(event.getLevel() instanceof ServerLevel level)
                || mob.getRemovalReason() == null
                || !mob.getRemovalReason().shouldDestroy()) return;
        // Chunk unloading is temporary. Only forget a private pet on destruction.
        if (mob instanceof TamableAnimal pet
                && pet.getOwnerUUID() != null
                && level.getEntity(pet.getOwnerUUID()) instanceof TownsfolkEntity resident
                && pet.getUUID().equals(resident.getPetId())) {
            resident.setPetId(null);
        }
        var town = owner(level, mob);
        if (town != null) town.defense.remove(level, mob.getUUID());
    }
}
