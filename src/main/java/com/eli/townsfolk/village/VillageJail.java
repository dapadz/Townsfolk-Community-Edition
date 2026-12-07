package com.eli.townsfolk.village;

import com.eli.townsfolk.block.JailDoorBlock;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.VillageEconomy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Maintains occupied cells and guides released residents back outside. */
final class VillageJail {
    private final ServerLevel level;

    VillageJail(ServerLevel level) {
        this.level = level;
    }

    void keepTheGaol(Village village) {
        for (TownsfolkEntity resident : village.residents()) {
            if (resident.isJailed()) {
                if (resident.getHunger() < 45) {
                    Building jail =
                            resident.services.cellBed == null
                                    ? null
                                    : village.pointBuilding(resident.services.cellBed);
                    if (jail != null
                            && jail.type == BuildingType.JAIL
                            && jail.contains(resident.blockPosition())) {
                        ItemStack ration =
                                village.takeFromBuilding(this.level, jail, VillageEconomy::meal, 1);
                        if (!ration.isEmpty())
                            resident.feed(
                                    ration.get(net.minecraft.core.component.DataComponents.FOOD)
                                            .nutrition());
                    }
                }

                resident.refreshRecord();
            }
        }

        this.sweepTheCells(village);
        this.shutIdleCells(village);
    }

    private void shutIdleCells(Village village) {
        for (Building building : village.buildingsOf(BuildingType.JAIL)) {
            if (building.doorPos != null
                    && this.level.isLoaded(building.doorPos)
                    && this.level.getBlockState(building.doorPos).is(ModBlocks.JAIL_DOOR.get())
                    && this.level.getBlockState(building.doorPos).getValue(DoorBlock.OPEN)) {
                boolean enabled = false;

                for (TownsfolkEntity resident :
                        this.level.getEntitiesOfClass(
                                TownsfolkEntity.class,
                                new AABB(building.doorPos).inflate(10.0, 4.0, 10.0))) {
                    if (resident.isUnderArrest()) {
                        enabled = true;
                        break;
                    }

                    if (!resident.isJailed() && building.contains(resident.blockPosition())) {
                        enabled = true;
                        break;
                    }
                }

                if (!enabled) {
                    JailDoorBlock.setOpen(this.level, building.doorPos, false);
                    JailDoorBlock.setOpen(this.level, building.doorPos.above(), false);
                }
            }
        }
    }

    void turnOut(Village village, TownsfolkEntity resident) {
        Building building = this.jailHolding(village, resident);
        if (building == null) {
            this.openAnyCell(village, resident);
        } else {
            BlockPos pos = this.standableNear(building, building.outsidePos());
            if (pos == null) {
                pos =
                        this.standableNear(
                                building, building.doorPos.relative(building.doorFacing, 2));
            }

            if (pos == null) {
                this.openAnyCell(village, resident);
            } else {
                resident.stopRiding();
                resident.getNavigation().stop();
                resident.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                resident.setWorkStatus(Component.empty());
            }
        }
    }

    private @Nullable Building jailHolding(Village village, TownsfolkEntity resident) {
        for (Building building : village.buildingsOf(BuildingType.JAIL)) {
            if (building.contains(resident.blockPosition())) {
                return building;
            }
        }

        return village.nearest(BuildingType.JAIL, resident.blockPosition());
    }

    private @Nullable BlockPos standableNear(Building building, BlockPos pos) {
        for (int index = 0; index <= 3; index++) {
            for (int index2 = -index; index2 <= index; index2++) {
                for (int index3 = -index; index3 <= index; index3++) {
                    if (Math.max(Math.abs(index2), Math.abs(index3)) == index) {
                        for (int index4 = 0; index4 >= -2; index4--) {
                            BlockPos position = pos.offset(index2, index4, index3);
                            if (this.level.isLoaded(position)
                                    && !building.contains(position)
                                    && this.level
                                            .getBlockState(position)
                                            .getCollisionShape(this.level, position)
                                            .isEmpty()
                                    && this.level
                                            .getBlockState(position)
                                            .getFluidState()
                                            .isEmpty()) {
                                BlockPos position2 = position.above();
                                if (this.level
                                                .getBlockState(position2)
                                                .getCollisionShape(this.level, position2)
                                                .isEmpty()
                                        && this.level
                                                .getBlockState(position2)
                                                .getFluidState()
                                                .isEmpty()) {
                                    BlockPos position3 = position.below();
                                    if (this.level
                                            .getBlockState(position3)
                                            .isFaceSturdy(this.level, position3, Direction.UP)) {
                                        return position;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        return null;
    }

    private void openAnyCell(Village village, TownsfolkEntity resident) {
        for (Building building : village.buildingsOf(BuildingType.JAIL)) {
            if (building.contains(resident.blockPosition())
                    && building.doorPos != null
                    && this.level.getBlockState(building.doorPos).is(ModBlocks.JAIL_DOOR.get())) {
                JailDoorBlock.setOpen(this.level, building.doorPos, true);
                JailDoorBlock.setOpen(this.level, building.doorPos.above(), true);
            }
        }
    }

    private void sweepTheCells(Village village) {
        var buildings = village.buildingsOf(BuildingType.JAIL);
        if (!buildings.isEmpty()) {
            for (TownsfolkEntity resident : village.residents()) {
                if (!resident.isJailed()
                        && !resident.isUnderArrest()
                        && resident.isAlive()
                        && resident.getProfession() != Profession.JAILER
                        && resident.getProfession() != Profession.GUARD) {
                    for (Building building : buildings) {
                        if (building.contains(resident.blockPosition())) {
                            this.turnOut(village, resident);
                            break;
                        }
                    }
                }
            }
        }
    }
}
