package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.VillageEconomy.Purpose;
import com.eli.townsfolk.village.economy.VillageEconomy.Quote;
import com.eli.townsfolk.village.logistics.LocalDeliveries;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Keeps one temporary shop reservation per buyer and tracks waiting customers at each counter. */
final class VillageOrders {
    private final Village village;
    private final VillageEconomy economy;

    VillageOrders(Village village, VillageEconomy economy) {
        this.village = village;
        this.economy = economy;
    }

    private final Map<UUID, Quote> quotes = new HashMap<>();

    void remove(UUID buyer) {
        quotes.remove(buyer);
    }

    boolean reserve(UUID buyer, Quote offer) {
        return quotes.putIfAbsent(buyer, offer) == null;
    }

    /** Existing commitments reduce the money available for a second purchase. */
    int committed(TownsfolkEntity buyer) {
        expireQuotes((ServerLevel) buyer.level());
        Quote quote = quotes.get(buyer.getUUID());
        return quote == null ? 0 : quote.quantity() * quote.unitPrice();
    }

    private void expireQuotes(ServerLevel level) {
        quotes.values().removeIf(quote -> quote.expires() <= level.getGameTime());
    }

    private int reservedStock(ServerLevel level, BlockPos chest, ItemStack stack) {
        expireQuotes(level);
        BlockPos stock = StorageAccess.canonical(level, chest);
        return quotes.values().stream()
                .filter(
                        quote ->
                                StorageAccess.canonical(level, quote.chest()).equals(stock)
                                        && ItemStack.isSameItemSameComponents(
                                                quote.product(), stack))
                .mapToInt(Quote::quantity)
                .sum();
    }

    int unreserved(ServerLevel level, BlockPos chest, ItemStack stack) {
        Container container = StorageAccess.container(level, chest);
        if (container == null) return 0;
        int stock =
                WorkSupplies.count(
                        container, other -> ItemStack.isSameItemSameComponents(other, stack));
        return Math.max(0, stock - reservedStock(level, chest, stack));
    }

    int reserved(ServerLevel level, Building seller, Item item) {
        expireQuotes(level);
        return quotes.values().stream()
                .filter(q -> q.seller() == seller && q.product().is(item))
                .mapToInt(Quote::quantity)
                .sum();
    }

    Map<UUID, Quote> orders(ServerLevel level) {
        expireQuotes(level);
        return Map.copyOf(quotes);
    }

    @Nullable Quote quote(
            TownsfolkEntity buyer,
            BlockPos chest,
            Building seller,
            Predicate<ItemStack> item,
            int requested,
            Container destination) {
        ServerLevel level = (ServerLevel) buyer.level();
        if (buyer.getVillage() != village || !economy.sourceValid(seller, chest, buyer))
            return null;
        expireQuotes(level);
        if (quotes.containsKey(buyer.getUUID())) return null;
        Container stock = StorageAccess.container(level, chest);
        if (stock == null) return null;
        for (int slot = 0; slot < stock.getContainerSize(); slot++) {
            ItemStack sample = stock.getItem(slot);
            if (!VillageEconomy.saleStock(sample) || !item.test(sample)) continue;
            int available =
                    economy.tradeAmount(level, seller, chest, sample, buyer.getProfession());
            int unit = VillageEconomy.price(sample, 1, available);
            int amount = Math.min(requested, Math.min(available, economy.workBudget(buyer) / unit));
            while (amount > 0
                    && !WorkSupplies.room(
                            destination,
                            economy.purchaseBasis(sample.copyWithCount(amount), unit * amount)))
                amount--;
            if (amount <= 0) continue;
            Quote quote =
                    new Quote(
                            chest.immutable(),
                            seller,
                            sample.copyWithCount(1),
                            amount,
                            unit,
                            level.getGameTime() + 1800,
                            Purpose.WORK);
            quotes.put(buyer.getUUID(), quote);
            return quote;
        }
        return null;
    }

    int queuePlace(ServerLevel level, UUID buyer, Quote order) {
        if (quotes.size() < 2 || !active(level, buyer, order)) return 1;
        int place = 1;
        for (var entry : quotes.entrySet()) {
            var next = entry.getValue();
            UUID id = entry.getKey();
            if (id.equals(buyer)
                    || !next.chest().equals(order.chest())
                    || next.expires() <= level.getGameTime()) continue;
            if (!(level.getEntity(id) instanceof TownsfolkEntity peer)
                    || !peer.isAlive()
                    || peer.isSleeping()
                    || !order.chest().closerToCenterThan(peer.position(), 4.5)) continue;
            if (peer.getHunger() < 20
                    || next.expires() < order.expires()
                    || next.expires() == order.expires() && id.compareTo(buyer) < 0) place++;
        }
        return place;
    }

    boolean active(ServerLevel level, UUID buyer, Quote quote) {
        return quotes.get(buyer) == quote && quote.expires() > level.getGameTime();
    }

    /** LocalDeliveries has checked the carrier at the seller and the buyer's current assignment. */
    ItemStack collectForDelivery(TownsfolkEntity buyer, Quote quote) {
        ServerLevel level = (ServerLevel) buyer.level();
        if (quote.purpose() != Purpose.WORK
                || buyer.getVillage() != village
                || !active(level, buyer.getUUID(), quote)) return ItemStack.EMPTY;
        cancel(buyer.getUUID(), quote);
        int price = quote.unitPrice() * quote.quantity();
        if (economy.workFunds(buyer) < price + LocalDeliveries.fee(price)) return ItemStack.EMPTY;
        ItemStack cargo =
                economy.checkout(
                        level,
                        buyer,
                        quote.chest(),
                        quote.seller(),
                        stack -> ItemStack.isSameItemSameComponents(stack, quote.product()),
                        quote.quantity(),
                        Purpose.WORK,
                        null,
                        quote.unitPrice());
        if (!cargo.isEmpty()) ModComponents.unmark(cargo);
        return cargo;
    }

    void cancel(UUID buyer, Quote quote) {
        quotes.remove(buyer, quote);
    }

    ItemStack complete(TownsfolkEntity buyer, Quote quote, double reach) {
        ServerLevel level = (ServerLevel) buyer.level();
        if (quote == null
                || quote.purpose() != Purpose.WORK
                || buyer.getVillage() != village
                || !active(level, buyer.getUUID(), quote)
                || !NavigationTargets.atInteraction(buyer, quote.chest(), null, reach))
            return ItemStack.EMPTY;
        cancel(buyer.getUUID(), quote);
        return economy.checkout(
                level,
                buyer,
                quote.chest(),
                quote.seller(),
                stack -> ItemStack.isSameItemSameComponents(stack, quote.product()),
                quote.quantity(),
                Purpose.WORK,
                buyer.inventory,
                quote.unitPrice());
    }
}
