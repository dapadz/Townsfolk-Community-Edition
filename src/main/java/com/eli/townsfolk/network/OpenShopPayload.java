package com.eli.townsfolk.network;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.TownsfolkEntity;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Identifies the shop a player is attempting to open. */
public record OpenShopPayload(int entityId) implements CustomPacketPayload {
    public static final Type<OpenShopPayload> TYPE = new Type<>(Townsfolk.id("open_shop"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OpenShopPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, OpenShopPayload::entityId, OpenShopPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(OpenShopPayload payload, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    if (context.player() instanceof ServerPlayer player) {
                        if (player.level().getEntity(payload.entityId())
                                instanceof TownsfolkEntity resident) {
                            if (resident.isAlive()
                                    && !resident.isSleeping()
                                    && !(player.distanceToSqr(resident) > 64.0)) {
                                resident.openShop(player);
                            }
                        }
                    }
                });
    }
}
