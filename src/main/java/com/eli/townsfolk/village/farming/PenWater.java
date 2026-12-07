package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.world.LoadedChunks;
import com.mojang.authlib.GameProfile;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import org.jspecify.annotations.Nullable;

/**
 * Only caches positions. Contents, ownership and the actual bucket exchange are checked again on
 * arrival.
 */
final class PenWater {
    private static final ResourceLocation WELL =
            ResourceLocation.parse("farm_and_charm:timber_well");
    private static final GameProfile OPERATOR =
            new GameProfile(UUID.fromString("93ecc9ce-c4a2-42d2-b8c7-21e1d74e4ab4"), "[TFWell]");
    private static final Map<Building, PenWater> PENS = new WeakHashMap<>();
    private final Map<BlockPos, Long> blocked = new HashMap<>();
    private final List<BlockPos> shared = new ArrayList<>();
    private long nextSurvey;
    long topUpAt;
    private long firstFailure = -1, lastFailure = -1;

    static PenWater of(Building farm) {
        return PENS.computeIfAbsent(farm, ignored -> new PenWater());
    }

    static boolean well(BlockState state) {
        return WELL.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    static boolean source(BlockState state) {
        return well(state)
                || state.is(Blocks.WATER) && state.getFluidState().isSource()
                || state.is(Blocks.WATER_CAULDRON)
                        && state.getValue(LayeredCauldronBlock.LEVEL) == 3;
    }

    /**
     * Farm & Charm is optional. Its public query handles orientation, waterlogged blocks and
     * configurable depth.
     */
    private static final class Pump {
        private static final Method GROUNDWATER = groundwater();

        private static @Nullable Method groundwater() {
            try {
                return BuiltInRegistries.BLOCK
                        .get(WELL)
                        .getClass()
                        .getMethod(
                                "hasGroundwater",
                                LevelReader.class,
                                BlockPos.class,
                                BlockState.class);
            } catch (NoSuchMethodException ignored) {
                return null;
            }
        }

        static boolean ready(ServerLevel level, BlockPos pos, BlockState state) {
            if (AnimalCare.waterLevel(state) > 0) return true;
            // Older versions may only support a real click. A failed click will put that target on
            // cooldown.
            if (GROUNDWATER == null) return true;
            try {
                return Boolean.TRUE.equals(GROUNDWATER.invoke(null, level, pos, state));
            } catch (ReflectiveOperationException ignored) {
                return false;
            }
        }
    }

    void progress() {
        firstFailure = lastFailure = -1;
    }

    boolean unavailable(long now) {
        if (firstFailure < 0 || now - lastFailure > 400) firstFailure = now;
        lastFailure = now;
        return needsHelp(now);
    }

    boolean needsHelp(long now) {
        return firstFailure >= 0 && lastFailure - firstFailure >= 200 && now - lastFailure <= 400;
    }

    // A native pump cannot be operated twice inside its short animation.
    void retryDraw(BlockPos pos, long now, boolean pump) {
        blocked.put(pos.immutable(), now + (pump ? 20 : 600));
    }

    void avoid(BlockPos pos, long now) {
        blocked.put(pos.immutable(), now + 600);
    }

    boolean skip(BlockPos pos, long now) {
        return blocked.getOrDefault(pos, 0L) > now;
    }

    @Nullable BlockPos find(ServerLevel level, Building farm, TownsfolkEntity worker) {
        long now = level.getGameTime();
        blocked.values().removeIf(until -> until <= now);
        BlockPos pump = null, local = null;
        BlockPos here = worker.blockPosition();
        for (BlockPos pos : farm.workstations) {
            if (skip(pos, now) || !LoadedChunks.contains(level, pos) || !farm.ownsPointsAt(pos))
                continue;
            BlockState state = level.getBlockState(pos);
            if (!usable(level, pos, state)) continue;
            if (well(state)) {
                if (pump == null || pos.distSqr(here) < pump.distSqr(here)) pump = pos;
            } else if (local == null || pos.distSqr(here) < local.distSqr(here)) local = pos;
        }
        if (pump != null || local != null) return pump != null ? pump : local;
        if (now >= nextSurvey) {
            nextSurvey = now + 200;
            survey(level, farm, worker.getVillage());
        }
        for (BlockPos pos : shared) {
            if (skip(pos, now) || !LoadedChunks.contains(level, pos)) continue;
            var state = level.getBlockState(pos);
            if (well(state) ? usable(level, pos, state) : bank(level, pos, state)) return pos;
        }
        return null;
    }

    private static boolean usable(ServerLevel level, BlockPos pos, BlockState state) {
        if (!source(state)) return false;
        if (!well(state)) {
            // The groundwater under a pump is never a bucket target.
            return state.is(Blocks.WATER_CAULDRON)
                    || level.isEmptyBlock(pos.above()) && !well(level.getBlockState(pos.above(2)));
        }
        // The native pump reads a one-block halo around its two base blocks.
        for (int x : new int[] {-2, 2})
            for (int z : new int[] {-2, 2})
                if (!LoadedChunks.contains(level, pos.offset(x, 0, z))) return false;
        return Pump.ready(level, pos, state);
    }

    private void survey(ServerLevel level, Building farm, @Nullable Village village) {
        shared.clear();
        BlockPos center = farm.doorPos;
        int radius = Village.RADIUS;
        // Only the top part has a block entity. Do not iterate every block in the village.
        for (int x = (center.getX() - radius) >> 4; x <= (center.getX() + radius) >> 4; x++) {
            for (int z = (center.getZ() - radius) >> 4; z <= (center.getZ() + radius) >> 4; z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var entry : chunk.getBlockEntities().entrySet()) {
                    BlockPos top = entry.getKey();
                    BlockState state = entry.getValue().getBlockState();
                    if (!well(state)
                            || !top.closerThan(center, radius)
                            || village != null
                                    && !village.territory.contains(top, village.center())) continue;
                    BlockPos head = top.below();
                    shared.add(
                            head.relative(
                                    state.getValue(BlockStateProperties.HORIZONTAL_FACING)
                                            .getOpposite()));
                    shared.add(head);
                    shared.add(top);
                }
            }
        }
        var byDistance = Comparator.comparingDouble(center::distSqr);
        shared.sort(byDistance);
        if (!level.getGameRules().getBoolean(GameRules.RULE_WATER_SOURCE_CONVERSION)) return;
        int wells = shared.size();
        var p = new BlockPos.MutableBlockPos();
        for (int x = center.getX() - 24; x <= center.getX() + 24; x++) {
            for (int z = center.getZ() - 24; z <= center.getZ() + 24; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                p.set(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
                if (p.closerThan(center, 24) && bank(level, p, level.getBlockState(p)))
                    shared.add(p.immutable());
            }
        }
        shared.subList(wells, shared.size()).sort(byDistance);
    }

    /**
     * Outside the marked pen only take from a renewable shoreline, never drain a private tank or
     * cauldron.
     */
    private static boolean bank(ServerLevel level, BlockPos pos, BlockState state) {
        if (!state.is(Blocks.WATER)
                || !state.getFluidState().isSource()
                || !level.isEmptyBlock(pos.above())
                || !level.getGameRules().getBoolean(GameRules.RULE_WATER_SOURCE_CONVERSION))
            return false;
        var below = level.getBlockState(pos.below());
        if (!below.isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP)
                && !(below.is(Blocks.WATER) && below.getFluidState().isSource())) return false;
        int sources = 0;
        boolean shore = false;
        for (var side : Direction.Plane.HORIZONTAL) {
            var next = pos.relative(side);
            if (!LoadedChunks.contains(level, next)) continue;
            var block = level.getBlockState(next);
            if (block.is(Blocks.WATER) && block.getFluidState().isSource()) sources++;
            else if (block.isFaceSturdy(level, next, Direction.UP)
                    && level.isEmptyBlock(next.above())) shore = true;
        }
        return shore && sources >= 2;
    }

    /** The caller owns exactly one empty bucket and restores it on failure. */
    boolean draw(
            ServerLevel level,
            Building farm,
            TownsfolkEntity worker,
            BlockPos pos,
            ItemStack bucket) {
        if (!bucket.is(Items.BUCKET)
                || bucket.getCount() != 1
                || !LoadedChunks.contains(level, pos)) return false;
        var state = level.getBlockState(pos);
        if (!usable(level, pos, state)) return false;
        if (!farm.ownsPointsAt(pos) || !farm.workstations.contains(pos)) {
            if (!shared.contains(pos) || !well(state) && !bank(level, pos, state)) return false;
        }
        if (!well(state)) {
            var empty = state.is(Blocks.WATER_CAULDRON) ? Blocks.CAULDRON : Blocks.AIR;
            return level.setBlockAndUpdate(pos, empty.defaultBlockState());
        }
        var player = FakePlayerFactory.get(level, OPERATOR);
        if (player.isCreative() || !player.getInventory().isEmpty()) return false;
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        player.moveTo(
                worker.getX(), worker.getY(), worker.getZ(), worker.getYRot(), worker.getXRot());
        try {
            if (AnimalCare.waterLevel(state) == 0) {
                // Farm & Charm checks its configured groundwater depth, runs its animation and
                // synchronises all parts.
                state.useWithoutItem(level, player, hit);
                state = level.getBlockState(pos);
            }
            if (!well(state) || AnimalCare.waterLevel(state) <= 0) return false;
            player.setItemInHand(InteractionHand.MAIN_HAND, bucket.copy());
            state.useItemOn(
                    player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, hit);
            return player.getMainHandItem().is(Items.WATER_BUCKET);
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
    }
}
