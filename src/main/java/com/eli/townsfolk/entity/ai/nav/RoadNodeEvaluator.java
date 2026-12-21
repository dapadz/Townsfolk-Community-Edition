package com.eli.townsfolk.entity.ai.nav;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.security.StreetRoute;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/** Assigns navigation costs to candidate blocks so residents can prefer connected roads. */
public class RoadNodeEvaluator extends WalkNodeEvaluator {
    // A high constant malus also broadens the vanilla A* search on empty terrain.
    public static final float OFF_ROAD = .45F;
    private float offRoadCost = OFF_ROAD;
    private BlockPos delay;
    private final Long2ObjectOpenHashMap<Node> nodesByPosition = new Long2ObjectOpenHashMap<>();
    private final Long2DoubleOpenHashMap floorLevels = new Long2DoubleOpenHashMap();
    private Access roadStart, roadEnd;
    private Village patrol;
    private int expanded;
    private BlockPos origin;
    private BlockPos escape;
    private com.eli.townsfolk.village.building.Building interior;
    private java.util.List<com.eli.townsfolk.village.building.Building> privateRooms =
            java.util.List.of();

    void constraints(
            BlockPos from,
            com.eli.townsfolk.village.building.Building site,
            java.util.List<com.eli.townsfolk.village.building.Building> excluded) {
        this.origin = from;
        this.interior = site;
        this.privateRooms = excluded;
        this.offRoadCost = OFF_ROAD;
        this.delay = null;
    }

    void avoid(BlockPos stalled) {
        delay = stalled;
    }

    void patrol(Village town) {
        patrol = town;
    }

    @Override
    public Node getStart() {
        if (origin == null && escape == null) return super.getStart();
        BlockPos at = origin == null ? escape : origin;
        Node start = getNode(at.getX(), at.getY(), at.getZ());
        start.type = PathType.WALKABLE;
        start.costMalus = 0;
        return start;
    }

    /** Inside a site the road ends at the porch, even when the goal is on another floor. */
    record Access(BlockPos point, int radius, Building site) {
        boolean allows(BlockPos pos) {
            if (near(pos, point, radius)) return true;
            if (site == null) return false;
            if (site.bounds.isInside(pos)) return true;
            for (Building.Entrance entrance : site.entrances())
                if (near(pos, entrance.pos(), 5)) return true;
            return false;
        }
    }

    void roadCorridor(Access start, Access end) {
        this.roadStart = start;
        this.roadEnd = end;
        // Retain a preference for intact sections if the strict pass hits a gap.
        this.offRoadCost = 1.65F;
    }

    int expandedNodes() {
        return this.expanded;
    }

    @Override
    public void prepare(PathNavigationRegion region, Mob mob) {
        super.prepare(region, mob);
        BlockPos here = BlockPos.containing(mob.getX(), mob.getY() + .5, mob.getZ());
        escape =
                origin == null && mob.onGround() && Passages.obstructed(region, here) ? here : null;
        this.expanded = 0;
        this.nodesByPosition.clear();
        this.floorLevels.clear();
    }

    @Override
    protected Node getNode(int x, int y, int z) {
        // Vanilla's int key can merge nodes 128 blocks apart in the negative-Z half of the world.
        return this.nodesByPosition.computeIfAbsent(
                BlockPos.asLong(x, y, z), key -> new Node(x, y, z));
    }

    @Override
    public void done() {
        super.done();
        this.roadStart = this.roadEnd = null;
        this.nodesByPosition.clear();
        this.floorLevels.clear();
    }

    @Override
    public PathType getPathTypeOfMob(PathfindingContext context, int x, int y, int z, Mob mob) {
        BlockPos pos = new BlockPos(x, y, z);
        if (interior != null && !interior.contains(pos)) return PathType.BLOCKED;
        for (var room : privateRooms) if (room.contains(pos)) return PathType.BLOCKED;
        BlockState feet = context.getBlockState(pos);
        BlockState below = context.getBlockState(pos.below());
        if (Passages.obstacle(feet) || Passages.obstacle(below)) {
            // Old saves can start on a table surrounded by lower chairs. Only allow
            // a step down off the furniture, never an ascent from the dining room.
            if (escape != null
                    && pos.getY() < escape.getY()
                    && pos.distSqr(escape) <= 3
                    && feet.isAir()
                    && below.is(TownsfolkTags.SEATS)
                    && context.getBlockState(pos.above()).isAir()) return PathType.WALKABLE;
            return PathType.FENCE;
        }
        if (Passages.barrier(feet)
                || Passages.barrier(below)
                || below.getBlock() instanceof FenceGateBlock
                || Passages.verticalPanel(below)) return PathType.FENCE;

        if (feet.getBlock() instanceof FenceGateBlock) {
            boolean mayOpen =
                    canOpenDoors()
                            && Passages.canOpenGate(feet)
                            && mob instanceof TownsfolkEntity resident
                            && !resident.isJailed()
                            && !resident.isUnderArrest()
                            && !resident.isPassenger();
            if (!canPassDoors() || !feet.getValue(FenceGateBlock.OPEN) && !mayOpen)
                return PathType.FENCE;
            return Double.isFinite(
                            Passages.floor(
                                    context.level(), pos, mob.getBbWidth(), mob.getBbHeight()))
                    ? PathType.WALKABLE_DOOR
                    : PathType.FENCE;
        }

        PathType original = super.getPathTypeOfMob(context, x, y, z, mob);
        // WATER_BORDER is a dry neighbour of water. Do not penalise a quay or a narrow
        // bridge as if the walker had to wade. A waterlogged lower slab is different:
        // the feet are submerged, whereas an upper slab keeps the entire body dry.
        if (original == PathType.WALKABLE || original == PathType.WATER_BORDER) {
            if ((!feet.getFluidState().isEmpty() || !below.getFluidState().isEmpty())
                    && !Double.isFinite(
                            Passages.floor(
                                    context.level(), pos, mob.getBbWidth(), mob.getBbHeight())))
                return PathType.FENCE;
            if (original == PathType.WATER_BORDER && isRoad(context.level(), pos))
                original = PathType.WALKABLE;
        }
        if (original != PathType.WALKABLE
                && original != PathType.OPEN
                && original != PathType.BLOCKED
                && original != PathType.TRAPDOOR
                && original != PathType.DANGER_TRAPDOOR
                && original != PathType.WATER_BORDER) return original;
        BlockState head = context.getBlockState(pos.above());
        if (!Passages.hatch(feet)
                && !Passages.hatch(below)
                && !Passages.hatch(head)
                && !feet.is(BlockTags.WOOL_CARPETS)) return original;

        // TRAPDOOR and DANGER_TRAPDOOR have zero vanilla cost even over an open pit.
        // Only accept the actual collision surface and clearance for this resident.
        if (!Double.isFinite(
                Passages.floor(context.level(), pos, mob.getBbWidth(), mob.getBbHeight()))) {
            return Passages.verticalPanel(feet) ? PathType.FENCE : PathType.BLOCKED;
        }
        if (Passages.verticalPanel(feet) || Passages.verticalPanel(head))
            return PathType.WALKABLE_DOOR;
        return original == PathType.WATER_BORDER ? original : PathType.WALKABLE;
    }

    @Override
    protected double getFloorLevel(BlockPos pos) {
        // The evaluator revisits a cell from several neighbouring nodes. Use the packed
        // coordinates because vanilla reuses a MutableBlockPos while testing each step.
        long key = pos.asLong();
        double floor = floorLevels.getOrDefault(key, Double.NaN);
        if (!Double.isNaN(floor)) return floor;
        if (!currentContext.getBlockState(pos).isAir()) {
            floor =
                    Passages.floor(
                            currentContext.level(), pos, mob.getBbWidth(), mob.getBbHeight());
        }
        if (!Double.isFinite(floor)) floor = super.getFloorLevel(pos);
        // Bound the retained scratch space per resident after a long district search.
        if (floorLevels.size() >= 512) floorLevels.clear();
        floorLevels.put(key, floor);
        return floor;
    }

    private final MutableBlockPos probe = new MutableBlockPos();

    @Override
    public int getNeighbors(Node[] neighbors, Node origin) {
        this.expanded++;
        int count = super.getNeighbors(neighbors, origin);
        int accepted = 0;
        for (int i = 0; i < count; i++) {
            Node next = neighbors[i];
            if (next.type == PathType.FENCE || next.costMalus < 0) continue;
            // A finite malus still lets a short ford win over a distant bridge. Permit
            // swimming only until the first dry node, e.g. after a push into the river.
            if (next.type == PathType.WATER && origin.type != PathType.WATER) continue;
            if (origin.type == PathType.WALKABLE_DOOR || next.type == PathType.WALKABLE_DOOR) {
                if (next.x != origin.x && next.z != origin.z) continue;
                Direction direction = Direction.getNearest(next.x - origin.x, 0, next.z - origin.z);
                if (blockedSide(origin, direction) || blockedSide(next, direction.getOpposite()))
                    continue;
            }
            // Vanilla may accept a jump down several blocks. A resident must also be able
            // to climb the step on the way home, including on lowered dirt paths and slabs.
            if (next.y < origin.y) {
                double drop = getFloorLevel(origin.asBlockPos()) - getFloorLevel(next.asBlockPos());
                boolean steppingOff = escape != null && origin.asBlockPos().equals(escape);
                if (origin.y - next.y > (steppingOff ? 2 : 1) || drop > (steppingOff ? 2 : 1.125))
                    continue;
            }
            this.probe.set(next.x, next.y, next.z);
            if (patrol != null
                    && !StreetRoute.step(mob.level(), patrol, origin.asBlockPos(), probe)) continue;
            if (next.y != origin.y
                    && (this.currentContext.getBlockState(this.probe).is(BlockTags.CLIMBABLE)
                            || Passages.hatch(this.currentContext.getBlockState(this.probe.below()))
                            || Passages.hatch(this.currentContext.getBlockState(this.probe))))
                continue;
            if (!isRoad(this.currentContext.level(), this.probe)) {
                if (this.roadStart != null && !roadStart.allows(probe) && !roadEnd.allows(probe))
                    continue;
                if (next.type == PathType.WALKABLE) {
                    float penalty = this.roadStart == null ? offRoadCost : 2.0F;
                    if (patrol != null) penalty = Math.max(penalty, 1.65F);
                    next.costMalus =
                            Math.max(
                                    next.costMalus,
                                    this.mob.getPathfindingMalus(next.type) + penalty);
                }
            }
            if (probe.equals(delay)) next.costMalus = Math.max(next.costMalus, 12F);
            neighbors[accepted++] = next;
        }
        return accepted;
    }

    /** Upright decorative trapdoors leave room beside the panel, not through its face. */
    private boolean blockedSide(Node node, Direction side) {
        BlockPos pos = node.asBlockPos();
        BlockState feet = this.currentContext.getBlockState(pos);
        if (feet.getBlock() instanceof FenceGateBlock
                && feet.getValue(FenceGateBlock.FACING).getAxis() != side.getAxis()) return true;
        return panelOnSide(feet, side)
                || panelOnSide(this.currentContext.getBlockState(pos.above()), side);
    }

    private static boolean panelOnSide(BlockState state, Direction side) {
        return Passages.verticalPanel(state)
                && (!state.hasProperty(TrapDoorBlock.FACING)
                        || state.getValue(TrapDoorBlock.FACING).getOpposite() == side);
    }

    @Override
    protected boolean isDiagonalValid(Node origin, Node left, Node right) {
        // Vanilla allows small mobs between two fence posts. A child should use
        // the same entrance as an adult, including when a fence borders a drop.
        return left != null
                && right != null
                && left.type != PathType.FENCE
                && right.type != PathType.FENCE
                && (origin.type == PathType.WATER
                        || left.type != PathType.WATER && right.type != PathType.WATER)
                && left.y >= origin.y
                && right.y >= origin.y
                && super.isDiagonalValid(origin, left, right);
    }

    private static boolean near(BlockPos pos, BlockPos center, int radius) {
        return Math.abs(pos.getX() - center.getX()) <= radius
                && Math.abs(pos.getZ() - center.getZ()) <= radius
                && Math.abs(pos.getY() - center.getY()) <= radius;
    }

    public static boolean isRoad(BlockGetter level, BlockPos pos) {
        BlockState ground = level.getBlockState(pos.below());
        if (ground.is(TownsfolkTags.ROADS) || level.getBlockState(pos).is(TownsfolkTags.ROADS))
            return true;
        // Treat timber decks like paving without declaring all wooden floors public roads.
        if (!ground.is(BlockTags.PLANKS)) return false;
        for (int down = 2; down <= 4; down++) {
            BlockState under = level.getBlockState(pos.below(down));
            if (!under.isAir()) return under.getFluidState().is(FluidTags.WATER);
        }
        return false;
    }
}
