package com.eli.townsfolk.entity;

import com.eli.townsfolk.block.ChairBlock;
import com.eli.townsfolk.block.PewBlock;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.world.LoadedChunks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData.Builder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Entity.MoveFunction;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Provides a mount point for a seated character without adding a permanent occupant to the
 * building.
 */
public final class SeatEntity extends Entity {
    private static final TagKey<Block> MACAW_COUCHES =
            TagKey.create(Registries.BLOCK, ResourceLocation.parse("mcwfurnitures:couch"));
    private static final double SEAT_HEIGHT = -0.17;
    private static final double CHILD_LIFT = 0.26812500000000006;
    private @Nullable BlockPos chairPos;

    public SeatEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setInvisible(true);
        this.setNoGravity(true);
    }

    public static SeatEntity create(Level level, BlockPos pos) {
        SeatEntity seatEntity = ModEntities.SEAT.get().create(level);
        if (seatEntity == null) {
            return null;
        }

        seatEntity.chairPos = pos.immutable();
        BlockState blockState = level.getBlockState(pos);
        // Sample the seat at its centre, ignoring backrests and arms at the edges.
        double surface = blockState.getShape(level, pos).max(Direction.Axis.Y, .5, .5);
        double lift = surface >= .25 && surface <= 1.0 ? surface - .5 : 0;
        seatEntity.setPos(pos.getX() + .5, pos.getY() + SEAT_HEIGHT + lift, pos.getZ() + .5);
        if (blockState.hasProperty(HorizontalDirectionalBlock.FACING)) {
            Direction front = blockState.getValue(HorizontalDirectionalBlock.FACING);
            // Townsfolk stores the backrest direction. Furniture mods generally store the front.
            if (blockState.getBlock() instanceof ChairBlock
                    || blockState.getBlock() instanceof PewBlock) front = front.getOpposite();
            // Macaw’s couches rotate the stored axis once more than its chairs.
            else if (blockState.is(MACAW_COUCHES)) front = front.getClockWise();
            float factor = front.toYRot();
            seatEntity.setYRot(factor);
            seatEntity.setYHeadRot(factor);
        }

        level.addFreshEntity(seatEntity);
        return seatEntity;
    }

    public static boolean occupied(Level level, BlockPos pos) {
        for (Entity mount :
                level.getEntities(
                        (Entity) null,
                        new AABB(pos).inflate(.5),
                        entity -> entity instanceof SeatEntity || entity.isVehicle())) {
            if (mount instanceof SeatEntity seat) {
                if (!pos.equals(seat.chairPos)) continue;
                if (seat.isVehicle()) return true;
                if (!seat.isRemoved()) seat.discard();
            } else if (Math.abs(mount.getX() - (pos.getX() + .5)) < .5
                    && Math.abs(mount.getZ() - (pos.getZ() + .5)) < .5
                    && Math.abs(mount.getY() - pos.getY()) < 1.1) {
                // A player or another mob may already be riding the furniture mod's own seat.
                return true;
            }
        }

        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide) {
            if (this.chairPos == null
                    || !this.isVehicle()
                    || !SitGoal.isSeat(this.level().getBlockState(this.chairPos))) {
                this.ejectPassengers();
                this.discard();
            }
        }
    }

    private double seatY(Entity entity) {
        boolean enabled = entity instanceof TownsfolkEntity resident && resident.isChild();
        return this.getY() + (enabled ? CHILD_LIFT : 0.0);
    }

    @Override
    protected void positionRider(Entity entity, MoveFunction moveFunction) {
        if (this.hasPassenger(entity)) {
            moveFunction.accept(entity, this.getX(), this.seatY(entity), this.getZ());
            entity.setYRot(this.getYRot());
            entity.setYBodyRot(this.getYRot());
            entity.yRotO = this.getYRot();
            if (entity instanceof LivingEntity target) {
                target.yBodyRot = this.getYRot();
                target.yBodyRotO = this.getYRot();
                target.setYHeadRot(this.getYRot());
            }
        }
    }

    @Override
    public Vec3 getPassengerRidingPosition(Entity entity) {
        return new Vec3(this.getX(), this.seatY(entity), this.getZ());
    }

    /** A suitable chair has at least one adjacent aisle, even before anyone mounts it. */
    public static boolean hasExit(LivingEntity passenger, BlockPos chair) {
        for (Direction side : Direction.Plane.HORIZONTAL)
            if (exit(passenger, chair, side) != null) return true;
        return false;
    }

    private static @Nullable Vec3 exit(LivingEntity passenger, BlockPos chair, Direction side) {
        Level level = passenger.level();
        BlockPos aisle = chair.relative(side);
        if (!LoadedChunks.contains(level, aisle) || Passages.unsafeSurface(level, aisle))
            return null;
        Vec3 feet = Passages.stand(level, aisle, passenger.getBbWidth(), passenger.getBbHeight());
        if (feet == null || Math.abs(feet.y - chair.getY()) > .6) return null;
        AABB body = passenger.getBoundingBox().move(feet.subtract(passenger.position()));
        return level.noCollision(passenger, body) ? feet : null;
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        // Recheck the furniture layout. If every safe aisle is busy, sharing one for a
        // moment is preferable to the vanilla fallback on top of a chair or table.
        if (chairPos != null && passenger instanceof TownsfolkEntity) {
            Vec3 fallback = null;
            Direction front = getDirection();
            for (Direction side :
                    new Direction[] {
                        front,
                        front.getClockWise(),
                        front.getCounterClockWise(),
                        front.getOpposite()
                    }) {
                Vec3 feet = exit(passenger, chairPos, side);
                if (feet == null) continue;
                AABB body = passenger.getBoundingBox().move(feet.subtract(passenger.position()));
                if (level().getEntitiesOfClass(
                                LivingEntity.class,
                                body,
                                other -> other != passenger && other.isAlive())
                        .isEmpty()) return feet;
                if (fallback == null) fallback = feet;
            }
            if (fallback != null) return fallback;
        }
        return super.getDismountLocationForPassenger(passenger);
    }

    @Override
    protected boolean canAddPassenger(Entity entity) {
        return this.getPassengers().isEmpty();
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    protected void defineSynchedData(Builder builder) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        this.chairPos = tag.contains("Chair") ? BlockPos.of(tag.getLong("Chair")) : null;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.chairPos != null) {
            tag.putLong("Chair", this.chairPos.asLong());
        }
    }
}
