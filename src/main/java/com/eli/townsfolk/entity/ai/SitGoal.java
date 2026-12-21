package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.entity.SeatEntity;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Handles optional seated rest at a suitable seat. */
public final class SitGoal {
    public static boolean isSeat(BlockState state) {
        if (!state.is(TownsfolkTags.SEATS)) return false;
        // Tall chairs have a separate backrest. Another Furniture can push chairs under tables.
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER)
            return false;
        return !(state.getBlock().getStateDefinition().getProperty("tucked")
                        instanceof BooleanProperty tucked
                && state.getValue(tucked));
    }

    private SitGoal() {}

    public static @Nullable BlockPos freeChairNearby(TownsfolkEntity resident, int count) {
        return freeChairNearby(resident, count, resident.blockPosition());
    }

    public static @Nullable BlockPos freeChairNearby(
            TownsfolkEntity resident, int count, BlockPos pos) {
        BlockPos position = pos;
        BlockPos pos2 = null;
        double bestDistance = Double.MAX_VALUE;
        SitGoal.Claims claims2 = claims(resident, position, count + 8);
        Village village = resident.getVillage();

        for (BlockPos pos3 :
                BlockPos.betweenClosed(
                        position.offset(-count, -2, -count), position.offset(count, 2, count))) {
            if (isSeat(resident.level().getBlockState(pos3))
                    && !claims2.taken(resident, pos3)
                    && (village == null
                            || village.buildingsAt(pos3).stream()
                                    .noneMatch(
                                            building ->
                                                    building.ownsPointsAt(pos3)
                                                            && com.eli.townsfolk.village.hospitality
                                                                    .LeisurePlaces.venue(
                                                                    building.type)))) {
                double distanceSquared = pos3.distSqr(position);
                if (distanceSquared < bestDistance) {
                    bestDistance = distanceSquared;
                    pos2 = pos3.immutable();
                }
            }
        }

        return pos2;
    }

    public static @Nullable BlockPos freeChair(TownsfolkEntity folk, Building building) {
        return freeChairs(folk, building).stream().findFirst().orElse(null);
    }

    public static List<BlockPos> freeChairs(TownsfolkEntity folk, Building building) {
        if (building == null || building.seats.isEmpty()) return List.of();
        Claims claims = claims(folk, building.center(), 24);
        int start = folk.getRandom().nextInt(building.seats.size());
        var result = new java.util.ArrayList<BlockPos>();
        for (int i = 0; i < building.seats.size(); i++) {
            BlockPos seat = building.seats.get((start + i) % building.seats.size());
            if (LoadedChunks.contains(folk.level(), seat)
                    && isSeat(folk.level().getBlockState(seat))
                    && !claims.taken(folk, seat)) result.add(seat);
        }
        return result;
    }

    private static SitGoal.Claims claims(TownsfolkEntity resident, BlockPos pos, int count) {
        HashSet<BlockPos> set = new HashSet<>();
        Village village = resident.getVillage();
        if (village != null) {
            for (TownsfolkEntity currentResident : village.residents()) {
                if (currentResident != resident && currentResident.isAlive()) {
                    BlockPos claimedSeat = currentResident.getClaimedSeat();
                    if (claimedSeat != null) {
                        set.add(claimedSeat);
                    }
                }
            }
        }

        for (TownsfolkEntity resident2 :
                resident.level()
                        .getEntitiesOfClass(
                                TownsfolkEntity.class,
                                new AABB(pos).inflate(count, 8.0, count),
                                resident3 ->
                                        resident3 != resident
                                                && resident3.isAlive()
                                                && !resident3.isResident())) {
            BlockPos claimedSeat2 = resident2.getClaimedSeat();
            if (claimedSeat2 != null) {
                set.add(claimedSeat2);
            }
        }

        return new SitGoal.Claims(set);
    }

    public static boolean tryTakeSeat(
            TownsfolkEntity resident, BlockPos pos, TownsfolkEntity.Action action) {
        if (settle(resident, pos, action)) {
            return true;
        }

        if (!pos.equals(resident.getClaimedSeat())) {
            if (!LoadedChunks.contains(resident.level(), pos)
                    || !isSeat(resident.level().getBlockState(pos))
                    || SeatEntity.occupied(resident.level(), pos)
                    || !SeatEntity.hasExit(resident, pos)) return false;
            resident.setClaimedSeat(pos);
        }
        double offset = resident.getX() - (pos.getX() + 0.5);
        double offset2 = resident.getZ() - (pos.getZ() + 0.5);
        if (offset * offset + offset2 * offset2 < 6.25
                && Math.abs(resident.getY() - pos.getY()) < 1.4
                && resident.tickCount % 10 == 0
                && resident.getNavigation().isDone()) {
            // Approach the aisle instead of steering into the chair's collision shape.
            var path = NavigationTargets.interactionPath(resident, pos, null, 1.5);
            if (path != null)
                ((RoadPathNavigation) resident.getNavigation()).followInteraction(path, .45);
        }

        return false;
    }

    public static boolean settle(
            TownsfolkEntity resident, BlockPos pos, TownsfolkEntity.Action action) {
        if (resident.getVehicle() instanceof SeatEntity) {
            resident.setAction(action);
            return true;
        } else {
            double offset = resident.getX() - (pos.getX() + 0.5);
            double offset2 = resident.getZ() - (pos.getZ() + 0.5);
            if (offset * offset + offset2 * offset2 > 2.25
                    || Math.abs(resident.getY() - (pos.getY() + 0.5)) > 1.4) {
                return false;
            } else if (!isSeat(resident.level().getBlockState(pos))
                    || SeatEntity.occupied(resident.level(), pos)
                    || !SeatEntity.hasExit(resident, pos)) {
                if (pos.equals(resident.getClaimedSeat())) resident.setClaimedSeat(null);
                return false;
            } else {
                SeatEntity seatEntity = SeatEntity.create(resident.level(), pos);
                if (seatEntity == null) {
                    return false;
                } else {
                    resident.getNavigation().stop();
                    if (!resident.startRiding(seatEntity, false)) {
                        seatEntity.discard();
                        return false;
                    } else {
                        resident.setClaimedSeat(pos);
                        resident.setAction(action);
                        return true;
                    }
                }
            }
        }
    }

    public static void standUp(TownsfolkEntity resident) {
        if (resident.getVehicle() instanceof SeatEntity seatEntity) {
            resident.stopRiding();
            seatEntity.discard();
        }

        resident.setClaimedSeat(null);
        if (resident.getAction() == TownsfolkEntity.Action.SIT
                || resident.getAction() == TownsfolkEntity.Action.DRINK
                || resident.getAction() == TownsfolkEntity.Action.STUDY) {
            resident.setAction(TownsfolkEntity.Action.IDLE);
        }
    }

    private record Claims(Set<BlockPos> spokenFor) {
        boolean taken(TownsfolkEntity resident, BlockPos pos) {
            return spokenFor.contains(pos)
                    || SeatEntity.occupied(resident.level(), pos)
                    || !SeatEntity.hasExit(resident, pos);
        }
    }
}
