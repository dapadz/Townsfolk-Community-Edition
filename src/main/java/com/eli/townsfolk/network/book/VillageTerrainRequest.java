package com.eli.townsfolk.network.book;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.book.VillageTerrain;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Asks the server for map terrain in the area the player is viewing. */
public record VillageTerrainRequest(UUID village, int x, int z, boolean detailed)
        implements CustomPacketPayload {
    public static final Type<VillageTerrainRequest> TYPE =
            new Type<>(Townsfolk.id("terrain_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, VillageTerrainRequest> STREAM_CODEC =
            StreamCodec.of(
                    (b, p) -> {
                        b.writeUUID(p.village);
                        b.writeInt(p.x);
                        b.writeInt(p.z);
                        b.writeBoolean(p.detailed);
                    },
                    b ->
                            new VillageTerrainRequest(
                                    b.readUUID(), b.readInt(), b.readInt(), b.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(VillageTerrainRequest p, IPayloadContext c) {
        c.enqueueWork(
                () -> {
                    if (!(c.player() instanceof ServerPlayer player)
                            || Math.abs((long) p.x) > 937500
                            || Math.abs((long) p.z) > 937500) return;
                    if (!player.getMainHandItem().is(ModItems.VILLAGE_LEDGER.get())
                            && !player.getOffhandItem().is(ModItems.VILLAGE_LEDGER.get())) return;
                    Village v = VillageManager.get(player.serverLevel()).byId(p.village);
                    if (v == null
                            || v.territory.distanceSquared(player.blockPosition(), v.townHallFrame)
                                    > 25600) return;
                    long now = player.serverLevel().getGameTime();
                    var data = player.getPersistentData();
                    if (data.contains("terrainAt") && now - data.getLong("terrainAt") < 2) return;
                    data.putLong("terrainAt", now);
                    if (v.territory.distanceSquared(
                                    new net.minecraft.core.BlockPos(p.x * 32, 0, p.z * 32),
                                    v.townHallFrame)
                            > 25600) return;
                    PacketDistributor.sendToPlayer(
                            player,
                            new VillageTerrainPayload(
                                    p.village,
                                    p.x,
                                    p.z,
                                    VillageTerrain.sample(
                                            player.serverLevel(), p.x, p.z, p.detailed)));
                });
    }
}
