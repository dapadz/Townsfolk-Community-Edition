package com.eli.townsfolk.village.justice;

import com.eli.townsfolk.block.JailDoorBlock;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.family.BedUse;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** Matches prisoners and available places of confinement in the village jail. */
public final class JailCells {
    public record Cell(BlockPos door, BlockPos bed, Set<BlockPos> interior) {}

    private record Survey(long expires, List<Cell> cells) {}

    private static final Map<Building, Survey> CACHE = new WeakHashMap<>();

    private JailCells() {}

    public static List<Cell> cells(ServerLevel level, Building jail) {
        Survey cached = CACHE.get(jail);
        if (cached != null && cached.expires > level.getGameTime()) return cached.cells;
        List<Cell> result = new ArrayList<>();
        Set<BlockPos> usedBeds = new HashSet<>();
        for (BlockPos door : jail.workstations) {
            if (!LoadedChunks.contains(level, door)) continue;
            var state = level.getBlockState(door);
            if (!state.is(ModBlocks.JAIL_DOOR.get())
                    || state.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER) continue;
            Direction facing = state.getValue(DoorBlock.FACING);
            Set<BlockPos> chamber = null;
            for (Direction side : new Direction[] {facing, facing.getOpposite()}) {
                Set<BlockPos> sideRoom = room(level, jail, door.relative(side));
                if (sideRoom != null
                        && jail.beds.stream().anyMatch(sideRoom::contains)
                        && (chamber == null || sideRoom.size() < chamber.size()))
                    chamber = sideRoom;
            }
            if (chamber == null) continue;
            Set<BlockPos> interior = Set.copyOf(chamber);
            for (BlockPos bed : jail.beds) {
                if (interior.contains(bed) && HomeBeds.isPresent(level, bed) && usedBeds.add(bed))
                    result.add(new Cell(door, bed, interior));
            }
        }
        CACHE.put(jail, new Survey(level.getGameTime() + 100, List.copyOf(result)));
        return result;
    }

    private static Set<BlockPos> room(ServerLevel level, Building jail, BlockPos start) {
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty()) {
            BlockPos pos = queue.removeFirst();
            if (!jail.contains(pos) || !LoadedChunks.contains(level, pos) || seen.size() > 512)
                return null;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos next = pos.relative(direction);
                if (seen.contains(next) || !LoadedChunks.contains(level, next)) continue;
                var state = level.getBlockState(next);
                if (state.getBlock() instanceof DoorBlock || !state.getFluidState().isEmpty())
                    continue;
                if (state.getBlock() instanceof BedBlock
                        || com.eli.townsfolk.entity.ai.SitGoal.isSeat(state)
                        || state.getCollisionShape(level, next).isEmpty()
                                && level.getBlockState(next.above())
                                        .getCollisionShape(level, next.above())
                                        .isEmpty()) {
                    seen.add(next);
                    queue.add(next);
                }
            }
        }
        return seen;
    }

    /** Choose a floor tile on the bed side of the door. A nearby corridor tile is never a cell. */
    public static net.minecraft.world.phys.Vec3 standingPlace(
            ServerLevel level, Cell cell, TownsfolkEntity prisoner) {
        return cell.interior.stream()
                .filter(chunkPosition -> LoadedChunks.contains(level, chunkPosition))
                .sorted(
                        Comparator.comparing((BlockPos p) -> !level.getBlockState(p).isAir())
                                .thenComparingDouble(p -> p.distSqr(cell.bed))
                                .thenComparingLong(BlockPos::asLong))
                .map(
                        p ->
                                com.eli.townsfolk.entity.ai.nav.Passages.stand(
                                        level, p, prisoner.getBbWidth(), prisoner.getBbHeight()))
                .filter(Objects::nonNull)
                .filter(pos -> cell.interior.contains(BlockPos.containing(pos)))
                .findFirst()
                .orElse(null);
    }

    public static Cell assign(
            ServerLevel level, Village village, Building jail, TownsfolkEntity prisoner) {
        if (BedUse.of(jail.type) != BedUse.PRISONER) return null;
        List<Cell> available =
                cells(level, jail).stream()
                        .filter(cell -> BedUse.owns(village, jail, cell.bed))
                        .toList();
        village.cellOwners
                .entrySet()
                .removeIf(
                        e -> {
                            if (LoadedChunks.contains(level, e.getKey())
                                    && !(level.getBlockState(e.getKey()).getBlock()
                                            instanceof BedBlock)) return true;
                            var entity = level.getEntity(e.getValue());
                            return entity instanceof TownsfolkEntity f
                                    && (!f.isAlive() || !e.getKey().equals(f.services.cellBed));
                        });
        // Keep reservations for unloaded prisoners and prefer the existing cell after a reload.
        for (Cell cell : available)
            if (cell.bed.equals(prisoner.services.cellBed) && free(village, cell, prisoner))
                return reserve(village, cell, prisoner);
        release(prisoner);
        for (Cell cell : available)
            if (free(village, cell, prisoner)) return reserve(village, cell, prisoner);
        return null;
    }

    private static boolean free(Village village, Cell cell, TownsfolkEntity prisoner) {
        UUID owner = village.cellOwners.get(cell.bed);
        return !village.bedOwners.containsKey(cell.bed.asLong())
                && !village.medicalBeds.containsKey(cell.bed)
                && !village.guestBeds.containsKey(cell.bed)
                && (owner == null || owner.equals(prisoner.getUUID()))
                && village.residents().stream()
                        .noneMatch(
                                f ->
                                        f != prisoner
                                                && f.isAlive()
                                                && cell.bed.equals(f.services.cellBed));
    }

    private static Cell reserve(Village village, Cell cell, TownsfolkEntity prisoner) {
        village.cellOwners.entrySet().removeIf(e -> e.getValue().equals(prisoner.getUUID()));
        village.cellOwners.put(cell.bed, prisoner.getUUID());
        prisoner.services.cellDoor = cell.door;
        prisoner.services.cellBed = cell.bed;
        return cell;
    }

    public static void release(TownsfolkEntity prisoner) {
        Village village = prisoner.getVillage();
        if (village != null)
            village.cellOwners.entrySet().removeIf(e -> e.getValue().equals(prisoner.getUUID()));
        prisoner.services.cellBed = null;
        prisoner.services.cellDoor = null;
    }

    public static void gate(ServerLevel level, BlockPos door, boolean open) {
        if (door == null || !LoadedChunks.contains(level, door)) return;
        JailDoorBlock.setOpen(level, door, open);
        JailDoorBlock.setOpen(level, door.above(), open);
    }

    public static boolean escapeTick(TownsfolkEntity folk, Building jail) {
        if (jail == null || folk.isUnderArrest()) return false;
        ServerLevel level = (ServerLevel) folk.level();
        if (folk.services.escaping) {
            if (folk.isSleeping()) folk.stopSleeping();
            if (folk.tickCount % 20 == 0) {
                var outside = jail.outsidePos().relative(jail.doorFacing, 12);
                folk.getNavigation()
                        .moveTo(outside.getX() + .5, outside.getY(), outside.getZ() + .5, .95);
            }
            return true;
        }
        BlockPos door = folk.services.cellDoor != null ? folk.services.cellDoor : jail.doorPos;
        if (door == null
                || !LoadedChunks.contains(level, door)
                || !folk.blockPosition().closerThan(door, 3)) return false;
        var state = level.getBlockState(door);
        if (level.getGameTime() - folk.services.lastEscapeAttempt >= 1200
                && state.hasProperty(DoorBlock.OPEN)
                && state.getValue(DoorBlock.OPEN)) {
            folk.services.lastEscapeAttempt = level.getGameTime();
            if (folk.getRandom().nextInt(4) == 0) {
                folk.services.escaping = true;
                folk.setWorkStatus(
                        com.eli.townsfolk.text.Text.t("text.townsfolk.services.escaping"));
                return true;
            }
        }
        return false;
    }
}
