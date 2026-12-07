package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TownsfolkEntity.Action;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;

/** Evaluates ambient thoughts, housing comfort and the long-term happiness target. */
public final class ResidentMood {

    private @Nullable BlockPos crowdedIn;
    private int crowdCheck;

    public void updateAmbientThought(TownsfolkEntity folk) {
        if (!folk.isChild() || folk.getProfession() == Profession.CHILD) {
            if (folk.isIll()) {
                folk.think(Thought.SICK, 80);
            } else if (folk.getHunger() < 20
                    && !folk.inventoryHas(EatGoal::carriedMeal)
                    && folk.getAction() != Action.EAT) {
                folk.think(Thought.HUNGRY, 80);
            } else if (folk.getHealth() < folk.getMaxHealth() * 0.5F) {
                folk.think(Thought.HURT, 80);
            } else {
                Village village = folk.getVillage();
                if (!folk.hasHome()
                        && folk.isResident()
                        && village != null
                        && !village.rentals.rents(folk.getUUID())) {
                    folk.think(Thought.NO_BED, 80);
                } else {
                    if (--this.crowdCheck <= 0) {
                        this.crowdCheck = 5;
                        if (this.checkOvercrowding(folk, village)) {
                            return;
                        }
                    }

                    if (folk.getHappiness() < 25) {
                        folk.think(Thought.UNHAPPY, 80);
                    } else {
                        if (village != null
                                && !village.hasVenue()
                                && folk.getHappiness() < 55
                                && folk.getRandom().nextFloat() < 0.25F) {
                            folk.think(Thought.WANTS_TAVERN, 80);
                        }
                    }
                }
            }
        }
    }

    private boolean checkOvercrowding(TownsfolkEntity folk, @Nullable Village village) {
        if (village != null && folk.level() instanceof ServerLevel) {
            Building building = village.buildingAt(folk.blockPosition());
            if (building == null || !building.type.enclosed || building.floorTiles <= 0) {
                this.crowdedIn = null;
                return false;
            }

            if (building.doorPos.equals(this.crowdedIn)) {
                return false;
            }

            int size =
                    folk.level()
                            .getEntitiesOfClass(
                                    TownsfolkEntity.class,
                                    building.aabb(),
                                    resident -> resident.isAlive())
                            .size();
            if (size <= 0) {
                return false;
            }

            float floorTilesPerResident = (float) building.floorTiles / size;
            boolean crowded = floorTilesPerResident < 12.0F;
            boolean lowCeiling = building.lowCeiling;
            if (!crowded && !lowCeiling) {
                return false;
            }

            this.crowdedIn = building.doorPos.immutable();
            int count =
                    crowded
                            ? Math.round(
                                    Mth.clamp((12.0F - floorTilesPerResident) / 6.0F, 0.0F, 1.0F)
                                            * 5.0F)
                            : 0;
            if (lowCeiling) {
                count = Math.max(count, 2);
            }

            if (count <= 0) {
                return false;
            }

            folk.addHappiness(-count);
            folk.think(Thought.OVERCROWDED, 120);
            return true;
        } else {
            return false;
        }
    }

    public int adjustedHappiness(TownsfolkEntity folk, int happiness) {
        int count = 50;
        if (folk.hasHome()) {
            count += 15;
        }

        Village village = folk.getVillage();
        Profession role = folk.getProfession();
        if (role.isWorker()
                && village != null
                && (role.workplace == null || !village.workplaces(role).isEmpty())) {
            count += 10;
        }

        if (folk.isHungry()) {
            count -= 25;
        }

        if (village != null && village.hasVenue()) {
            count += 5;
        }

        if (village != null && village.countProfession(Profession.BARD) > 0) {
            count += 5;
        }

        if (village != null && village.countProfession(Profession.GUARD) > 0) {
            count += 5;
        }

        if (role == Profession.UNEMPLOYED && !folk.isChild()) {
            count -= 5;
        }

        count += folk.getStat(Stat.CHARISMA) - 8;
        if (happiness < count) {
            happiness++;
        } else if (happiness > count) {
            happiness--;
        }
        return happiness;
    }
}
