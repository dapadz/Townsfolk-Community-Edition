package com.eli.townsfolk.entity.ai.farming;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.AgriculturalFields.Mode;
import com.eli.townsfolk.village.farming.FarmPlots;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Share one inventory snapshot and one set of demand scores across all candidate beds. */
final class FieldSowing {
    private final ServerLevel level;
    private final Building farm;
    private final Village village;
    private final TownsfolkEntity worker;
    private @Nullable List<Item> market;
    private final Map<Item, ItemStack> carried = new LinkedHashMap<>();
    private final Map<Item, Integer> demand = new HashMap<>();
    private final List<AgriculturalFields.Summary> fields;
    private final List<Item> local = new ArrayList<>();
    private boolean checkedShelves;
    boolean ambiguous, wrongSoil, needsSeeds;
    private @Nullable Item requested;

    FieldSowing(ServerLevel level, Village village, Building farm, TownsfolkEntity worker) {
        this.worker = worker;
        this.level = level;
        this.village = village;
        this.farm = farm;
        fields = AgriculturalFields.planning(level, village, farm);
        for (int i = 0; i < worker.inventory.getContainerSize(); i++) {
            ItemStack stack = worker.inventory.getItem(i);
            if (FarmPlots.seed(stack) && !HouseholdStorage.forRestock(stack))
                carried.putIfAbsent(stack.getItem(), stack);
        }
        local.addAll(carried.keySet());
    }

    private List<Item> local() {
        if (!checkedShelves) {
            checkedShelves = true;
            for (Item item : AgriculturalFields.storedSeeds(level, village, farm)) {
                if (!local.contains(item)) local.add(item);
            }
        }
        return local;
    }

    /** Single-variety rows fill their gaps without silently converting a mixed vegetable garden. */
    private @Nullable Item inferred(BlockPos soil, int section) {
        Item missing = farm.agriculture.missing(soil);
        if (missing != null) return missing;
        Item beside = null;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            var next = soil.relative(side);
            if (!LoadedChunks.contains(level, next)
                    || section != AgriculturalFields.index(farm, next)
                    || !farm.ownsFarmBed(village, next)) continue;
            Item seed = FarmPlots.plantingItem(level.getBlockState(next.above()));
            if (seed == null || !FarmPlots.soil(level.getBlockState(next))) continue;
            if (beside != null && beside != seed) return null;
            beside = seed;
        }
        if (beside != null) return beside;
        var crops = fields.get(section).crops();
        return crops.size() == 1 ? AgriculturalFields.seed(crops.keySet().iterator().next()) : null;
    }

    private int score(Item item) {
        return demand.computeIfAbsent(item, seed -> AgriculturalDemand.score(village, seed));
    }

    boolean retain(BlockPos occupied, Item current) {
        for (Item item : local()) {
            if (score(item) <= score(current)) continue;
            var crop = FarmPlots.planted(item.getDefaultInstance());
            if (crop != null && !FarmPlots.riceRoot(crop) && crop.canSurvive(level, occupied))
                return false;
        }
        return true;
    }

    private @Nullable Item bestSeed(BlockPos plot, List<Item> seeds, boolean byDemand) {
        Item result = null;
        for (Item item : seeds) {
            if (!FarmPlots.canPlant(level, plot, item.getDefaultInstance())) continue;
            if (!byDemand && result != null) return null;
            if (result == null || score(item) > score(result)) result = item;
        }
        return result;
    }

    @Nullable ItemStack choose(BlockPos soil) {
        int section = AgriculturalFields.index(farm, soil);
        var rule = farm.agriculture.get(section);
        if (section < 0 || !rule.sow()) return null;
        var plot = soil.above();
        Item wanted;
        if (rule.mode() == Mode.SINGLE) {
            wanted = AgriculturalFields.seed(rule.seedId());
            if (wanted == null) {
                wrongSoil = true;
                return null;
            }
        } else if (rule.mode() == Mode.DEMAND) {
            wanted = bestSeed(plot, local(), true);
            if (wanted == null) {
                for (Item candidate : AgriculturalFields.seeds()) {
                    if (score(candidate) > 0
                            && (wanted == null || score(candidate) > score(wanted))
                            && FarmPlots.canPlant(level, plot, candidate.getDefaultInstance()))
                        wanted = candidate;
                }
            }
        } else {
            wanted = inferred(soil, section);
            if (wanted == null) {
                if (!fields.get(section).crops().isEmpty()) {
                    ambiguous = true;
                    return null;
                }
                wanted = bestSeed(plot, local(), false);
                if (wanted == null && local().isEmpty()) {
                    // A first planting is safe only when the market offers a single viable variety.
                    if (market == null)
                        market = StorageAccess.availableSupplies(worker, village, FarmPlots::seed);
                    wanted = bestSeed(plot, market, false);
                }
                if (wanted == null && !local().isEmpty()) {
                    if (local().stream()
                            .anyMatch(
                                    seed ->
                                            FarmPlots.canPlant(
                                                    level, plot, seed.getDefaultInstance())))
                        ambiguous = true;
                    else wrongSoil = true;
                    return null;
                }
            }
        }
        if (wanted == null) {
            // An unlabelled empty field has no evidence for purchasing an arbitrary market seed.
            if (rule.mode() == Mode.KEEP) ambiguous = true;
            else wrongSoil = true;
            return null;
        }
        if (!FarmPlots.canPlant(level, plot, wanted.getDefaultInstance())) {
            wrongSoil = true;
            return null;
        }
        if (carried.containsKey(wanted)) return carried.get(wanted);
        needsSeeds = true;
        if (requested == null) requested = wanted;
        return null;
    }

    void request(TownsfolkEntity worker) {
        Item item = requested;
        if (item != null) FetchSupplyGoal.request(worker, stack -> stack.is(item), 8, false);
    }
}
