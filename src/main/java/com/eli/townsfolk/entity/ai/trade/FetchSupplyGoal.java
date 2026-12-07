package com.eli.townsfolk.entity.ai.trade;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.Bank;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.farming.FarmPlots;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

/** Collects materials needed to resume a workplace task. */
public final class FetchSupplyGoal extends TownsfolkGoal {
    private static final double REACH = 2.5;

    private record Request(Predicate<ItemStack> item, int count, long expires, boolean essential) {}

    private static final Map<TownsfolkEntity, Request> REQUESTS = new WeakHashMap<>();
    private Request request;
    private Request offered;
    private TownsfolkEntity stranded;
    private long retrieveUntil;
    private StorageAccess.Trip trip;
    private BlockPos importPoint;
    private Bank.Desk loanDesk;
    private BlockPos gift;
    private Building workplace;
    private VillageEconomy.Quote quote;
    private final CounterQueue counter = new CounterQueue();
    private int retry;

    public FetchSupplyGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public static void request(
            TownsfolkEntity folk, Predicate<ItemStack> item, int count, boolean essential) {
        if (folk.services.deliveryCarrier != null
                && folk.getVillage() != null
                && folk.getVillage().deliveries.inTransit(folk)) return;
        if (count > 0)
            REQUESTS.putIfAbsent(
                    folk,
                    new Request(
                            item,
                            Math.min(64, count),
                            folk.level().getGameTime() + 2200,
                            essential));
    }

    public static void supplied(TownsfolkEntity buyer, Predicate<ItemStack> ingredient) {
        var request = REQUESTS.get(buyer);
        if (request != null
                && WorkSupplies.count(buyer.services.supplies, ingredient.and(request.item()))
                        >= request.count()) REQUESTS.remove(buyer, request);
    }

    static void collected(TownsfolkEntity buyer) {
        REQUESTS.remove(buyer);
    }

    @Override
    public boolean canUse() {
        if (--retry > 0
                || folk.isSleeping()
                || folk.isJailed()
                || folk.isUnderArrest()
                || folk.isIll()) return false;
        if (folk.services.deliveryCarrier != null && village() != null) {
            retry = 20;
            stranded = village().deliveries.stalledCarrier(folk);
            if (stranded != null && phase() == Schedule.Activity.WORK) {
                retrieveUntil = level().getGameTime() + 360;
                return true;
            }
            stranded = null;
            if (village().deliveries.inTransit(folk)) return false;
        }
        request = REQUESTS.get(folk);
        if (request == null) return false;
        if (village() != null && village().deliveries.order(level(), folk.getUUID()) != null) {
            retry = 12;
            folk.setWorkStatus(Text.t("village.delivery.wait"));
            return false;
        }
        if (request.expires() < level().getGameTime()) {
            REQUESTS.remove(folk, request);
            return false;
        }
        Village village = village();
        if (village == null) return false;
        retry = 100;
        trip = null;
        gift = null;
        importPoint = null;
        loanDesk = null;
        quote = null;
        workplace = ProfessionBuildings.workplace(folk);
        if (workplace != null) {
            for (BlockPos chest : workplace.containers) {
                var store = StorageAccess.container(level(), chest);
                if (store == null
                        || WorkSupplies.count(
                                        store, stack -> localAmount(village, chest, stack) > 0)
                                == 0) continue;
                if (NavigationTargets.atInteraction(folk, chest, null, REACH)
                        || NavigationTargets.reachable(folk, chest, null)) {
                    gift = chest;
                    return true;
                }
                if (NavigationTargets.deferred(folk)) {
                    retry = 4;
                    return false;
                }
            }
        }
        if (WorkSupplies.publicStock(folk)) {
            REQUESTS.remove(folk, request);
            return false;
        }
        var plan =
                village.deliveries.plan(
                        folk,
                        workplace,
                        request.item(),
                        request.count(),
                        seller -> folk.getProfession() != Profession.GROOM || seller != workplace,
                        request.essential() || request.expires() - level().getGameTime() < 800,
                        offered != request);
        if (!plan.self()) {
            if (plan.sent()) offered = request;
            retry = NavigationTargets.deferred(folk) ? 4 : 12;
            folk.setWorkStatus(Text.t("village.delivery.wait"));
            return false;
        }
        trip =
                StorageAccess.purchaseTrip(
                        folk,
                        village,
                        request.item(),
                        Set.of(),
                        REACH,
                        false,
                        seller ->
                                (plan.source() == null || seller == plan.source().seller())
                                        && (folk.getProfession() != Profession.GROOM
                                                || seller != workplace));
        if (trip != null && trip.source().seller() != null) {
            quote =
                    village.economy.quote(
                            folk,
                            trip.source().chest(),
                            trip.source().seller(),
                            request.item(),
                            request.count(),
                            folk.inventory);
            if (quote != null) return true;
            StorageAccess.blocked(folk, trip.source().chest());
            trip = null;
        }
        if (NavigationTargets.deferred(folk)) {
            retry = 4;
            return false;
        }
        if (plan.source() != null) {
            StorageAccess.blocked(folk, plan.source().chest());
            retry = 20;
            return false;
        }
        importPoint = village.economy.importPoint(level(), folk, request.item());
        if (importPoint == null) {
            if (NavigationTargets.deferred(folk)) {
                retry = 4;
                return false;
            }
            loanDesk = Bank.workDesk(folk, request.item(), request.count(), REACH);
            if (loanDesk != null) return true;
            if (NavigationTargets.deferred(folk)) {
                retry = 4;
                return false;
            }
            folk.setWorkStatus(Text.t("village.economy.awaiting_supply"));
            REQUESTS.remove(folk, request);
        }
        return importPoint != null;
    }

    private int localAmount(Village village, BlockPos chest, ItemStack stack) {
        if (stack.isEmpty() || !request.item().test(stack)) return 0;
        if (WorkSupplies.publicStock(folk) || !ModComponents.isMarked(stack))
            return stack.getCount();
        // Farmers may sow their own shelf stock. Leave paid orders and other producers' goods
        // alone.
        if (folk.getProfession() != Profession.FARMER
                || workplace.type != BuildingType.FARM
                || workplace.shopBusy
                || !FarmPlots.seed(stack)
                || HouseholdStorage.forRestock(stack)) return 0;
        var job = village.farms.get(folk.getUUID());
        if (job == null || job.building() != workplace.framePos.asLong()) return 0;
        return Math.min(stack.getCount(), village.economy.unreserved(level(), chest, stack));
    }

    @Override
    public void start() {
        startTrip();
        if (loanDesk != null) {
            folk.setWorkStatus(Text.t("village.bank.visit"));
            if (loanDesk.route() != null)
                continueTrip(() -> roadNavigation().followInteraction(loanDesk.route(), .65));
        }
        if (trip != null && trip.route() != null)
            continueTrip(() -> roadNavigation().followInteraction(trip.route(), .65));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (village() == null
                || folk.isSleeping()
                || folk.isIll()
                || folk.isJailed()
                || folk.isUnderArrest()) return false;
        if (stranded != null)
            return retrieveUntil > level().getGameTime()
                    && stranded == village().deliveries.stalledCarrier(folk);
        return (trip != null || importPoint != null || gift != null || loanDesk != null)
                && request != null
                && request.expires() >= level().getGameTime();
    }

    @Override
    public void tick() {
        Village village = village();
        if (stranded != null && village != null) {
            if (village.deliveries.retrieve(folk, stranded)
                    || !continueTrip(
                            () -> approachForTrip(stranded.blockPosition(), null, REACH, .65)))
                stranded = null;
            return;
        }
        if (request == null || village == null) return;
        if (loanDesk != null) {
            if (REQUESTS.get(folk) != request) {
                loanDesk = null;
                return;
            }
            if (NavigationTargets.atInteraction(folk, loanDesk.lectern(), loanDesk.bank(), REACH)) {
                var result = Bank.supply(folk, request.item(), request.count(), loanDesk, REACH);
                if (result == Bank.Result.GOODS) REQUESTS.remove(folk, request);
                if (result == Bank.Result.CASH)
                    REQUESTS.replace(
                            folk,
                            request,
                            new Request(
                                    request.item(),
                                    request.count(),
                                    level().getGameTime() + 2200,
                                    request.essential()));
                loanDesk = null;
            } else if (!continueTrip(
                    () -> approachForTrip(loanDesk.lectern(), loanDesk.bank(), REACH, .65)))
                loanDesk = null;
            return;
        }
        BlockPos at = gift != null ? gift : trip != null ? trip.source().chest() : importPoint;
        if (at == null || counter.pause(folk, quote)) return;
        if (NavigationTargets.atInteraction(folk, at, null, REACH)) {
            ItemStack goods;
            if (gift != null) {
                goods = receiveGift(village);
            } else if (trip != null) {
                goods = village.economy.complete(folk, quote, REACH);
            } else {
                goods =
                        village.economy.importGoods(
                                level(), folk, at, request.item(), request.count(), REACH);
            }
            if (!goods.isEmpty()) {
                folk.addToInventory(goods);
                village.contentsChanged();
                REQUESTS.remove(folk, request);
            } else StorageAccess.blocked(folk, at);
            trip = null;
            importPoint = null;
            gift = null;
        } else if (!continueTrip(() -> approachForTrip(at, null, REACH, .65))) {
            folk.workState = WorkState.BLOCKED;
            StorageAccess.blocked(folk, at);
            trip = null;
            importPoint = null;
            gift = null;
        }
    }

    private ItemStack receiveGift(Village village) {
        if (workplace == null
                || village.buildings.get(workplace.framePos.asLong()) != workplace
                || !workplace.containers.contains(gift)) return ItemStack.EMPTY;
        var store = StorageAccess.container(level(), gift);
        if (store == null) return ItemStack.EMPTY;
        for (int slot = 0; slot < store.getContainerSize(); slot++) {
            ItemStack sample = store.getItem(slot).copy();
            int quantity = Math.min(request.count(), localAmount(village, gift, sample));
            while (quantity > 0
                    && !WorkSupplies.room(folk.inventory, sample.copyWithCount(quantity)))
                quantity--;
            if (quantity > 0)
                return StorageAccess.take(
                        level(),
                        List.of(gift),
                        stack -> ItemStack.isSameItemSameComponents(stack, sample),
                        quantity);
        }
        return ItemStack.EMPTY;
    }

    @Override
    public void stop() {
        counter.reset(folk);
        roadNavigation().stop();
        if (village() != null && quote != null) village().economy.cancel(folk.getUUID(), quote);
        trip = null;
        request = null;
        stranded = null;
        quote = null;
        importPoint = null;
        gift = null;
        workplace = null;
        loanDesk = null;
        if (folk.getWorkStatus().equals(Text.t("village.bank.visit")))
            folk.setWorkStatus(net.minecraft.network.chat.Component.empty());
        retry = 100;
    }
}
