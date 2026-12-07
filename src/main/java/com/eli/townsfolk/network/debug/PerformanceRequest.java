package com.eli.townsfolk.network.debug;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.server.TickMonitor;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Requests a performance sample from the server for the debug screen. */
public record PerformanceRequest(UUID village, boolean record) implements CustomPacketPayload {
    public static final Type<PerformanceRequest> TYPE =
            new Type<>(Townsfolk.id("performance_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PerformanceRequest> CODEC =
            StreamCodec.of(
                    (buf, msg) -> {
                        buf.writeUUID(msg.village);
                        buf.writeBoolean(msg.record);
                    },
                    buf -> new PerformanceRequest(buf.readUUID(), buf.readBoolean()));

    @Override
    public Type<PerformanceRequest> type() {
        return TYPE;
    }

    public static void handle(PerformanceRequest request, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    if (context.player() instanceof ServerPlayer player)
                        TickMonitor.request(player, request.village, request.record);
                });
    }
}
