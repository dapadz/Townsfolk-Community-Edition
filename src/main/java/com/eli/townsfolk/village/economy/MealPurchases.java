package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.book.BookAccounts;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.community.ResidentHabits;
import com.eli.townsfolk.village.economy.VillageEconomy.Purpose;
import com.eli.townsfolk.village.economy.VillageEconomy.Quote;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Chooses affordable meals and resolves the payer for family and publicly funded meals. */
final class MealPurchases {
    private final Village village;
    private final VillageEconomy economy;
    private final VillageOrders reservations;
    private final ImportOffice imports;

    MealPurchases(
            Village village,
            VillageEconomy economy,
            VillageOrders reservations,
            ImportOffice imports) {
        this.village = village;
        this.economy = economy;
        this.reservations = reservations;
        this.imports = imports;
    }

    @Nullable TownsfolkEntity mealSponsor(ServerLevel level, TownsfolkEntity child) {
        UUID guardian = village.historyFamily.guardian(child.getUUID());
        UUID mother = child.getMotherId();
        UUID father = child.getFatherId();
        TownsfolkEntity sponsor = null;
        UUID[] sponsors = guardian == null ? new UUID[] {mother, father} : new UUID[] {guardian};
        for (UUID id : sponsors) {
            if (id != null
                    && level.getEntity(id) instanceof TownsfolkEntity parent
                    && parent.getVillage() == village
                    && economy.tradingCash(parent)
                            > (sponsor == null ? 0 : economy.tradingCash(sponsor)))
                sponsor = parent;
        }
        // A child can spend family funds even when both parents are in unloaded chunks.
        return sponsor != null
                ? sponsor
                : village.families.balance(child.getUUID()) > 0 || economy.tradingCash(child) > 0
                        ? child
                        : null;
    }

    int foodFunds(TownsfolkEntity buyer, @Nullable TownsfolkEntity payer) {
        long family = village.families.balance(buyer.getUUID());
        long personal = payer == null ? 0 : economy.tradingCash(payer);
        return (int) Math.min(Integer.MAX_VALUE, personal + family);
    }

    boolean publicMeal(TownsfolkEntity buyer, @Nullable TownsfolkEntity payer) {
        // Staff have rations at their workplace. Private shopping uses the resident's own purse.
        return buyer.services.hospitalBed != null
                || buyer.isJailed()
                || buyer.isChild()
                        && (payer == null
                                || buyer.getHunger() < 12
                                        && foodFunds(buyer, payer)
                                                < VillageEconomy.FOOD_RESERVE / 2);
    }

    private int mealBudget(ServerLevel level, TownsfolkEntity buyer) {
        TownsfolkEntity payer = buyer.isChild() ? mealSponsor(level, buyer) : buyer;
        return publicMeal(buyer, payer) ? economy.publicCash(level) : foodFunds(buyer, payer);
    }

    /** One portion can be eaten directly even if no further portion fits in the pack. */
    static int mealCapacity(TownsfolkEntity buyer, ItemStack sample, int available) {
        int now = buyer.isHungry() ? 1 : 0;
        int count = Math.min(available, Math.min(3, sample.getMaxStackSize()));
        while (count > now
                && !WorkSupplies.room(buyer.inventory, sample.copyWithCount(count - now))) count--;
        return count;
    }

    /** The same price and remaining stock are checked before pathfinding and at the counter. */
    @Nullable Quote mealOffer(
            TownsfolkEntity buyer, BlockPos chest, Building seller, int extraCash) {
        ServerLevel level = (ServerLevel) buyer.level();
        long budget = (long) mealBudget(level, buyer) + extraCash;
        if (budget <= 0 || !economy.sourceValid(seller, chest, buyer)) return null;
        Container stock = StorageAccess.container(level, chest);
        if (stock == null) return null;
        Quote best = null;
        int bestDeficit = Integer.MAX_VALUE;
        for (int i = 0; i < stock.getContainerSize(); i++) {
            ItemStack stack = stock.getItem(i);
            if (!VillageEconomy.saleStock(stack) || !VillageEconomy.meal(stack)) continue;
            boolean preferred = ResidentHabits.favourite(buyer, stack);
            if (bestDeficit == 0 && !preferred) continue;
            int available = economy.forSale(level, seller, chest, stack);
            if (available == 0) continue;
            int unit = VillageEconomy.price(stack, 1, available);
            int limit = (int) Math.min(available, budget / unit);
            if (buyer.isChild() || buyer.services.hospitalBed != null) limit = Math.min(1, limit);
            int quantity = mealCapacity(buyer, WorkSupplies.withCost(stack.copy(), 0), limit);
            if (quantity == 0) continue;
            var food = stack.get(DataComponents.FOOD);
            int deficit =
                    Math.max(0, 35 - buyer.getHunger() - 4 * (food == null ? 3 : food.nutrition()));
            if (deficit < bestDeficit || deficit == bestDeficit && preferred) {
                best =
                        new Quote(
                                chest.immutable(),
                                seller,
                                stack.copyWithCount(1),
                                quantity,
                                unit,
                                level.getGameTime() + 1800,
                                Purpose.MEAL);
                bestDeficit = deficit;
                if (deficit == 0 && preferred) break;
            }
        }
        return best;
    }

    @Nullable Quote reserveMeal(TownsfolkEntity buyer, BlockPos chest, Building seller) {
        Quote offer = mealOffer(buyer, chest, seller, 0);
        if (offer == null || !reservations.reserve(buyer.getUUID(), offer)) return null;
        return offer;
    }

    ItemStack collectMeal(TownsfolkEntity buyer, Quote offer, double reach) {
        ServerLevel level = (ServerLevel) buyer.level();
        if (offer == null
                || offer.purpose() != Purpose.MEAL
                || buyer.getVillage() != village
                || !reservations.active(level, buyer.getUUID(), offer)
                || !NavigationTargets.atInteraction(buyer, offer.chest(), null, reach))
            return ItemStack.EMPTY;
        reservations.cancel(buyer.getUUID(), offer);
        int quantity =
                mealCapacity(
                        buyer, WorkSupplies.withCost(offer.product().copy(), 0), offer.quantity());
        return economy.checkout(
                level,
                buyer,
                offer.chest(),
                offer.seller(),
                stack ->
                        VillageEconomy.meal(stack)
                                && ItemStack.isSameItemSameComponents(stack, offer.product()),
                quantity,
                Purpose.MEAL,
                null,
                offer.unitPrice());
    }

    @Nullable BlockPos importedMealPoint(ServerLevel level, TownsfolkEntity buyer) {
        return importedMealPoint(level, buyer, 0);
    }

    @Nullable BlockPos importedMealPoint(ServerLevel level, TownsfolkEntity buyer, int extraCash) {
        ItemStack sample = imports.importSample(level, VillageEconomy::meal);
        if (sample.isEmpty() || mealCapacity(buyer, sample, 1) == 0) return null;
        return (long) mealBudget(level, buyer) + extraCash >= ImportOffice.importPrice(sample)
                ? village.townHall().doorPos
                : null;
    }

    ItemStack importedMeal(ServerLevel level, TownsfolkEntity buyer, BlockPos point, double reach) {
        return importedMeal(level, buyer, point, reach, 1);
    }

    ItemStack importedMeal(
            ServerLevel level, TownsfolkEntity buyer, BlockPos point, double reach, int requested) {
        var destination = importedMealPoint(level, buyer);
        if (destination == null
                || !destination.equals(point)
                || !NavigationTargets.atInteraction(buyer, point, null, reach))
            return ItemStack.EMPTY;
        ItemStack sample = imports.importSample(level, VillageEconomy::meal);
        if (sample.isEmpty()) return ItemStack.EMPTY;
        TownsfolkEntity payer = buyer.isChild() ? mealSponsor(level, buyer) : buyer;
        boolean publicPayment = publicMeal(buyer, payer);
        int unit = ImportOffice.importPrice(sample);
        int stock = imports.remaining(sample);
        int quantity =
                mealCapacity(
                        buyer,
                        sample,
                        Math.min(Math.min(stock, requested), mealBudget(level, buyer) / unit));
        if (quantity <= 0) return ItemStack.EMPTY;
        sample.setCount(quantity);
        int price = unit * quantity;
        if (publicPayment) {
            int paid = village.withdraw(level, price, BookAccounts.Flow.FOOD, false);
            if (paid != price) return ItemStack.EMPTY;
        } else if (village.families.payMeal(buyer.getUUID(), payer, price) != price)
            return ItemStack.EMPTY;
        imports.consume(sample, quantity);
        economy.record(
                level,
                publicPayment ? village.name : payer.getFolkName(),
                "",
                sample,
                price,
                Purpose.IMPORT);
        return sample;
    }
}
