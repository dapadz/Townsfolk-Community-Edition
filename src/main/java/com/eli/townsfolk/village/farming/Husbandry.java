package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.LivestockMarket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.jspecify.annotations.Nullable;

/** A farm owns a herd, not all the animals within some radius of its sign. */
@EventBusSubscriber(modid = "townsfolk")
public final class Husbandry {
    private static final String FARM = "townsfolk_farm";
    private static final String MILK = "townsfolk_milked";
    public static final String VENDOR = "townsfolk_animal_vendor";

    private Husbandry() {}

    public static boolean registered(Animal animal) {
        return animal.getPersistentData().contains(FARM);
    }

    public static boolean livestock(BuildingType type) {
        return switch (type) {
            case COWSHED, SHEEPFOLD, PIGSTY, RABBITRY, GOAT_PEN, CHICKEN_COOP -> true;
            default -> false;
        };
    }

    public static boolean managed(BuildingType type) {
        return livestock(type) || type == BuildingType.STABLE || type == BuildingType.PET_PASTURE;
    }

    public static EntityType<? extends Animal> species(BuildingType type) {
        return switch (type) {
            case COWSHED -> EntityType.COW;
            case SHEEPFOLD -> EntityType.SHEEP;
            case PIGSTY -> EntityType.PIG;
            case RABBITRY -> EntityType.RABBIT;
            case GOAT_PEN -> EntityType.GOAT;
            case CHICKEN_COOP -> EntityType.CHICKEN;
            case STABLE -> EntityType.HORSE;
            default -> throw new IllegalArgumentException(type.name());
        };
    }

    public static boolean matches(BuildingType type, Animal animal) {
        if (type == BuildingType.COWSHED && animal.getType() == EntityType.MOOSHROOM) return true;
        if (type == BuildingType.PET_PASTURE)
            return animal instanceof net.minecraft.world.entity.TamableAnimal
                    && (animal.getType() == EntityType.WOLF
                            || animal.getType() == EntityType.CAT
                            || animal.getType() == EntityType.PARROT)
                    && TownsfolkTags.is(animal, TownsfolkTags.SELLABLE_PETS);
        if (type == BuildingType.STABLE)
            return animal.getType() == EntityType.HORSE
                    || animal.getType() == EntityType.DONKEY
                    || animal.getType() == EntityType.MULE
                    || animal.getType() == EntityType.LLAMA;
        return livestock(type) && animal.getType() == species(type);
    }

    public static boolean acceptsFood(BuildingType type, ItemStack stack) {
        if (stack.isEmpty() || type == null || !livestock(type) && type != BuildingType.STABLE)
            return false;
        if (stack.is(ModItems.MIXED_FEED.get())) return true;
        return switch (type) {
            case COWSHED -> stack.is(ItemTags.COW_FOOD);
            case SHEEPFOLD -> stack.is(ItemTags.SHEEP_FOOD);
            case PIGSTY -> stack.is(ItemTags.PIG_FOOD);
            case RABBITRY -> stack.is(ItemTags.RABBIT_FOOD);
            case GOAT_PEN -> stack.is(ItemTags.GOAT_FOOD);
            case CHICKEN_COOP -> stack.is(ItemTags.CHICKEN_FOOD);
            case STABLE -> stack.is(ItemTags.HORSE_FOOD);
            default -> false;
        };
    }

    public static boolean safe(Animal animal) {
        return animal.isAlive()
                && !animal.isVehicle()
                && !animal.isPassenger()
                && !animal.isLeashed()
                && !animal.hasCustomName()
                && !(animal instanceof AbstractHorse horse && horse.isSaddled());
    }

    private static boolean eligible(Building farm, Animal animal) {
        return animal.isAlive()
                && matches(farm.type, animal)
                && Stock.unowned(animal)
                && (!(animal.getLeashHolder() instanceof Player)
                        || farm.ownsPointsAt(animal.blockPosition()))
                && !animal.getTags().contains(VillageManager.CARAVAN_STOCK_TAG);
    }

    public static void bind(ServerLevel level, Building farm, Animal animal) {
        animal.getPersistentData().putLong(FARM, farm.framePos.asLong());
        animal.setPersistenceRequired();
        if (farm.herd.add(animal.getUUID())) VillageSavedData.get(level).setDirty();
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof Animal animal)
                || !(event.getLevel() instanceof ServerLevel level)
                || !animal.getPersistentData().contains(FARM)
                || animal.getRemovalReason() == null
                || !animal.getRemovalReason().shouldDestroy()
                        && animal.getRemovalReason()
                                != net.minecraft.world.entity.Entity.RemovalReason
                                        .CHANGED_DIMENSION) return;
        release(level, animal);
    }

    public static void release(ServerLevel level, Animal animal) {
        Building farm = owner(level, animal);
        if (farm != null && farm.herd.remove(animal.getUUID()))
            VillageSavedData.get(level).setDirty();
        animal.getPersistentData().remove(FARM);
    }

    private static @Nullable Building owner(ServerLevel level, Animal animal) {
        var tag = animal.getPersistentData();
        if (!tag.contains(FARM)) return null;
        long key = tag.getLong(FARM);
        for (Village v : VillageManager.get(level).villages()) {
            Building farm = v.buildings.get(key);
            if (farm != null && !farm.animalTypePending && matches(farm.type, animal)) return farm;
        }
        tag.remove(FARM);
        return null;
    }

    /**
     * New stock may be placed by a player. Previously assigned strays remain with the original
     * herd.
     */
    private static boolean adopt(ServerLevel level, Building farm, Animal animal) {
        if (!eligible(farm, animal) || !farm.ownsPointsAt(animal.blockPosition())) return false;
        var tag = animal.getPersistentData();
        if (tag.contains(FARM)
                && tag.getLong(FARM) != farm.framePos.asLong()
                && owner(level, animal) != null) return false;
        if (!farm.herd.contains(animal.getUUID())) {
            if (!safe(animal)) return false;
            bind(level, farm, animal);
        }
        return true;
    }

    public static List<Animal> herd(ServerLevel level, Building farm) {
        if (farm.animalTypePending || !managed(farm.type)) return List.of();
        if (farm.type == BuildingType.CHICKEN_COOP
                && AnimalCare.available()
                && !farm.herd.isEmpty()
                && farm.herd.removeAll(AnimalCare.housedIds(level, farm)))
            VillageSavedData.get(level).setDirty();
        for (Animal animal : level.getEntitiesOfClass(Animal.class, farm.aabb()))
            adopt(level, farm, animal);
        List<Animal> result = new ArrayList<>(farm.herd.size());
        for (var it = farm.herd.iterator(); it.hasNext(); ) {
            var entity = level.getEntity(it.next());
            if (entity instanceof Animal animal
                    && eligible(farm, animal)
                    && animal.getPersistentData().getLong(FARM) == farm.framePos.asLong()) {
                result.add(animal);
            } else if (entity != null) {
                // Absence is not a death: escaped stock can still be in an unloaded chunk.
                it.remove();
                if (entity.getPersistentData().getLong(FARM) == farm.framePos.asLong())
                    entity.getPersistentData().remove(FARM);
                VillageSavedData.get(level).setDirty();
            }
        }
        return result;
    }

    public static int count(ServerLevel level, Building farm) {
        return count(level, farm, herd(level, farm));
    }

    public static int count(ServerLevel level, Building farm, List<Animal> herd) {
        // Loaded animals are a subset of the persistent registry, not a second source of stock.
        int registered = Math.max(herd.size(), farm.herd.size());
        return registered
                + (farm.type == BuildingType.CHICKEN_COOP
                        ? AnimalCare.housedBirds(level, farm)
                        : 0);
    }

    public static int adults(ServerLevel level, Building farm) {
        return (int) herd(level, farm).stream().filter(a -> !a.isBaby()).count()
                + (farm.type == BuildingType.CHICKEN_COOP
                        ? AnimalCare.housedAdults(level, farm)
                        : 0);
    }

    public static int pending(ServerLevel level, Building farm) {
        return pending(herd(level, farm));
    }

    public static int pending(List<Animal> herd) {
        var pairs = new HashMap<EntityType<?>, Integer>();
        for (Animal animal : herd)
            if (animal.isInLove()) pairs.merge(animal.getType(), 1, Integer::sum);
        return pairs.values().stream().mapToInt(n -> n / 2).sum();
    }

    public static boolean canAdd(ServerLevel level, Building farm) {
        if (farm.animalTypePending
                || !managed(farm.type)
                || !BuildingScanner.contentsLoaded(level, farm)) return false;
        var animals = herd(level, farm);
        return count(level, farm, animals) + pending(animals) < LivestockMarket.target(farm);
    }

    private static @Nullable Building parentFarm(ServerLevel level, Animal animal) {
        if (!Stock.unowned(animal) || animal.getTags().contains(VillageManager.CARAVAN_STOCK_TAG))
            return null;
        Building previous = owner(level, animal);
        if (previous != null) return previous;
        for (Village village : VillageManager.get(level).villages()) {
            for (Building farm : village.buildingsAt(animal.blockPosition())) {
                if (!farm.animalTypePending
                        && matches(farm.type, animal)
                        && adopt(level, farm, animal)) return farm;
            }
        }
        return null;
    }

    /** Called before the new entity is added, while the two parents are still in love. */
    public static boolean allowBirth(
            ServerLevel level, Animal first, Animal second, AgeableMob offspring) {
        Building farm = parentFarm(level, first), other = parentFarm(level, second);
        if (farm == null && other == null) return true;
        if (farm == null
                || farm != other
                || !farm.breedAnimals
                || !farm.ownsPointsAt(first.blockPosition())
                || !farm.ownsPointsAt(second.blockPosition())
                || !(offspring instanceof Animal child)
                || !matches(farm.type, child)
                || count(level, farm) >= LivestockMarket.target(farm)) return false;
        if (!AnimalCare.enclosed(level, farm) || !AnimalCare.equipped(level, farm)) return false;
        if (!AnimalCare.ready(level, farm, first) || !AnimalCare.ready(level, farm, second))
            return false;
        // The birth event can still be cancelled by another mod. Reserve the parent farm on the
        // child,
        // and let herd() register it once it is actually present in the world.
        child.getPersistentData().putLong(FARM, farm.framePos.asLong());
        child.setPersistenceRequired();
        return true;
    }

    public static boolean dairyAllowed(ServerLevel level, Building farm, Animal animal) {
        return farm.produceMilk
                && !farm.animalTypePending
                && (farm.type == BuildingType.COWSHED || farm.type == BuildingType.GOAT_PEN)
                && !animal.isBaby()
                && !animal.isInLove()
                && safe(animal)
                && adopt(level, farm, animal)
                && animal.getPersistentData().getLong(MILK) <= level.getGameTime()
                && AnimalCare.ready(level, farm, animal)
                && AnimalCare.equipped(level, farm)
                && AnimalCare.enclosedForWork(level, farm);
    }

    public static boolean canMilk(
            ServerLevel level, Village village, Building farm, Animal animal) {
        return village != null
                && village.buildings.get(farm.framePos.asLong()) == farm
                && dairyAllowed(level, farm, animal);
    }

    public static void milked(ServerLevel level, Animal animal) {
        animal.getPersistentData().putLong(MILK, level.getGameTime() + 6000L);
    }
}
