package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.FestivalGoods;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.Dairy;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.farming.Orchard;
import com.eli.townsfolk.village.farming.RiceProcessing;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.health.Pharmacy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.production.IndustryRecipes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.Direction.Plane;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

/** Locates and counts physical shop stock in the containers attached to a building. */
public final class Shops {
    private Shops() {}

    public static boolean isStock(Profession profession, ItemStack stack) {
        return ModComponents.isMarked(stack)
                && !HouseholdStorage.forRestock(stack)
                && produces(profession, stack);
    }

    public static boolean produces(Profession profession, ItemStack stack) {
        if (stack.isEmpty() || stack.is(Items.EMERALD)) return false;
        if (FestivalGoods.isGoodOf(profession, stack)) {
            return true;
        }

        return switch (profession) {
            case APOTHECARY ->
                    Pharmacy.recipes().stream().anyMatch(recipe -> stack.is(recipe.result()));
            case HERBALIST ->
                    stack.is(ModItems.HERBAL_REMEDY.get())
                            || FarmGoods.seed(stack)
                            || stack.is(Items.RED_MUSHROOM)
                            || stack.is(Items.BROWN_MUSHROOM)
                            || stack.is(ItemTags.FLOWERS);
            case FARMER -> FarmGoods.crop(stack);
            case POULTRY_KEEPER -> stack.is(Items.EGG) || stack.is(Items.FEATHER);
            case LUMBERJACK ->
                    stack.is(ItemTags.LOGS)
                            || stack.is(ItemTags.PLANKS)
                            || stack.is(Items.STICK)
                            || stack.is(Items.CHARCOAL);
            case MINER ->
                    !stack.isDamageableItem()
                            && !TradeTables.isEdible(stack)
                            && !FarmGoods.seed(stack);
            case FISHERMAN ->
                    stack.is(Items.COD)
                            || stack.is(Items.SALMON)
                            || stack.is(Items.TROPICAL_FISH)
                            || stack.is(Items.KELP)
                            || stack.is(Items.INK_SAC)
                            || stack.is(Items.PUFFERFISH)
                            || stack.is(Items.NAUTILUS_SHELL)
                            || stack.is(Items.NAME_TAG)
                            || stack.is(Items.SADDLE)
                            || stack.is(Items.PRISMARINE_SHARD)
                            || stack.is(Items.STRING);
            case SHEPHERD -> stack.is(ItemTags.WOOL);
            case SCHOLAR ->
                    stack.is(Items.PAPER)
                            || stack.is(Items.BOOK)
                            || stack.is(Items.EXPERIENCE_BOTTLE);
            case ENCHANTER -> stack.isEnchanted() || stack.is(Items.ENCHANTED_BOOK);
            case BEEKEEPER -> stack.is(Items.HONEY_BOTTLE);
            case TAILOR -> stack.is(ModItems.WOOL_CLOTHES.get());
            case MILLER ->
                    RiceProcessing.rice(stack)
                            || stack.is(ModItems.FLOUR.get())
                            || stack.is(Items.BREAD)
                            || stack.is(ModItems.MIXED_FEED.get());
            case CHEESEMAKER ->
                    Dairy.food(stack) || stack.is(Items.BUCKET) || stack.is(Items.GLASS_BOTTLE);
            case JEWELER ->
                    stack.is(Items.DIAMOND)
                            || stack.is(Items.EMERALD)
                            || stack.is(Items.AMETHYST_SHARD);
            case SHOPKEEPER, CARRIER -> true;
            case WRITER -> stack.is(Items.BOOK);
            case BAKER ->
                    stack.is(ModItems.HARVEST_LOAF.get())
                            || stack.is(Items.BREAD)
                            || stack.is(Items.PUMPKIN_PIE)
                            || stack.is(Items.COOKIE)
                            || AgriculturalDemand.id(stack).startsWith("bakery:")
                                    && VillageEconomy.meal(stack);
            case BREWER -> DrinkProduction.beer(stack) || DrinkProduction.hops(stack);
            case GARDENER ->
                    stack.getItem() instanceof DyeItem
                            || Orchard.fruit(stack)
                            || stack.is(ItemTags.SMALL_FLOWERS);
            case VINE_GROWER -> DrinkProduction.grapes(stack) || DrinkProduction.grapeSeed(stack);
            case WINEMAKER ->
                    DrinkProduction.grapes(stack)
                            || DrinkProduction.wine(stack)
                            || DrinkProduction.juice(stack);
            case DAIRYMAN, CATTLE_KEEPER, GOATHERD -> stack.is(Items.MILK_BUCKET);
            case HUNTER -> TradeTables.isRawCookable(stack);
            case GUARD_COOK -> VillageEconomy.meal(stack);
            case CHEF ->
                    stack.is(Items.CAKE)
                            || DrinkProduction.softDrink(stack)
                            || TradeTables.isEdible(stack) && !TradeTables.isRawCookable(stack);
            case BUTCHER ->
                    TradeTables.isRawCookable(stack)
                            || stack.is(Items.LEATHER)
                            || stack.is(Items.RABBIT_HIDE)
                            || stack.is(Items.RABBIT_FOOT)
                            || stack.is(Items.FEATHER)
                            || stack.is(ItemTags.WOOL);
            case TAVERN_KEEPER -> DrinkProduction.vessel(stack) || stack.is(Items.BOWL);
            case ARTIST ->
                    stack.is(ItemTags.BANNERS)
                            || stack.is(Items.PAINTING)
                            || stack.is(Items.ITEM_FRAME);
            case BLACKSMITH ->
                    stack.is(Items.IRON_INGOT)
                            || stack.is(Items.COPPER_INGOT)
                            || stack.is(Items.GOLD_INGOT)
                            || stack.isDamageableItem(); // Existing smithies can sell their old
            // tool stock.
            case TOOLMAKER, ARMORER -> IndustryRecipes.makes(profession, stack);
            default -> false;
        };
    }

    public static boolean isShopType(BuildingType buildingType) {
        return switch (buildingType) {
            case FARM,
                    MINE,
                    LUMBERYARD,
                    DOCK,
                    CHICKEN_COOP,
                    BUTCHERY,
                    CHEESE_DAIRY,
                    KITCHEN,
                    TAVERN,
                    PUB,
                    WINE_HOUSE,
                    FAMILY_INN,
                    INN,
                    WORKSHOP,
                    FORGE,
                    BREWERY,
                    WINERY,
                    ORCHARD,
                    BAKERY,
                    FLOWER_GARDEN,
                    HERBALIST_HUT,
                    APIARY,
                    TAILOR_SHOP,
                    MILL,
                    JEWELRY_SHOP,
                    GENERAL_STORE,
                    LIBRARY,
                    VINEYARD,
                    COWSHED,
                    SHEEPFOLD,
                    PIGSTY,
                    GOAT_PEN,
                    RABBITRY,
                    HUNTER_HUT,
                    TOOL_WORKSHOP,
                    ARMORER_SHOP,
                    STABLE ->
                    true;
            default -> false;
        };
    }

    public static @Nullable BlockPos stockPoint(
            ServerLevel level, Building building, TownsfolkEntity folk) {
        if (building.shopBusy || !folk.hasStockFor(building)) return null;
        int[] amounts = HouseholdStorage.offers(folk);
        for (BlockPos chest : StorageAccess.positions(level, building.containers)) {
            if (StorageAccess.temporarilyBlocked(folk, chest, level)) continue;
            Container store = StorageAccess.container(level, chest);
            if (store == null) continue;
            for (int slot = 0; slot < folk.inventory.getContainerSize(); slot++) {
                ItemStack stack = folk.inventory.getItem(slot);
                if (amounts[slot] <= 0
                        || !WorkSupplies.room(store, ModComponents.mark(stack.copyWithCount(1))))
                    continue;
                if (com.eli.townsfolk.entity.ai.nav.NavigationTargets.reachable(folk, chest, null))
                    return chest;
                break; // The same chest cannot become reachable for a different stack.
            }
        }
        return null;
    }

    public static @Nullable BlockPos chestPos(ServerLevel level, Building building) {
        for (BlockPos pos : building.containers) {
            if (level.isLoaded(pos) && HopperBlockEntity.getContainerAt(level, pos) != null) {
                return pos;
            }
        }

        return null;
    }

    public static List<Container> chests(ServerLevel level, Building building) {
        ArrayList<BlockPos> posList = new ArrayList<>();

        for (BlockPos pos : building.containers) {
            if (level.isLoaded(pos)) {
                posList.add(pos);
            }
        }

        return Village.containersAt(level, posList);
    }

    public static int count(ServerLevel level, Building building, Predicate<ItemStack> matches) {
        int total = 0;

        for (Container container : chests(level, building)) {
            for (int index = 0; index < container.getContainerSize(); index++) {
                ItemStack item = container.getItem(index);
                if (!item.isEmpty()
                        && ModComponents.isMarked(item)
                        && !HouseholdStorage.forRestock(item)
                        && matches.test(item)) {
                    total += item.getCount();
                }
            }
        }

        return total;
    }

    public static int countForSale(
            ServerLevel level, Village village, Predicate<ItemStack> matches) {
        int total = 0;

        for (Building building : village.buildings.values()) {
            if (!isShopType(building.type) || building.shopBusy || building.containers.isEmpty())
                continue;
            if (building.type == BuildingType.FARM)
                AgriculturalFields.planning(level, village, building);
            var totals = new java.util.HashMap<net.minecraft.world.item.Item, Integer>();
            for (Container chest : chests(level, building)) {
                for (int i = 0; i < chest.getContainerSize(); i++) {
                    ItemStack stack = chest.getItem(i);
                    if (VillageEconomy.saleStock(stack) && matches.test(stack))
                        totals.merge(stack.getItem(), stack.getCount(), Integer::sum);
                }
            }
            for (var entry : totals.entrySet()) {
                int held =
                        village.economy.reserved(level, building, entry.getKey())
                                + AgriculturalFields.reserve(
                                        building, new ItemStack(entry.getKey()));
                total += Math.max(0, entry.getValue() - held);
            }
        }

        return total;
    }

    public static @Nullable Building nearestWith(
            ServerLevel level, Village village, Predicate<ItemStack> matches, BlockPos pos) {
        Building building = null;
        double bestDistance = Double.MAX_VALUE;

        for (Building site : village.buildings.values()) {
            if (isShopType(site.type) && !site.containers.isEmpty()) {
                double distanceSquared = site.center().distSqr(pos);
                if (!(distanceSquared >= bestDistance) && count(level, site, matches) > 0) {
                    bestDistance = distanceSquared;
                    building = site;
                }
            }
        }

        return building;
    }

    public static ItemStack take(
            ServerLevel level, Building building, Predicate<ItemStack> matches, int count) {
        ItemStack stack = ItemStack.EMPTY;
        if (building.shopBusy) {
            return stack;
        }

        for (Container container : chests(level, building)) {
            for (int index = 0; index < container.getContainerSize(); index++) {
                ItemStack item = container.getItem(index);
                if (!item.isEmpty()
                        && ModComponents.isMarked(item)
                        && matches.test(item)
                        && (stack.isEmpty() || ItemStack.isSameItemSameComponents(stack, item))) {
                    int amount = count - stack.getCount();
                    if (amount <= 0) {
                        return stack;
                    }

                    ItemStack currentStack = item.split(Math.min(amount, item.getCount()));
                    if (stack.isEmpty()) {
                        stack = currentStack;
                    } else {
                        stack.grow(currentStack.getCount());
                    }

                    container.setChanged();
                    if (stack.getCount() >= count) {
                        return stack;
                    }
                }
            }
        }

        return stack;
    }

    public static boolean hasRoom(ServerLevel level, Building building, ItemStack stack) {
        for (Container container : chests(level, building)) {
            for (int index = 0; index < container.getContainerSize(); index++) {
                ItemStack item = container.getItem(index);
                if (item.isEmpty()) {
                    return true;
                }

                if (ItemStack.isSameItemSameComponents(item, stack)
                        && item.getCount() + stack.getCount() <= item.getMaxStackSize()) {
                    return true;
                }
            }
        }

        return false;
    }

    public static ItemStack putBack(ServerLevel level, Building building, ItemStack stack) {
        for (Container container : chests(level, building)) {
            stack = Village.insert(container, stack);
            if (stack.isEmpty()) {
                break;
            }
        }

        return stack;
    }

    public static @Nullable TownsfolkEntity keeper(Village village, Building building) {
        var residents = keepers(village, building);
        return residents.isEmpty() ? null : residents.get(0);
    }

    public static List<TownsfolkEntity> keepers(Village village, Building building) {
        ArrayList<TownsfolkEntity> residents = new ArrayList<>();

        for (TownsfolkEntity resident : village.residents()) {
            if (isKeeperOf(village, building, resident)) {
                residents.add(resident);
            }
        }

        residents.sort(Comparator.comparing(currentResident -> currentResident.getUUID()));
        return residents;
    }

    public static boolean isKeeperOf(Village village, Building building, TownsfolkEntity resident) {
        Profession profession = resident.getProfession();
        if (!profession.keepsShop()
                || !profession.worksAt(building.type)
                || !resident.isAlive()
                || resident.isChild()) return false;
        if (building.type == BuildingType.GENERAL_STORE
                && village.shopOwners.containsKey(building.framePos))
            return resident.getUUID().equals(village.shopOwners.get(building.framePos));
        var assignment = village.farms.get(resident.getUUID());
        return assignment == null
                ? ProfessionBuildings.workplace(resident) == building
                : assignment.building() == building.framePos.asLong();
    }

    static void distribute(List<TownsfolkEntity> keepers, int amount) {
        if (keepers.isEmpty()) return;
        int share = amount / keepers.size();
        int remainder = amount % keepers.size();
        for (int i = 0; i < keepers.size(); i++)
            keepers.get(i).earn(share + (i < remainder ? 1 : 0));
    }

    public static @Nullable BlockPos ensureChest(
            ServerLevel level, Village village, Building building, TownsfolkEntity resident) {
        BlockPos pos = chestPos(level, building);
        if (pos != null) {
            return pos;
        }

        if (building.enclosed && building.doorPos != null) {
            if (level.getGameTime() < building.shopChestRetryAt) {
                return null;
            }

            building.shopChestRetryAt = level.getGameTime() + 2400L;
            BlockPos position = chestSpot(level, building);
            if (position == null) {
                return null;
            }

            Predicate<ItemStack> planks = stack -> stack.is(ItemTags.PLANKS);
            if (WorkSupplies.count(resident.inventory, planks) < 8) {
                com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal.request(
                        resident, planks, 8, false);
                return null;
            }

            Direction direction = Direction.NORTH;

            for (Direction direction2 : Plane.HORIZONTAL) {
                BlockPos position2 = position.relative(direction2);
                if (!level.getBlockState(position2).getCollisionShape(level, position2).isEmpty()) {
                    direction = direction2.getOpposite();
                    break;
                }
            }

            if (!level.setBlock(
                    position,
                    Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, direction),
                    3)) {
                return null;
            }

            if (!WorkSupplies.consume(
                    resident.inventory, List.of(new WorkSupplies.Input(planks, 8)))) {
                level.removeBlock(position, false);
                return null;
            }

            building.containers.add(position.immutable());
            if (building.stageContainers != null) {
                building.stageContainers.add(position.immutable());
            }

            building.shopChestRetryAt = 0L;
            level.playSound(
                    (Player) null,
                    position,
                    SoundEvents.WOOD_PLACE,
                    SoundSource.BLOCKS,
                    1.0F,
                    0.9F);
            return position;
        } else {
            return null;
        }
    }

    private static @Nullable BlockPos chestSpot(ServerLevel level, Building building) {
        BlockPos doorPos = building.doorPos;
        BlockPos pos = null;
        double distance = -1.0;
        BoundingBox bounds = building.bounds;
        int count = Math.max(bounds.minY(), doorPos.getY() - 1);
        int quantity = Math.min(bounds.maxY(), doorPos.getY() + 1);

        for (BlockPos position :
                BlockPos.betweenClosed(
                        bounds.minX(),
                        count,
                        bounds.minZ(),
                        bounds.maxX(),
                        quantity,
                        bounds.maxZ())) {
            if (level.isLoaded(position)
                    && level.getBlockState(position).isAir()
                    && level.getBlockState(position.above()).isAir()) {
                BlockPos position2 = position.below();
                if (level.getBlockState(position2).isFaceSturdy(level, position2, Direction.UP)
                        && !(position.distSqr(doorPos) < 9.0)) {
                    boolean enabled = false;
                    int total = 0;
                    boolean enabled2 = false;
                    boolean enabled3 = false;

                    for (Direction direction : Plane.HORIZONTAL) {
                        BlockPos position3 = position.relative(direction);
                        BlockState blockState = level.getBlockState(position3);
                        if (blockState.hasBlockEntity()
                                || blockState.getBlock() instanceof BedBlock) {
                            enabled = true;
                        }

                        if (blockState.is(BlockTags.DOORS)
                                || blockState.is(BlockTags.FENCE_GATES)
                                || blockState.is(BlockTags.TRAPDOORS)
                                || blockState.is(BlockTags.CLIMBABLE)
                                || building.workstations.contains(position3)
                                || building.seats.contains(position3)) {
                            enabled = true;
                        }

                        if (!blockState.getCollisionShape(level, position3).isEmpty()) {
                            total++;
                            if (direction.getAxis() == Axis.Z) {
                                enabled2 = true;
                            } else {
                                enabled3 = true;
                            }
                        }
                    }

                    if (!enabled
                            && total != 0
                            && total < 3
                            && (total != 2 || enabled2 && enabled3)
                            && building.contains(position)) {
                        double offset = position.distSqr(doorPos) + (total == 2 ? 6 : 0);
                        if (offset > distance) {
                            distance = offset;
                            pos = position.immutable();
                        }
                    }
                }
            }
        }

        return pos;
    }
}
