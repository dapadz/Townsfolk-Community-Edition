package com.eli.townsfolk.network.debug;

import com.eli.townsfolk.Townsfolk;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Provides the client with a snapshot of recorded simulation timings. */
public record PerformanceReport(UUID village, CompoundTag data) implements CustomPacketPayload {
    public static final Type<PerformanceReport> TYPE =
            new Type<>(Townsfolk.id("performance_report"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PerformanceReport> CODEC =
            StreamCodec.of(
                    (buf, msg) -> {
                        buf.writeUUID(msg.village);
                        buf.writeNbt(msg.data);
                    },
                    buf -> new PerformanceReport(buf.readUUID(), buf.readNbt()));

    @Override
    public Type<PerformanceReport> type() {
        return TYPE;
    }

    public static void handle(PerformanceReport report, IPayloadContext context) {
        context.enqueueWork(
                () -> com.eli.townsfolk.client.screen.PerformanceScreen.receive(report));
    }
}
