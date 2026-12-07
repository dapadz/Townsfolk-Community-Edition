package com.eli.townsfolk.entity.ai.farming;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Chooses a position with enough free space for an animal inside a pen. */
public final class PenPlacer {
    private static final int SPREAD = 1;
    private static final int WIDE_SPREAD = 2;

    private PenPlacer() {}

    public static @Nullable BlockPos safeSpot(
            Level level, BlockPos pos, Mob mob, @Nullable AABB bounds) {
        int count = mob.getType().getDimensions().width() > 1.0F ? 2 : 1;

        for (int index = 0; index >= -1; index--) {
            for (int index2 = 0; index2 <= count; index2++) {
                for (int index3 = -index2; index3 <= index2; index3++) {
                    for (int index4 = -index2; index4 <= index2; index4++) {
                        if (Math.max(Math.abs(index3), Math.abs(index4)) == index2) {
                            BlockPos position = pos.offset(index3, index, index4);
                            if ((bounds == null
                                            || bounds.contains(
                                                    position.getX() + 0.5,
                                                    position.getY() + 0.5,
                                                    position.getZ() + 0.5))
                                    && fits(level, position, mob)) {
                                return position;
                            }
                        }
                    }
                }
            }
        }

        return null;
    }

    private static boolean fits(Level level, BlockPos pos, Mob mob) {
        if (level.isLoaded(pos) && level.isLoaded(pos.below())) {
            if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) {
                return false;
            }

            AABB makeBoundingBox =
                    mob.getType()
                            .getDimensions()
                            .makeBoundingBox(pos.getX() + 0.5, pos.getY() + 0.01, pos.getZ() + 0.5);
            return !level.noCollision(mob, makeBoundingBox)
                    ? false
                    : !level.containsAnyLiquid(makeBoundingBox);
        } else {
            return false;
        }
    }
}
