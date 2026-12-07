package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.PetSitGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.culture.Funeral;
import com.eli.townsfolk.village.farming.Stock;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Applies the effects of death to witnesses, relatives, animals and the town treasury. */
public final class ResidentDeath {
    private ResidentDeath() {}

    public static void murdered(
            TownsfolkEntity folk, DamageSource damageSource, ResidentWallet wallet) {
        if (damageSource.getEntity() instanceof ServerPlayer player) {
            if (folk.level() instanceof ServerLevel level) {
                boolean visitor = !folk.getProfession().isResidentRole();
                int count = folk.getVillage() == null ? wallet.withdrawEmeralds() : 0;

                while (count > 0) {
                    int quantity = Math.min(count, Items.EMERALD.getDefaultMaxStackSize());
                    folk.spawnAtLocation(new ItemStack(Items.EMERALD, quantity));
                    count -= quantity;
                }

                Village village = folk.getVillage();
                if (village == null) {
                    village = VillageManager.get(level).byId(folk.getVisitVillageId());
                }

                if (village == null) {
                    village = VillageManager.get(level).nearestVillage(folk.blockPosition(), 96.0);
                }

                if (village != null) {
                    village.stainReputation(visitor ? 12 : 20);
                    var value =
                            visitor
                                    ? Text.t(
                                            "text.townsfolk.townsfolkentity.s_a_visitor.d620ba",
                                            folk.getFolkName())
                                    : folk.getFullName();

                    for (TownsfolkEntity resident : village.residents()) {
                        if (resident != folk && resident.isAlive()) {
                            boolean witness =
                                    resident.distanceToSqr(folk) < 576.0
                                            && resident.hasLineOfSight(folk);
                            resident.addRegard(player.getUUID(), witness ? -35 : -12);
                            resident.addHappiness(witness ? -18 : -6);
                            if (witness) {
                                resident.remember(
                                        Text.t(
                                                "text.townsfolk.townsfolkentity.i_watched_s_kill_s_with_my_own_eyes.12170f",
                                                player.getName().getString(),
                                                value));
                            }
                        }
                    }

                    village.record(
                            Calendar.day(folk.level()),
                            VillageEvent.Kind.CRIME,
                            Text.t(
                                    "text.townsfolk.townsfolkentity.s_was_killed_by_s.60bba6",
                                    value,
                                    player.getName().getString()));
                    VillageManager.get(level)
                            .announce(
                                    village,
                                    Text.t(
                                            "text.townsfolk.townsfolkentity.s_has_been_killed_by_s_the_village_will_no.96d15f",
                                            value,
                                            player.getName().getString()));
                    VillageSavedData.get(level).setDirty();
                }
            }
        }
    }

    /** Close household ties only after publishing the death and funeral in the village journal. */
    public static void record(
            TownsfolkEntity folk,
            Village village,
            DamageSource damageSource,
            boolean diedOfOldAge) {
        if (folk.getPurse() < 0 && folk.level() instanceof ServerLevel level) {
            village.coffers = village.coffers + folk.getPurse();
            folk.clearPurse();
            VillageSavedData.get(level).setDirty();
        }

        if (folk.lookup(folk.getPetId()) instanceof Mob mob && mob.isAlive()) {
            Stock.claim(mob);
            if (mob instanceof TamableAnimal tamableAnimal) {
                tamableAnimal.setOrderedToSit(false);
                PetSitGoal.attach(tamableAnimal);
            }
        }

        folk.setPetId(null);
        if (folk.lookup(folk.getMountId()) instanceof AbstractHorse horse && horse.isAlive()) {
            if (horse.isVehicle()) {
                horse.ejectPassengers();
            }

            Stock.claim(horse);
        }

        folk.setMountId(null);
        Component cause =
                village.justice.executing(folk.getUUID())
                        ? Text.t("village.justice.executed", folk.getFullName())
                        : diedOfOldAge
                                ? Text.t("village.upgrade.old_age", folk.getFullName())
                                : damageSource.getLocalizedDeathMessage(folk);
        Component death =
                Text.t(
                        "village.upgrade.death",
                        cause,
                        folk.getProfession().displayName(folk.isFemale()));
        village.record(Calendar.day(folk.level()), VillageEvent.Kind.DEATH, death);
        if (folk.level() instanceof ServerLevel worldLevel) {
            Funeral.hold(worldLevel, village, folk, death);
            VillageSavedData.get(worldLevel).setDirty();
        }

        village.removeResident(folk.getUUID());

        for (TownsfolkEntity resident : village.residents()) {
            if (resident.getChildren().remove(folk.getUUID())) {
                resident.refreshFamilyData();
            }
        }

        for (TownsfolkEntity currentResident : village.residents()) {
            if (folk.getUUID().equals(currentResident.getSpouse())) {
                currentResident.widow();
                currentResident.addHappiness(-30);
            }
        }
    }
}
