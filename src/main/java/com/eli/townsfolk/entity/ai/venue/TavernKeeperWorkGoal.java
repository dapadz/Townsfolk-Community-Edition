package com.eli.townsfolk.entity.ai.venue;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.hospitality.Hospitality;
import com.eli.townsfolk.village.hospitality.VenueInterior;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Comparator;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** A guest is charged at the table, never while a server is crossing the dining room. */
public class TavernKeeperWorkGoal extends AbstractWorkGoal {
    private enum Job {
        SERVE,
        TRAY,
        BUY,
        STORE,
        RETURN
    }

    private Job job = Job.RETURN;
    private TownsfolkEntity guest;
    private Hospitality.Offer tray;
    private StorageAccess.Source supplier;
    private Hospitality.Kind purchase;
    private int quantity;
    private long nextDelivery, nextRestock, nextSearch;
    private String idle = "village.tavern.wait";

    public TavernKeeperWorkGoal(TownsfolkEntity folk) {
        super(folk, Profession.TAVERN_KEEPER);
    }

    private boolean open() {
        return workplace != null
                && village() != null
                && ResidentRoutine.venueOpen(level().getDayTime(), village(), workplace.type);
    }

    @Override
    public boolean canUse() {
        if (folk.isIll() || folk.isJailed() || folk.isUnderArrest() || ResidentRoutine.dayOff(folk))
            return false;
        if (super.canUse()) return true;
        if (retry > 0
                || village() == null
                || folk.isSleeping()
                || folk.isChatting()
                || folk.getHunger() < 12
                || Events.excusedFromWork(folk)) return false;
        workplace = ProfessionBuildings.workplace(folk);
        if (!open() || !BuildingScanner.contentsLoaded(level(), workplace)) return false;
        finished = false;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return !finished
                && village() != null
                && workplace != null
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && village().buildings.get(workplace.framePos.asLong()) == workplace
                && BuildingScanner.contentsLoaded(level(), workplace)
                && (phase() == Schedule.Activity.WORK || open())
                && !folk.isSleeping()
                && folk.getHunger() >= 8
                && !ResidentRoutine.dayOff(folk)
                && !Events.excusedFromWork(folk);
    }

    // An idle waiter must stay with this register instead of rotating to another tavern.
    @Override
    protected boolean stillSearching() {
        return true;
    }

    @Override
    protected Component searchingReason() {
        return Text.t(idle);
    }

    @Override
    protected boolean needDeposit() {
        return folk.inventoryFull() && workplace != null && folk.hasStockFor(workplace);
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        long now = level().getGameTime();
        if (workplace == null || now < nextSearch) return null;
        nextSearch = now + 20;
        var village = requireVillage();
        guest = null;
        tray = null;
        supplier = null;
        boolean owner = workplace.tavern.operates(level(), village, workplace, folk);
        if (open()) {
            var guests =
                    level().getEntitiesOfClass(
                                    TownsfolkEntity.class,
                                    workplace.aabb(),
                                    person ->
                                            person != folk
                                                    && Hospitality.waiting(
                                                            level(), workplace, person));
            guests.sort(Comparator.comparingDouble(folk::distanceToSqr));
            for (var person : guests) {
                if (Celebrations.sponsored(person, workplace)) {
                    job = Job.SERVE;
                    guest = person;
                    return Hospitality.place(person);
                }
                var order = Hospitality.request(level(), village, workplace, folk, person);
                if (order == null) continue;
                if (order.chest() != null) {
                    if (isBlacklisted(order.chest())
                            || !WorkSupplies.room(folk.services.supplies, order.item())) continue;
                    job = Job.TRAY;
                    guest = person;
                    tray = order;
                    return order.chest();
                }
                job = Job.SERVE;
                guest = person;
                return Hospitality.place(person);
            }
        }

        // Bring delivered or self-collected goods to the shared cellar for the next shift.
        if (!workplace.shopBusy && folk.inventoryHas(TavernKeeperWorkGoal::cargo)) {
            for (var pos : workplace.containers) {
                var stock = StorageAccess.container(level(), pos);
                if (stock == null || isBlacklisted(pos)) continue;
                if (folk.inventoryHas(
                        s -> cargo(s) && WorkSupplies.room(stock, forCellar(s.copyWithCount(1))))) {
                    job = Job.STORE;
                    return pos;
                }
            }
        }
        var bar =
                workplace.workstations.stream()
                        .filter(chunkPosition -> LoadedChunks.contains(level(), chunkPosition))
                        .filter(p -> !isBlacklisted(p))
                        .min(Comparator.comparingDouble(pos -> pos.distSqr(folk.blockPosition())))
                        .orElse(null);
        idle =
                bar == null
                        ? "village.tavern.no_station"
                        : open() ? "village.tavern.wait" : "village.tavern.preparing";
        if (bar == null) return null;
        // Report to the assigned bar first, including after a failed collection.
        if (!VenueInterior.floor(level(), workplace).contains(folk.blockPosition())) {
            job = Job.RETURN;
            return bar;
        }
        if (owner
                && (village.deliveries.inTransit(folk)
                        || village.deliveries.order(level(), folk.getUUID()) != null)) {
            if (village.deliveries.inTransit(folk)) nextDelivery = now;
            idle = "village.delivery.wait";
        } else if (owner && now >= nextRestock) {
            nextRestock = now + 80;
            int[] counts = Hospitality.counts(level(), village, workplace);
            if (java.util.Arrays.stream(counts).sum() == 0) idle = "village.tavern.no_menu_stock";
            int budget = workplace.tavern.available(folk);
            for (var kind : Hospitality.priorities(workplace)) {
                if (budget <= 0) break;
                int need =
                        Hospitality.target(level(), village, workplace, kind)
                                - counts[kind.ordinal()];
                if (need <= 0) continue;
                int quantity = Math.min(kind == Hospitality.Kind.FOOD ? 16 : 4, need);
                var plan =
                        village.deliveries.plan(
                                folk,
                                workplace,
                                kind::accepts,
                                quantity,
                                kind::supplier,
                                counts[kind.ordinal()] == 0,
                                now >= nextDelivery);
                if (plan.sent()) {
                    nextDelivery = now + 1200;
                    idle = "village.delivery.wait";
                    break;
                }
                // A short trip can wait until closing. A delayed distant order can also
                // be collected in person then, but never by abandoning an open counter.
                if (plan.waitForCourier()) {
                    idle = "village.delivery.wait";
                    break;
                }
                if (open() || plan.source() == null) continue;
                var trip =
                        StorageAccess.purchaseTrip(
                                folk,
                                village,
                                stack ->
                                        kind.accepts(stack)
                                                && VillageEconomy.price(stack, 1, stack.getCount())
                                                        <= budget,
                                Set.of(),
                                reach(),
                                false,
                                seller ->
                                        kind.supplier(seller) && seller == plan.source().seller());
                if (trip == null) {
                    if (!com.eli.townsfolk.entity.ai.nav.NavigationTargets.deferred(folk))
                        StorageAccess.blocked(folk, plan.source().chest());
                    continue;
                }
                if (isBlacklisted(trip.source().chest())) continue;
                supplier = trip.source();
                purchase = kind;
                this.quantity = quantity;
                job = Job.BUY;
                return supplier.chest();
            }
        }
        return null;
    }

    private static boolean cargo(ItemStack stack) {
        return Hospitality.kind(stack) != null
                        && (WorkSupplies.cost(stack) > 0 || ModComponents.isMarked(stack))
                || ModComponents.isMarked(stack)
                        && (DrinkProduction.vessel(stack)
                                || stack.is(net.minecraft.world.item.Items.BOWL));
    }

    private static ItemStack forCellar(ItemStack stack) {
        if (WorkSupplies.cost(stack) > 0 && ModComponents.isMarked(stack))
            ModComponents.unmark(stack);
        return stack;
    }

    @Override
    protected boolean requiresExactApproach(BlockPos target) {
        return job == Job.TRAY
                || job == Job.STORE
                || job == Job.BUY
                || super.requiresExactApproach(target);
    }

    @Override
    protected int duration() {
        return job == Job.SERVE ? 40 : 15;
    }

    @Override
    protected int xpPerAction() {
        return job == Job.RETURN ? 0 : 6;
    }

    @Override
    public void tick() {
        if (job == Job.BUY && (phase == Phase.WALK || phase == Phase.ACT) && open()) {
            nav().stop();
            folk.setWorking(false);
            phase = Phase.IDLE;
            target = null;
            nextSearch = 0;
        }
        if (phase == Phase.WALK && job == Job.SERVE && guest != null && guest.isAlive()) {
            if (!Hospitality.waiting(level(), workplace, guest)) {
                finished = true;
                return;
            }
            var place = Hospitality.place(guest);
            if (!place.equals(target)) {
                target = place;
                startTrip();
            }
        }
        super.tick();
    }

    @Override
    protected void performAction(BlockPos pos) {
        var village = requireVillage();
        switch (job) {
            case RETURN -> {}
            case BUY -> {
                if (supplier == null
                        || !pos.equals(supplier.chest())
                        || !purchase.supplier(supplier.seller())
                        || !Hospitality.priorities(workplace).contains(purchase)
                        || !workplace.tavern.operates(level(), village, workplace, folk)) return;
                var goods =
                        folk.buyAt(
                                village,
                                pos,
                                supplier.seller(),
                                purchase::accepts,
                                quantity,
                                false,
                                reach());
                if (goods.isEmpty()) {
                    shelve(pos);
                    return;
                }
                ModComponents.unmark(goods);
                ItemStack rest = folk.addToInventory(goods);
                if (!rest.isEmpty()) folk.spawnAtLocation(rest);
            }
            case STORE -> {
                if (workplace.shopBusy || !workplace.containers.contains(pos)) return;
                var store = StorageAccess.container(level(), pos);
                if (store == null) return;
                for (int i = 0; i < folk.inventory.getContainerSize(); i++) {
                    var item = folk.inventory.getItem(i);
                    if (item.isEmpty() || !cargo(item)) continue;
                    var rest = Village.insert(store, forCellar(item.copy()));
                    if (rest.getCount() < item.getCount()) {
                        folk.inventory.removeItem(i, item.getCount() - rest.getCount());
                        village.contentsChanged();
                    }
                }
            }
            case TRAY -> {
                if (tray != null
                        && guest != null
                        && pos.equals(tray.chest())
                        && tray.venue() == workplace)
                    Hospitality.fillTray(level(), village, folk, guest, tray);
            }
            case SERVE -> {
                if (guest != null
                        && withinReach(Hospitality.place(guest))
                        && Hospitality.serve(level(), village, workplace, folk, guest)) {
                    level().sendParticles(
                                    ParticleTypes.HAPPY_VILLAGER,
                                    guest.getX(),
                                    guest.getY() + 1.6,
                                    guest.getZ(),
                                    4,
                                    .3,
                                    .2,
                                    .3,
                                    0);
                    playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, .35F, 1F);
                }
            }
        }
    }

    @Override
    public void stop() {
        super.stop();
        guest = null;
        tray = null;
    }
}
