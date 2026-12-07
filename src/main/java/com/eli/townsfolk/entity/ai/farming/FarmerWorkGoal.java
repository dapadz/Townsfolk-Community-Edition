package com.eli.townsfolk.entity.ai.farming;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.AgriculturalFields.Mode;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.farming.FarmPlots;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.WorkState;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Selects work on planted plots in the farmer's assigned area. */
public class FarmerWorkGoal extends AbstractWorkGoal {
    private enum Task {
        HARVEST,
        PLANT,
        TILL,
        COMPOST
    }

    private Task task = Task.HARVEST;
    private @Nullable FieldHarvest targetCrop;
    private @Nullable Item selectedSeed;
    private boolean bagFull;
    private long nextTillScan;
    private Component waitingFor = Component.empty();

    public FarmerWorkGoal(TownsfolkEntity folk) {
        super(folk, Profession.FARMER);
        this.depositThreshold = 16;
    }

    @Override
    protected ToolKind requiredTool() {
        return ToolKind.HOE;
    }

    @Override
    protected Component idleReason() {
        return waitingFor;
    }

    @Override
    protected boolean rotatesWorkplaces() {
        return true;
    }

    @Override
    protected boolean requiresExactApproach(BlockPos target) {
        return true;
    }

    @Override
    protected boolean withinReach(BlockPos target) {
        // A farmer can stand on the path next to a row, or on the slightly lower surface of the
        // soil.
        return NavigationTargets.atInteraction(folk, target, null, reach());
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        waitingFor = Text.t("village.work.farm_no_plots");
        task = Task.HARVEST;
        targetCrop = null;
        selectedSeed = null;
        if (workplace == null) return null;

        var village = requireVillage();
        var level = level();
        var beds = workplace.farmBeds(level);
        var from = folk.blockPosition();
        long now = level.getGameTime();
        BlockPos harvest = null, empty = null;
        boolean harvestPending = false, paused = false, enabled = false, harvestOnly = false;
        boolean growing = false,
                reserved = false,
                blocked = false,
                unloaded = false,
                unsupported = false;
        FieldSowing sowing = null;
        for (BlockPos soil : beds) {
            var rule = AgriculturalFields.rule(workplace, soil);
            if (rule.mode() == Mode.PAUSE) {
                paused = true;
                continue;
            }
            enabled = true;
            if (!LoadedChunks.contains(level, soil)) {
                unloaded = true;
                continue;
            }
            boolean paddy = AgriculturalFields.paddy(level, workplace, soil);
            if (!paddy && !FarmPlots.bed(level, soil)) continue;
            BlockPos plot = soil.above();
            BlockState plant = state(plot);
            BlockPos part = FarmPlots.ripePart(level, village, workplace, soil, plant);
            if (part == null && !paddy && !plant.isAir()) {
                if (!workplace.ownsFarmBed(soil)) continue;
                if (FarmPlots.plantingItem(plant) != null && !FarmPlots.giant(plant))
                    growing = true;
                else unsupported = true;
                continue;
            }
            if (part == null && !rule.sow()) {
                harvestOnly = true;
                continue;
            }
            if (part == null && harvest != null) continue;
            if (part != null && part.getY() == plot.getY()) plot = part;
            BlockPos best = part != null ? harvest : empty;
            if (best != null && plot.distSqr(from) >= best.distSqr(from)) continue;
            if (!workplace.ownsFarmBed(village, soil)) continue;
            if (isBlacklisted(plot)) {
                blocked = true;
                harvestPending |= part != null;
            } else if (!village.farms.available(plot, folk.getUUID(), now)) {
                reserved = true;
                harvestPending |= part != null;
            } else if (part != null) {
                harvest = plot;
                targetCrop = new FieldHarvest(soil, part);
            } else if (nearStem(plot)) growing = true;
            else {
                if (sowing == null) sowing = new FieldSowing(level, village, workplace, folk);
                ItemStack seed = sowing.choose(soil);
                if (seed != null) {
                    selectedSeed = seed.getItem();
                    empty = plot;
                }
            }
        }

        // Never interrupt a harvest to buy seed, including when a colleague is collecting the last
        // ripe crop.
        if (harvest != null) return harvest;
        if (empty != null) {
            task = Task.PLANT;
            return empty;
        }
        BlockPos untilled = findUntilled(beds);
        if (untilled != null) {
            task = Task.TILL;
            return untilled;
        }
        if (enabled
                && !harvestPending
                && !workplace.composters.isEmpty()
                && (sowing == null || !sowing.needsSeeds)) {
            var composter = composter();
            if (composter != null) {
                task = Task.COMPOST;
                return composter;
            }
        }
        if (sowing != null && sowing.needsSeeds && !harvestPending) {
            if (!folk.inventoryFull()) sowing.request(folk);
            waitingFor = Text.t("village.work.farm_seeds");
        } else if (blocked) waitingFor = WorkState.BLOCKED.label();
        else if (reserved) waitingFor = Text.t("village.work.farm_reserved");
        else if (sowing != null && sowing.wrongSoil)
            waitingFor = Text.t("village.work.farm_wrong_soil");
        else if (sowing != null && sowing.ambiguous)
            waitingFor = Text.t("village.work.farm_choose");
        else if (unsupported) waitingFor = Text.t("village.work.farm_unsupported");
        else if (growing) waitingFor = Text.t("village.work.farm_growing");
        else if (unloaded) waitingFor = WorkState.UNLOADED.label();
        else if (paused && !enabled) waitingFor = Text.t("village.work.farm_paused");
        else if (harvestOnly) waitingFor = Text.t("village.work.farm_harvest_only");
        else if (workplace.agriculture.growsRice())
            waitingFor = Text.t("village.work.farm_wrong_soil");
        return null;
    }

    private @Nullable BlockPos findUntilled(List<BlockPos> beds) {
        var level = level();
        long now = level.getGameTime();
        if (now < nextTillScan || workplace == null) return null;
        var village = requireVillage();
        BlockPos from = folk.blockPosition(), best = null;
        // Check the actual height of each row, even when the entrance is well above the field.
        for (BlockPos bed : beds) {
            if (!LoadedChunks.contains(level, bed) || !FarmPlots.soil(state(bed))) continue;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos soil = bed.relative(side);
                if (best != null && soil.distSqr(from) >= best.distSqr(from)) continue;
                var rule = AgriculturalFields.rule(workplace, soil);
                if (LoadedChunks.contains(level, soil)
                        && rule.till()
                        && tillable(soil)
                        && !isBlacklisted(soil)
                        && workplace.ownsFarmBed(village, soil)
                        && village.farms.available(soil, folk.getUUID(), now)
                        && isHoleInField(soil)) best = soil;
            }
        }
        nextTillScan = now + (best == null ? 200 : 20);
        return best;
    }

    private boolean tillable(BlockPos soil) {
        BlockState ground = state(soil);
        return !ground.is(TownsfolkTags.ROADS)
                && !FarmPlots.soil(ground)
                && (ground.is(TownsfolkTags.TILLABLE)
                        || ground.is(Blocks.DIRT)
                        || ground.is(Blocks.GRASS_BLOCK)
                        || ground.is(Blocks.COARSE_DIRT)
                        || ground.is(Blocks.ROOTED_DIRT))
                && state(soil.above()).isAir();
    }

    private boolean isHoleInField(BlockPos pos) {
        if (nearStem(pos.above())) return false;
        // Three cardinal neighbours always include an opposite pair. A straight grass border
        // only has one, even if a diagonal scan would count three beds on the same side.
        int neighbours = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos other = pos.relative(side);
            if (LoadedChunks.contains(level(), other)
                    && FarmPlots.soil(state(other))
                    && workplace.ownsFarmBed(requireVillage(), other)
                    && ++neighbours >= 3) return true;
        }
        return false;
    }

    private boolean nearStem(BlockPos plot) {
        return FarmPlots.fruitSpace(level(), plot);
    }

    private ItemStack spareSeed() {
        int[] offers = HouseholdStorage.offers(folk);
        for (int i = 0; i < offers.length; i++) {
            ItemStack item = folk.inventory.getItem(i);
            if (offers[i] <= 0
                    || !FarmGoods.fieldSeed(item)
                    || HouseholdStorage.forRestock(item)
                    || WorkSupplies.cost(item) > 0
                    || ComposterBlock.getValue(item) <= 0) continue;
            int keep = Math.max(8, AgriculturalFields.reserve(workplace, item));
            if (folk.inventory.countItem(item.getItem()) > keep) return item;
        }
        return ItemStack.EMPTY;
    }

    private @Nullable BlockPos composter() {
        var from = folk.blockPosition();
        BlockPos nearest = null;
        boolean spare = !spareSeed().isEmpty();
        for (var pos : workplace.composters) {
            if (!LoadedChunks.contains(level(), pos)
                    || !workplace.ownsPointsAt(pos)
                    || isBlacklisted(pos)
                    || !requireVillage()
                            .farms
                            .available(pos, folk.getUUID(), level().getGameTime())) continue;
            var bin = state(pos);
            if (!(bin.getBlock() instanceof ComposterBlock)) continue;
            int fill = bin.getValue(ComposterBlock.LEVEL);
            if (fill == ComposterBlock.READY || spare && fill < ComposterBlock.MAX_LEVEL) {
                if (nearest == null || from.distSqr(pos) < from.distSqr(nearest)) nearest = pos;
            }
        }
        return nearest;
    }

    private void compost(BlockPos pos) {
        var bin = state(pos);
        if (!(bin.getBlock() instanceof ComposterBlock block)
                || !workplace.composters.contains(pos)
                || !workplace.ownsPointsAt(pos)) return;
        if (bin.getValue(ComposterBlock.LEVEL) == ComposterBlock.READY) {
            // The hopper API empties the bin without also spawning a duplicate item in the world.
            var output = block.getContainer(bin, level(), pos);
            if (!WorkSupplies.room(folk.inventory, ModComponents.mark(output.getItem(0).copy())))
                return;
            collect(List.of(output.removeItem(0, 1)));
        } else {
            var seed = spareSeed();
            if (seed.isEmpty()) return;
            ComposterBlock.insertItem(folk, bin, level(), seed, pos);
            folk.inventory.setChanged();
        }
    }

    @Override
    protected boolean needDeposit() {
        if (task == Task.PLANT) return false;
        if (bagFull) {
            bagFull = false;
            return true;
        }
        // Carrots and potatoes are also seed. Count the saleable surplus after leaving the planting
        // reserve.
        int count = 0;
        for (int offered : HouseholdStorage.offers(folk)) count += offered;
        int slots = 0;
        for (int i = 0; i < folk.inventory.getContainerSize(); i++) {
            if (folk.inventory.getItem(i).isEmpty()) slots++;
        }
        return count >= depositThreshold || slots == 0 || slots == 1 && count > 0;
    }

    @Override
    protected int duration() {
        return switch (task) {
            case TILL -> 35;
            case PLANT, COMPOST -> 20;
            case HARVEST -> 30;
        };
    }

    @Override
    protected void performAction(BlockPos pos) {
        if (workplace == null || !LoadedChunks.contains(level(), pos)) return;
        var village = requireVillage();
        if (!village.farms.available(pos, folk.getUUID(), level().getGameTime())) return;
        if (task == Task.COMPOST) {
            compost(pos);
            return;
        }
        if (task == Task.HARVEST) {
            if (targetCrop == null
                    || !targetCrop.access().equals(pos)
                    || !targetCrop.valid(level(), village, workplace)) return;
            var harvest =
                    targetCrop.plan(level(), village, workplace, folk, folk, bonus(Stat.STRENGTH));
            if (harvest != null && !fits(folk, harvest)) {
                bagFull = true;
                return;
            }
            if (harvest == null || !targetCrop.apply(level(), workplace, harvest)) {
                shelve(pos);
                return;
            }
            if (!harvest.reserve().isEmpty()) spendSeed(harvest.reserve());
            collect(harvest.drops());
            playSound(SoundEvents.CROP_BREAK, 0.8F, 1.0F);
            return;
        }
        BlockPos soil = task == Task.TILL ? pos : pos.below();
        if (!workplace.ownsFarmBed(village, soil)
                || !AgriculturalFields.rule(workplace, soil).sow()) return;
        if (task == Task.TILL) {
            if (AgriculturalFields.rule(workplace, soil).till()
                    && tillable(soil)
                    && isHoleInField(soil)
                    && level().setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3)) {
                workplace.rememberFarmBed(soil);
                playSound(SoundEvents.HOE_TILL, 0.9F, 1.0F);
            }
            return;
        }
        if (nearStem(pos)
                || !FarmPlots.bed(level(), soil)
                        && !AgriculturalFields.paddy(level(), workplace, soil)) return;
        // The rule, the inventory or the crop itself may have changed during the walk.
        var seed = new FieldSowing(level(), village, workplace, folk).choose(soil);
        if (seed == null || seed.getItem() != selectedSeed) return;
        BlockState planted = FarmPlots.planted(seed);
        if (planted != null && level().setBlock(pos, planted, 3)) {
            spendSeed(seed);
            workplace.agriculture.remember(soil, null);
            playSound(SoundEvents.CROP_PLANTED, 0.8F, 1.0F);
        }
    }

    private void spendSeed(ItemStack seed) {
        requireVillage().economy.useForWork(folk, seed.copyWithCount(1));
        seed.shrink(1);
        folk.inventory.setChanged();
    }

    /**
     * Compute yield and replacement once. Only the local loot list changes before the world accepts
     * the edit.
     */
    record Harvest(List<ItemStack> drops, BlockState replacement, ItemStack reserve) {}

    static boolean fits(TownsfolkEntity owner, Harvest harvest) {
        var room = WorkSupplies.copy(owner.inventory);
        if (!harvest.reserve().isEmpty()) {
            for (int i = 0; i < owner.inventory.getContainerSize(); i++) {
                if (owner.inventory.getItem(i) == harvest.reserve()) {
                    room.removeItem(i, 1);
                    break;
                }
            }
        }
        for (var drop : harvest.drops()) {
            if (!drop.isEmpty() && !Village.insert(room, ModComponents.mark(drop.copy())).isEmpty())
                return false;
        }
        return true;
    }

    static @Nullable Harvest planHarvest(
            ServerLevel level,
            TownsfolkEntity worker,
            BlockPos pos,
            BlockState plant,
            int bonus,
            boolean useReserve,
            boolean replant) {
        List<ItemStack> drops = new ArrayList<>(FarmPlots.drops(level, pos, plant, worker));
        if (drops.stream().allMatch(ItemStack::isEmpty)) return null;
        if (bonus > 0) {
            ItemStack product =
                    drops.stream().filter(FarmGoods::produce).findFirst().orElse(ItemStack.EMPTY);
            if (!product.isEmpty()) drops.add(product.copyWithCount(bonus));
        }
        BlockState remaining = FarmPlots.afterHarvest(level, pos, plant);
        if (remaining != null) return new Harvest(drops, remaining, ItemStack.EMPTY);
        if (!replant) return new Harvest(drops, Blocks.AIR.defaultBlockState(), ItemStack.EMPTY);

        for (ItemStack drop : drops) {
            if (drop.isEmpty() || !FarmPlots.seedFor(drop, plant)) continue;
            BlockState planted = FarmPlots.planted(drop);
            if (planted != null && planted.canSurvive(level, pos)) {
                drop.shrink(1);
                return new Harvest(drops, planted, ItemStack.EMPTY);
            }
        }
        if (useReserve) {
            for (int i = 0; i < worker.inventory.getContainerSize(); i++) {
                ItemStack seed = worker.inventory.getItem(i);
                if (seed.isEmpty()
                        || HouseholdStorage.forRestock(seed)
                        || !FarmPlots.seedFor(seed, plant)) continue;
                BlockState planted = FarmPlots.planted(seed);
                if (planted != null && planted.canSurvive(level, pos))
                    return new Harvest(drops, planted, seed);
            }
        }
        return new Harvest(drops, Blocks.AIR.defaultBlockState(), ItemStack.EMPTY);
    }
}
