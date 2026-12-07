package com.eli.townsfolk.village.culture;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;

/**
 * A plot consists of a marker, a flower bed and a clear spot where a visitor can stand. The two
 * rows face a common aisle. Never clear a tree, road or decoration to make room.
 */
public final class GravePlan {
    private GravePlan() {}

    public record Plot(BlockPos head, Direction facing) {
        public BlockPos foot() {
            return head.relative(facing);
        }

        public BlockPos visitor() {
            return head.relative(facing, 2);
        }

        public boolean overlaps(Plot other) {
            for (BlockPos a : List.of(head, foot()))
                for (BlockPos b : List.of(other.head, other.foot())) {
                    if (Math.abs(a.getX() - b.getX()) < 2
                            && Math.abs(a.getZ() - b.getZ()) < 2
                            && Math.abs(a.getY() - b.getY()) <= 1) return true;
                }
            return false;
        }
    }

    record Blocked(Plot plot, String reason) {}

    record Grid(List<Plot> free, List<Blocked> blocked) {
        static final Grid EMPTY = new Grid(List.of(), List.of());
    }

    static boolean inside(Building b, BlockPos p) {
        return b.ownsPointsAt(p) || !b.contains(p) && b.ownsPointsAt(p.below());
    }

    /**
     * Only the two verified blocks of each participating grave may be treated as empty. This
     * permits swaps and crossing a previous row without ever editing the world to preview it.
     */
    private record Ground(ServerLevel level, Building yard, Set<BlockPos> clear) {
        boolean empty(BlockPos p) {
            return clear.contains(p) || level.getBlockState(p).isAir();
        }

        boolean walk(BlockPos p) {
            if (!inside(yard, p) || !LoadedChunks.contains(level, p) || clear.contains(p.below()))
                return false;
            var floor = level.getBlockState(p.below());
            if (!floor.isFaceSturdy(level, p.below(), Direction.UP)
                    && !floor.is(TownsfolkTags.ROADS)) return false;
            for (var cell : List.of(p, p.above()))
                if (!clear.contains(cell)) {
                    var state = level.getBlockState(cell);
                    if (!state.getCollisionShape(level, cell).isEmpty()
                            || !state.getFluidState().isEmpty()) return false;
                }
            return true;
        }

        String obstacle(Plot plot, int aisle) {
            for (var p : List.of(plot.head(), plot.foot())) {
                if (!inside(yard, p)) return "outside";
                if (!LoadedChunks.contains(level, p) || level.isOutsideBuildHeight(p))
                    return "unloaded";
                var below = level.getBlockState(p.below());
                if (below.is(TownsfolkTags.ROADS)) return "road";
                if (!(below.is(BlockTags.DIRT)
                                || below.is(Blocks.MOSS_BLOCK)
                                || below.is(Blocks.SAND)
                                || below.is(Blocks.RED_SAND))
                        || !below.isFaceSturdy(level, p.below(), Direction.UP)) return "soil";
                if (!empty(p) || !empty(p.above())) return "obstacle";
                for (var near : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
                    if (clear.contains(near) || !LoadedChunks.contains(level, near)) continue;
                    var state = level.getBlockState(near);
                    if (state.is(ModBlocks.GRAVESTONE.get()) || state.is(ModBlocks.GRAVE_BED.get()))
                        return "near";
                }
            }
            for (int i = 0; i < aisle; i++)
                if (!walk(plot.visitor().relative(plot.facing(), i))) return "passage";
            return "";
        }
    }

    public static boolean valid(ServerLevel level, Building b, Plot plot) {
        return new Ground(level, b, Set.of()).obstacle(plot, 1).isEmpty();
    }

    public static boolean canMark(
            ServerLevel level,
            List<net.minecraft.world.level.levelgen.structure.BoundingBox> areas,
            List<BlockPos> planned,
            BlockPos head) {
        if (areas.isEmpty()) return false;
        var bounds = new net.minecraft.world.level.levelgen.structure.BoundingBox(head);
        var all = new java.util.ArrayList<>(areas);
        all.add(bounds);
        bounds =
                net.minecraft.world.level.levelgen.structure.BoundingBox.encapsulatingBoxes(all)
                        .orElseThrow();
        var sample =
                new Building(BuildingType.GRAVEYARD, head, head, Direction.NORTH, bounds, false);
        sample.mark(areas, List.of());
        for (var facing : Direction.Plane.HORIZONTAL) {
            var plot = new Plot(head, facing);
            if (valid(level, sample, plot)
                    && planned.stream()
                            .noneMatch(p -> !p.equals(head) && plot.overlaps(new Plot(p, facing))))
                return true;
        }
        return false;
    }

    private static int lateral(BlockPos pos, boolean alongX) {
        return alongX ? pos.getX() : pos.getZ();
    }

    private static Comparator<Plot> order(Building b, boolean alongX, GraveSettings plan) {
        var gate = b.entrances().isEmpty() ? b.center() : b.entrances().getFirst().inside();
        int centre =
                lateral(b.center(), alongX) * 2
                        - ((alongX ? b.bounds.getXSpan() : b.bounds.getZSpan()) % 2 == 0 ? 1 : 0);
        return switch (plan.order()) {
            case 1 -> Comparator.comparingDouble(p -> p.visitor().distSqr(gate));
            case 2 ->
                    Comparator.comparingInt((Plot p) -> lateral(p.head(), !alongX))
                            .thenComparingInt(p -> lateral(p.head(), alongX));
            default ->
                    Comparator.comparingInt(
                                    (Plot p) -> Math.abs(2 * lateral(p.head(), alongX) - centre))
                            .thenComparingDouble(p -> p.visitor().distSqr(b.center()));
        };
    }

    private static Grid marked(
            Ground site, List<Plot> existing, int axis, Direction forward, GraveSettings plan) {
        List<Direction> directions =
                switch (axis) {
                    case 0 ->
                            List.of(
                                    forward,
                                    forward.getOpposite(),
                                    forward.getClockWise(),
                                    forward.getCounterClockWise());
                    case 1, 2 -> List.of(forward, forward.getOpposite());
                    case 3 -> List.of(Direction.NORTH);
                    case 4 -> List.of(Direction.EAST);
                    case 5 -> List.of(Direction.SOUTH);
                    default -> List.of(Direction.WEST);
                };
        var free = new ArrayList<Plot>();
        var blocked = new ArrayList<Blocked>();
        for (var mark : site.yard.stallSpots) {
            if (existing.stream().anyMatch(p -> p.head.equals(mark))) continue;
            Blocked problem = null;
            for (var dir : directions) {
                var p = new Plot(mark, dir);
                String reason =
                        existing.stream().anyMatch(p::overlaps)
                                        || free.stream().anyMatch(p::overlaps)
                                ? "near"
                                : site.obstacle(p, 1);
                if (reason.isEmpty()) {
                    free.add(p);
                    problem = null;
                    break;
                }
                if (problem == null) problem = new Blocked(p, reason);
            }
            if (problem != null) blocked.add(problem);
        }
        if (plan.order() != 2)
            free.sort(order(site.yard, forward.getAxis() == Direction.Axis.Z, plan));
        return new Grid(free, blocked);
    }

    /**
     * A band is two inward-facing rows with one shared aisle. Prefer a single band, then extend
     * symmetrically. Existing plots keep the phase stable as new funerals are reserved.
     */
    private static Grid rows(
            Ground site,
            boolean alongX,
            List<Plot> existing,
            GraveSettings plan,
            int pitch,
            boolean extend) {
        var b = site.yard;
        int width = Math.min(256, alongX ? b.bounds.getXSpan() : b.bounds.getZSpan());
        int min = lateral(b.center(), alongX) - width / 2;
        int lower = alongX ? b.bounds.minZ() : b.bounds.minX(),
                upper = alongX ? b.bounds.maxZ() : b.bounds.maxX();
        var gate = b.entrances().isEmpty() ? b.center() : b.entrances().getFirst().inside();
        int base = b.entrances().isEmpty() ? b.bounds.minY() : b.doorPos.getY();
        int high = Math.min(base + 4, b.bounds.maxY() + 1),
                low = Math.max(base - 6, b.bounds.minY());
        int depth = 4 + plan.aisle(), stride = depth + 1;
        if (upper - lower + 1 < depth) {
            var head = b.center().atY(Math.clamp(base, b.bounds.minY(), b.bounds.maxY() + 1));
            return new Grid(
                    List.of(),
                    List.of(
                            new Blocked(
                                    new Plot(head, alongX ? Direction.SOUTH : Direction.EAST),
                                    "outside")));
        }
        int origin =
                plan.entrance()
                        ? lateral(gate, !alongX) - depth / 2
                        : lateral(b.center(), !alongX) - depth / 2;
        origin = Math.clamp(origin, lower, upper - depth + 1);
        int anchor = plan.entrance() ? lateral(gate, alongX) : lateral(b.center(), alongX);
        int bestScore = -1;
        Grid best = Grid.EMPTY;
        var taken = new HashSet<>(existing);
        var sorter = order(b, alongX, plan);
        for (int delta : new int[] {0, -1, 1, -2, 2, -3, 3, -4, 4}) {
            if (origin + delta < lower || origin + delta + depth - 1 > upper) continue;
            for (int phase = 0; phase < pitch; phase++) {
                int start = Math.floorMod(anchor - min + phase, pitch);
                var options = new ArrayList<Plot>();
                var blocked = new ArrayList<Blocked>();
                int anchors = 0, roads = 0;
                for (int band = 0; band <= (extend ? 16 : 0); band++) {
                    int offset =
                            origin + delta + (band % 2 == 0 ? band / 2 : -(band + 1) / 2) * stride;
                    if (offset < lower || offset + depth - 1 > upper) continue;
                    for (int side : new int[] {0, 1}) {
                        Direction dir = alongX ? Direction.SOUTH : Direction.EAST;
                        if (side == 1) dir = dir.getOpposite();
                        int row = offset + side * (depth - 1);
                        for (int i = start; i < width; i += pitch) {
                            int x = alongX ? min + i : row, z = alongX ? row : min + i;
                            Blocked problem = null;
                            for (int y = high; y >= low; y--) {
                                Plot p = new Plot(new BlockPos(x, y, z), dir);
                                boolean used = taken.contains(p);
                                if (!used) {
                                    if (!LoadedChunks.contains(site.level, p.head())
                                            || site.empty(p.head().below())) continue;
                                    String reason = site.obstacle(p, plan.aisle());
                                    if (reason.isEmpty() && existing.stream().anyMatch(p::overlaps))
                                        reason = "near";
                                    if (!reason.isEmpty()) {
                                        if (problem == null || problem.reason.equals("soil"))
                                            problem = new Blocked(p, reason);
                                        continue;
                                    }
                                }
                                problem = null;
                                options.add(p);
                                if (used) anchors++;
                                if (LoadedChunks.contains(site.level, p.visitor())
                                        && site.level
                                                .getBlockState(p.visitor().below())
                                                .is(TownsfolkTags.ROADS)) roads++;
                                break;
                            }
                            if (problem != null && blocked.size() < 64) blocked.add(problem);
                        }
                    }
                    if (options.size() >= plan.target()) break;
                }
                // Keep the requested alignment on ties. Do not shift a full row for spare plots
                // beyond the target.
                int score =
                        anchors * 10000
                                + Math.min(plan.target(), options.size()) * 100
                                + Math.min(plan.target(), roads);
                if (score > bestScore) {
                    bestScore = score;
                    options.sort(sorter);
                    best =
                            new Grid(
                                    options.stream()
                                            .filter(p -> !taken.contains(p))
                                            .limit(Math.max(0, plan.target() - existing.size()))
                                            .toList(),
                                    blocked);
                }
            }
        }
        return best;
    }

    /**
     * 0 follows the longest side, 1 means east–west rows, 2 north–south rows. 3..6 fix the facing
     * on a hand-marked lawn (north, east, south, west).
     */
    static Grid grid(
            ServerLevel level,
            Building b,
            List<Plot> existing,
            GraveSettings plan,
            Set<BlockPos> clear) {
        if (b.type != BuildingType.GRAVEYARD || !BuildingScanner.contentsLoaded(level, b))
            return Grid.EMPTY;
        int axis = b.stallSpots.isEmpty() && plan.axis() > 2 ? 0 : plan.axis();
        boolean alongX = axis == 0 ? b.bounds.getXSpan() >= b.bounds.getZSpan() : axis == 1;
        Ground site = new Ground(level, b, clear);
        if (!b.stallSpots.isEmpty())
            return marked(site, existing, axis, alongX ? Direction.SOUTH : Direction.EAST, plan);
        if (existing.size() >= plan.target()) return Grid.EMPTY;
        Grid best = Grid.EMPTY;
        for (boolean extend : new boolean[] {false, true}) {
            if (extend
                    && (alongX ? b.bounds.getZSpan() : b.bounds.getXSpan())
                            < 2 * (4 + plan.aisle()) + 1) break;
            for (int pitch : plan.gap() == 0 ? new int[] {3, 2} : new int[] {plan.gap() + 1}) {
                var grid = rows(site, alongX, existing, plan, pitch, extend);
                if (best == Grid.EMPTY || grid.free.size() > best.free.size()) best = grid;
                if (best.free.size() + existing.size() >= plan.target()) return best;
            }
        }
        return best;
    }

    static List<Plot> free(
            ServerLevel level, Building b, List<Plot> existing, int orientation, int count) {
        return grid(level, b, existing, GraveSettings.standard(orientation, count, 0), Set.of())
                .free();
    }
}
