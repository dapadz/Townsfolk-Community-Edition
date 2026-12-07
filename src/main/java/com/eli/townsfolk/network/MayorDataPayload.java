package com.eli.townsfolk.network;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.ClientHooks;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Supplies the mayor interface with its server-side data. */
public record MayorDataPayload(
        int entityId,
        String villageName,
        int tax,
        int workStart,
        int workEnd,
        int purse,
        int workers,
        int exportLevel,
        int owned,
        int standing,
        int needed,
        int retinue,
        int retinueCap,
        String ownerName,
        boolean governs,
        boolean canClaim)
        implements CustomPacketPayload {
    public static final Type<MayorDataPayload> TYPE = new Type<>(Townsfolk.id("mayor_data"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MayorDataPayload> STREAM_CODEC =
            StreamCodec.of(MayorDataPayload::write, MayorDataPayload::read);

    private static void write(RegistryFriendlyByteBuf buffer, MayorDataPayload payload) {
        buffer.writeVarInt(payload.entityId);
        buffer.writeUtf(payload.villageName, 128);
        buffer.writeVarInt(payload.tax);
        buffer.writeVarInt(payload.workStart);
        buffer.writeVarInt(payload.workEnd);
        buffer.writeInt(payload.purse);
        buffer.writeVarInt(payload.workers);
        buffer.writeVarInt(payload.exportLevel);
        buffer.writeVarInt(payload.owned);
        buffer.writeVarInt(payload.standing);
        buffer.writeVarInt(payload.needed);
        buffer.writeVarInt(payload.retinue);
        buffer.writeVarInt(payload.retinueCap);
        buffer.writeUtf(payload.ownerName, 64);
        buffer.writeBoolean(payload.governs);
        buffer.writeBoolean(payload.canClaim);
    }

    private static MayorDataPayload read(RegistryFriendlyByteBuf buffer) {
        return new MayorDataPayload(
                buffer.readVarInt(),
                buffer.readUtf(128),
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readInt(),
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readUtf(64),
                buffer.readBoolean(),
                buffer.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(MayorDataPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientHooks.openMayorScreen(payload));
    }
}
