package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.block.FestivalDecorationBlock.Theme;
import com.eli.townsfolk.block.MarketStallBlock;
import com.eli.townsfolk.block.MarketStallBlock.Display;
import com.eli.townsfolk.block.MarketTentBlock;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.SquareDecorations;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.farming.Orchard;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import org.jspecify.annotations.Nullable;

/** Event-owned booths are distinct from the counters in permanent shops. */
public final class Market {
    private Market() {}

    // A village may dissolve while the square is unloaded. Scheduled ticks survive
    // chunk unloads and retire event blocks that no longer have an owning village.
    public static final int OWNER_CHECK = 200;

    public static void checkOwner(ServerLevel level, BlockPos pos, BlockState state) {
        long packed = pos.asLong();
        boolean tent = state.is(ModBlocks.MARKET_TENT.get());
        for (var village : VillageSavedData.get(level).villages.values()) {
            if (tent ? village.raisedStalls.contains(packed) : village.decorPos.contains(packed)) {
                level.scheduleTick(pos, state.getBlock(), OWNER_CHECK);
                return;
            }
        }
        level.removeBlock(pos, false);
    }

    public static boolean isMarketDay(long day) {
        return Calendar.isMarketDay(day) && Calendar.festivalOn(day) == null;
    }

    public static boolean hasTents(long day) {
        var festival = Calendar.festivalOn(day);
        return festival == null
                ? Calendar.isMarketDay(day)
                : switch (festival) {
                    case SPRING_FAIR, MIDSUMMER, HARVEST, CHRISTMAS -> true;
                    default -> false;
                };
    }

    public static boolean active(Village village, long day, long dayTime) {
        if (Calendar.festivalOn(day) != null)
            return hasTents(day)
                    && VillageAgenda.hours(village, VillageAgenda.Slot.FESTIVAL).contains(dayTime);
        return Calendar.isMarketDay(day)
                && !village.raining
                && VillageAgenda.hours(village, VillageAgenda.Slot.MARKET).contains(dayTime);
    }

    /** Called even when the hall is unloaded, so cleanup follows the actual square chunks. */
    public static int update(ServerLevel level, Village village, long day, long time) {
        boolean open = active(village, day, time);
        var festival = Calendar.festivalOn(day);
        boolean decorated =
                open
                        || festival != null
                                && VillageAgenda.hours(village, VillageAgenda.Slot.FESTIVAL)
                                        .contains(time);
        Theme theme = festival == null ? Theme.MARKET : Theme.valueOf(festival.name());
        boolean changed = SquareDecorations.clean(level, village, decorated ? day : -1);
        int before = village.stalls.size(), owned = village.raisedStalls.size();
        if (!open || village.marketDay != day) {
            if (village.marketDay >= 0 || before != 0 || owned != 0) {
                changed |= village.marketDay >= 0;
                strike(level, village);
            }
        } else {
            sweep(level, village, day);
        }

        int opened = 0;
        if (decorated && (village.decorDay != day || open && village.marketDay != day)) {
            Site site = site(level, village);
            if (site != null) {
                if (open && village.marketDay != day) {
                    village.marketDay = day;
                    int count =
                            site.square != null && !site.square.stallSpots.isEmpty()
                                    ? Building.MAX_STALL_SPOTS
                                    : Math.max(2, Math.min(5, tradersAvailable(village)));
                    opened = raise(level, village, site, count, theme);
                }
                if (village.decorDay != day) {
                    SquareDecorations.decorate(level, village, site, theme, day);
                    village.decorDay = day;
                }
                changed = true;
            }
        }
        if (open && !village.stalls.isEmpty()) refreshKeepers(level, village);
        else if (!village.marketKeepers.isEmpty()) village.marketKeepers = Map.of();
        if (changed || before != village.stalls.size() || owned != village.raisedStalls.size()) {
            Events.invalidate(village);
            VillageSavedData.get(level).setDirty();
        }
        return opened;
    }

    /**
     * Active bases and the persistent cleanup list are separate. Never discover ownership by
     * scanning the neighbourhood, including in worlds saved before the split.
     */
    public static void sweep(ServerLevel level, Village village, long day) {
        village.stalls.removeIf(
                key -> {
                    BlockPos pos = BlockPos.of(key);
                    return !village.raisedStalls.contains(key)
                            || village.marketDay != day
                            || LoadedChunks.contains(level, pos) && !tent(level, pos);
                });
        village.raisedStalls.removeIf(
                key -> {
                    BlockPos pos = BlockPos.of(key);
                    if (village.stalls.contains(key) || !LoadedChunks.contains(level, pos))
                        return false;
                    removeHalf(level, pos.above(), DoubleBlockHalf.UPPER);
                    removeHalf(level, pos, DoubleBlockHalf.LOWER);
                    return true;
                });
    }

    private static void removeHalf(ServerLevel level, BlockPos pos, DoubleBlockHalf half) {
        BlockState state = level.getBlockState(pos);
        if (state.is(ModBlocks.MARKET_TENT.get()) && state.getValue(MarketTentBlock.HALF) == half)
            level.removeBlock(pos, false);
    }

    public static void strike(ServerLevel level, Village village) {
        if (village.decorDay == village.marketDay && isMarketDay(village.marketDay)) {
            SquareDecorations.clean(level, village, -1);
        }
        village.stalls.clear();
        village.marketKeepers = Map.of();
        village.marketDay = -1;
        sweep(level, village, -1);
    }

    public static record Site(@Nullable Building square, BlockPos center) {
        public boolean contains(BlockPos pos) {
            return square == null || square.containsStall(pos);
        }
    }

    private static @Nullable Site site(ServerLevel level, Village village) {
        var squares = village.buildingsOf(BuildingType.TOWN_SQUARE);
        if (!squares.isEmpty()) {
            // A marked but unloaded square is not permission to build around a different bell.
            Building square =
                    squares.stream()
                            .filter(s -> !s.stallSpots.isEmpty())
                            .findFirst()
                            .orElse(squares.getFirst());
            if (!BuildingScanner.contentsLoaded(level, square)) return null;
            return new Site(square, square.center());
        }
        if (!LoadedChunks.contains(level, village.townHallFrame)) return null;
        BlockPos bell = village.square(level);
        return bell == null || !LoadedChunks.contains(level, bell) ? null : new Site(null, bell);
    }

    public static int raise(ServerLevel level, Village village, int count) {
        Site site = site(level, village);
        if (site == null) return 0;
        long day = Calendar.day(level);
        var festival = Calendar.festivalOn(day);
        int raised =
                raise(
                        level,
                        village,
                        site,
                        count,
                        festival == null ? Theme.MARKET : Theme.valueOf(festival.name()));
        if (raised > 0) village.marketDay = day;
        return raised;
    }

    private static int raise(
            ServerLevel level, Village village, Site site, int count, Theme theme) {
        int placed = 0;
        if (site.square != null && !site.square.stallSpots.isEmpty()) {
            for (BlockPos pos : site.square.stallSpots) {
                if (placed >= count) break;
                if (site.contains(pos) && place(level, village, site, pos, theme)) placed++;
            }
            return placed; // Blocked marks must never spill into unmarked locations.
        }

        // Try opposite sides first and then fill smaller rings in compact squares.
        for (int radius : new int[] {4, 3, 2, 5, 6, 1}) {
            if (site.square == null && radius < 4) continue;
            for (int n = 0; n < 8 * radius; n++) {
                if (placed >= count) return placed;
                double angle = (n / 2) * Math.PI / (4 * radius) + (n % 2) * Math.PI;
                BlockPos column =
                        site.center.offset(
                                (int) Math.round(Math.cos(angle) * radius),
                                0,
                                (int) Math.round(Math.sin(angle) * radius));
                BlockPos pos = ground(level, site, column);
                if (pos == null
                        || village.stalls.stream()
                                .anyMatch(key -> BlockPos.of(key).distSqr(pos) < 9)) continue;
                if (place(level, village, site, pos, theme)) placed++;
            }
        }
        return placed;
    }

    public static @Nullable BlockPos ground(ServerLevel level, Site site, BlockPos column) {
        if (!LoadedChunks.contains(level, column)) return null;
        for (int dy = 0; dy <= 8; dy++) {
            BlockPos pos = column.above(dy % 2 == 0 ? dy / 2 : -(dy + 1) / 2);
            if (site.contains(pos)
                    && free(level, pos)
                    && (site.square != null
                            || level.canSeeSky(pos)
                                    && !level.getBlockState(pos.below()).is(TownsfolkTags.ROADS)))
                return pos;
        }
        return null;
    }

    private static boolean free(ServerLevel level, BlockPos pos) {
        if (!LoadedChunks.contains(level, pos)
                || level.isOutsideBuildHeight(pos.above())
                || !level.getBlockState(pos).isAir()
                || !level.getBlockState(pos.above()).isAir()) return false;
        var floor = level.getBlockState(pos.below());
        return floor.isFaceSturdy(level, pos.below(), Direction.UP)
                && !floor.hasBlockEntity()
                && !floor.is(TownsfolkTags.SHOP_COUNTERS)
                && !floor.is(TownsfolkTags.SEATS);
    }

    public static boolean clearSite(ServerLevel level, Village village, BlockPos pos) {
        for (Building other : village.buildingsAt(pos)) {
            if (other.type != BuildingType.TOWN_SQUARE
                    && other.ownsPointsAt(pos)
                    && (other.enclosed || other.manual())) return false;
        }
        return clearSite(level, pos);
    }

    private static boolean clearSite(ServerLevel level, BlockPos pos) {
        if (!free(level, pos)) return false;
        var floor = level.getBlockState(pos.below());
        if (floor.is(Blocks.DIRT_PATH)) return false;
        // The roads tag includes ordinary brick, cobble and stone paving. Leave lanes and
        // their edges free. A continuous paved plaza with room on every side is usable.
        if (floor.is(TownsfolkTags.ROADS)) {
            for (BlockPos p :
                    BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, -1, 2))) {
                if (!LoadedChunks.contains(level, p)
                        || !level.getBlockState(p).is(TownsfolkTags.ROADS)
                        || level.getBlockState(p).is(Blocks.DIRT_PATH)) return false;
            }
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos neighbour = pos.relative(side);
            if (!LoadedChunks.contains(level, neighbour)) return false;
            var state = level.getBlockState(neighbour);
            if (state.is(BlockTags.DOORS)
                    || state.is(BlockTags.FENCE_GATES)
                    || state.is(BlockTags.TRAPDOORS)
                    || state.is(TownsfolkTags.SEATS)
                    || state.is(TownsfolkTags.SHOP_COUNTERS)
                    || state.hasBlockEntity()
                    || state.is(BlockTags.CLIMBABLE)) return false;
        }
        return true;
    }

    /** The survey tool and the morning recheck use the same footprint and access rules. */
    public static boolean canPlaceTent(ServerLevel level, BlockPos pos) {
        return canPlaceTent(level, pos, List.of(), false);
    }

    public static boolean canPlaceTent(
            ServerLevel level, BlockPos pos, List<BlockPos> reserved, boolean existing) {
        if (!existing)
            return clearSite(level, pos) && facing(level, pos, Direction.NORTH, reserved) != null;
        // A saved pitch may already contain today's tent. Only reject structural conflicts with
        // other marks.
        return openAxis(pos, Direction.NORTH, reserved) || openAxis(pos, Direction.EAST, reserved);
    }

    private static boolean openAxis(BlockPos pos, Direction front, List<BlockPos> reserved) {
        return !reserved.contains(pos.relative(front))
                && !reserved.contains(pos.relative(front.getOpposite()));
    }

    private static @Nullable Direction facing(
            ServerLevel level, BlockPos pos, Direction preferred, List<BlockPos> reserved) {
        // A player can mark a row of adjacent tents. Face across the row so the next
        // booth does not occupy this keeper's or customer's place.
        for (Direction front : new Direction[] {preferred, preferred.getClockWise()}) {
            BlockPos keeper = pos.relative(front.getOpposite()), customer = pos.relative(front);
            if (openAxis(pos, front, reserved) && free(level, keeper) && free(level, customer))
                return front;
        }
        return null;
    }

    private static boolean place(
            ServerLevel level, Village village, Site site, BlockPos pos, Theme theme) {
        if (!clearSite(level, village, pos)
                || !level.isUnobstructed(null, Shapes.create(new AABB(pos).expandTowards(0, 1, 0))))
            return false;
        int dx = site.center.getX() - pos.getX(), dz = site.center.getZ() - pos.getZ();
        Direction preferred =
                dx == 0 && dz == 0 ? Direction.NORTH : Direction.getNearest(dx, 0, dz);
        Direction front =
                facing(
                        level,
                        pos,
                        preferred,
                        site.square == null ? List.of() : site.square.stallSpots);
        if (front == null) return false;
        BlockState base =
                ModBlocks.MARKET_TENT
                        .get()
                        .defaultBlockState()
                        .setValue(MarketTentBlock.FACING, front)
                        .setValue(MarketTentBlock.THEME, theme);
        if (!level.setBlockAndUpdate(pos, base)) return false;
        if (!level.getBlockState(pos.above()).isAir()
                || !level.setBlockAndUpdate(
                        pos.above(), base.setValue(MarketTentBlock.HALF, DoubleBlockHalf.UPPER))) {
            removeHalf(level, pos, DoubleBlockHalf.LOWER);
            return false;
        }
        level.scheduleTick(pos, base.getBlock(), OWNER_CHECK);
        village.stalls.add(pos.asLong());
        village.raisedStalls.add(pos.asLong());
        return true;
    }

    private static boolean tent(ServerLevel level, BlockPos pos) {
        if (!LoadedChunks.contains(level, pos)) return false;
        var base = level.getBlockState(pos);
        var top = level.getBlockState(pos.above());
        return base.is(ModBlocks.MARKET_TENT.get())
                && base.getValue(MarketTentBlock.HALF) == DoubleBlockHalf.LOWER
                && top.is(ModBlocks.MARKET_TENT.get())
                && top.getValue(MarketTentBlock.HALF) == DoubleBlockHalf.UPPER;
    }

    public static boolean stocked(ServerLevel level, BlockPos pos) {
        return tent(level, pos)
                && level.getBlockState(pos).getValue(MarketTentBlock.DISPLAY) != Display.EMPTY;
    }

    public static List<BlockPos> stalls(Village village) {
        return village.stalls.stream().map(BlockPos::of).toList();
    }

    public static boolean hasStalls(Village village) {
        return !village.stalls.isEmpty();
    }

    public static @Nullable BlockPos keeperSpot(ServerLevel level, BlockPos pos) {
        return tent(level, pos) ? MarketStallBlock.keeperSpot(level.getBlockState(pos), pos) : null;
    }

    public static @Nullable BlockPos stallOf(Village village, TownsfolkEntity folk) {
        for (var entry : village.marketKeepers.entrySet())
            if (entry.getValue().equals(folk.getUUID())) return entry.getKey();
        return null;
    }

    public static @Nullable BlockPos busiestStall(Village village, RandomSource random) {
        List<BlockPos> spots = new ArrayList<>(village.marketKeepers.keySet());
        return spots.isEmpty() ? null : spots.get(random.nextInt(spots.size()));
    }

    private static boolean available(TownsfolkEntity folk) {
        return folk.isAlive()
                && !folk.isChild()
                && !folk.isJailed()
                && !folk.isIll()
                && !folk.isUnderArrest()
                && switch (folk.getProfession()) {
                    case TRADER, FARMER, FISHERMAN, SHEPHERD -> true;
                    default -> folk.getProfession().keepsShop();
                };
    }

    public static int tradersAvailable(Village village) {
        return (int) village.residents().stream().filter(Market::available).count();
    }

    public static Map<BlockPos, UUID> keepers(ServerLevel level, Village village) {
        return assign(level, village, false);
    }

    private static Map<BlockPos, UUID> assign(ServerLevel level, Village village, boolean refresh) {
        var result = new LinkedHashMap<BlockPos, UUID>();
        var candidates =
                village.residents().stream()
                        .filter(Market::available)
                        .sorted(
                                Comparator.comparing(
                                                (TownsfolkEntity f) ->
                                                        f.getProfession() != Profession.TRADER)
                                        .thenComparing(TownsfolkEntity::getUUID))
                        .iterator();
        for (BlockPos pos : stalls(village)) {
            if (!tent(level, pos)) continue;
            var display = Display.EMPTY;
            while (candidates.hasNext()) {
                var folk = candidates.next();
                ItemStack stock = wares(level, village, folk);
                if (stock.isEmpty()) continue;
                result.put(pos, folk.getUUID());
                display = display(stock);
                break;
            }
            if (refresh) {
                show(level, pos, display);
                show(level, pos.above(), display);
            }
        }
        return result;
    }

    public static void refreshKeepers(ServerLevel level, Village village) {
        var keepers = assign(level, village, true);
        if (!village.marketKeepers.equals(keepers)) {
            village.marketKeepers = keepers;
            Events.invalidate(village);
        }
    }

    private static ItemStack wares(ServerLevel level, Village village, TownsfolkEntity folk) {
        if (folk.getProfession() == Profession.TRADER) {
            for (var offer : folk.getOffers()) {
                if (!offer.isOutOfStock() && !offer.getResult().is(Items.EMERALD))
                    return offer.getResult();
            }
            return ItemStack.EMPTY;
        }
        var job = village.farms.get(folk.getUUID());
        if (folk.getProfession().workplace != null) {
            for (Building shop : village.workplaces(folk.getProfession())) {
                UUID owner = village.shopOwners.get(shop.framePos);
                if (owner != null
                        ? !owner.equals(folk.getUUID())
                        : job == null || job.building() != shop.framePos.asLong()) continue;
                ItemStack stock = stock(level, village, shop);
                if (!stock.isEmpty()) return stock;
            }
        }
        int[] spare = HouseholdStorage.offers(folk);
        for (int slot = 0; slot < spare.length; slot++) {
            if (spare[slot] > 0) return folk.inventory.getItem(slot);
        }
        return ItemStack.EMPTY;
    }

    private static ItemStack stock(ServerLevel level, Village village, Building shop) {
        // During a player trade the actual merchandise moves from the chest into escrow.
        if (shop.shopBusy) {
            for (var keeper : village.residents()) {
                if (!shop.framePos.equals(keeper.services.counterPlace)) continue;
                var counter = keeper.services.counter;
                for (int slot = 0; slot < counter.getContainerSize(); slot++) {
                    var item = counter.getItem(slot);
                    if (VillageEconomy.saleStock(item)) return item;
                }
            }
        }
        for (BlockPos chest : StorageAccess.positions(level, shop.containers)) {
            var store = StorageAccess.container(level, chest);
            if (store == null) continue;
            for (int slot = 0; slot < store.getContainerSize(); slot++) {
                ItemStack item = store.getItem(slot);
                if (VillageEconomy.saleStock(item)
                        && village.economy.forSale(level, shop, chest, item) > 0) return item;
            }
        }
        return ItemStack.EMPTY;
    }

    public static void refreshCounters(ServerLevel level, Village village) {
        for (Building shop : village.buildings.values()) {
            if (shop.type != BuildingType.GENERAL_STORE && shop.type != BuildingType.JEWELRY_SHOP)
                continue;
            Display display = null;
            for (BlockPos pos : shop.workstations) {
                if (!LoadedChunks.contains(level, pos)
                        || !(level.getBlockState(pos).getBlock() instanceof MarketStallBlock))
                    continue;
                if (display == null) display = display(stock(level, village, shop));
                show(level, pos, display);
            }
        }
    }

    /**
     * A removed shop no longer appears in refreshCounters. Clear its old display without removing
     * the furniture, even if the shop was removed while unloaded.
     */
    public static void checkCounter(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getValue(MarketStallBlock.DISPLAY) == Display.EMPTY) return;
        for (var village : VillageSavedData.get(level).villages.values()) {
            for (var building : village.buildingsAt(pos)) {
                if ((building.type == BuildingType.GENERAL_STORE
                                || building.type == BuildingType.JEWELRY_SHOP)
                        && building.ownsPointsAt(pos)
                        && building.workstations.contains(pos)) {
                    level.scheduleTick(pos, state.getBlock(), OWNER_CHECK);
                    return;
                }
            }
        }
        show(level, pos, Display.EMPTY);
    }

    private static void show(ServerLevel level, BlockPos pos, Display display) {
        var state = level.getBlockState(pos);
        if (!state.hasProperty(MarketStallBlock.DISPLAY)
                || state.getValue(MarketStallBlock.DISPLAY) == display) return;
        level.setBlock(
                pos, state.setValue(MarketStallBlock.DISPLAY, display), Block.UPDATE_CLIENTS);
        if (display != Display.EMPTY && state.getBlock() instanceof MarketStallBlock)
            level.scheduleTick(pos, state.getBlock(), OWNER_CHECK);
    }

    static Display display(ItemStack item) {
        if (item.isEmpty()) return Display.EMPTY;
        if (item.is(Items.BREAD)
                || item.is(ModItems.HARVEST_LOAF.get())
                || item.is(Items.COOKIE)
                || item.is(Items.PUMPKIN_PIE)
                || item.is(Items.CAKE)
                || AgriculturalDemand.id(item).startsWith("bakery:") && VillageEconomy.meal(item))
            return Display.BREAD;
        if (DrinkProduction.alcohol(item)
                || DrinkProduction.softDrink(item)
                || item.is(Items.HONEY_BOTTLE)
                || item.is(Items.POTION)
                || item.is(Items.MILK_BUCKET)) return Display.DRINKS;
        if (FarmGoods.produce(item) || Orchard.fruit(item) || DrinkProduction.grapes(item))
            return Display.PRODUCE;
        return Display.GOODS;
    }
}
