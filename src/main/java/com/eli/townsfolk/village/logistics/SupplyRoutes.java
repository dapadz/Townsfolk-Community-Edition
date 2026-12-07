package com.eli.townsfolk.village.logistics;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Compare staffed suppliers before picking a transport mode. Never start a navigation or reserve a
 * carrier just to find out how far away two doors are.
 */
final class SupplyRoutes {
    private record Pair(BlockPos a, BlockPos b) {}

    private record Measurement(int blocks, long expires) {}

    private final Map<Pair, Measurement> distances = new LinkedHashMap<>();
    private final Village village;

    SupplyRoutes(Village village) {
        this.village = village;
    }

    record Candidate(StorageAccess.Source source, int blocks, int price, ItemStack sample) {}

    private static List<BlockPos> doors(Building place) {
        var entrances = place.entrances();
        return entrances.isEmpty()
                ? List.of(place.doorPos)
                : entrances.stream().map(Building.Entrance::pos).toList();
    }

    private static int direct(Building a, Building b) {
        double squared = Double.MAX_VALUE;
        for (var start : doors(a))
            for (var end : doors(b)) squared = Math.min(squared, start.distSqr(end));
        return (int) Math.ceil(Math.sqrt(squared));
    }

    /** -1 means deferred, never a reason to send the courier to a more distant seller. */
    int blocks(TownsfolkEntity buyer, Building a, Building b) {
        if (a == b) return 0;
        var key = new Pair(a.framePos, b.framePos);
        long now = buyer.level().getGameTime();
        var cached = distances.get(key);
        if (cached != null && cached.expires > now) return cached.blocks;
        int line = direct(a, b);
        int best = Integer.MAX_VALUE;
        if (buyer.getNavigation() instanceof RoadPathNavigation navigation) {
            var ends = new HashSet<>(doors(b));
            ends.removeIf(pos -> !LoadedChunks.contains(buyer.level(), pos));
            for (var start : doors(a)) {
                if (ends.isEmpty() || !LoadedChunks.contains(buyer.level(), start)) continue;
                if (ends.contains(start)) return 0;
                var path = navigation.supplyRoute(start, ends);
                if (navigation.searchDeferred()) return -1;
                if (path == null) continue;
                double walk = 0;
                for (int i = 1; i < path.getNodeCount(); i++)
                    walk += Math.sqrt(path.getNodePos(i).distSqr(path.getNodePos(i - 1)));
                best = Math.min(best, (int) Math.ceil(walk));
                if (best <= line) break;
            }
        }
        // Unloaded stretches have no reliable terrain. The lower bound can never turn
        // a short walk into a long one. Let the physical pickup validate access.
        boolean estimated = best == Integer.MAX_VALUE;
        int distance = estimated ? line : Math.max(line, best);
        if (distances.size() >= 512) distances.remove(distances.keySet().iterator().next());
        distances.put(key, new Measurement(distance, now + (estimated ? 80 : 600)));
        return distance;
    }

    @Nullable Candidate nearest(
            TownsfolkEntity buyer,
            Building site,
            Predicate<ItemStack> item,
            Predicate<Building> supplier) {
        var level = (ServerLevel) buyer.level();
        var sources = StorageAccess.purchaseSources(buyer, village, false);
        sources.removeIf(
                s ->
                        s.seller() == null
                                || s.seller() == site
                                || !supplier.test(s.seller())
                                || StorageAccess.temporarilyBlocked(buyer, s.chest(), level));
        var minima = new java.util.HashMap<Building, Integer>();
        sources.sort(
                Comparator.comparingInt(
                        s -> minima.computeIfAbsent(s.seller(), b -> direct(site, b))));
        int money = village.economy.workFunds(buyer);
        Candidate chosen = null;
        for (var source : sources) {
            if (chosen != null
                    && minima.computeIfAbsent(source.seller(), b -> direct(site, b))
                            > chosen.blocks()) break;
            var stock = StorageAccess.container(level, source.chest());
            if (stock == null) continue;
            for (int i = 0; i < stock.getContainerSize(); i++) {
                var sample = stock.getItem(i);
                if (!VillageEconomy.saleStock(sample) || !item.test(sample)) continue;
                int available =
                        village.economy.tradeAmount(
                                level,
                                source.seller(),
                                source.chest(),
                                sample,
                                buyer.getProfession());
                if (available < 1) continue;
                int price = VillageEconomy.price(sample, 1, available);
                if (money < price) continue;
                int blocks = blocks(buyer, site, source.seller());
                if (blocks < 0) return null;
                if (chosen == null
                        || blocks < chosen.blocks
                        || blocks == chosen.blocks && price < chosen.price)
                    chosen = new Candidate(source, blocks, price, sample.copyWithCount(1));
            }
        }
        return chosen;
    }

    static boolean sameDirection(BlockPos a, BlockPos b, BlockPos from, BlockPos to) {
        double ax = b.getX() - a.getX(), az = b.getZ() - a.getZ();
        double bx = to.getX() - from.getX(), bz = to.getZ() - from.getZ();
        return ax * bx + az * bz >= .5 * Math.hypot(ax, az) * Math.hypot(bx, bz);
    }

    static int priority(ItemStack stack, boolean critical) {
        if (critical) return 2;
        return stack.has(net.minecraft.core.component.DataComponents.FOOD)
                        || stack.is(net.minecraft.world.item.Items.MILK_BUCKET)
                ? 1
                : 0;
    }
}
