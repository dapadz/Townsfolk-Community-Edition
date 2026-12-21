package com.eli.townsfolk.network.resident;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.render.StreetTalk;
import com.eli.townsfolk.entity.TownsfolkEntity;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** One audible turn. Unlike player dialogue this never opens a screen or writes to chat. */
public record StreetTalkPayload(int speaker, int listener, int duration, Component line)
        implements CustomPacketPayload {
    public static final int RANGE = 16;
    public static final Type<StreetTalkPayload> TYPE = new Type<>(Townsfolk.id("street_talk"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StreetTalkPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT,
                    StreetTalkPayload::speaker,
                    ByteBufCodecs.VAR_INT,
                    StreetTalkPayload::listener,
                    ByteBufCodecs.VAR_INT,
                    StreetTalkPayload::duration,
                    ComponentSerialization.STREAM_CODEC,
                    StreetTalkPayload::line,
                    StreetTalkPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void say(
            TownsfolkEntity speaker, TownsfolkEntity listener, int ticks, Component line) {
        if (!(speaker.level() instanceof ServerLevel level)) return;
        var turn = new StreetTalkPayload(speaker.getId(), listener.getId(), ticks, line);
        for (var player : level.players())
            if (player.distanceToSqr(speaker) <= RANGE * RANGE)
                PacketDistributor.sendToPlayer(player, turn);
    }

    public static void handle(StreetTalkPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> StreetTalk.receive(payload));
    }
}
