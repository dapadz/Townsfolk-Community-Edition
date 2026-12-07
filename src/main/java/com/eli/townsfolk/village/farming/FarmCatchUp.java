package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.production.ShiftRecipes;
import com.eli.townsfolk.village.production.ShiftStock;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Reconcile one missed half-shift with the real field, herd and storage on the server thread. */
public final class FarmCatchUp {
    private static final ResourceLocation FEEDER =
            ResourceLocation.parse("farm_and_charm:feeding_trough");
    private static final ResourceLocation COOP =
            ResourceLocation.parse("farm_and_charm:chicken_coop");
    private static final String EGG_DAY = "townsfolk_missed_egg_day";
    private static final int MAX_MEALS = 8;

    private FarmCatchUp() {}

    public static boolean supports(Profession role) {
        return switch (role) {
            case FARMER,
                    VINE_GROWER,
                    CATTLE_KEEPER,
                    GOATHERD,
                    SHEPHERD,
                    POULTRY_KEEPER,
                    SWINEHERD,
                    RABBIT_KEEPER,
                    GROOM,
                    DAIRYMAN ->
                    true;
            default -> false;
        };
    }

    public static boolean perform(
            ServerLevel level,
            Village village,
            TownsfolkEntity worker,
            Building site,
            List<Container> stores) {
        Profession role = worker.getProfession();
        if (!supports(role)
                || !role.worksAt(site.type)
                || site.animalTypePending
                || site.shopBusy
                || village.buildings.get(site.framePos.asLong()) != site
                || !BuildingScanner.contentsLoaded(level, site)) return false;
        if (role == Profession.FARMER || role == Profession.VINE_GROWER) {
            // Secondary workers can harvest ripe crops, but a second employee cannot make time pass
            // twice.
            boolean grow =
                    village.roster.values().stream()
                            .noneMatch(
                                    r ->
                                            r.id.compareTo(worker.getUUID()) < 0
                                                    && assigned(village, site, r, role));
            return CropCatchUp.perform(level, village, worker, site, stores, grow);
        }
        if (stores.isEmpty()
                || !AnimalCare.equipped(level, site)
                || !AnimalCare.enclosedForWork(level, site)) return false;
        var herd =
                Husbandry.herd(level, site).stream()
                        .filter(
                                a ->
                                        !a.isBaby()
                                                && !a.isInLove()
                                                && Husbandry.safe(a)
                                                && site.ownsPointsAt(a.blockPosition())
                                                && !worker.animalTaken(a)
                                                && !a.getUUID().equals(worker.getClaimedAnimal()))
                        .toList();
        boolean dairy = role == Profession.DAIRYMAN;
        boolean changed = false;
        if (!dairy) {
            if (AnimalCare.automatic(site) && AnimalCare.status(level, site).water() == 0) {
                if (!AnimalCare.refillOffline(level, site, worker, stores)) return false;
                changed = true;
            }
            if (!herd.isEmpty()) changed |= feed(level, village, worker, site, herd, stores);
        }
        // Take a fresh snapshot after any movement of buckets and food.
        var stock =
                new ShiftStock(
                        List.of(worker.services.supplies, worker.inventory),
                        stores,
                        WorkSupplies.publicStock(worker));
        if (role == Profession.POULTRY_KEEPER && collectEgg(level, site, stock)) return true;
        boolean milk =
                dairy
                        || (role == Profession.CATTLE_KEEPER || role == Profession.GOATHERD)
                                && village.roster.values().stream()
                                        .noneMatch(
                                                r ->
                                                        assigned(
                                                                village,
                                                                site,
                                                                r,
                                                                Profession.DAIRYMAN));
        if (milk && !dairy && AnimalCare.automatic(site))
            milk = stock.has(s -> s.is(Items.BUCKET), 2);
        for (Animal animal : herd) {
            if (!AnimalCare.ready(level, site, animal)) continue;
            if (milk && Husbandry.canMilk(level, village, site, animal)) {
                if (!stock.tryMake(
                        new ShiftRecipes.Batch(
                                new ItemStack(Items.MILK_BUCKET),
                                ItemStack.EMPTY,
                                List.of(WorkSupplies.Input.of(Items.BUCKET, 1))))) break;
                Husbandry.milked(level, animal);
                return true;
            }
            if (animal instanceof Sheep sheep && sheep.readyForShearing()) {
                var wool =
                        BuiltInRegistries.ITEM.get(
                                ResourceLocation.withDefaultNamespace(
                                        sheep.getColor().getName() + "_wool"));
                if (stock.collect(
                        List.of(new ItemStack(wool)),
                        () -> {
                            if (!sheep.readyForShearing()) return false;
                            sheep.setSheared(true);
                            return true;
                        })) {
                    if (ToolKind.SHEARS.matches(worker.getTool())) worker.damageTool();
                    return true;
                }
            }
            if (animal instanceof Chicken bird && !bird.isChickenJockey()) {
                long day = Calendar.day(level);
                var data = bird.getPersistentData();
                if (data.contains(EGG_DAY) && data.getLong(EGG_DAY) >= day) continue;
                // Consume an actual laying interval. Do not also drop that egg on the next live
                // tick.
                if (stock.collect(
                        List.of(new ItemStack(Items.EGG)),
                        () -> {
                            bird.eggTime = 6000 + level.random.nextInt(6000);
                            data.putLong(EGG_DAY, day);
                            return true;
                        })) return true;
                break;
            }
        }
        return changed;
    }

    private static boolean assigned(
            Village village, Building site, ResidentRecord record, Profession role) {
        var assignment = village.farms.get(record.id);
        return role.key().equals(record.profession)
                && assignment != null
                && assignment.building() == site.framePos.asLong()
                && !record.unavailable
                && !village.onExpedition(record.id);
    }

    private static List<Container> stations(
            ServerLevel level, Building site, ResourceLocation type) {
        List<Container> result = new ArrayList<>();
        for (var p : site.workstations) {
            if (site.ownsPointsAt(p)
                    && LoadedChunks.contains(level, p)
                    && type.equals(
                            BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock()))
                    && level.getBlockEntity(p) instanceof Container storage) result.add(storage);
        }
        return result;
    }

    /**
     * Housed birds are not live entities. Empty the actual hopper slot instead of inventing a
     * second flock.
     */
    private static boolean collectEgg(ServerLevel level, Building site, ShiftStock stock) {
        for (var coop : stations(level, site, COOP)) {
            if (coop.isEmpty() || !coop.getItem(0).is(Items.EGG)) continue;
            return stock.collect(
                    List.of(coop.getItem(0).copyWithCount(1)),
                    () -> {
                        if (!coop.getItem(0).is(Items.EGG) || coop.removeItem(0, 1).isEmpty())
                            return false;
                        coop.setChanged();
                        return true;
                    });
        }
        return false;
    }

    private static boolean feed(
            ServerLevel level,
            Village village,
            TownsfolkEntity worker,
            Building site,
            List<Animal> herd,
            List<Container> stores) {
        var feeders = stations(level, site, FEEDER);
        int meals = 0;
        for (var animal : herd) {
            if (AnimalCare.fed(level, animal)) continue;
            Predicate<ItemStack> food =
                    s ->
                            Husbandry.acceptsFood(site.type, s)
                                    && (animal.getType() != EntityType.LLAMA
                                            || s.is(ItemTags.LLAMA_FOOD)
                                            || s.is(ModItems.MIXED_FEED.get()));
            var ration = take(feeders, food);
            if (ration.isEmpty()) {
                ration = take(List.of(worker.services.supplies, worker.inventory), food);
                if (ration.isEmpty())
                    ration =
                            take(
                                    stores,
                                    s ->
                                            food.test(s)
                                                    && (WorkSupplies.publicStock(worker)
                                                            || !ModComponents.isMarked(s)));
                if (ration.isEmpty()) continue;
                village.economy.useForWork(worker, ration);
            }
            AnimalCare.markFed(level, animal);
            if (++meals == MAX_MEALS) break;
        }
        return meals > 0;
    }

    private static ItemStack take(List<Container> containers, Predicate<ItemStack> food) {
        for (var container : containers) {
            var portion = WorkSupplies.take(container, food, 1);
            if (!portion.isEmpty()) return portion;
        }
        return ItemStack.EMPTY;
    }
}
