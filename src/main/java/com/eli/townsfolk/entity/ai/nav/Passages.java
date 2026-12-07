package com.eli.townsfolk.entity.ai.nav;

import com.eli.townsfolk.TownsfolkTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

/** Shared geometry checks for partial blocks. Never treats all trapdoors as air. */
public final class Passages {
    private Passages() {}

    static boolean barrier(BlockState state) {
        return state.is(BlockTags.FENCES)
                || state.is(BlockTags.WALLS)
                || state.getBlock() instanceof FenceBlock
                || state.getBlock() instanceof WallBlock;
    }

    static boolean obstacle(BlockState state) {
        return state.is(TownsfolkTags.WALK_OBSTACLES);
    }

    public static boolean obstructed(BlockGetter level, BlockPos pos) {
        return obstacle(level.getBlockState(pos)) || obstacle(level.getBlockState(pos.below()));
    }

    static boolean hatch(BlockState state) {
        return state.getBlock() instanceof TrapDoorBlock || state.is(BlockTags.TRAPDOORS);
    }

    static boolean verticalPanel(BlockState state) {
        return hatch(state)
                && state.hasProperty(TrapDoorBlock.OPEN)
                && state.getValue(TrapDoorBlock.OPEN);
    }

    public static boolean canOpenGate(BlockState state) {
        return state.getBlock() instanceof FenceGateBlock
                && !state.getValue(FenceGateBlock.POWERED);
    }

    /** A route computed before the block changed may now lead onto a post or into a hole. */
    public static boolean unsafeSurface(BlockGetter level, BlockPos pos) {
        BlockState below = level.getBlockState(pos.below());
        BlockState feet = level.getBlockState(pos);
        return barrier(below)
                || barrier(feet)
                || below.getBlock() instanceof FenceGateBlock
                || feet.getBlock() instanceof FenceGateBlock
                || hatch(below)
                || hatch(feet)
                || hatch(level.getBlockState(pos.above()));
    }

    public static double floor(BlockGetter level, BlockPos pos, double width, double height) {
        // A flat collision box on a stove, stool or cupboard isn't an aisle.
        if (obstructed(level, pos)) return Double.NaN;
        // Most interaction targets are approached from a dry street or an empty room.
        // These shapes cover the entire footprint. Stairs, gates and hatches still use
        // the complete collision and headroom checks below.
        if (width < 1
                && height <= 2
                && level.getBlockState(pos).isAir()
                && level.getBlockState(pos.above()).isAir()) {
            BlockPos below = pos.below();
            BlockState ground = level.getBlockState(below);
            if (!barrier(ground)
                    && ground.getFluidState().isEmpty()
                    && !(ground.getBlock() instanceof FenceGateBlock)
                    && !(ground.getBlock() instanceof DoorBlock)
                    && !hatch(ground)) {
                var shape = ground.getCollisionShape(level, below);
                if (shape == Shapes.block()
                        || ground.is(Blocks.DIRT_PATH)
                        || ground.is(Blocks.FARMLAND))
                    return below.getY() + shape.max(Direction.Axis.Y);
            }
        }
        double half = width / 2;
        double x = pos.getX() + .5;
        double z = pos.getZ() + .5;
        double top = Double.NEGATIVE_INFINITY;
        for (int y = pos.getY() - 1; y <= pos.getY(); y++) {
            BlockPos p = y < pos.getY() ? pos.below() : pos;
            var state = level.getBlockState(p);
            // Fences protrude 0.5 blocks into the cell above. Their collision top is
            // not a walkway. A vertical hatch likewise cannot support a resident.
            if (barrier(state)
                    || y < pos.getY()
                            && (state.getBlock() instanceof FenceGateBlock
                                    || verticalPanel(state))) {
                return Double.NaN;
            }
            if (state.getBlock() instanceof DoorBlock
                    || state.getBlock() instanceof FenceGateBlock
                    || verticalPanel(state)) continue;
            var shape = state.getCollisionShape(level, p);
            if (shape.isEmpty()) continue;
            for (AABB box : shape.toAabbs()) {
                if (box.maxX > .5 - half
                        && box.minX < .5 + half
                        && box.maxZ > .5 - half
                        && box.minZ < .5 + half
                        && y + box.maxY <= pos.getY() + .6) top = Math.max(top, y + box.maxY);
            }
        }
        if (!Double.isFinite(top) || top < pos.getY() - 1) return Double.NaN;

        AABB body =
                new AABB(x - half, top + .001, z - half, x + half, top + height - .001, z + half);
        for (BlockPos p :
                BlockPos.betweenClosed(
                        BlockPos.containing(body.minX, body.minY, body.minZ),
                        BlockPos.containing(body.maxX, body.maxY, body.maxZ))) {
            var state = level.getBlockState(p);
            // Water under a closed deck is safe only when the body stays completely dry.
            if (!state.getFluidState().isEmpty()) return Double.NaN;
            if (DoorBlock.isWoodenDoor(state)) state = state.setValue(DoorBlock.OPEN, true);
            if (p.equals(pos) && canOpenGate(state))
                state = state.setValue(FenceGateBlock.OPEN, true);
            var shape = state.getCollisionShape(level, p);
            if (shape.isEmpty()) continue;
            for (AABB box : shape.toAabbs()) if (box.move(p).intersects(body)) return Double.NaN;
        }
        return top;
    }

    public static Vec3 stand(BlockGetter level, BlockPos pos, double width, double height) {
        double y = floor(level, pos, width, height);
        if (!Double.isFinite(y)) return null;
        Vec3 center = new Vec3(pos.getX() + .5, y, pos.getZ() + .5);
        var state = level.getBlockState(pos);
        if (DoorBlock.isWoodenDoor(state)) state = state.setValue(DoorBlock.OPEN, true);
        else if (!verticalPanel(state)) {
            pos = pos.above();
            state = level.getBlockState(pos);
            if (!verticalPanel(state)) return center;
        } else if (verticalPanel(level.getBlockState(pos.above()))) {
            // A second panel on the opposite wall may leave only the centre free.
            return center;
        }
        // Aim at the middle of the opening. A door or upright hatch still occupies one side.
        var shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) return center;
        var panel = shape.bounds();
        return center.add(
                panel.maxX <= .5 ? panel.maxX / 2 : panel.minX >= .5 ? (panel.minX - 1) / 2 : 0,
                0,
                panel.maxZ <= .5 ? panel.maxZ / 2 : panel.minZ >= .5 ? (panel.minZ - 1) / 2 : 0);
    }
}
