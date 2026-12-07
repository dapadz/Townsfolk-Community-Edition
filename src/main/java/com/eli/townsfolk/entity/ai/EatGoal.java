package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.trade.CounterQueue;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Bank;
import com.eli.townsfolk.village.economy.Bank.Desk;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.economy.VillageEconomy.Quote;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.StorageAccess.Trip;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Seeks food and performs the meal action when hunger warrants interrupting the current routine.
 */
public class EatGoal extends TownsfolkGoal {
    public static final double REACH = 2.5;

    private final boolean urgent;
    private final Map<BlockPos, Long> blocked = new HashMap<>();
    private @Nullable Trip trip;
    private @Nullable Desk desk;
    private @Nullable Quote order;
    private final CounterQueue counter = new CounterQueue();
    private @Nullable VillageEconomy orderedFrom;
    private @Nullable Component tripStatus;
    private @Nullable Building diningRoom;
    private ItemStack food = ItemStack.EMPTY;
    private @Nullable ItemStack previousHand;
    private int eatTimer;
    private long retryAt;
    private boolean findMealAfterWaking;

    public EatGoal(TownsfolkEntity folk) {
        this(folk, false);
    }

    // Goal.setFlags only copies controls into its internal set. Use the base implementation
    // directly.
    @SuppressWarnings("this-escape")
    public EatGoal(TownsfolkEntity folk, boolean urgent) {
        super(folk);
        this.urgent = urgent;
        super.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        long now = this.level().getGameTime();
        if (now < this.retryAt || this.folk.isJailed() || this.folk.isUnderArrest()) return false;
        if (this.urgent) {
            if (!this.folk.isHungry()) return false;
            boolean needsFoodFirst =
                    ResidentRoutine.criticalHunger(this.folk)
                            || !this.folk.isSleeping()
                                    && (this.folk.getHunger() < 20
                                            || this.folk.inventoryHas(EatGoal::carriedMeal))
                            || Hospital.needsCare(this.folk)
                            || this.folk.healthForTriage() > this.folk.getHealth();
            if (!needsFoodFirst || Hospital.hasBedsideMeal(this.folk)) return false;
        } else if (this.folk.isSleeping() || !this.folk.isHungry() && !this.timeToRestock())
            return false;
        this.trip = null;
        this.desk = null;
        this.findMealAfterWaking = false;
        if (this.folk.inventoryHas(EatGoal::carriedMeal)) return this.folk.isHungry();
        Village village = this.village();
        if (village != null) {
            this.blocked.values().removeIf(until -> until <= now);
            if (this.folk.isSleeping()) {
                this.findMealAfterWaking =
                        StorageAccess.hasMealStock(
                                this.folk, village, VillageEconomy::meal, this.blocked.keySet());
                if (this.findMealAfterWaking) return true;
            } else if (this.chooseTrip(village)) {
                return true;
            }
        }
        this.retryAt =
                now
                        + (NavigationTargets.deferred(this.folk)
                                ? 3 + Math.floorMod(folk.getId(), 5)
                                : this.urgent ? 60 : 160);
        return false;
    }

    public static boolean carriedMeal(ItemStack item) {
        return VillageEconomy.meal(item) && !HouseholdStorage.forRestock(item);
    }

    /** Spread optional refills over free time. No shopping parade at the start of lunch. */
    private boolean timeToRestock() {
        if (this.folk.isChild()
                || this.folk.isIll()
                || this.folk.getHunger() >= 65
                || this.folk.inventoryFull()) return false;
        Schedule.Activity activity = this.phase();
        if (activity != Schedule.Activity.MORNING && activity != Schedule.Activity.LEISURE
                || ResidentRoutine.goHome(this.folk)) return false;
        return Math.floorMod(this.level().getGameTime() + this.folk.getUUID().hashCode(), 600) < 60;
    }

    @Override
    public boolean canContinueToUse() {
        return (this.findMealAfterWaking || this.trip != null || !this.food.isEmpty())
                && !this.folk.isSleeping()
                && !this.folk.isJailed()
                && !this.folk.isUnderArrest();
    }

    @Override
    public void start() {
        this.eatTimer = 0;
        SitGoal.standUp(this.folk);
        this.resetStuck();
        if (this.folk.isSleeping()) this.folk.stopSleeping();
        if (this.trip == null) {
            this.food =
                    this.folk.takeFromInventory(
                            s ->
                                    carriedMeal(s)
                                            && com.eli.townsfolk.village.community.ResidentHabits
                                                    .favourite(folk, s),
                            1);
            if (this.food.isEmpty())
                this.food = this.folk.takeFromInventory(EatGoal::carriedMeal, 1);
        } else this.followMealRoute();
    }

    @Override
    public void tick() {
        if (this.findMealAfterWaking) {
            this.findMealAfterWaking = false;
            Village village = this.village();
            if (village != null && this.chooseTrip(village)) this.followMealRoute();
            else
                this.retryAt =
                        this.level().getGameTime() + (NavigationTargets.deferred(folk) ? 5 : 100);
        }
        if (!this.food.isEmpty()) {
            this.eat();
            return;
        }
        if (this.trip == null) {
            return;
        }

        var source = this.trip.source();
        if (counter.pause(folk, order)) return;
        if (NavigationTargets.atInteraction(this.folk, source.chest(), this.diningRoom, REACH)) {
            this.folk.getNavigation().stop();
            Village village = this.village();
            if (this.desk != null) {
                if (village != null && Bank.lendCash(this.folk, this.desk, REACH)) this.trip = null;
                else this.endTrip();
                return;
            }
            ItemStack meals =
                    village == null ? ItemStack.EMPTY : this.collectMeals(village, source);
            if (meals.isEmpty()) {
                this.endTrip();
                return;
            }
            this.trip = null;
            this.clearTripStatus();
            if (this.diningRoom != null && !source.household() || this.folk.isHungry())
                this.food = meals.split(1);
            if (!meals.isEmpty()) {
                ItemStack remainder = this.folk.addToInventory(meals);
                if (!remainder.isEmpty()) this.folk.spawnAtLocation(remainder);
            }
        } else {
            // Keep the reservation through a temporary blockage or a busy search tick.
            if (!this.continueTrip(
                    () -> this.approachForTrip(source.chest(), diningRoom, REACH, .65))) {
                if (this.trip.route() != null) this.failedApproach(this.trip.route().getTarget());
                this.endTrip();
            }
        }
    }

    protected void dineAt(Building room, Trip plannedTrip) {
        this.diningRoom = room;
        this.trip = plannedTrip;
    }

    protected void finishedMeal() {}

    protected void failedApproach(BlockPos stand) {}

    private ItemStack collectMeals(Village village, StorageAccess.Source source) {
        if (source.household())
            return StorageAccess.takeHomeMeals(this.folk, source.chest(), REACH);
        if (this.order != null) return village.economy.collectMeal(this.folk, this.order, REACH);
        if (source.seller() != null) return ItemStack.EMPTY;
        if (StorageAccess.publicFoodSource(village, this.folk, source.chest()))
            return this.folk.buyMealAt(village, source.chest(), null);
        return village.economy.importedMeal(
                this.level(),
                this.folk,
                source.chest(),
                REACH,
                this.folk.isChild() || this.folk.services.hospitalBed != null ? 1 : 3);
    }

    private boolean chooseTrip(Village village) {
        this.trip =
                StorageAccess.purchaseTrip(
                        this.folk,
                        village,
                        VillageEconomy::meal,
                        this.blocked.keySet(),
                        REACH,
                        true);
        if (this.trip == null
                && !NavigationTargets.deferred(this.folk)
                && StorageAccess.needsFoodCredit(this.folk, village)) {
            this.desk = Bank.desk(this.folk, this.blocked.keySet(), REACH);
            if (this.desk != null)
                this.dineAt(
                        this.desk.bank(),
                        new Trip(
                                new StorageAccess.Source(this.desk.lectern(), null),
                                this.desk.route()));
        }
        return this.trip != null;
    }

    private void followMealRoute() {
        var source = this.trip.source();
        if (source.household() && this.village() != null)
            this.diningRoom = this.village().homeOf(this.folk.getUUID());
        if (source.seller() != null) {
            Village village = this.village();
            if (village == null) {
                this.endTrip();
                return;
            }
            this.orderedFrom = village.economy;
            this.order = this.orderedFrom.reserveMeal(this.folk, source.chest(), source.seller());
            if (this.order == null) {
                this.endTrip();
                return;
            }
        }
        this.tripStatus =
                this.desk == null
                        ? Text.t("village.economy.food_pickup")
                        : Text.t("village.economy.food_credit");
        this.folk.setWorkStatus(this.tripStatus);
        this.startTrip();
        if (this.trip.route() != null
                && !this.continueTrip(
                        () -> this.roadNavigation().followInteraction(this.trip.route(), 0.65)))
            this.endTrip();
    }

    private void endTrip() {
        long now = this.level().getGameTime();
        this.blocked.put(this.trip.source().chest(), now + 200);
        this.retryAt = now + 20;
        this.trip = null;
    }

    private void eat() {
        if (this.previousHand == null) {
            this.previousHand = this.folk.getMainHandItem().copy();
            this.folk.getNavigation().stop();
            this.folk.setItemInHand(InteractionHand.MAIN_HAND, this.food);
            this.folk.setAction(TownsfolkEntity.Action.EAT);
        }
        if (++this.eatTimer % 5 == 0) {
            this.level()
                    .sendParticles(
                            new ItemParticleOption(ParticleTypes.ITEM, this.food),
                            this.folk.getX(),
                            this.folk.getY() + 1.2,
                            this.folk.getZ(),
                            4,
                            0.1,
                            0.1,
                            0.1,
                            0.05);
            this.playSound(SoundEvents.GENERIC_EAT, 0.5F, 1.0F);
        }
        if (this.eatTimer >= 32) {
            this.folk.patientRecord.meal(this.folk, this.food);
            FoodProperties properties = this.food.get(DataComponents.FOOD);
            this.folk.feed(properties != null ? properties.nutrition() : 3);
            com.eli.townsfolk.village.community.ResidentHabits.ate(folk, food);
            this.finishedMeal();
            this.food = ItemStack.EMPTY;
            this.restoreHand();
        }
    }

    @Override
    public void stop() {
        counter.reset(folk);
        this.folk.getNavigation().stop();
        this.folk.setAction(TownsfolkEntity.Action.IDLE);
        if (this.order != null && this.orderedFrom != null)
            this.orderedFrom.cancel(this.folk.getUUID(), this.order);
        this.order = null;
        this.orderedFrom = null;
        this.desk = null;
        this.clearTripStatus();
        if (!this.food.isEmpty()) {
            ItemStack remainder = this.folk.addToInventory(this.food);
            if (!remainder.isEmpty()) {
                this.folk.spawnAtLocation(remainder);
            }
        }
        this.food = ItemStack.EMPTY;
        this.restoreHand();
        this.diningRoom = null;
        this.trip = null;
        this.findMealAfterWaking = false;
    }

    private void clearTripStatus() {
        if (this.tripStatus != null && this.tripStatus.equals(this.folk.getWorkStatus()))
            this.folk.setWorkStatus(Component.empty());
        this.tripStatus = null;
    }

    private void restoreHand() {
        if (this.previousHand != null) {
            this.folk.setItemInHand(InteractionHand.MAIN_HAND, this.previousHand);
            this.previousHand = null;
        }
    }
}
