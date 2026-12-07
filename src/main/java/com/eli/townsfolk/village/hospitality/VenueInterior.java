package com.eli.townsfolk.village.hospitality;

import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;

/** Floor connected to the inside of a marked entrance, excluding the yard and outer doorways. */
public final class VenueInterior {
    private record Survey(long until, Set<BlockPos> floor) {}

    private static final Map<Building, Survey> SURVEYS = new WeakHashMap<>();

    private VenueInterior() {}

    public static void invalidate(Building building) {
        SURVEYS.remove(building);
    }

    public static Set<BlockPos> floor(ServerLevel level, Building building) {
        Survey cached = SURVEYS.get(building);
        if (cached != null && level.getGameTime() < cached.until) return cached.floor;
        Set<BlockPos> result = new HashSet<>();
        Set<BlockPos> doors = new HashSet<>();
        for (var entry : building.entrances()) doors.add(entry.pos());
        for (var entry : building.entrances()) {
            if (result.contains(entry.inside()) || !LoadedChunks.contains(level, entry.inside()))
                continue;
            boolean covered = covered(level, entry.inside());
            // A marker can designate an entrance before a real door has been installed.
            boolean markedOnly =
                    !covered && !(level.getBlockState(entry.pos()).getBlock() instanceof DoorBlock);
            var queue = new ArrayDeque<BlockPos>();
            Set<BlockPos> checked = new HashSet<>();
            queue.add(entry.inside());
            while (!queue.isEmpty() && result.size() < 8192) {
                var point = queue.removeFirst();
                if (!checked.add(point)
                        || !building.ownsPointsAt(point)
                        || doors.contains(point)
                        || !LoadedChunks.contains(level, point)
                        || covered && !covered(level, point)
                        || markedOnly && onOutside(entry, point)
                        || !walkable(level, point)) continue;
                result.add(point);
                for (var direction : Direction.Plane.HORIZONTAL) {
                    var next = point.relative(direction);
                    queue.add(next);
                    queue.add(next.above());
                    queue.add(next.below());
                }
            }
        }
        var floor = Set.copyOf(result);
        SURVEYS.put(building, new Survey(level.getGameTime() + 100, floor));
        return floor;
    }

    private static boolean onOutside(Building.Entrance entry, BlockPos p) {
        return (p.getX() - entry.pos().getX()) * entry.facing().getStepX()
                        + (p.getZ() - entry.pos().getZ()) * entry.facing().getStepZ()
                > 0;
    }

    private static boolean covered(ServerLevel level, BlockPos p) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ())
                > p.getY() + 1;
    }

    private static boolean walkable(ServerLevel level, BlockPos p) {
        var state = level.getBlockState(p);
        if (state.getBlock() instanceof BedBlock || SitGoal.isSeat(state)) return true;
        if (state.getBlock() instanceof DoorBlock)
            return state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER;
        var stand = Passages.stand(level, p, .6, 1.8);
        return stand != null && BlockPos.containing(stand).equals(p);
    }
}
