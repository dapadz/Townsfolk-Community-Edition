package com.eli.townsfolk.network.resident;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.community.Dialogue;
import java.util.ArrayList;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Carries a request to interact with a resident through dialogue. */
public record TalkPayload(int entityId, int topic, int request) implements CustomPacketPayload {
    public static final Type<TalkPayload> TYPE = new Type<>(Townsfolk.id("talk"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TalkPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT,
                    TalkPayload::entityId,
                    ByteBufCodecs.VAR_INT,
                    TalkPayload::topic,
                    ByteBufCodecs.VAR_INT,
                    TalkPayload::request,
                    TalkPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(TalkPayload payload, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    if (context.player() instanceof ServerPlayer player) {
                        if (player.level().getEntity(payload.entityId())
                                instanceof TownsfolkEntity resident) {
                            if (resident.isAlive() && !(player.distanceToSqr(resident) > 100.0)) {
                                Dialogue.Topic[] topics = Dialogue.Topic.values();
                                int count = payload.topic();
                                if (count >= 0 && count < topics.length) {
                                    if (resident.isSleeping()) {
                                        TalkReplyPayload.send(
                                                player,
                                                resident,
                                                payload.request(),
                                                java.util.List.of(
                                                        Text.t(
                                                                "text.townsfolk.talkpayload.mmf_let_a_man_sleep.6c76ad")));
                                    } else {
                                        var messages =
                                                Dialogue.speak(resident, player, topics[count]);
                                        resident.noteConversation(player);
                                        if (!resident.resents(player.getUUID())) {
                                            resident.attendTo(player.getUUID(), 300);
                                        }

                                        resident.getLookControl().setLookAt(player, 30.0F, 30.0F);
                                        if (topics[count] == Dialogue.Topic.GREETING) {
                                            var message = resident.giveKeepsake(player);
                                            if (message != null) {
                                                messages = new ArrayList<>(messages);
                                            }

                                            if (message != null) {
                                                messages.add(message);
                                            }
                                        }

                                        TalkReplyPayload.send(
                                                player, resident, payload.request(), messages);
                                    }
                                }
                            }
                        }
                    }
                });
    }
}
