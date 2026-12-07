package com.eli.townsfolk.network.book;

import com.eli.townsfolk.Townsfolk;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Contains terrain information for a section of the village map. */
public record VillageTerrainPayload(UUID village, int x, int z, int[] colours)
        implements CustomPacketPayload {
    public static final Type<VillageTerrainPayload> TYPE = new Type<>(Townsfolk.id("terrain"));
    public static final StreamCodec<RegistryFriendlyByteBuf, VillageTerrainPayload> STREAM_CODEC =
            StreamCodec.of(
                    (b, p) -> {
                        b.writeUUID(p.village);
                        b.writeInt(p.x);
                        b.writeInt(p.z);
                        b.writeVarIntArray(p.colours);
                    },
                    b ->
                            new VillageTerrainPayload(
                                    b.readUUID(),
                                    b.readInt(),
                                    b.readInt(),
                                    b.readVarIntArray(1024)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(VillageTerrainPayload p, IPayloadContext c) {
        c.enqueueWork(() -> com.eli.townsfolk.client.screen.book.TerrainCache.receive(p));
    }
}
