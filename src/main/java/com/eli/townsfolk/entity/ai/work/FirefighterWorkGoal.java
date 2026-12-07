package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Directs a firefighter to reachable fires and manages extinguishing them. */
public final class FirefighterWorkGoal extends TownsfolkGoal {
    private Building station;
    private BlockPos target;
    private boolean filling;
    private int retry, ticks, action, buildingIndex, blockIndex;

    public FirefighterWorkGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (--retry > 0) return false;
        retry = 20;
        if (village() == null
                || folk.isIll()
                || folk.isJailed()
                || folk.isUnderArrest()
                || folk.getHunger() < 8) return false;
        if (ResidentRoutine.coveredLeave(folk)) return false;
        station = com.eli.townsfolk.village.building.ProfessionBuildings.workplace(this.folk);
        if (station == null) return false;
        filling = WorkSupplies.count(folk.services.supplies, s -> s.is(Items.WATER_BUCKET)) == 0;
        if (filling) {
            if (WorkSupplies.obtain(folk, station, WorkSupplies.Input.of(Items.WATER_BUCKET, 1)))
                filling = false;
            else if (!WorkSupplies.obtain(folk, station, WorkSupplies.Input.of(Items.BUCKET, 1)))
                return false;
        }
        if (filling)
            target =
                    ProfessionBuildings.station(
                            level(),
                            station,
                            s ->
                                    s.getFluidState().is(FluidTags.WATER)
                                            && s.getFluidState().isSource());
        else target = findFire();
        if (target == null) {
            if (filling) folk.setWorkStatus(Text.t("text.townsfolk.services.no_water"));
            return false;
        }
        return true;
    }

    private BlockPos findFire() {
        var buildings = village().buildings.values().stream().toList();
        if (buildings.isEmpty()) return null;
        for (int n = 0; n < 2048; n++) {
            Building building = buildings.get(Math.floorMod(buildingIndex, buildings.size()));
            var box = building.bounds;
            int x = box.getXSpan() + 4, z = box.getZSpan() + 4, y = box.getYSpan() + 4;
            long volume = (long) x * y * z;
            if (blockIndex >= volume) {
                blockIndex = 0;
                buildingIndex++;
                continue;
            }
            int index = blockIndex++;
            BlockPos pos =
                    new BlockPos(
                            box.minX() - 2 + index % x,
                            box.minY() - 2 + index / (x * z),
                            box.minZ() - 2 + (index / x) % z);
            if (LoadedChunks.contains(level(), pos) && state(pos).is(BlockTags.FIRE)) return pos;
        }
        return null;
    }

    @Override
    public void start() {
        ticks = 0;
        action = 0;
        if (folk.isSleeping()) folk.stopSleeping();
        walkTo(target, 1);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return target != null
                && ticks < 600
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest();
    }

    @Override
    public void tick() {
        ticks++;
        folk.setWorkStatus(
                Text.t(
                        filling
                                ? "text.townsfolk.services.filling"
                                : "text.townsfolk.services.fire"));
        if (!isNear(target, 3.5)) {
            if (ticks % 20 == 0) walkTo(target, 1);
            return;
        }
        folk.getNavigation().stop();
        lookAt(target);
        if (++action < 20) return;
        if (filling
                && state(target).getFluidState().is(FluidTags.WATER)
                && state(target).getFluidState().isSource()) {
            if (!WorkSupplies.take(folk.services.supplies, s -> s.is(Items.BUCKET), 1).isEmpty())
                WorkSupplies.keep(folk, new ItemStack(Items.WATER_BUCKET));
        } else if (!filling && state(target).is(BlockTags.FIRE)) {
            if (!WorkSupplies.take(folk.services.supplies, s -> s.is(Items.WATER_BUCKET), 1)
                    .isEmpty()) {
                level().removeBlock(target, false);
                WorkSupplies.keep(folk, new ItemStack(Items.BUCKET));
                level().sendParticles(
                                ParticleTypes.SPLASH,
                                target.getX() + .5,
                                target.getY() + .5,
                                target.getZ() + .5,
                                16,
                                .4,
                                .3,
                                .4,
                                .1);
                folk.addXp(8);
            }
        }
        target = null;
    }

    @Override
    public void stop() {
        folk.getNavigation().stop();
        target = null;
        retry = 20;
    }
}
