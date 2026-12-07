package com.eli.townsfolk.village.work;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.logistics.LocalDeliveries;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;

/** Entity-owned resources are not stock: ordinary delivery and shop goals must not sell them. */
public final class ProfessionState {
    public final SimpleContainer supplies = new SimpleContainer(27);
    public final SimpleContainer cargo = new SimpleContainer(9);
    public final SimpleContainer counter = new SimpleContainer(20);
    public BlockPos counterPlace;
    public boolean returningCargo;
    public final java.util.List<LocalDeliveries.Parcel> parcels = new java.util.ArrayList<>();
    public transient boolean onDelivery;
    public UUID deliveryCarrier;
    public long deliveryUntil;
    public int deliveryFee;
    public ItemStack publicCargo = ItemStack.EMPTY;
    public BlockPos publicDestination;
    public int publicUnitPrice;
    public long publicUntil;
    public long treatedUntil;
    public long lastTreatment = Long.MIN_VALUE;
    public BlockPos hospitalBed;
    public long nextClinicAttempt;
    public BlockPos cellDoor;
    public BlockPos cellBed;
    public boolean escaping;
    public long lastEscapeAttempt;
    public long lastPurchaseDay = -1;
    public long lastGuardLunch = -1;
    public transient UUID escort;
    public transient long escortUntil;
    public transient BlockPos escortDestination;

    public boolean protectedFromFever(long now) {
        return treatedUntil > now;
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.put("Supplies", supplies.createTag(registries));
        tag.put("Cargo", cargo.createTag(registries));
        tag.put("Counter", counter.createTag(registries));
        if (counterPlace != null) tag.putLong("CounterPlace", counterPlace.asLong());
        tag.putBoolean("ReturningCargo", returningCargo);
        if (!parcels.isEmpty()) {
            var route = new net.minecraft.nbt.ListTag();
            for (var parcel : parcels) route.add(parcel.save(registries));
            tag.put("LocalParcels", route);
        }
        if (deliveryCarrier != null) {
            tag.putUUID("DeliveryCarrier", deliveryCarrier);
            tag.putLong("DeliveryUntil", deliveryUntil);
            tag.putInt("DeliveryFee", deliveryFee);
        }
        if (!publicCargo.isEmpty()) tag.put("PublicCargo", publicCargo.save(registries));
        if (publicDestination != null) tag.putLong("PublicDestination", publicDestination.asLong());
        tag.putInt("PublicUnitPrice", publicUnitPrice);
        tag.putLong("PublicUntil", publicUntil);
        tag.putLong("TreatedUntil", treatedUntil);
        tag.putLong("LastTreatment", lastTreatment);
        tag.putLong("NextClinicAttempt", nextClinicAttempt);
        tag.putLong("LastEscape", lastEscapeAttempt);
        tag.putLong("LastPurchase", lastPurchaseDay);
        tag.putLong("LastGuardLunch", lastGuardLunch);
        tag.putBoolean("Escaping", escaping);
        if (hospitalBed != null) tag.putLong("HospitalBed", hospitalBed.asLong());
        if (cellDoor != null) tag.putLong("CellDoor", cellDoor.asLong());
        if (cellBed != null) tag.putLong("CellBed", cellBed.asLong());
        return tag;
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        cargo.clearContent();
        cargo.fromTag(tag.getList("Cargo", 10), registries);
        counter.clearContent();
        counter.fromTag(tag.getList("Counter", 10), registries);
        counterPlace =
                tag.contains("CounterPlace") ? BlockPos.of(tag.getLong("CounterPlace")) : null;
        supplies.clearContent();
        supplies.fromTag(tag.getList("Supplies", 10), registries);
        returningCargo = tag.getBoolean("ReturningCargo");
        onDelivery = false;
        deliveryCarrier = tag.hasUUID("DeliveryCarrier") ? tag.getUUID("DeliveryCarrier") : null;
        deliveryUntil = tag.getLong("DeliveryUntil");
        deliveryFee = Math.max(0, tag.getInt("DeliveryFee"));
        parcels.clear();
        var route = tag.getList("LocalParcels", 10);
        for (int i = 0; i < route.size(); i++) {
            var parcel = LocalDeliveries.Parcel.load(registries, route.getCompound(i));
            if (parcel != null) parcels.add(parcel);
        }
        publicCargo = ItemStack.parseOptional(registries, tag.getCompound("PublicCargo"));
        publicDestination =
                tag.contains("PublicDestination")
                        ? BlockPos.of(tag.getLong("PublicDestination"))
                        : null;
        publicUnitPrice = tag.getInt("PublicUnitPrice");
        publicUntil = tag.getLong("PublicUntil");
        treatedUntil = tag.getLong("TreatedUntil");
        lastTreatment =
                tag.contains("LastTreatment") ? tag.getLong("LastTreatment") : Long.MIN_VALUE;
        nextClinicAttempt = tag.getLong("NextClinicAttempt");
        lastGuardLunch = tag.contains("LastGuardLunch") ? tag.getLong("LastGuardLunch") : -1;
        lastEscapeAttempt = tag.getLong("LastEscape");
        lastPurchaseDay = tag.contains("LastPurchase") ? tag.getLong("LastPurchase") : -1;
        hospitalBed = tag.contains("HospitalBed") ? BlockPos.of(tag.getLong("HospitalBed")) : null;
        cellDoor = tag.contains("CellDoor") ? BlockPos.of(tag.getLong("CellDoor")) : null;
        cellBed = tag.contains("CellBed") ? BlockPos.of(tag.getLong("CellBed")) : null;
        escaping = tag.getBoolean("Escaping");
        escort = null;
        escortDestination = null;
        escortUntil = 0;
    }

    public void dropSupplies(TownsfolkEntity folk) {
        if (folk.getVillage() != null) folk.getVillage().deliveries.release(folk.getUUID());
        for (var parcel : parcels) {
            if (folk.getVillage() != null
                    && folk.level() instanceof net.minecraft.server.level.ServerLevel)
                folk.getVillage().deliveries.dropped(folk, parcel);
            folk.spawnAtLocation(parcel.goods());
        }
        folk.showCargo(-1, 0);
        parcels.clear();
        deliveryCarrier = null;
        onDelivery = false;
        if (!publicCargo.isEmpty()) folk.spawnAtLocation(publicCargo);
        publicCargo = ItemStack.EMPTY;
        if (folk.getVillage() != null) folk.getVillage().economy.releasePublic(folk.getUUID());
        counter.removeAllItems()
                .forEach(
                        stack -> {
                            if (!stack.isEmpty()) folk.spawnAtLocation(stack);
                        });
        counterPlace = null;
        cargo.removeAllItems()
                .forEach(
                        stack -> {
                            if (!stack.isEmpty()) folk.spawnAtLocation(stack);
                        });
        supplies.removeAllItems()
                .forEach(
                        stack -> {
                            if (!stack.isEmpty()) folk.spawnAtLocation(stack);
                        });
    }
}
