package com.eli.townsfolk.network.resident;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.ResidentRoutePreview;
import com.eli.townsfolk.entity.TownsfolkEntity;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jspecify.annotations.Nullable;

/** Carries resident path information used by the route preview. */
public record ResidentRoutePayload(UUID resident, long[] points) implements CustomPacketPayload {
    public static final Type<ResidentRoutePayload> TYPE =
            new Type<>(Townsfolk.id("resident_route"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ResidentRoutePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, msg) -> {
                        buf.writeUUID(msg.resident);
                        buf.writeLongArray(msg.points);
                    },
                    buf -> new ResidentRoutePayload(buf.readUUID(), buf.readLongArray(null, 128)));

    public static ResidentRoutePayload capture(UUID id, @Nullable TownsfolkEntity folk) {
        var path = folk == null ? null : folk.activeRoute();
        if (path == null) return new ResidentRoutePayload(id, new long[0]);
        int start = path.getNextNodeIndex();
        int remaining = path.getNodeCount() - start;
        int count = Math.min(127, remaining);
        long[] points = new long[count + 1];
        points[0] = folk.blockPosition().asLong();
        for (int i = 0; i < count; i++) {
            int index = start + i * (remaining - 1) / Math.max(1, count - 1);
            points[i + 1] = path.getNode(index).asBlockPos().asLong();
        }
        return new ResidentRoutePayload(id, points);
    }

    @Override
    public Type<ResidentRoutePayload> type() {
        return TYPE;
    }

    public static void handle(ResidentRoutePayload msg, IPayloadContext context) {
        context.enqueueWork(() -> ResidentRoutePreview.receive(msg));
    }
}
