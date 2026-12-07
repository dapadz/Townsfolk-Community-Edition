package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

/** The ledger, a permanent worker, and temporary helpers all interpret the same field rules. */
public final class AgriculturalFields {
    private AgriculturalFields() {}

    public enum Mode {
        KEEP,
        SINGLE,
        DEMAND,
        HARVEST,
        PAUSE
    }

    public record Rule(Mode mode, String seedId) {
        public boolean sow() {
            return mode != Mode.PAUSE && mode != Mode.HARVEST;
        }

        public boolean rice() {
            return mode == Mode.SINGLE && "farmersdelight:rice".equals(seedId);
        }

        public boolean till() {
            return sow() && !rice();
        }
    }

    private static final Rule DEFAULT = new Rule(Mode.KEEP, "");

    public static final class Rules {
        private final Map<Integer, Rule> rules = new HashMap<>();
        // Only gaps that could not be replanted need a record. Living plants speak for themselves.
        private final Map<Long, String> gaps = new HashMap<>();
        private final Map<Item, Integer> reserves = new IdentityHashMap<>();
        private List<Summary> last = List.of();
        private long scannedAt = Long.MIN_VALUE;

        public Rule get(int index) {
            return rules.getOrDefault(index, DEFAULT);
        }

        public boolean growsRice() {
            return rules.values().stream().anyMatch(Rule::rice);
        }

        public void set(int index, Mode mode, String seedId) {
            if (index < 0 || index >= BuildingZones.MAX_AREAS) return;
            if (mode == Mode.SINGLE && seed(seedId) == null) return;
            if (mode == Mode.KEEP) rules.remove(index);
            else rules.put(index, new Rule(mode, mode == Mode.SINGLE ? seedId : ""));
            reserves.clear();
            last = List.of();
        }

        public CompoundTag save() {
            var out = new CompoundTag();
            var policies = new ListTag();
            rules.forEach(
                    (index, rule) -> {
                        var tag = new CompoundTag();
                        tag.putInt("index", index);
                        tag.putString("mode", rule.mode().name());
                        tag.putString("seed", rule.seedId());
                        policies.add(tag);
                    });
            out.put("rules", policies);
            var positions = new HashMap<String, List<Long>>();
            gaps.forEach(
                    (pos, item) ->
                            positions.computeIfAbsent(item, key -> new ArrayList<>()).add(pos));
            var missing = new CompoundTag();
            positions.forEach(missing::putLongArray);
            if (!missing.isEmpty()) out.put("gaps", missing);
            return out;
        }

        public void load(CompoundTag data) {
            rules.clear();
            gaps.clear();
            reserves.clear();
            last = List.of();
            for (Tag entry : data.getList("rules", Tag.TAG_COMPOUND)) {
                CompoundTag tag = (CompoundTag) entry;
                int index = tag.getInt("index");
                if (index < 0 || index >= BuildingZones.MAX_AREAS) continue;
                try {
                    // Preserve the ID of an optional seed while its mod is absent. Never substitute
                    // another crop.
                    rules.put(
                            index,
                            new Rule(Mode.valueOf(tag.getString("mode")), tag.getString("seed")));
                } catch (IllegalArgumentException ignored) {
                    // Unknown rules fall back to keeping existing crops.
                }
            }
            CompoundTag missing = data.getCompound("gaps");
            for (String id : missing.getAllKeys()) {
                for (long pos : missing.getLongArray(id)) gaps.put(pos, id);
            }
        }

        public void copyFrom(Rules source) {
            if (source == this) return;
            rules.clear();
            rules.putAll(source.rules);
            gaps.clear();
            gaps.putAll(source.gaps);
            reserves.clear();
            reserves.putAll(source.reserves);
            last = List.of();
        }

        /**
         * Match intact fields before resized ones. A deleted section must not give its rule to its
         * successor.
         */
        public void remap(List<BoundingBox> oldAreas, List<BoundingBox> newAreas) {
            if (oldAreas.equals(newAreas)) return;
            var oldRules = Map.copyOf(rules);
            rules.clear();
            reserves.clear();
            last = List.of();
            boolean[] used = new boolean[oldAreas.size()];
            int[] source = new int[newAreas.size()];
            java.util.Arrays.fill(source, -1);
            for (int i = 0; i < source.length; i++) {
                for (int j = 0; j < used.length; j++) {
                    if (used[j] || !newAreas.get(i).equals(oldAreas.get(j))) continue;
                    source[i] = j;
                    used[j] = true;
                    break;
                }
            }
            for (int i = 0; i < source.length; i++) {
                if (source[i] < 0) {
                    long best = 0;
                    var area = newAreas.get(i);
                    for (int j = 0; j < used.length; j++) {
                        var old = oldAreas.get(j);
                        if (used[j] || !area.intersects(old)) continue;
                        long overlap =
                                (long)
                                                (Math.min(area.maxX(), old.maxX())
                                                        - Math.max(area.minX(), old.minX())
                                                        + 1)
                                        * (Math.min(area.maxY(), old.maxY())
                                                - Math.max(area.minY(), old.minY())
                                                + 1)
                                        * (Math.min(area.maxZ(), old.maxZ())
                                                - Math.max(area.minZ(), old.minZ())
                                                + 1);
                        if (overlap > best || overlap == best && i == j) {
                            source[i] = j;
                            best = overlap;
                        }
                    }
                    if (source[i] >= 0) used[source[i]] = true;
                }
                Rule rule = oldRules.get(source[i]);
                if (rule != null) rules.put(i, rule);
            }
            gaps.keySet()
                    .removeIf(
                            key -> {
                                var soil = BlockPos.of(key);
                                int now = areaIndex(newAreas, soil);
                                return now < 0
                                        || source[now] < 0
                                        || source[now] != areaIndex(oldAreas, soil);
                            });
        }

        public void remember(BlockPos soil, @Nullable Item item) {
            if (item == null) gaps.remove(soil.asLong());
            else gaps.put(soil.asLong(), BuiltInRegistries.ITEM.getKey(item).toString());
            last = List.of();
        }

        public @Nullable Item missing(BlockPos soil) {
            var id = gaps.get(soil.asLong());
            return id == null ? null : seed(id);
        }
    }

    /** Item IDs, not class references to optional mods, are written into the world. */
    private static final class Seeds {
        static final Map<Block, Item> ITEMS = new LinkedHashMap<>();
        static final List<Item> ALL;

        static {
            for (Item item : BuiltInRegistries.ITEM) {
                if (!(item instanceof net.minecraft.world.item.BlockItem)) continue;
                BlockState planted = FarmPlots.planted(item.getDefaultInstance());
                if (planted != null) ITEMS.putIfAbsent(planted.getBlock(), item);
            }
            ALL = List.copyOf(ITEMS.values());
        }
    }

    public static List<Item> seeds() {
        return Seeds.ALL;
    }

    public static @Nullable Item seed(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) return null;
        var item = BuiltInRegistries.ITEM.getOptional(location).orElse(null);
        return item != null && Seeds.ALL.contains(item) ? item : null;
    }

    static @Nullable Item plantingItem(Block block) {
        return Seeds.ITEMS.get(block);
    }

    /**
     * Prefer a section marking the soil itself over one whose bottom edge only includes the crop.
     */
    public static int index(Building farm, BlockPos soil) {
        if (!farm.manual()) return 0;
        return areaIndex(farm.areas(), soil);
    }

    private static int areaIndex(List<BoundingBox> areas, BlockPos soil) {
        int fallback = -1;
        for (int i = 0; i < areas.size(); i++) {
            var area = areas.get(i);
            if (area.isInside(soil)) return i;
            if (fallback == -1 && area.isInside(soil.above())) fallback = i;
        }
        return fallback;
    }

    public static Rule rule(Building farm, BlockPos soil) {
        return farm.agriculture.get(index(farm, soil));
    }

    public static boolean paddy(ServerLevel level, Building farm, BlockPos soil) {
        return rule(farm, soil).rice() && FarmPlots.paddy(level, soil);
    }

    public record Summary(
            int index,
            int ripe,
            int growing,
            int empty,
            int unsupported,
            int unloaded,
            Map<String, Integer> crops,
            @Nullable BlockPos problem) {
        public int total() {
            return ripe + growing + empty + unsupported + unloaded;
        }
    }

    private static final class Count {
        int ripe, growing, empty, sowable, unsupported, unloaded;
        BlockPos problem, firstGap;
        final Map<Item, Integer> crops = new LinkedHashMap<>();
        final Map<Item, Integer> gaps = new HashMap<>();

        Summary report(int index) {
            Map<String, Integer> names = new LinkedHashMap<>();
            crops.forEach(
                    (item, num) -> names.put(BuiltInRegistries.ITEM.getKey(item).toString(), num));
            return new Summary(index, ripe, growing, empty, unsupported, unloaded, names, problem);
        }
    }

    /**
     * A local planting candidate must still be physically present after existing buyers'
     * reservations.
     */
    public static List<Item> storedSeeds(ServerLevel level, Village village, Building farm) {
        List<Item> items = new ArrayList<>();
        for (BlockPos chest : StorageAccess.positions(level, farm.containers)) {
            var store = StorageAccess.container(level, chest);
            if (store == null) continue;
            for (int i = 0; i < store.getContainerSize(); i++) {
                var stack = store.getItem(i);
                if (!FarmPlots.seed(stack)
                        || HouseholdStorage.forRestock(stack)
                        || items.contains(stack.getItem())) continue;
                if (village.economy.unreserved(level, chest, stack) > 0) items.add(stack.getItem());
            }
        }
        return items;
    }

    /**
     * Access is checked separately from growth. A mature plant counts once even on a multi-tier
     * vine.
     */
    public static List<Summary> summary(ServerLevel level, Village village, Building farm) {
        var sections = new ArrayList<Count>();
        for (int i = 0; i < farm.areas().size(); i++) sections.add(new Count());
        for (BlockPos soil : farm.farmBeds(level)) {
            int index = index(farm, soil);
            if (index < 0 || !farm.ownsFarmBed(village, soil)) continue;
            var count = sections.get(index);
            if (!LoadedChunks.contains(level, soil)) {
                count.unloaded++;
                if (count.problem == null) count.problem = soil;
                continue;
            }
            BlockPos pos = soil.above();
            var root = level.getBlockState(pos);
            if (paddy(level, farm, soil)
                    || FarmPlots.soil(level.getBlockState(soil)) && root.isAir()) {
                count.empty++;
                if (FarmPlots.fruitSpace(level, pos)) continue;
                count.sowable++;
                if (count.firstGap == null) count.firstGap = pos;
                Item missing = farm.agriculture.missing(soil);
                if (missing != null) count.gaps.merge(missing, 1, Integer::sum);
                continue;
            }
            if (!FarmPlots.bed(level, soil)) continue;
            var item = FarmPlots.plantingItem(root);
            if (item == null || FarmPlots.giant(root)) {
                count.unsupported++;
                if (count.problem == null) count.problem = pos;
                continue;
            }
            count.crops.merge(item, 1, Integer::sum);
            if (FarmPlots.ripePart(level, village, farm, soil, root) != null) count.ripe++;
            else count.growing++;
        }
        if (sections.stream().noneMatch(s -> s.unloaded > 0)) {
            farm.agriculture.reserves.clear();
            List<Item> available = null;
            for (int i = 0; i < sections.size(); i++) {
                Rule rule = farm.agriculture.get(i);
                if (!rule.sow()) continue;
                Count count = sections.get(i);
                if (rule.mode() == Mode.SINGLE) {
                    Item desired = seed(rule.seedId());
                    if (desired != null)
                        protect(farm, desired, count.growing + count.ripe, count.sowable);
                    if (count.problem == null
                            && count.firstGap != null
                            && (desired == null
                                    || !FarmPlots.canPlant(
                                            level, count.firstGap, desired.getDefaultInstance())))
                        count.problem = count.firstGap;
                } else {
                    count.crops.forEach((item, n) -> protect(farm, item, n, 0));
                    if (count.firstGap == null) continue;
                    int pending = count.sowable;
                    if (rule.mode() == Mode.KEEP) {
                        count.gaps.forEach((item, n) -> protect(farm, item, 0, n));
                        pending -= count.gaps.values().stream().mapToInt(Integer::intValue).sum();
                        if (pending <= 0) continue;
                        if (count.crops.size() == 1) {
                            protect(farm, count.crops.keySet().iterator().next(), 0, pending);
                            continue;
                        }
                        if (count.crops.size() > 1) continue;
                    }
                    if (available == null) available = storedSeeds(level, village, farm);
                    var candidates =
                            available.stream()
                                    .filter(
                                            seed ->
                                                    FarmPlots.canPlant(
                                                            level,
                                                            count.firstGap,
                                                            seed.getDefaultInstance()))
                                    .toList();
                    if (candidates.isEmpty()) continue;
                    if (rule.mode() == Mode.DEMAND) {
                        Item best =
                                candidates.stream()
                                        .max(
                                                java.util.Comparator.comparingInt(
                                                        item ->
                                                                AgriculturalDemand.score(
                                                                        village, item)))
                                        .orElseThrow();
                        protect(farm, best, 0, pending);
                    } else if (candidates.size() == 1)
                        protect(farm, candidates.getFirst(), 0, pending);
                    else if (count.problem == null) count.problem = count.firstGap;
                }
            }
        }
        var result = new ArrayList<Summary>(sections.size());
        for (int i = 0; i < sections.size(); i++) result.add(sections.get(i).report(i));
        farm.agriculture.last = List.copyOf(result);
        farm.agriculture.scannedAt = level.getGameTime();
        return farm.agriculture.last;
    }

    /** Background planning does not require opening the ledger. Do not scan once per worker. */
    public static List<Summary> planning(ServerLevel level, Village village, Building farm) {
        long age = level.getGameTime() - farm.agriculture.scannedAt;
        return age >= 0 && age < 100 && !farm.agriculture.last.isEmpty()
                ? farm.agriculture.last
                : summary(level, village, farm);
    }

    private static void protect(Building farm, Item item, int planted, int empty) {
        // Keep enough for the next trip, plus a small replacement buffer on large fields.
        int needed = Math.min(64, empty + planted / 8);
        if (needed > 0)
            farm.agriculture.reserves.merge(item, needed, (a, b) -> Math.min(64, a + b));
    }

    public static int reserve(Building farm, ItemStack seed) {
        return farm.agriculture.reserves.getOrDefault(seed.getItem(), 0);
    }
}
