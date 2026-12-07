package com.eli.townsfolk.network.survey;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.item.SurveySession;
import com.eli.townsfolk.village.building.Building;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Represents a requested change to the current building survey. */
public record SurveyEdit(
        String action, UUID village, long building, int value, String name, long offsets)
        implements CustomPacketPayload {
    public SurveyEdit(String action, UUID village, long building, int value) {
        this(action, village, building, value, "", 0);
    }

    public SurveyEdit(String action, UUID village, long building, int value, String name) {
        this(action, village, building, value, name, 0);
    }

    public static SurveyEdit adjust(
            UUID village, long building, int index, int minDx, int minDz, int maxDx, int maxDz) {
        long offsets =
                ((long) minDx << 48)
                        | ((minDz & 0xffffL) << 32)
                        | ((maxDx & 0xffffL) << 16)
                        | (maxDz & 0xffffL);
        return new SurveyEdit("adjust", village, building, index, "", offsets);
    }

    public static final Type<SurveyEdit> TYPE = new Type<>(Townsfolk.id("survey_edit"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SurveyEdit> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, packet) -> {
                        buffer.writeUtf(packet.action, 24);
                        buffer.writeUUID(packet.village);
                        buffer.writeLong(packet.building);
                        buffer.writeInt(packet.value);
                        buffer.writeUtf(packet.name, Building.NAME_LENGTH);
                        buffer.writeLong(packet.offsets);
                    },
                    buffer ->
                            new SurveyEdit(
                                    buffer.readUtf(24),
                                    buffer.readUUID(),
                                    buffer.readLong(),
                                    buffer.readInt(),
                                    buffer.readUtf(Building.NAME_LENGTH),
                                    buffer.readLong()));

    @Override
    public Type<SurveyEdit> type() {
        return TYPE;
    }

    public static void handle(SurveyEdit packet, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    if (context.player() instanceof ServerPlayer player)
                        SurveySession.handle(player, packet);
                });
    }
}
