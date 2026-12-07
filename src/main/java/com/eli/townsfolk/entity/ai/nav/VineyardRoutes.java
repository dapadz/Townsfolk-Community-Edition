package com.eli.townsfolk.entity.ai.nav;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.world.LoadedChunks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Plants without physical collision still occupy a row. Keep work and travel in the aisles. */
public final class VineyardRoutes {
    private VineyardRoutes() {}

    static boolean row(Level level, BlockPos pos) {
        return LoadedChunks.contains(level, pos)
                && level.getBlockState(pos).is(TownsfolkTags.VINEYARD_ROWS);
    }

    static boolean besideRow(Level level, BlockPos pos) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (row(level, pos.relative(side))) return true;
        }
        return false;
    }

    static boolean inAisle(Mob worker, BlockPos target) {
        BlockPos feet = BlockPos.containing(worker.getX(), worker.getY() + .5, worker.getZ());
        return !worker.getBoundingBox().intersects(new AABB(target))
                && !Passages.obstructed(worker.level(), feet);
    }

    /** Removing this cell must leave its walkable neighbours connected around the planting. */
    public static boolean canPlant(Mob worker, Building site, BlockPos pos, boolean committing) {
        Level level = worker.level();
        if (RoadNodeEvaluator.isRoad(level, pos)) return false;
        for (var entry : site.entrances()) {
            if (pos.equals(entry.pos())
                    || pos.equals(entry.inside())
                    || pos.equals(entry.outside())) return false;
        }
        if (!level.getEntitiesOfClass(
                        LivingEntity.class,
                        new AABB(pos),
                        entity -> entity.isAlive() && (committing || entity != worker))
                .isEmpty()) return false;

        // A bounded ring around the bed avoids searching the entire vineyard per seed.
        // Count connections through open corners between consecutive sides.
        int sides = 0, links = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos adjacent = pos.relative(side);
            if (!aisle(worker, adjacent)) continue;
            sides++;
            Direction clockwise = side.getClockWise();
            if (aisle(worker, pos.relative(clockwise))
                    && aisle(worker, adjacent.relative(clockwise))) links++;
        }
        return sides > 0 && links >= sides - 1;
    }

    private static boolean aisle(Mob worker, BlockPos pos) {
        return LoadedChunks.contains(worker.level(), pos)
                && Passages.stand(worker.level(), pos, worker.getBbWidth(), worker.getBbHeight())
                        != null;
    }

    /**
     * A push can put the resident in a bush or just inside the cell of a narrow trellis. Only step
     * back out across plants with a clear, supported sweep. Never climb a post.
     */
    static @Nullable Vec3 exit(Mob mob, BlockPos start) {
        Level level = mob.level();
        Vec3 best = null;
        double nearest = Double.MAX_VALUE;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int step = 1; step <= 3; step++) {
                BlockPos pos = start.relative(side, step);
                if (!LoadedChunks.contains(level, pos)) break;
                if (row(level, pos)) {
                    var ground = level.getBlockState(pos.below());
                    if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                            || !(ground.getBlock() instanceof FarmBlock)
                                    && !ground.isFaceSturdy(level, pos.below(), Direction.UP))
                        break;
                    continue;
                }
                Vec3 stand = Passages.stand(level, pos, mob.getBbWidth(), mob.getBbHeight());
                if (stand != null
                        && clear(mob, stand)
                        && mob.position().distanceToSqr(stand) < nearest) {
                    nearest = mob.position().distanceToSqr(stand);
                    best = stand;
                }
                break;
            }
        }
        return best;
    }

    static boolean clear(Mob mob, Vec3 stand) {
        Vec3 shift = stand.subtract(mob.position());
        if (Math.abs(shift.y) > .125 || shift.lengthSqr() > 13) return false;
        AABB body = mob.getBoundingBox();
        AABB sweep =
                body.move(0, Math.max(0, shift.y), 0)
                        .expandTowards(shift.x, 0, shift.z)
                        .deflate(.001);
        return mob.level().noCollision(mob, sweep)
                && mob.level()
                        .getEntitiesOfClass(
                                LivingEntity.class,
                                body.move(shift),
                                other -> other != mob && other.isAlive())
                        .isEmpty();
    }
}
