package com.eli.townsfolk.entity.ai.household;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.farming.AnimalCare;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.Stock;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Parrot;

/** Buy only a real, available pet. A purchase never creates a new animal. */
public final class BuyPetGoal extends TownsfolkGoal {
    private static final int PRICE = 500, KEEP_BACK = 200;
    private Building pen;
    private TamableAnimal pet;
    private long next;

    public BuyPetGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean shopping() {
        return !folk.isChild()
                && !folk.hasPet()
                && !folk.isSleeping()
                && !folk.isChatting()
                && !folk.isHungry()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && phase().isSocial()
                && folk.getProfession() != Profession.TAMER
                && folk.getProfession() != Profession.GUARD
                && folk.getPurse() >= PRICE + KEEP_BACK;
    }

    private TownsfolkEntity seller(Village village, Building farm) {
        if (village.buildings.get(farm.framePos.asLong()) != farm) return null;
        for (var worker : village.residents()) {
            var a = village.farms.get(worker.getUUID());
            if (worker.isAlive()
                    && worker.getProfession() == Profession.TAMER
                    && a != null
                    && a.building() == farm.framePos.asLong()) return worker;
        }
        return null;
    }

    /** Shared stock check for private and municipal purchases, retaining a breeding pair. */
    public static List<TamableAnimal> forSale(ServerLevel level, Building farm) {
        if (farm.type != BuildingType.PET_PASTURE
                || !farm.sellAnimals
                || !BuildingScanner.contentsLoaded(level, farm)
                || !ProfessionBuildings.equipped(level, farm)) return List.of();
        var adults =
                Husbandry.herd(level, farm).stream()
                        .filter(
                                a ->
                                        a instanceof TamableAnimal
                                                && !a.isBaby()
                                                && Stock.isVillageStock(a)
                                                && Husbandry.safe(a)
                                                && farm.ownsPointsAt(a.blockPosition()))
                        .map(TamableAnimal.class::cast)
                        .toList();
        if (adults.size() <= farm.animalReserve) return List.of();
        return adults.stream()
                .filter(
                        a ->
                                !a.isInLove()
                                        && AnimalCare.fed(level, a)
                                        && (a instanceof Parrot
                                                || adults.stream()
                                                                .filter(
                                                                        other ->
                                                                                other.getType()
                                                                                        == a
                                                                                                .getType())
                                                                .limit(3)
                                                                .count()
                                                        == 3))
                .toList();
    }

    @Override
    public boolean canUse() {
        if (level().getGameTime() < next || !shopping()) return false;
        next = level().getGameTime() + 600 + folk.getRandom().nextInt(400);
        var village = village();
        if (village == null) return false;
        double best = Double.MAX_VALUE;
        for (Building farm : village.buildingsOf(BuildingType.PET_PASTURE)) {
            if (seller(village, farm) == null) continue;
            for (var candidate : forSale(level(), farm)) {
                if (village.defense.training(candidate.getUUID()) || folk.animalTaken(candidate))
                    continue;
                double d = candidate.distanceToSqr(folk);
                if (d < best) {
                    best = d;
                    pet = candidate;
                    pen = farm;
                }
            }
        }
        return pet != null;
    }

    @Override
    public boolean canContinueToUse() {
        return pet != null
                && pet.isAlive()
                && Stock.isVillageStock(pet)
                && pen != null
                && shopping()
                && pen.sellAnimals
                && pen.ownsPointsAt(pet.blockPosition())
                && village() != null;
    }

    @Override
    public void start() {
        startTrip();
        folk.setClaimedAnimal(pet.getUUID());
    }

    @Override
    public void stop() {
        folk.setClaimedAnimal(null);
        folk.getNavigation().stop();
        pen = null;
        pet = null;
    }

    @Override
    public void tick() {
        if (!canContinueToUse()) {
            pet = null;
            return;
        }
        if (!NavigationTargets.atInteraction(folk, pet.blockPosition(), pen, 2.8)) {
            if (!continueTrip(() -> approachForTrip(pet.blockPosition(), pen, 2.8, .6))) pet = null;
            return;
        }
        var seller = seller(village(), pen);
        if (seller != null
                && !village().defense.training(pet.getUUID())
                && forSale(level(), pen).contains(pet)) {
            int price = PRICE;
            int paid = folk.spend(price);
            if (paid == price) {
                seller.earn(price);
                Husbandry.release(level(), pet);
                pet.setTame(true, true);
                pet.setOwnerUUID(folk.getUUID());
                pet.setOrderedToSit(false);
                pet.setInSittingPose(false);
                folk.setPetId(pet.getUUID());
                folk.addHappiness(15);
                playSound(SoundEvents.VILLAGER_CELEBRATE, .9F, 1.1F);
                level().sendParticles(
                                ParticleTypes.HEART,
                                pet.getX(),
                                pet.getY() + 1,
                                pet.getZ(),
                                10,
                                .4,
                                .4,
                                .4,
                                0);
            } else if (paid > 0) folk.credit(paid);
        }
        pet = null;
    }
}
