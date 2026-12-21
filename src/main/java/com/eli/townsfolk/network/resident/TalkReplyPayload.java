package com.eli.townsfolk.network.resident;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.ClientHooks;
import com.eli.townsfolk.entity.TownsfolkEntity;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Carries the reply associated with a resident conversation. */
public record TalkReplyPayload(int entityId, int regard, int request, List<Component> said)
        implements CustomPacketPayload {
    public static final Type<TalkReplyPayload> TYPE = new Type<>(Townsfolk.id("talk_reply"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TalkReplyPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT,
                    TalkReplyPayload::entityId,
                    ByteBufCodecs.VAR_INT,
                    TalkReplyPayload::regard,
                    ByteBufCodecs.VAR_INT,
                    TalkReplyPayload::request,
                    ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(32)),
                    TalkReplyPayload::said,
                    TalkReplyPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void send(
            ServerPlayer player, TownsfolkEntity resident, int request, List<Component> messages) {
        PacketDistributor.sendToPlayer(
                player,
                new TalkReplyPayload(
                        resident.getId(), resident.regard(player.getUUID()), request, messages));
    }

    public static void handle(TalkReplyPayload payload, IPayloadContext context) {
        context.enqueueWork(
                () ->
                        ClientHooks.showDialogue(
                                payload.entityId(),
                                payload.regard(),
                                payload.request(),
                                payload.said()));
    }
}
