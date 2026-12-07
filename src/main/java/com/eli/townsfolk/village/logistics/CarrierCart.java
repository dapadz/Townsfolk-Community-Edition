package com.eli.townsfolk.village.logistics;

import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.world.LoadedChunks;
import java.lang.reflect.Method;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import org.jspecify.annotations.Nullable;

/**
 * Farm &amp; Charm is optional. Its server setter owns the hitch, tracking packets and cart
 * physics.
 */
public final class CarrierCart {
    private CarrierCart() {}

    private static boolean empty(Entity cart) {
        if (!cart.isAlive()
                || cart.isVehicle()
                || cart.isPassenger()
                || cart.hasCustomName()
                || !BuiltInRegistries.ENTITY_TYPE
                        .getKey(cart.getType())
                        .toString()
                        .equals("farm_and_charm:cart")) return false;
        CompoundTag tag = cart.saveWithoutId(new CompoundTag());
        return tag.getList("Items", Tag.TAG_COMPOUND).isEmpty() && tag.getInt("OpenTicks") == 0;
    }

    public static @Nullable Entity find(ServerLevel level, Building stable, AbstractHorse horse) {
        return level
                .getEntities(
                        horse,
                        horse.getBoundingBox().inflate(4),
                        e ->
                                stable.ownsPointsAt(e.blockPosition())
                                        && empty(e)
                                        && !e.saveWithoutId(new CompoundTag())
                                                .hasUUID("PullingUUID"))
                .stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(horse)))
                .orElse(null);
    }

    public static boolean hitch(Entity cart, AbstractHorse horse, boolean attach) {
        if (cart == null || !cart.isAlive() || horse == null || cart.level() != horse.level())
            return false;
        try {
            Method pulling = cart.getClass().getMethod("getPulling");
            Method set = cart.getClass().getMethod("setPulling", Entity.class);
            if (attach) {
                if (!empty(cart) || pulling.invoke(cart) != null || cart.distanceToSqr(horse) > 25)
                    return false;
                set.invoke(cart, horse);
                return pulling.invoke(cart) == horse;
            }
            if (pulling.invoke(cart) != horse) return false;
            set.invoke(cart, (Object) null);
            return pulling.invoke(cart) == null;
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            return false;
        }
    }

    /**
     * The sealed trade lot stays in the carrier's persisted cargo inventory. Never ship player
     * contents.
     */
    public static @Nullable CompoundTag pack(Entity cart, AbstractHorse horse) {
        if (!hitch(cart, horse, false) || !empty(cart) || cart.distanceToSqr(horse) > 49)
            return null;
        CompoundTag nbt = new CompoundTag();
        return cart.save(nbt) ? nbt : null;
    }

    public static BlockPos returnPoint(
            ServerLevel level, @Nullable Building stable, BlockPos fallback) {
        if (stable == null || stable.type != BuildingType.STABLE) return fallback;
        for (BlockPos p : BlockPos.withinManhattan(stable.center(), 6, 6, 6)) {
            if (!stable.ownsPointsAt(p)
                    || !LoadedChunks.contains(level, p)
                    || !level.getBlockState(p.below())
                            .isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP))
                continue;
            var space =
                    new net.minecraft.world.phys.AABB(p)
                            .inflate(.3, 0, .3)
                            .expandTowards(0, 1.1, 0);
            if (level.noCollision(space) && !level.containsAnyLiquid(space)) return p.immutable();
        }
        return fallback;
    }

    public static boolean restore(ServerLevel level, CompoundTag journey, BlockPos at) {
        if (!journey.contains("cart")) return true;
        var tag = journey.getCompound("cart");
        if (tag.hasUUID("UUID") && level.getEntity(tag.getUUID("UUID")) != null) return true;
        Entity cart = EntityType.loadEntityRecursive(tag, level, e -> e);
        // Removing the optional mod between trips must not strand the carrier or horse.
        if (cart == null)
            return !BuiltInRegistries.ENTITY_TYPE.containsKey(
                    net.minecraft.resources.ResourceLocation.parse("farm_and_charm:cart"));
        for (BlockPos pos : BlockPos.withinManhattan(at, 5, 2, 5)) {
            if (pos.distSqr(at) < 4
                    || !LoadedChunks.contains(level, pos)
                    || !level.getBlockState(pos.below())
                            .isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP))
                continue;
            cart.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
            if (level.noCollision(cart) && level.addFreshEntity(cart)) return true;
        }
        return false;
    }
}
