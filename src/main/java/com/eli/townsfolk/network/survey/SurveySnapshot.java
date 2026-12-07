package com.eli.townsfolk.network.survey;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.ClientHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Carries the server view of the current building survey back to the editor. */
public record SurveySnapshot(CompoundTag data) implements CustomPacketPayload {
    public static final Type<SurveySnapshot> TYPE = new Type<>(Townsfolk.id("survey_view"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SurveySnapshot> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, value) -> buffer.writeNbt(value.data),
                    buffer -> new SurveySnapshot(buffer.readNbt()));

    @Override
    public Type<SurveySnapshot> type() {
        return TYPE;
    }

    public static void handle(SurveySnapshot value, IPayloadContext context) {
        context.enqueueWork(() -> ClientHooks.receiveSurvey(value.data));
    }
}
