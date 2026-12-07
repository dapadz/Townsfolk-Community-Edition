package com.eli.townsfolk.network.book;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.ClientHooks;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Carries the server's ledger snapshot to the reader. */
public record LedgerDataPayload(String report) implements CustomPacketPayload {
    public static final Type<LedgerDataPayload> TYPE = new Type<>(Townsfolk.id("ledger_data"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LedgerDataPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.stringUtf8(262144),
                    LedgerDataPayload::report,
                    LedgerDataPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LedgerDataPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientHooks.openLedger(payload.report()));
    }
}
