package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Selects trees and coordinates logging work. */
public class LumberjackWorkGoal extends AbstractWorkGoal {
    private BlockPos treeBase;
    private Block treeLog;
    private int scanRing = 1;
    private final List<BlockPos> treeLogs = new ArrayList<>();
    private static final int SWEEP_RADIUS = 96;
    private static final int COLUMN_BUDGET = 2500;
    private @Nullable BlockPos sweepOrigin;
    private boolean midSweep;
    private long emptySweepAt = -4611686018427387904L;
    private int owedCursor;
    private @Nullable BlockPos standSpot;
    private @Nullable BlockPos treeFoot;

    public LumberjackWorkGoal(TownsfolkEntity resident) {
        super(resident, Profession.LUMBERJACK);
        this.depositThreshold = 20;
    }

    @Override
    protected ToolKind requiredTool() {
        return ToolKind.AXE;
    }

    @Override
    protected Component idleReason() {
        return Text.t(
                "text.townsfolk.lumberjackworkgoal.no_grown_trees_left_around_the_village.fa0fb4");
    }

    @Override
    protected double reach() {
        return 3.2;
    }

    @Override
    protected boolean stillSearching() {
        return this.midSweep;
    }

    @Override
    protected Component searchingReason() {
        return Text.t("text.townsfolk.lumberjackworkgoal.looking_for_a_grown_tree.89fbdf");
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        if (this.workplace == null) {
            return null;
        }

        Village village = this.requireVillage();
        if (this.treeBase != null && village.isProtectedTree(this.treeBase)) {
            this.forgetTree();
        }

        if (this.treeBase != null) {
            BlockPos pos = this.nextLogOf(this.treeBase);
            if (pos != null) {
                return pos;
            }

            this.replant(this.treeBase);
            this.forgetTree();
        }

        BlockPos position = this.nearestOwedLog(village);
        if (position != null) {
            BlockPos treeBase = this.footOf(position);
            this.treeBase = treeBase;
            this.treeLog = this.state(position).getBlock();
            this.treeFoot = this.groundFoot(position);
            this.treeLogs.clear();
            this.standSpot = null;
            this.folk.setClaimedTree(treeBase);
            BlockPos pos2 = this.nextLogOf(treeBase);
            return pos2 != null ? pos2 : position;
        }

        if (this.midSweep
                && this.sweepOrigin != null
                && !this.sweepOrigin.equals(this.workplace.center())) {
            this.midSweep = false;
        }

        if (!this.midSweep || this.sweepOrigin == null) {
            if (this.level().getGameTime() - this.emptySweepAt < 1200L) {
                return null;
            }

            this.sweepOrigin = this.workplace.center();
            this.scanRing = 1;
            this.midSweep = true;
        }

        BlockPos sweepOrigin = this.sweepOrigin;
        int count = this.workplace.doorPos.getY();
        int total = 0;

        while (this.scanRing <= 96 && total < 2500) {
            int quantity = this.scanRing++;
            total += 8 * quantity;

            for (int index = -quantity; index <= quantity; index++) {
                for (int index2 = 0; index2 < 4; index2++) {
                    if (index2 < 2 || index != -quantity && index != quantity) {
                        int count2 = index2 < 2 ? index : (index2 == 2 ? -quantity : quantity);
                        int count3 = index2 < 2 ? (index2 == 0 ? -quantity : quantity) : index;
                        int amount = sweepOrigin.getX() + count2;
                        int amount2 = sweepOrigin.getZ() + count3;
                        if (this.level().hasChunk(amount >> 4, amount2 >> 4)) {
                            BlockPos treeBase2 = this.checkColumn(village, amount, amount2, count);
                            if (treeBase2 != null && !this.taken(treeBase2)) {
                                this.forgetTree();
                                this.treeBase = treeBase2;
                                this.treeLog = this.state(treeBase2).getBlock();
                                BlockPos pos3 = this.nextLogOf(this.treeBase);
                                if (pos3 != null) {
                                    this.midSweep = false;
                                    this.folk.setClaimedTree(treeBase2);
                                    return pos3;
                                }

                                this.forgetTree();
                            }
                        }
                    }
                }
            }
        }

        if (this.scanRing > 96) {
            this.midSweep = false;
            this.emptySweepAt = this.level().getGameTime();
        }

        return null;
    }

    private BlockPos groundFoot(BlockPos pos) {
        BlockPos position = pos.immutable();

        for (int index = 0; index < 10; index++) {
            BlockState state = this.state(position.below());
            if (state.is(BlockTags.DIRT) || state.is(BlockTags.SAND)) {
                return position;
            }

            if (!state.isAir()
                    && !state.is(BlockTags.LOGS)
                    && !(state.getBlock() instanceof LeavesBlock)) {
                return position;
            }

            position = position.below();
        }

        return this.footOf(pos);
    }

    private @Nullable BlockPos nearestOwedLog(Village village) {
        if (village.unfinishedFells.isEmpty()) {
            return null;
        }

        BlockPos position = this.folk.blockPosition();
        BlockPos pos = null;
        double bestDistance = Double.MAX_VALUE;
        ArrayList<Long> longs = new ArrayList<>();
        int size = village.unfinishedFells.size();
        int count = Math.min(size, 256);
        int quantity = size == 0 ? 0 : Math.floorMod(this.owedCursor, size);
        this.owedCursor += count;
        int count2 = -1;
        int total = 0;

        for (Long value : village.unfinishedFells) {
            if (++count2 >= quantity) {
                if (total++ >= count) {
                    break;
                }

                BlockPos pos2 = BlockPos.of(value);
                if (this.level().isLoaded(pos2)) {
                    if (!this.state(pos2).is(BlockTags.LOGS)) {
                        longs.add(value);
                    } else if (village.isBuiltLog(pos2) || village.isProtectedTree(pos2)) {
                        longs.add(value);
                    } else if (!this.isBlacklisted(pos2)) {
                        double distanceSquared = pos2.distSqr(position);
                        if (distanceSquared < bestDistance) {
                            bestDistance = distanceSquared;
                            pos = pos2.immutable();
                        }
                    }
                }
            }
        }

        for (Long input : longs) {
            village.unfinishedFells.remove(input);
        }

        if (pos != null && insideRoom(village, pos)) {
            village.clearUnfinishedFell(pos);
            return null;
        } else {
            return pos;
        }
    }

    private @Nullable BlockPos checkColumn(Village village, int count, int quantity, int count2) {
        BlockPos heightmapPos =
                this.level()
                        .getHeightmapPos(
                                Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(count, 0, quantity));
        BlockPos position = heightmapPos.below();
        int scanned = 0;
        while (!this.state(position).is(BlockTags.LOGS)
                && scanned++ < 48
                && position.getY() > this.level().getMinBuildHeight()) {
            BlockState state = this.state(position);
            if (!state.isAir()
                    && !state.is(BlockTags.LEAVES)
                    && !(state.getBlock() instanceof LeavesBlock)) return null;
            position = position.below();
        }
        if (!this.state(position).is(BlockTags.LOGS)) return null;

        BlockPos pos = position;

        for (int index = 0; index < 32 && this.state(pos.below()).is(BlockTags.LOGS); index++) {
            pos = pos.below();
        }

        if (this.isBlacklisted(pos)) {
            return null;
        }

        if (village.isProtectedTree(pos)) {
            return null;
        }

        if (!village.isBuiltLog(pos) && !village.isBuiltLog(position)) {
            if (!village.isUnfinishedFell(pos) && !village.isUnfinishedFell(position)) {
                BlockState blockState = this.state(pos.below());
                boolean enabled = blockState.is(BlockTags.DIRT) || blockState.is(BlockTags.SAND);
                if (!enabled && !this.isFelledStump(pos)) {
                    return null;
                }

                for (Building building : village.buildings.values()) {
                    if (building != this.workplace && building.enclosed && building.contains(pos)) {
                        return null;
                    }
                }

                if (!village.isUnfinishedFell(pos) && !this.isNaturalTree(pos)) {
                    return null;
                } else {
                    return !village.isInside(pos) ? null : pos.immutable();
                }
            } else {
                for (Building site : village.buildings.values()) {
                    if (site != this.workplace && site.enclosed && site.contains(pos)) {
                        return null;
                    }
                }

                return village.isInside(pos) ? pos.immutable() : null;
            }
        } else {
            return null;
        }
    }

    private boolean isFelledStump(BlockPos pos) {
        BlockPos position = pos.below();

        for (int index = 0; index < 6; index++) {
            BlockState state = this.state(position);
            if (state.is(BlockTags.DIRT) || state.is(BlockTags.SAND)) {
                return index > 0;
            }

            if (!state.isAir()) {
                return false;
            }

            position = position.below();
        }

        return false;
    }

    private boolean taken(BlockPos pos) {
        Village village = this.village();
        if (village == null) {
            return false;
        }

        for (TownsfolkEntity resident : village.residents()) {
            if (resident != this.folk
                    && resident.isAlive()
                    && pos.equals(resident.getClaimedTree())) {
                return true;
            }
        }

        return false;
    }

    private boolean isNaturalTree(BlockPos pos) {
        Block block = this.state(pos).getBlock();
        int total = 0;

        BlockPos position;
        for (position = pos; this.state(position).is(block) && total < 30; total++) {
            position = position.above();
        }

        if (total < 3) {
            return false;
        }

        for (BlockPos pos2 :
                BlockPos.betweenClosed(position.offset(-2, -2, -2), position.offset(2, 1, 2))) {
            BlockState state = this.state(pos2);
            if (state.getBlock() instanceof LeavesBlock
                    && !state.getValue(LeavesBlock.PERSISTENT)) {
                return true;
            }
        }

        return false;
    }

    private @Nullable BlockPos nextLogOf(BlockPos pos) {
        if (this.treeLog == null) {
            return null;
        }

        if (this.treeLogs.isEmpty()) {
            this.captureTree(pos);
        }

        for (BlockPos position : this.treeLogs) {
            if (this.state(position).is(this.treeLog)) {
                return position;
            }
        }

        return null;
    }

    @Override
    protected void blacklist(BlockPos pos) {
        if (this.treeBase != null && this.treeLogs.contains(pos)) {
            this.abandonTree(true);
        } else {
            super.blacklist(pos);
        }
    }

    @Override
    protected void shelve(BlockPos pos) {
        if (this.treeBase != null && this.treeLogs.contains(pos)) {
            this.abandonTree(false);
        } else {
            super.shelve(pos);
        }
    }

    private void abandonTree(boolean enabled) {
        ArrayList<BlockPos> posList = new ArrayList<>(this.treeLogs);
        BlockPos treeBase = this.treeBase;
        if (treeBase != null) {
            this.noteStump(treeBase);
        }

        this.forgetTree();
        if (treeBase != null) {
            posList.add(treeBase);
        }

        Village village = this.village();

        for (BlockPos pos : posList) {
            if (enabled) {
                super.blacklist(pos);
                if (village != null) {
                    village.clearUnfinishedFell(pos);
                }
            } else {
                super.shelve(pos);
            }
        }
    }

    private void forgetTree() {
        if (this.treeBase != null && this.treeBase.equals(this.folk.getClaimedTree())) {
            this.folk.setClaimedTree(null);
        }

        this.treeBase = null;
        this.treeLog = null;
        this.treeFoot = null;
        this.treeLogs.clear();
        this.standSpot = null;
    }

    private @Nullable BlockPos findStandSpot(BlockPos pos) {
        BlockPos position = null;
        double bestDistance = Double.MAX_VALUE;

        for (int index = 1; index <= 3 && position == null; index++) {
            for (int index2 = -index; index2 <= index; index2++) {
                for (int index3 = -index; index3 <= index; index3++) {
                    if (Math.max(Math.abs(index2), Math.abs(index3)) == index) {
                        for (int count : new int[] {0, -1, 1, -2, 2, -3, -4, -5, -6, -7, -8}) {
                            BlockPos position2 = pos.offset(index2, count, index3);
                            if (this.standable(position2)) {
                                double offset =
                                        position2.distSqr(this.folk.blockPosition()) * 0.05
                                                + index2 * index2
                                                + index3 * index3
                                                + count * count * 2;
                                if (offset < bestDistance) {
                                    bestDistance = offset;
                                    position = position2.immutable();
                                }
                                break;
                            }
                        }
                    }
                }
            }
        }

        return position;
    }

    private boolean standable(BlockPos pos) {
        BlockState state = this.state(pos);
        if ((state.isAir() || state.canBeReplaced()) && state.getFluidState().isEmpty()) {
            if (!state.is(BlockTags.FIRE) && !state.is(Blocks.SWEET_BERRY_BUSH)) {
                if (!this.state(pos.above())
                        .getCollisionShape(this.level(), pos.above())
                        .isEmpty()) {
                    return false;
                }

                BlockState blockState = this.state(pos.below());
                return blockState.is(BlockTags.LEAVES)
                        ? false
                        : blockState.isFaceSturdy(this.level(), pos.below(), Direction.UP)
                                && blockState.getFluidState().isEmpty();
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    private boolean seesTrunk() {
        if (this.treeBase == null) {
            return false;
        }

        Vec3 eyePosition = this.folk.getEyePosition();
        Vec3 vec3 = Vec3.atCenterOf(this.treeBase);
        BlockHitResult blockHitResult =
                this.level()
                        .clip(
                                new ClipContext(
                                        eyePosition,
                                        vec3,
                                        net.minecraft.world.level.ClipContext.Block.COLLIDER,
                                        Fluid.NONE,
                                        this.folk));
        if (blockHitResult.getType() == Type.MISS) {
            return true;
        }

        BlockPos blockPos = blockHitResult.getBlockPos();
        return this.treeLogs.contains(blockPos)
                || this.state(blockPos).is(BlockTags.LOGS)
                || this.state(blockPos).is(BlockTags.LEAVES);
    }

    private void captureTree(BlockPos pos) {
        this.treeLogs.clear();
        Village village = this.village();
        HashSet<BlockPos> set = new HashSet<>();
        ArrayDeque<BlockPos> arrayDeque = new ArrayDeque<>();
        arrayDeque.add(pos.immutable());
        set.add(pos.immutable());

        while (!arrayDeque.isEmpty() && this.treeLogs.size() < 400) {
            BlockPos position = arrayDeque.poll();
            this.treeLogs.add(position);

            for (int index = -1; index <= 1; index++) {
                for (int index2 = -1; index2 <= 1; index2++) {
                    for (int index3 = -1; index3 <= 1; index3++) {
                        if (index != 0 || index2 != 0 || index3 != 0) {
                            BlockPos position2 = position.offset(index, index2, index3).immutable();
                            if (!set.contains(position2)
                                    && position2.getY() >= pos.getY()
                                    && position2.getY() <= pos.getY() + 32
                                    && Math.abs(position2.getX() - pos.getX()) <= 7
                                    && Math.abs(position2.getZ() - pos.getZ()) <= 7
                                    && this.state(position2).is(this.treeLog)
                                    && (position2.getY() != pos.getY()
                                            || !this.state(position2.below()).is(BlockTags.DIRT)
                                            || !(position2.distSqr(pos) > 2.0))
                                    && (village == null
                                            || village.protectedTrees.isEmpty()
                                            || !village.isProtectedTree(this.footOf(position2)))
                                    && (village == null || !insideRoom(village, position2))
                                    && (village == null || !village.isBuiltLog(position2))) {
                                set.add(position2);
                                arrayDeque.add(position2);
                            }
                        }
                    }
                }
            }
        }

        this.treeLogs.sort(
                Comparator.comparingInt(Vec3i::getY)
                        .thenComparingDouble(
                                vec3i ->
                                        (vec3i.getX() - pos.getX()) * (vec3i.getX() - pos.getX())
                                                + (vec3i.getZ() - pos.getZ())
                                                        * (vec3i.getZ() - pos.getZ())));
        if (village != null) {
            for (BlockPos pos2 : this.treeLogs) {
                village.noteUnfinishedFell(pos2);
            }

            village.noteUnfinishedFell(pos.immutable());
            this.treeFoot = pos.immutable();
        }
    }

    private static boolean insideRoom(Village village, BlockPos pos) {
        for (Building building : village.buildings.values()) {
            if (building.enclosed && building.contains(pos)) {
                return true;
            }
        }

        return false;
    }

    private BlockPos footOf(BlockPos pos) {
        BlockPos position = pos;

        for (int index = 0;
                index < 32 && this.state(position.below()).is(BlockTags.LOGS);
                index++) {
            position = position.below();
        }

        return position;
    }

    @Override
    protected BlockPos walkTarget(BlockPos pos) {
        if (this.treeBase != null) {
            if (this.standSpot == null) {
                this.standSpot = this.findStandSpot(this.treeBase);
            }

            if (this.standSpot != null) {
                return this.standSpot;
            }
        }

        BlockPos position = this.treeBase != null ? this.treeBase : pos;

        for (int index = 0; index < 12 && this.state(position.below()).isAir(); index++) {
            position = position.below();
        }

        return position;
    }

    @Override
    protected boolean withinReach(BlockPos pos) {
        if (this.treeBase != null && this.treeLogs.contains(pos)) {
            double offset = this.folk.getX() - (this.treeBase.getX() + 0.5);
            double offset2 = this.folk.getZ() - (this.treeBase.getZ() + 0.5);
            double offset3 = this.folk.getY() - this.treeBase.getY();
            if (offset * offset + offset2 * offset2 <= 20.25
                    && offset3 >= -3.0
                    && offset3 <= 3.0
                    && this.seesTrunk()) {
                return true;
            }
        }

        double offset4 = this.folk.getX() - (pos.getX() + 0.5);
        double offset5 = this.folk.getZ() - (pos.getZ() + 0.5);
        double offset6 = pos.getY() - this.folk.getY();
        return offset4 * offset4 + offset5 * offset5 <= 17.64 && offset6 >= -3.0 && offset6 <= 32.0;
    }

    private void replant(BlockPos pos) {
        if (this.treeLog != null) {
            BlockPos position = pos.below();
            if (this.state(pos).isAir()) {
                if (this.state(position).is(BlockTags.DIRT)
                        || this.state(position).is(BlockTags.SAND)) {
                    ResourceLocation key = BuiltInRegistries.BLOCK.getKey(this.treeLog);
                    var replace =
                            key.getPath()
                                    .replace("stripped_", "")
                                    .replace("_log", "_sapling")
                                    .replace("_stem", "_fungus")
                                    .replace("_wood", "_sapling");
                    ResourceLocation key2 = key.withPath(replace);
                    if (BuiltInRegistries.BLOCK.containsKey(key2)) {
                        Block block = BuiltInRegistries.BLOCK.get(key2);
                        BlockState state = block.defaultBlockState();
                        if (state.canSurvive(this.level(), pos)) {
                            this.level().setBlock(pos, state, 3);
                            this.playSound(SoundEvents.GRASS_BREAK, 0.7F, 1.0F);
                            Village village = this.village();
                            if (village != null) {
                                village.clearUnfinishedFell(pos);
                            }
                        }
                    }
                }
            }
        }
    }

    @Override
    protected int duration() {
        return 40;
    }

    @Override
    protected void performAction(BlockPos pos) {
        BlockState state = this.state(pos);
        if (state.is(BlockTags.LOGS)) {
            var drops =
                    Block.getDrops(
                            state, this.level(), pos, null, this.folk, this.folk.getMainHandItem());
            int count = this.bonus(Stat.STRENGTH);
            if (count > 0 && !drops.isEmpty()) {
                drops.add((drops.get(0)).copyWithCount(count));
            }

            this.level().destroyBlock(pos, false, this.folk);
            this.playSound(SoundEvents.WOOD_BREAK, 1.0F, 0.9F);
            this.collect(drops);

            for (BlockPos position :
                    BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 1, 1))) {
                BlockState blockState = this.state(position);
                if (blockState.getBlock() instanceof LeavesBlock
                        && !blockState.getValue(LeavesBlock.PERSISTENT)) {
                    this.level()
                            .scheduleTick(
                                    position.immutable(),
                                    blockState.getBlock(),
                                    20 + this.folk.getRandom().nextInt(40));
                }
            }

            Village village = this.village();
            if (village != null) {
                village.clearUnfinishedFell(pos);
            }

            if (this.treeBase != null && this.nextLogOf(this.treeBase) == null) {
                this.replant(this.treeFoot != null ? this.treeFoot : this.treeBase);
                this.forgetTree();
            }
        }
    }

    @Override
    public void stop() {
        super.stop();
        this.folk.setClaimedTree(null);
        if (this.treeBase != null) {
            if (this.nextLogOf(this.treeBase) == null) {
                this.replant(this.treeFoot != null ? this.treeFoot : this.treeBase);
            }

            this.forgetTree();
        }
    }

    private void noteStump(BlockPos pos) {
        Village village = this.village();
        if (village != null) {
            if (this.state(pos).is(BlockTags.LOGS)) {
                village.noteUnfinishedFell(pos);
            }
        }
    }
}
