package com.eli.townsfolk.entity.ai.farming;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.PetSitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.economy.LivestockMarket;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.farming.AnimalCare;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.Stock;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** All animal work profiles use the same assignment, food, capacity and ownership rules. */
public final class HusbandryWorkGoal extends TownsfolkGoal {
    private static final double REACH = 2.8;

    private enum Job {
        MAINTAIN,
        COLLECT,
        STOCK,
        FEED,
        BREED,
        SHEAR,
        MILK,
        TAME,
        BUY,
        FETCH,
        LEAD,
        EXPORT
    }

    private final Profession role;
    private Predicate<ItemStack> food;
    private Building farm;
    private Job job;
    private BlockPos target;
    private ItemEntity produce;
    private Animal animal;
    private Animal mate;
    private LivestockMarket.Offer offer;
    private long next, nextOrder, nextRescue;
    private long nextExport, started;
    private int leadTicks;

    public HusbandryWorkGoal(TownsfolkEntity folk, Profession role) {
        super(folk);
        this.role = role;
        this.food = stack -> Husbandry.acceptsFood(role.workplace, stack);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean available() {
        return village() != null
                && folk.getProfession() == role
                && phase() == Schedule.Activity.WORK
                && folk.getHunger() >= 12
                && !folk.isIll()
                && !folk.isSleeping()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && !Events.excusedFromWork(folk);
    }

    private boolean usable(Animal a) {
        return Husbandry.safe(a)
                && Stock.unowned(a)
                && farm.herd.contains(a.getUUID())
                && !folk.animalTaken(a);
    }

    private boolean inside(Animal a) {
        return usable(a) && farm.ownsPointsAt(a.blockPosition());
    }

    private boolean keeperMilks() {
        if (!farm.produceMilk || role != Profession.CATTLE_KEEPER && role != Profession.GOATHERD)
            return false;
        for (var worker : village().residents()) {
            if (worker.getProfession() != Profession.DAIRYMAN || !worker.isAlive()) continue;
            var assignment = village().farms.get(worker.getUUID());
            if (assignment != null && assignment.building() == farm.framePos.asLong()) return false;
        }
        return true;
    }

    private boolean breeder(Animal a) {
        return inside(a)
                && (role != Profession.TAMER
                        || Stock.isVillageStock(a) && a.getType() != EntityType.PARROT)
                && a.getAge() == 0
                && !a.isInLove()
                && AnimalCare.ready(level(), farm, a)
                && (!(a instanceof AbstractHorse horse)
                        || horse.isTamed()
                                && horse.getType() != EntityType.MULE
                                && horse.getHealth() >= horse.getMaxHealth());
    }

    private boolean rations(Animal recipient, int amount) {
        if (role == Profession.TAMER) {
            food =
                    recipient.getType() == EntityType.PARROT
                            ? stack -> stack.is(net.minecraft.tags.ItemTags.PARROT_FOOD)
                            : recipient::isFood;
        } else if (role == Profession.GROOM) {
            food =
                    stack ->
                            stack.is(com.eli.townsfolk.item.ModItems.MIXED_FEED.get())
                                    || recipient.isFood(stack);
        }
        // obtain uses FetchSupplyGoal for a distant donation, then paid orders. Leave it a free
        // MOVE slot.
        if (WorkSupplies.obtain(folk, farm, new WorkSupplies.Input(food, amount))) return true;
        folk.setWorkStatus(Text.t("village.animals.feed"));
        return false;
    }

    private boolean eat() {
        ItemStack ration = WorkSupplies.take(folk.services.supplies, food, 1);
        if (ration.isEmpty()) return false;
        village().economy.useForWork(folk, ration);
        return true;
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < next) return false;
        next = now + 30;
        if (!available()) return false;
        farm = ProfessionBuildings.workplace(folk);
        if (farm == null || farm.animalTypePending || !role.worksAt(farm.type)) return false;
        if (!ProfessionBuildings.equipped(level(), farm)) {
            folk.setWorkStatus(ProfessionBuildings.missing(farm));
            return false;
        }
        var herd = Husbandry.herd(level(), farm);
        int size = Husbandry.count(level(), farm, herd);
        int space = Math.max(0, LivestockMarket.target(farm) - size - Husbandry.pending(herd));
        boolean automatic = AnimalCare.automatic(farm);
        boolean urgent =
                automatic && (AnimalCare.carriesWater(folk) || AnimalCare.dry(level(), farm));
        if (urgent) {
            var station = AnimalCare.findMaintenance(folk, farm, herd, space);
            if (station != null) return choose(Job.MAINTAIN, station);
        }
        if (folk.hasStockFor(farm)) {
            BlockPos shelf = Shops.stockPoint(level(), farm, folk);
            if (shelf != null) return choose(Job.STOCK, shelf);
        }
        if (now >= nextExport) {
            nextExport = now + 120;
            var sale = LivestockMarket.exportCandidate(folk, farm, herd);
            if (sale != null) return visit(Job.EXPORT, sale);
        }
        if (automatic && !urgent) {
            BlockPos station = AnimalCare.findMaintenance(folk, farm, herd, space);
            if (station != null) return choose(Job.MAINTAIN, station);
        }
        if (now >= nextRescue) {
            var stray =
                    herd.stream()
                            .filter(a -> !farm.ownsPointsAt(a.blockPosition()) && usable(a))
                            .min(Comparator.comparingDouble(folk::distanceToSqr))
                            .orElse(null);
            if (stray != null) return visit(Job.FETCH, stray);
        }

        if (role == Profession.POULTRY_KEEPER || role == Profession.SHEPHERD) {
            produce =
                    level()
                            .getEntitiesOfClass(
                                    ItemEntity.class,
                                    farm.aabb(),
                                    item ->
                                            item.isAlive()
                                                    && farm.ownsPointsAt(item.blockPosition())
                                                    && Shops.produces(role, item.getItem())
                                                    && WorkSupplies.room(
                                                            folk.inventory,
                                                            ModComponents.mark(
                                                                    item.getItem().copy())))
                            .stream()
                            .min(Comparator.comparingDouble(folk::distanceToSqr))
                            .orElse(null);
            if (produce != null) return choose(Job.COLLECT, produce.blockPosition());
        }
        boolean needsMate = LivestockMarket.starterSpecies(farm, herd, size, space) != null;
        if (needsMate && farm.buyAnimals && now >= nextOrder) {
            nextOrder = now + 140;
            offer = LivestockMarket.starter(folk, farm);
            if (offer != null) {
                if (offer.animal() != null) return visit(Job.BUY, offer.animal());
                return choose(
                        Job.BUY,
                        farm.ownsPointsAt(folk.blockPosition())
                                ? folk.blockPosition()
                                : farm.insidePos());
            }
        }
        if (!automatic) {
            var hungry =
                    herd.stream()
                            .filter(a -> inside(a) && !a.isBaby() && !AnimalCare.fed(level(), a))
                            .min(Comparator.comparingDouble(folk::distanceToSqr))
                            .orElse(null);
            if (hungry != null && rations(hungry, 1)) return visit(Job.FEED, hungry);
            if (hungry != null && role == Profession.TAMER) {
                for (Animal pet : herd)
                    if (pet != hungry
                            && pet.getType() != hungry.getType()
                            && inside(pet)
                            && !pet.isBaby()
                            && !AnimalCare.fed(level(), pet)
                            && rations(pet, 1)) return visit(Job.FEED, pet);
            }
        }
        if (role == Profession.GROOM || role == Profession.TAMER) {
            for (Animal a : herd)
                if (inside(a)
                        && !a.isBaby()
                        && !Stock.isVillageStock(a)
                        && AnimalCare.ready(level(), farm, a)) return visit(Job.TAME, a);
        }
        if (role == Profession.SHEPHERD) {
            for (Animal a : herd)
                if (a instanceof Sheep sheep
                        && inside(a)
                        && sheep.readyForShearing()
                        && AnimalCare.ready(level(), farm, a)
                        && !a.isInLove()
                        && !folk.inventoryFull()) return visit(Job.SHEAR, a);
        }
        if (keeperMilks()) {
            var cow =
                    herd.stream()
                            .filter(
                                    a ->
                                            inside(a)
                                                    && Husbandry.canMilk(
                                                            level(), village(), farm, a))
                            .min(Comparator.comparingDouble(folk::distanceToSqr))
                            .orElse(null);
            // Return the water bucket to the keeper's kit, not to the next unit of milk.
            int buckets = automatic ? 2 : 1;
            if (cow != null
                    && WorkSupplies.outputRoom(folk, farm, new ItemStack(Items.MILK_BUCKET))
                    && WorkSupplies.obtain(
                            folk, farm, WorkSupplies.Input.of(Items.BUCKET, buckets)))
                return visit(Job.MILK, cow);
        }
        if (!automatic && farm.breedAnimals && space > 0) {
            var tried = new HashSet<EntityType<?>>();
            boolean apart = false;
            var candidates = herd.stream().filter(this::breeder).toList();
            for (Animal a : candidates) {
                if (tried.contains(a.getType())) continue;
                mate =
                        candidates.stream()
                                .filter(
                                        b ->
                                                a != b
                                                        && b.getType() == a.getType()
                                                        && a.distanceToSqr(b) < 64)
                                .findFirst()
                                .orElse(null);
                if (mate == null) {
                    apart |=
                            candidates.stream().anyMatch(b -> a != b && b.getType() == a.getType());
                    continue;
                }
                tried.add(a.getType());
                if (rations(a, 2)) return visit(Job.BREED, a);
                mate = null;
            }
            if (!tried.isEmpty()) return false; // Preserve the missing food status.
            if (apart) {
                folk.setWorkStatus(Text.t("village.animals.apart"));
                return false;
            }
        }
        if (role == Profession.TAMER && space == 0 && farm.breedAnimals) {
            folk.setWorkStatus(Text.t("village.animals.full"));
            return false;
        }
        if (needsMate)
            folk.setWorkStatus(
                    Text.t(farm.buyAnimals ? "village.animals.buy" : "village.animals.pair"));
        else if (!automatic
                && herd.stream().anyMatch(a -> !a.isBaby() && !AnimalCare.fed(level(), a)))
            folk.setWorkStatus(Text.t("village.animals.feed"));
        else if (!automatic
                || herd.stream().allMatch(a -> a.isBaby() || AnimalCare.ready(level(), farm, a)))
            folk.setWorkStatus(Text.t("village.animals.wait"));
        return false;
    }

    private boolean choose(Job job, BlockPos target) {
        this.job = job;
        this.target = target;
        return true;
    }

    private boolean visit(Job job, Animal a) {
        animal = a;
        return choose(job, a.blockPosition());
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (target == null
                || !available()
                || farm.animalTypePending
                || village().buildings.get(farm.framePos.asLong()) != farm) return false;
        if (job == Job.FETCH || job == Job.LEAD) {
            long elapsed = level().getGameTime() - started;
            if (elapsed > 400
                    || elapsed >= 20 && elapsed % 10 == 0 && AnimalCare.dry(level(), farm))
                return false;
        }
        var assignment = village().farms.get(folk.getUUID());
        return assignment != null
                && assignment.building() == farm.framePos.asLong()
                && (animal == null || animal.isAlive());
    }

    @Override
    public void start() {
        started = level().getGameTime();
        startTrip();
        if (animal != null) folk.setClaimedAnimal(animal.getUUID());
        if (job == Job.MAINTAIN) {
            folk.setWorkStatus(AnimalCare.activity(level(), target));
            return;
        }
        folk.setWorkStatus(
                Text.t(
                        switch (job) {
                            case EXPORT -> "village.herd.exporting";
                            case FETCH, LEAD -> "village.animals.return";
                            case BUY -> "village.animals.order";
                            case BREED -> "village.animals.breed";
                            case FEED, MAINTAIN -> "village.animals.tend";
                            default -> "village.animals.work";
                        }));
    }

    @Override
    public void stop() {
        if ((job == Job.FETCH || job == Job.LEAD)
                && animal != null
                && !farm.ownsPointsAt(animal.blockPosition()))
            nextRescue = level().getGameTime() + 200;
        if (animal != null && animal.getLeashHolder() == folk) animal.dropLeash(true, false);
        roadNavigation().stop();
        folk.setWorking(false);
        folk.setClaimedAnimal(null);
        animal = mate = null;
        offer = null;
        target = null;
        produce = null;
    }

    private void lead() {
        if (!usable(animal) || farm.ownsPointsAt(animal.blockPosition())) {
            target = null;
            return;
        }
        animal.setLeashedTo(folk, true);
        choose(Job.LEAD, farm.insidePos());
        leadTicks = 0;
        folk.setWorkStatus(Text.t("village.animals.return"));
        startTrip();
    }

    private void follow() {
        if (animal.getLeashHolder() != folk
                || !farm.herd.contains(animal.getUUID())
                || ++leadTicks > 1200
                || farm.ownsPointsAt(animal.blockPosition())) {
            target = null;
            return;
        }
        if (leadTicks % 10 == 1) animal.getNavigation().moveTo(folk, 1.15);
        if (animal.distanceToSqr(folk) > 36) {
            roadNavigation().stop();
            return;
        }
        if (!NavigationTargets.atInteraction(folk, target, farm, 1.5)) {
            if (!continueTrip(() -> approachForTrip(target, farm, 1.5, .47))) target = null;
            return;
        }
        // Wide animals may not fit through a one-block gate. Only help across the threshold, never
        // across town.
        if (animal.distanceToSqr(folk) <= 16 && farm.ownsPointsAt(folk.blockPosition())) {
            BlockPos stall = PenPlacer.safeSpot(level(), target, animal, farm.aabb());
            if (stall != null
                    && farm.ownsPointsAt(stall)
                    && animal.blockPosition().closerThan(stall, 5))
                animal.moveTo(
                        stall.getX() + .5, stall.getY(), stall.getZ() + .5, animal.getYRot(), 0);
        }
        target = null;
    }

    @Override
    public void tick() {
        if (target == null) return;
        if (job == Job.LEAD) {
            follow();
            return;
        }
        if (animal != null) target = animal.blockPosition();
        if (job == Job.COLLECT && produce.isAlive()) target = produce.blockPosition();
        Building room =
                switch (job) {
                    case BUY -> offer.animal() == null ? farm : offer.farm();
                    case STOCK, MAINTAIN, FETCH -> null;
                    default -> farm;
                };
        if (!NavigationTargets.atInteraction(folk, target, room, REACH)) {
            if (!continueTrip(() -> approachForTrip(target, room, REACH, .62))) {
                boolean retry =
                        job == Job.MAINTAIN && AnimalCare.unreachable(level(), farm, target);
                folk.setWorkStatus(
                        retry ? Text.t("village.work.rerouting") : WorkState.BLOCKED.label());
                target = null;
            }
            return;
        }
        roadNavigation().stop();
        if (!ProfessionBuildings.equipped(level(), farm)) {
            target = null;
            return;
        }
        switch (job) {
            case STOCK -> folk.stockShop(farm);
            case MAINTAIN -> {
                if (AnimalCare.maintain(folk, farm, target)) {
                    swing();
                    // Finish the return journey in this goal before any rescue or restock.
                    if (AnimalCare.carriesWater(folk)) {
                        var nextStation =
                                AnimalCare.findMaintenance(
                                        folk, farm, Husbandry.herd(level(), farm), 0);
                        if (nextStation != null && !nextStation.equals(target)) {
                            target = nextStation;
                            folk.setWorkStatus(AnimalCare.activity(level(), target));
                            startTrip();
                            return;
                        }
                    }
                }
            }
            case EXPORT -> {
                if (LivestockMarket.export(folk, farm, animal)) {
                    swing();
                    folk.addXp(2);
                }
            }
            case COLLECT -> {
                if (produce.isAlive()
                        && farm.ownsPointsAt(produce.blockPosition())
                        && Shops.produces(role, produce.getItem())) {
                    ItemStack remaining =
                            folk.addToInventory(ModComponents.mark(produce.getItem().copy()));
                    if (remaining.isEmpty()) produce.discard();
                    else produce.setItem(remaining);
                    folk.addXp(2);
                }
            }
            case FEED -> {
                if (inside(animal) && !AnimalCare.fed(level(), animal) && eat())
                    AnimalCare.markFed(level(), animal);
            }
            case TAME -> {
                if (inside(animal) && AnimalCare.ready(level(), farm, animal)) Stock.claim(animal);
            }
            case MILK -> {
                if (inside(animal)
                        && keeperMilks()
                        && Husbandry.canMilk(level(), village(), farm, animal)) {
                    var milk =
                            WorkSupplies.craft(
                                    folk,
                                    farm,
                                    List.of(WorkSupplies.Input.of(Items.BUCKET, 1)),
                                    new ItemStack(Items.MILK_BUCKET));
                    if (!milk.isEmpty()) {
                        Husbandry.milked(level(), animal);
                        WorkSupplies.product(folk, farm, milk);
                        folk.addXp(2);
                    }
                }
            }
            case SHEAR -> {
                if (inside(animal)
                        && animal instanceof Sheep sheep
                        && sheep.readyForShearing()
                        && AnimalCare.ready(level(), farm, sheep)) {
                    sheep.shear(SoundSource.NEUTRAL);
                    if (ToolKind.SHEARS.matches(folk.getTool())) folk.damageTool();
                    folk.addXp(3);
                }
            }
            case BREED -> {
                if (farm.breedAnimals
                        && !AnimalCare.automatic(farm)
                        && breeder(animal)
                        && Husbandry.canAdd(level(), farm)
                        && (mate == null || breeder(mate))
                        && eat()) {
                    if (role == Profession.TAMER
                            && Stock.isVillageStock(animal)
                            && animal instanceof TamableAnimal pet) {
                        // A village owner isn't a player. Vanilla may sit the animal down again
                        // before the next livestock sweep has replaced its sit goal.
                        PetSitGoal.attach(pet);
                        pet.setOrderedToSit(false);
                        pet.setInSittingPose(false);
                    }
                    animal.setInLove(null);
                    if (mate != null) {
                        visit(Job.BREED, mate);
                        mate = null;
                        folk.setClaimedAnimal(animal.getUUID());
                        startTrip();
                        return;
                    }
                }
            }
            case BUY -> {
                if (LivestockMarket.buyStarter(folk, farm, offer) && animal != null) {
                    lead();
                    return;
                }
            }
            case FETCH -> {
                lead();
                return;
            }
            case LEAD -> {}
        }
        target = null;
    }
}
