package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.trade.PackAnimalGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.hospitality.InnBookings;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Tracks temporary visits, caravan pack animals and explorer departures. */
public final class ResidentJourney {

    private @Nullable UUID visitVillageId;
    private int visitTimer;
    private boolean leaving;
    private int leaveTimer;
    private String explorerFrom = "";
    private long lastExpeditionDay = -4611686018427387904L;
    private @Nullable UUID caravanId;
    private final List<UUID> packAnimals = new ArrayList<>();

    public String getExplorerFrom() {
        return this.explorerFrom;
    }

    public void setExplorerFrom(String explorerFrom) {
        this.explorerFrom = explorerFrom == null ? "" : explorerFrom;
    }

    public long getLastExpeditionDay() {
        return this.lastExpeditionDay;
    }

    public void setLastExpeditionDay(long lastExpeditionDay) {
        this.lastExpeditionDay = lastExpeditionDay;
    }

    public @Nullable UUID getCaravanId() {
        return this.caravanId;
    }

    public void setCaravanId(@Nullable UUID caravanId) {
        this.caravanId = caravanId;
    }

    public List<UUID> getPackAnimals() {
        return this.packAnimals;
    }

    private void tendPack(TownsfolkEntity folk) {
        if (!this.packAnimals.isEmpty() && folk.level() instanceof ServerLevel level) {
            for (UUID id : this.packAnimals) {
                if (level.getEntity(id) instanceof AbstractHorse horse && horse.isAlive()) {
                    PackAnimalGoal.attach(horse, folk.getUUID());
                }
            }
        }
    }

    private void takePackAway(TownsfolkEntity folk) {
        if (folk.level() instanceof ServerLevel level) {
            for (UUID id : this.packAnimals) {
                Entity entity = level.getEntity(id);
                if (entity instanceof Mob mob
                        && mob.isAlive()
                        && !(entity instanceof AbstractHorse)) {
                    mob.discard();
                } else if (entity instanceof AbstractHorse horse && horse.isAlive()) {
                    if (horse.isVehicle()) {
                        this.freeBeast(folk, horse);
                    } else {
                        Container inventory = horse.getInventory();

                        for (int index = 1; index < inventory.getContainerSize(); index++) {
                            ItemStack item = inventory.getItem(index);
                            if (!item.isEmpty()) {
                                horse.spawnAtLocation(item.copy());
                            }

                            inventory.setItem(index, ItemStack.EMPTY);
                        }

                        horse.discard();
                    }
                }
            }

            this.packAnimals.clear();
        }
    }

    public void releasePack(TownsfolkEntity folk) {
        if (!this.packAnimals.isEmpty() && folk.level() instanceof ServerLevel level) {
            for (UUID id : this.packAnimals) {
                if (level.getEntity(id) instanceof AbstractHorse horse && horse.isAlive()) {
                    this.freeBeast(folk, horse);
                }
            }

            this.packAnimals.clear();
        }
    }

    private void freeBeast(TownsfolkEntity folk, AbstractHorse horse) {
        horse.removeTag("townsfolk_caravan");
        horse.setOwnerUUID(null);

        for (WrappedGoal wrappedGoal : new ArrayList<>(horse.goalSelector.getAvailableGoals())) {
            if (wrappedGoal.getGoal() instanceof PackAnimalGoal packAnimalGoal) {
                horse.goalSelector.removeGoal(packAnimalGoal);
            }
        }
    }

    public void setVisitTarget(@Nullable UUID visitVillageId, int visitTimer) {
        this.visitVillageId = visitVillageId;
        this.visitTimer = visitTimer;
        this.leaving = false;
    }

    public @Nullable UUID getVisitVillageId() {
        return this.visitVillageId;
    }

    public boolean isLeaving() {
        return this.leaving;
    }

    public int getVisitTimer() {
        return this.visitTimer;
    }

    private void tickVisit(TownsfolkEntity folk) {
        if (folk.level() instanceof ServerLevel level && InnBookings.holds(level, folk)) return;
        if (this.leaving) {
            this.leaveTimer++;
            Village village =
                    folk.level() instanceof ServerLevel worldLevel
                            ? VillageManager.get(worldLevel).byId(this.visitVillageId)
                            : null;
            boolean leftTown =
                    village == null || village.center().distSqr(folk.blockPosition()) > 4900.0;
            if (leftTown || this.leaveTimer > 1500) {
                this.takePackAway(folk);
                folk.discard();
            }
        } else {
            if (this.visitTimer > 0) {
                this.visitTimer--;
                if (this.visitTimer == 0) {
                    this.leaving = true;
                    this.leaveTimer = 0;
                }
            }
        }
    }

    public void depart() {
        this.leaving = true;
        this.leaveTimer = 0;
    }

    public void tick(TownsfolkEntity folk, long gameTime) {
        if (folk.getProfession() == Profession.VISITOR
                || folk.getProfession() == Profession.MERCHANT) {
            this.tickVisit(folk);
            if (gameTime % 20L == 0L) {
                this.tendPack(folk);
            }

            if (!this.explorerFrom.isEmpty()
                    && gameTime % 600L == 0L
                    && !folk.isSleeping()
                    && folk.level() instanceof ServerLevel worldLevel) {
                for (TownsfolkEntity currentResident :
                        worldLevel.getEntitiesOfClass(
                                TownsfolkEntity.class,
                                folk.getBoundingBox().inflate(8.0),
                                neighbor ->
                                        neighbor != folk
                                                && neighbor.isAlive()
                                                && neighbor.isResident())) {
                    currentResident.addHappiness(2);
                    currentResident.addFriendship(folk.getUUID(), 2);
                }

                worldLevel.sendParticles(
                        ParticleTypes.NOTE,
                        folk.getX(),
                        folk.getY() + 2.2,
                        folk.getZ(),
                        0,
                        0.4,
                        0.0,
                        0.0,
                        1.0);
            }
        }
    }

    /** Write the original flat keys so older worlds retain their data. */
    public void save(CompoundTag tag) {
        if (this.visitVillageId != null) {
            tag.putUUID("VisitVillage", this.visitVillageId);
        }
        tag.putInt("VisitTimer", this.visitTimer);
        if (this.caravanId != null) {
            tag.putUUID("Caravan", this.caravanId);
        }

        if (!this.explorerFrom.isEmpty()) {
            tag.putString("ExplorerFrom", this.explorerFrom);
        }

        tag.putLong("LastExpedition", this.lastExpeditionDay);
        if (!this.packAnimals.isEmpty()) {
            ListTag animals = new ListTag();

            for (UUID animalId : this.packAnimals) {
                animals.add(NbtUtils.createUUID(animalId));
            }

            tag.put("PackAnimals", animals);
        }

        tag.putBoolean("Leaving", this.leaving);
    }

    public void load(CompoundTag tag) {
        this.visitVillageId = tag.hasUUID("VisitVillage") ? tag.getUUID("VisitVillage") : null;
        this.visitTimer = tag.getInt("VisitTimer");
        this.caravanId = tag.hasUUID("Caravan") ? tag.getUUID("Caravan") : null;
    }

    /** Restore travelling costumes after applying any caravan uniform. */
    public void restoreExplorer(TownsfolkEntity folk, CompoundTag tag) {
        this.explorerFrom = tag.getString("ExplorerFrom");
        this.lastExpeditionDay =
                tag.contains("LastExpedition")
                        ? tag.getLong("LastExpedition")
                        : -4611686018427387904L;
        if (!this.explorerFrom.isEmpty()) {
            folk.setCostume(TownsfolkEntity.EXPLORER_COSTUME);
        }

        this.packAnimals.clear();

        for (Tag element : tag.getList("PackAnimals", 11)) {
            this.packAnimals.add(NbtUtils.loadUUID(element));
        }

        this.leaving = tag.getBoolean("Leaving");
    }
}
