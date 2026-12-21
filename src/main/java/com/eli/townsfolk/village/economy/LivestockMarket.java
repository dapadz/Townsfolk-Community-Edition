package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.farming.PenPlacer;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.trade.PackAnimalGoal;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.farming.AnimalCare;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.PenSettings;
import com.eli.townsfolk.village.farming.Stock;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import org.jspecify.annotations.Nullable;

/** A worker buys live stock for a new herd. A butcher can only buy an existing farm's surplus. */
public final class LivestockMarket {
    private LivestockMarket() {}

    public record Offer(TownsfolkEntity seller, @Nullable Building farm, @Nullable Animal animal) {}

    /** Hundredths of an emerald. Keep room for the butcher's margin on ordinary vanilla drops. */
    private static int price(BuildingType type) {
        return switch (type) {
            case COWSHED -> 42;
            case SHEEPFOLD -> 32;
            case PIGSTY -> 38;
            case RABBITRY -> 16;
            case GOAT_PEN -> 30;
            case CHICKEN_COOP -> 14;
            case STABLE -> 120;
            case PET_PASTURE -> 300;
            default -> 0;
        };
    }

    private static boolean assigned(Village village, Building farm, TownsfolkEntity worker) {
        var assignment = village.farms.get(worker.getUUID());
        return worker.isAlive()
                && !worker.isChild()
                && worker.getVillage() == village
                && worker.getProfession() != Profession.DAIRYMAN
                && worker.getProfession().worksAt(farm.type)
                && assignment != null
                && assignment.building() == farm.framePos.asLong()
                && village.buildings.get(assignment.building()) == farm
                && !farm.animalTypePending;
    }

    private static boolean saleable(ServerLevel level, Building farm, Animal animal) {
        return Husbandry.safe(animal)
                && !animal.isBaby()
                && !animal.isInLove()
                && !animal.isOnFire()
                && farm.ownsPointsAt(animal.blockPosition())
                && AnimalCare.ready(level, farm, animal);
    }

    private static boolean surplus(ServerLevel level, Building farm, List<Animal> animals) {
        if (!farm.sellAnimals
                || farm.animalTypePending
                || !BuildingScanner.contentsLoaded(level, farm)) return false;
        int available = 0;
        for (Animal a : animals)
            if (!a.isBaby() && Husbandry.safe(a) && farm.ownsPointsAt(a.blockPosition()))
                ++available;
        // A bird currently housed inside a coop is an adult, but is never a sale target.
        if (farm.type == BuildingType.CHICKEN_COOP)
            available += AnimalCare.housedAdults(level, farm);
        return available > farm.animalReserve
                && AnimalCare.enclosed(level, farm)
                && AnimalCare.equipped(level, farm);
    }

    /** Display the live bottleneck without starting a sale or changing today's feeding records. */
    public static String outlet(
            ServerLevel level, Village village, Building farm, List<Animal> herd) {
        if (village.residents().stream().noneMatch(f -> assigned(village, farm, f))) return "staff";
        if (!AnimalCare.enclosed(level, farm) || !AnimalCare.equipped(level, farm))
            return "equipment";
        if (AnimalCare.dry(level, farm)) return "water";
        if (!surplus(level, farm, herd)) return "reserve";
        if (herd.stream()
                .noneMatch(
                        a ->
                                Husbandry.safe(a)
                                        && !a.isBaby()
                                        && !a.isInLove()
                                        && !a.isOnFire()
                                        && farm.ownsPointsAt(a.blockPosition())
                                        && AnimalCare.fed(level, a, false))) return "feed";
        if (village.exportLevel <= 0) return "local";
        long day = Calendar.day(level);
        if (farm.livestockExportDay == day && farm.livestockExports >= village.exportLevel * 2)
            return "quota";
        long here =
                herd.stream().filter(a -> farm.ownsPointsAt(a.blockPosition())).count()
                        + AnimalCare.housedBirds(level, farm);
        if (here < target(farm)) return "priority";
        if (here <= farm.animalLimit && (farm.surplusSince < 0 || day <= farm.surplusSince))
            return "tomorrow";
        return village.economy.tradeOpen(level) ? "ready" : "office";
    }

    public static @Nullable Offer local(TownsfolkEntity buyer, @Nullable Building destination) {
        if (!(buyer.level() instanceof ServerLevel level)) return null;
        var species = destination == null ? null : starterSpecies(level, destination);
        return local(buyer, destination, species);
    }

    private static @Nullable Offer local(
            TownsfolkEntity buyer,
            @Nullable Building destination,
            @Nullable EntityType<?> species) {
        Village village = buyer.getVillage();
        if (village == null || !(buyer.level() instanceof ServerLevel level)) return null;
        if (destination != null && (!Husbandry.livestock(destination.type) || species == null))
            return null;
        Offer chosen = null;
        double nearest = Double.MAX_VALUE;
        int bestPressure = -1;
        long lastServed = Long.MAX_VALUE;
        for (Building source : village.buildings.values()) {
            if (source == destination
                    || !source.sellAnimals
                    || source.animalTypePending
                    || !PenSettings.sells(source.type)) continue;
            if (destination == null
                    ? !Husbandry.livestock(source.type) || source.type == BuildingType.GOAT_PEN
                    : source.type != destination.type) continue;
            if (!village.economy.canBuyAnimal(buyer, price(source.type))) continue;
            var animals = Husbandry.herd(level, source);
            if (!surplus(level, source, animals)) continue;
            var keeper =
                    village.residents().stream()
                            .filter(f -> assigned(village, source, f))
                            .min(Comparator.comparingInt(TownsfolkEntity::getPurse))
                            .orElse(null);
            if (keeper == null) continue;
            int pressure =
                    Math.max(0, Husbandry.count(level, source, animals) - source.animalLimit);
            if (pressure < bestPressure
                    || pressure == bestPressure && source.lastLivestockSale > lastServed) continue;
            for (Animal animal : animals) {
                double d = animal.distanceToSqr(buyer);
                if (pressure == bestPressure
                        && source.lastLivestockSale == lastServed
                        && d >= nearest) continue;
                if (!saleable(level, source, animal) || buyer.animalTaken(animal)) continue;
                if (species != null && animal.getType() != species) continue;
                chosen = new Offer(keeper, source, animal);
                bestPressure = pressure;
                lastServed = source.lastLivestockSale;
                nearest = d;
            }
        }
        return chosen;
    }

    /** Keep a working herd between the breeding reserve and the absolute cap. */
    public static int target(Building farm) {
        if (!farm.sellAnimals || !Husbandry.livestock(farm.type) || !PenSettings.sells(farm.type))
            return farm.animalLimit;
        return farm.animalLimit - (farm.animalLimit - farm.animalReserve) / 3;
    }

    // The trade office buys healthy surplus directly from a keeper. Only a loaded, present
    // adult can leave, and the same animal may not also be in a butcher's order.
    private static boolean acceptsExport(
            ServerLevel level, Village village, Building farm, List<Animal> stock) {
        if (!farm.sellAnimals
                || !Husbandry.livestock(farm.type)
                || !PenSettings.sells(farm.type)
                || farm.animalTypePending
                || village.exportLevel <= 0
                || !BuildingScanner.contentsLoaded(level, farm)) return false;
        int here =
                (int) stock.stream().filter(a -> farm.ownsPointsAt(a.blockPosition())).count()
                        + AnimalCare.housedBirds(level, farm);
        long day = Calendar.day(level);
        if (here <= farm.animalReserve || here < target(farm)) {
            if (farm.surplusSince != -1) VillageSavedData.get(level).setDirty();
            farm.surplusSince = -1;
            return false;
        }
        if (farm.surplusSince < 0 || farm.surplusSince > day) {
            farm.surplusSince = day;
            VillageSavedData.get(level).setDirty();
        }
        // Allow a full day for local buyers first unless the herd is over capacity.
        if (here <= farm.animalLimit && day <= farm.surplusSince) return false;
        if (farm.livestockExportDay == day && farm.livestockExports >= village.exportLevel * 2)
            return false;
        return village.economy.tradeOpen(level) && surplus(level, farm, stock);
    }

    public static @Nullable Animal exportCandidate(
            TownsfolkEntity keeper, Building farm, List<Animal> stock) {
        var village = keeper.getVillage();
        if (village == null
                || !(keeper.level() instanceof ServerLevel level)
                || !assigned(village, farm, keeper)
                || !acceptsExport(level, village, farm, stock)) return null;
        return stock.stream()
                .filter(a -> !keeper.animalTaken(a) && saleable(level, farm, a))
                .min(Comparator.comparingDouble(keeper::distanceToSqr))
                .orElse(null);
    }

    public static boolean export(TownsfolkEntity keeper, Building farm, Animal animal) {
        var village = keeper.getVillage();
        if (village == null
                || !(keeper.level() instanceof ServerLevel level)
                || !assigned(village, farm, keeper)
                || !animal.isAlive()
                || !present(keeper, new Offer(keeper, farm, animal))) return false;
        var herd = Husbandry.herd(level, farm);
        if (!herd.contains(animal)
                || !acceptsExport(level, village, farm, herd)
                || !saleable(level, farm, animal)) return false;
        var icon = net.minecraft.world.item.SpawnEggItem.byId(animal.getType());
        int payment = price(farm.type) * 4 / 5;
        if (icon == null || payment <= 0) return false;
        long day = Calendar.day(level);
        if (farm.livestockExportDay != day) {
            farm.livestockExportDay = day;
            farm.livestockExports = 0;
        }
        farm.livestockExports++;
        farm.lastLivestockSale = level.getGameTime();
        farm.surplusSince = day;
        Husbandry.release(level, animal);
        animal.discard();
        keeper.earn(payment);
        village.economy.record(
                level,
                "",
                keeper.getFolkName(),
                new net.minecraft.world.item.ItemStack(icon),
                payment,
                VillageEconomy.Purpose.EXPORT);
        village.contentsChanged();
        return true;
    }

    private static boolean caravan(Village village, TownsfolkEntity seller, Animal animal) {
        return seller.getProfession() == Profession.MERCHANT
                && village.id.equals(seller.getVisitVillageId())
                && !seller.isLeaving()
                && seller.isAlive()
                && seller.getPackAnimals().contains(animal.getUUID())
                && animal.getTags().contains(VillageManager.CARAVAN_STOCK_TAG)
                && Husbandry.safe(animal)
                && !animal.isBaby()
                && (Stock.ownerOf(animal) == null || seller.getUUID().equals(Stock.ownerOf(animal)))
                && animal.getPersistentData().hasUUID(Husbandry.VENDOR)
                && seller.getUUID().equals(animal.getPersistentData().getUUID(Husbandry.VENDOR));
    }

    private static boolean trader(Village village, TownsfolkEntity seller) {
        return seller.getProfession() == Profession.TRADER
                && seller.getVillage() == village
                && village.townHall() != null
                && seller.isAlive()
                && !seller.isChild()
                && !seller.isJailed()
                && !seller.isUnderArrest();
    }

    /** Juveniles grow into a pair. Mules and parrots occupy stalls but cannot found one. */
    public static @Nullable EntityType<? extends Animal> starterSpecies(
            Building farm, List<Animal> herd, int total, int space) {
        if (!Husbandry.managed(farm.type) || farm.animalTypePending || space <= 0) return null;
        List<EntityType<? extends Animal>> kinds =
                switch (farm.type) {
                    case COWSHED -> List.of(EntityType.COW, EntityType.MOOSHROOM);
                    case STABLE -> List.of(EntityType.HORSE, EntityType.DONKEY, EntityType.LLAMA);
                    case PET_PASTURE ->
                            (farm.framePos.asLong() & 4096L) == 0
                                    ? List.of(EntityType.WOLF, EntityType.CAT)
                                    : List.of(EntityType.CAT, EntityType.WOLF);
                    default -> List.of();
                };
        // A single-species farm can count housed chickens and unloaded animals without seeing them.
        if (kinds.isEmpty()) return total < 2 ? Husbandry.species(farm.type) : null;
        // Wait until all species are known. A missing UUID could be the mate we are about to buy.
        if (herd.size() < total) return null;
        EntityType<? extends Animal> mate = null;
        EntityType<? extends Animal> missing = null;
        boolean pair = false;
        for (var kind : kinds) {
            int present = 0;
            for (Animal a : herd) if (a.getType() == kind) present++;
            if (present >= 2) {
                if (farm.type != BuildingType.PET_PASTURE) return null;
                pair = true;
            }
            if (present == 1 && mate == null) mate = kind;
            if (present == 0 && missing == null) missing = kind;
        }
        // Complete an existing pair before introducing another species. Leave room for
        // offspring when an established pasture would otherwise spend its last two stalls.
        if (mate != null) return mate;
        return space >= (pair ? 3 : 2) ? missing : null;
    }

    private static @Nullable EntityType<? extends Animal> starterSpecies(
            ServerLevel level, Building farm) {
        if (!BuildingScanner.contentsLoaded(level, farm)) return null;
        var herd = Husbandry.herd(level, farm);
        int total = Husbandry.count(level, farm, herd);
        return starterSpecies(farm, herd, total, target(farm) - total - Husbandry.pending(herd));
    }

    public static @Nullable Offer starter(TownsfolkEntity buyer, Building destination) {
        Village village = buyer.getVillage();
        if (village == null
                || !destination.buyAnimals
                || !assigned(village, destination, buyer)
                || !(buyer.level() instanceof ServerLevel level)
                || !village.economy.canBuyAnimal(buyer, price(destination.type))) return null;
        var species = starterSpecies(level, destination);
        if (species == null) return null;
        Offer local = local(buyer, destination, species);
        if (local != null) return local;
        for (var seller :
                village.entities(
                        level,
                        TownsfolkEntity.class,
                        f -> f.getProfession() == Profession.MERCHANT)) {
            for (var id : seller.getPackAnimals()) {
                if (level.getEntity(id) instanceof Animal animal
                        && animal.getType() == species
                        && caravan(village, seller, animal)
                        && !buyer.animalTaken(animal)) return new Offer(seller, null, animal);
            }
        }
        for (var seller : village.residents())
            if (trader(village, seller)) return new Offer(seller, null, null);
        return null;
    }

    private static boolean present(TownsfolkEntity buyer, Offer offer) {
        Animal animal = offer.animal;
        return animal != null
                && animal.distanceToSqr(buyer) <= 12
                && !buyer.animalTaken(animal)
                && NavigationTargets.atInteraction(buyer, animal.blockPosition(), offer.farm, 2.8);
    }

    private static boolean stillForSale(ServerLevel level, Village village, Offer offer) {
        if (offer.farm == null
                || offer.animal == null
                || !assigned(village, offer.farm, offer.seller)) return false;
        var animals = Husbandry.herd(level, offer.farm);
        return animals.contains(offer.animal)
                && saleable(level, offer.farm, offer.animal)
                && surplus(level, offer.farm, animals);
    }

    public static boolean buyForMeat(TownsfolkEntity buyer, Offer offer) {
        Village village = buyer.getVillage();
        if (village == null
                || !(buyer.level() instanceof ServerLevel level)
                || buyer.getProfession() != Profession.BUTCHER
                || offer.farm == null
                || !Husbandry.livestock(offer.farm.type)
                || offer.farm.type == BuildingType.GOAT_PEN
                || !present(buyer, offer)
                || !stillForSale(level, village, offer)) return false;
        Animal animal = offer.animal;
        return village.economy.animalTrade(
                buyer,
                offer.seller,
                animal.getType(),
                price(offer.farm.type),
                () -> {
                    animal.hurt(level.damageSources().mobAttack(buyer), 100.0F);
                    if (!animal.isDeadOrDying()) return false;
                    offer.farm.herd.remove(animal.getUUID());
                    offer.farm.lastLivestockSale = level.getGameTime();
                    offer.farm.surplusSince = Calendar.day(level);
                    return true;
                });
    }

    /**
     * The local trader delivers a paid order to an empty stall. Existing stock must be led back.
     */
    public static boolean buyStarter(TownsfolkEntity buyer, Building destination, Offer offer) {
        Village village = buyer.getVillage();
        if (village == null
                || !(buyer.level() instanceof ServerLevel level)
                || !destination.buyAnimals
                || !assigned(village, destination, buyer)
                || !AnimalCare.enclosed(level, destination)
                || !AnimalCare.equipped(level, destination)) return false;
        var type = starterSpecies(level, destination);
        if (type == null) return false;
        Animal animal = offer.animal;
        if (animal == null) {
            if (offer.farm != null
                    || !trader(village, offer.seller)
                    || !destination.ownsPointsAt(buyer.blockPosition())) return false;
            Animal incoming = type.create(level);
            if (incoming == null) return false;
            BlockPos point =
                    PenPlacer.safeSpot(level, buyer.blockPosition(), incoming, destination.aabb());
            if (point == null || !destination.ownsPointsAt(point)) return false;
            incoming.moveTo(point.getX() + .5, point.getY(), point.getZ() + .5, buyer.getYRot(), 0);
            incoming.finalizeSpawn(
                    level, level.getCurrentDifficultyAt(point), MobSpawnType.EVENT, null);
            incoming.setAge(0);
            return village.economy.animalTrade(
                    buyer,
                    offer.seller,
                    type,
                    price(destination.type),
                    () -> {
                        if (!level.addFreshEntity(incoming)) return false;
                        Husbandry.bind(level, destination, incoming);
                        return true;
                    });
        }
        if (!present(buyer, offer)
                || !Husbandry.matches(destination.type, animal)
                || type != animal.getType()
                || destination.type == BuildingType.PET_PASTURE && offer.farm != null
                || (offer.farm == null
                        ? !caravan(village, offer.seller, animal)
                        : offer.farm == destination || !stillForSale(level, village, offer)))
            return false;
        return village.economy.animalTrade(
                buyer,
                offer.seller,
                animal.getType(),
                price(destination.type),
                () -> {
                    if (offer.farm != null) {
                        offer.farm.herd.remove(animal.getUUID());
                        offer.farm.lastLivestockSale = level.getGameTime();
                        offer.farm.surplusSince = Calendar.day(level);
                    } else {
                        offer.seller.getPackAnimals().remove(animal.getUUID());
                        animal.removeTag(VillageManager.CARAVAN_STOCK_TAG);
                        animal.getPersistentData().remove(Husbandry.VENDOR);
                        if (animal instanceof AbstractHorse horse) PackAnimalGoal.detach(horse);
                        Stock.claim(animal);
                    }
                    Husbandry.bind(level, destination, animal);
                    return true;
                });
    }
}
