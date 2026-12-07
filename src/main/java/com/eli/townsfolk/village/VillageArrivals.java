package com.eli.townsfolk.village;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.jspecify.annotations.Nullable;

/** Village entrances and beds have a known floor. Random countryside columns do not. */
public final class VillageArrivals {
    private VillageArrivals() {}

    /**
     * A heightmap includes roofs, trees and water. Only use exposed ground or paving over terrain.
     */
    public static @Nullable BlockPos outdoors(
            ServerLevel level, @Nullable Village village, BlockPos near) {
        for (BlockPos column : BlockPos.withinManhattan(near, 1, 0, 1)) {
            if (!LoadedChunks.contains(level, column)) continue;
            BlockPos point =
                    level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            if (ground(level, village, point)
                    && stand(level, point, ModEntities.TOWNSFOLK.get()) != null) return point;
        }
        return null;
    }

    private static boolean terrain(BlockState state) {
        return state.is(BlockTags.DIRT)
                || state.is(BlockTags.SAND)
                || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.BASE_STONE_NETHER)
                || state.is(BlockTags.TERRACOTTA)
                || state.is(Blocks.GRAVEL)
                || state.is(Blocks.SNOW_BLOCK)
                || state.is(Blocks.CLAY);
    }

    private static boolean ground(ServerLevel level, @Nullable Village village, BlockPos point) {
        BlockState surface = level.getBlockState(point.below());
        // Stairs and slabs also belong to the roads tag. Neither identifies a street on its own.
        if (surface.is(BlockTags.SLABS) || surface.is(BlockTags.STAIRS)) return false;
        if (!terrain(surface) && !surface.is(TownsfolkTags.ROADS)) return false;
        if (!terrain(level.getBlockState(point.below(2)))) return false;
        if (village == null) return true;
        for (Building building : village.buildingsAt(point)) {
            if (!building.enclosed && !building.type.enclosed) continue;
            for (var area : building.areas()) {
                if (point.getY() >= area.minY() && area.isInside(point.atY(area.minY())))
                    return false;
            }
        }
        return true;
    }

    /** Every member of a caravan needs its own ground check, even beside a valid arrival point. */
    static @Nullable Vec3 arrive(
            ServerLevel level, Village village, @Nullable BlockPos edge, EntityType<?> type) {
        if (edge != null) return find(level, edge, type, 1, p -> ground(level, village, p));
        // An entrance fixes the floor even when the hall's bounding box spans many storeys.
        Building hall = village.townHall();
        return hall == null ? null : nearby(level, hall.outsidePos(), type, null);
    }

    public static @Nullable Vec3 nearby(
            ServerLevel level, BlockPos anchor, EntityType<?> type, @Nullable Building home) {
        return home == null
                ? find(level, anchor, type, 1, p -> true)
                : find(level, anchor, type, 0, home::ownsPointsAt);
    }

    public static @Nullable Vec3 belowFrame(ServerLevel level, BlockPos frame) {
        // The emblem can be several blocks above the doorway (BuildingScanner.findDoorUnderFrame).
        return find(level, frame, ModEntities.TOWNSFOLK.get(), 4, p -> true);
    }

    public static @Nullable Vec3 forMount(
            ServerLevel level, BlockPos anchor, EntityType<?> type, Vec3 rider) {
        double spacing = (type.getWidth() + ModEntities.TOWNSFOLK.get().getWidth()) * .5;
        return find(
                level,
                anchor,
                type,
                1,
                p ->
                        Math.abs(p.getX() + .5 - rider.x) >= spacing
                                || Math.abs(p.getZ() + .5 - rider.z) >= spacing);
    }

    private static @Nullable Vec3 find(
            ServerLevel level,
            BlockPos anchor,
            EntityType<?> type,
            int maxDrop,
            Predicate<BlockPos> allowed) {
        if (!level.isLoaded(anchor)) return null;
        for (int down = 0; down <= maxDrop; down++) {
            for (BlockPos point : BlockPos.withinManhattan(anchor.below(down), 3, 0, 3)) {
                if (!level.isLoaded(point) || !allowed.test(point)) continue;
                Vec3 feet = stand(level, point, type);
                if (feet == null) continue;
                var box = type.getDimensions().makeBoundingBox(feet);
                if (level.noCollision(box) && level.isUnobstructed(null, Shapes.create(box)))
                    return feet;
            }
        }
        return null;
    }

    private static @Nullable Vec3 stand(ServerLevel level, BlockPos point, EntityType<?> type) {
        if (!level.isLoaded(point) || level.isOutsideBuildHeight(point.above())) return null;
        if (type.getWidth() > 1
                && !LoadedChunks.covers(level, point.offset(-1, 0, -1), point.offset(1, 0, 1)))
            return null;
        BlockPos below = point.below();
        BlockState floor = level.getBlockState(below);
        if (floor.is(BlockTags.LEAVES)
                || floor.is(BlockTags.STAIRS)
                || !floor.getFluidState().isEmpty()
                || type.isBlockDangerous(floor)
                || Passages.unsafeSurface(level, point)) return null;
        if (!floor.isFaceSturdy(level, below, Direction.UP)
                && !floor.is(Blocks.DIRT_PATH)
                && !floor.is(BlockTags.SLABS)
                && !floor.is(Blocks.FARMLAND)) return null;
        BlockState feet = level.getBlockState(point);
        if (feet.is(BlockTags.BEDS)
                || feet.getBlock() instanceof DoorBlock
                || type.isBlockDangerous(feet)
                || type.isBlockDangerous(level.getBlockState(point.above()))) return null;
        double y = Passages.floor(level, point, type.getWidth(), type.getHeight());
        if (!Double.isFinite(y) || y + type.getHeight() > level.getMaxBuildHeight()) return null;
        Vec3 result = new Vec3(point.getX() + .5, y, point.getZ() + .5);
        return level.getWorldBorder().isWithinBounds(type.getDimensions().makeBoundingBox(result))
                ? result
                : null;
    }
}
