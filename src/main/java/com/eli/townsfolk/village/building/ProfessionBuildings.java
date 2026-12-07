package com.eli.townsfolk.village.building;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.farming.AnimalCare;
import com.eli.townsfolk.village.farming.FarmPlots;
import com.eli.townsfolk.village.farming.Orchard;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.work.WorkState;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Matches professions to supported workplaces and checks the equipment needed to operate them. */
public final class ProfessionBuildings {
    private ProfessionBuildings() {}

    public static Building workplace(com.eli.townsfolk.entity.TownsfolkEntity folk) {
        Village village = folk.getVillage();
        if (village == null || folk.getProfession().workplace == null) return null;
        var selection = village.farms.resolve(village, folk, null);
        if (selection.state() != WorkState.IDLE) {
            workplaceStatus(folk, selection.state());
            return null;
        }
        return selection.building();
    }

    public static void workplaceStatus(
            com.eli.townsfolk.entity.TownsfolkEntity folk, WorkState state) {
        Component text =
                switch (state) {
                    case NO_WORKPLACE ->
                            Text.t(
                                    "text.townsfolk.abstractworkgoal.no_s_in_the_village.7c7c70",
                                    folk.getProfession().workplace.displayName);
                    case UNLOADED -> Text.t("village.upgrade.unloaded_work");
                    default -> state.label();
                };
        folk.setWorkStatus(text);
        folk.workState = state;
    }

    public static void releaseShop(com.eli.townsfolk.entity.TownsfolkEntity folk) {
        Village village = folk.getVillage();
        if (village != null)
            village.shopOwners.entrySet().removeIf(e -> e.getValue().equals(folk.getUUID()));
    }

    public static boolean hasSupplies(BuildingType type) {
        return switch (type) {
            case BATHHOUSE, COURT, COURIER_YARD -> true;
            case BAKERY,
                    WINERY,
                    ORCHARD,
                    BREWERY,
                    FLOWER_GARDEN,
                    GUARD_KITCHEN,
                    HOSPITAL,
                    HERBALIST_HUT,
                    APIARY,
                    TAILOR_SHOP,
                    MILL,
                    JEWELRY_SHOP,
                    GENERAL_STORE,
                    BANK,
                    VINEYARD,
                    FIRE_STATION,
                    HUNTER_HUT,
                    STABLE,
                    COWSHED,
                    SHEEPFOLD,
                    PIGSTY,
                    GOAT_PEN,
                    RABBITRY,
                    PET_PASTURE,
                    CHEESE_DAIRY,
                    JAIL,
                    CHICKEN_COOP,
                    FORGE,
                    TOOL_WORKSHOP,
                    ARMORER_SHOP ->
                    true;
            default -> false;
        };
    }

    public static BlockPos station(
            ServerLevel level, Building building, Predicate<BlockState> test) {
        return building.workstations.stream()
                .filter(chunkPosition -> LoadedChunks.contains(level, chunkPosition))
                .filter(pos -> test.test(level.getBlockState(pos)))
                .findFirst()
                .orElse(null);
    }

    /** Fixed shops only. Temporary outdoor stalls are owned and removed by Market. */
    public static boolean shopCounter(BlockState state) {
        return state.is(TownsfolkTags.SHOP_COUNTERS);
    }

    public static BlockPos bathWater(ServerLevel level, Building building) {
        return station(
                level,
                building,
                state ->
                        state.is(Blocks.WATER_CAULDRON)
                                || state.is(Blocks.WATER) && state.getFluidState().isSource());
    }

    public static boolean equipped(ServerLevel level, Building b) {
        if (b == null) return false;
        if (b.type.enclosed && !b.enclosed) return false;
        if (b.type == BuildingType.BATHHOUSE) return bathWater(level, b) != null;
        if (Shops.chests(level, b).isEmpty()) return false;
        return switch (b.type) {
            case GENERAL_STORE, JEWELRY_SHOP ->
                    station(level, b, ProfessionBuildings::shopCounter) != null;
            case COURT ->
                    !b.seats.isEmpty() && station(level, b, s -> s.is(Blocks.LECTERN)) != null;
            case HOSPITAL ->
                    !b.beds.isEmpty() && station(level, b, s -> s.is(Blocks.BREWING_STAND)) != null;
            case HERBALIST_HUT ->
                    station(level, b, s -> s.is(Blocks.BREWING_STAND)) != null
                            && station(
                                            level,
                                            b,
                                            s ->
                                                    s.is(Blocks.CAULDRON)
                                                            || s.is(Blocks.WATER_CAULDRON))
                                    != null;
            case MILL -> station(level, b, s -> s.is(ModBlocks.MILLSTONE.get())) != null;
            case BAKERY ->
                    station(level, b, s -> s.is(Blocks.FURNACE) || s.is(Blocks.SMOKER)) != null;
            case ORCHARD -> station(level, b, Orchard::fruiting) != null;
            case BREWERY ->
                    DrinkProduction.prefersBeerStation()
                            ? station(level, b, DrinkProduction::beerStation) != null
                            : barrel(level, b);
            case WINERY ->
                    DrinkProduction.prefersWineStation()
                            ? station(level, b, DrinkProduction::wineStation) != null
                            : barrel(level, b);
            case FLOWER_GARDEN ->
                    station(level, b, FarmPlots::soil) != null
                            && station(level, b, s -> s.is(Blocks.CRAFTING_TABLE)) != null;
            case VINEYARD -> !b.workstations.isEmpty() || barrel(level, b);
            case FORGE ->
                    station(level, b, s -> s.is(Blocks.FURNACE) || s.is(Blocks.BLAST_FURNACE))
                            != null;
            case HUNTER_HUT, COURIER_YARD -> true;
            case CHEESE_DAIRY ->
                    station(level, b, s -> s.is(Blocks.CAULDRON) || s.is(Blocks.WATER_CAULDRON))
                            != null;
            case COWSHED,
                    SHEEPFOLD,
                    PIGSTY,
                    GOAT_PEN,
                    RABBITRY,
                    CHICKEN_COOP,
                    STABLE,
                    PET_PASTURE ->
                    !b.animalTypePending
                            && AnimalCare.enclosedForWork(level, b)
                            && AnimalCare.equipped(level, b);
            default -> !b.workstations.isEmpty();
        };
    }

    private static boolean barrel(ServerLevel level, Building b) {
        return b.containers.stream()
                .anyMatch(
                        p ->
                                LoadedChunks.contains(level, p)
                                        && level.getBlockState(p).is(Blocks.BARREL));
    }

    public static Component missing(Building b) {
        return Text.t(
                "text.townsfolk.services.equipment",
                b.type.displayName,
                Component.translatable("tooltip.townsfolk.workstation." + b.type.key()));
    }
}
