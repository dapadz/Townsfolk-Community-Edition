package com.eli.townsfolk.network.mission;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.ClientHooks;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.book.Bulletin;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Supplies mission details for display to the current player. */
public record MissionDataPayload(BlockPos board, String village, String notices)
        implements CustomPacketPayload {
    public static final Type<MissionDataPayload> TYPE = new Type<>(Townsfolk.id("mission_data"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MissionDataPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    MissionDataPayload::board,
                    ByteBufCodecs.stringUtf8(256),
                    MissionDataPayload::village,
                    ByteBufCodecs.stringUtf8(262144),
                    MissionDataPayload::notices,
                    MissionDataPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void send(
            ServerPlayer player, ServerLevel level, Village village, BlockPos board) {
        send(player, level, village, board, "today");
    }

    public static void send(
            ServerPlayer player, ServerLevel level, Village village, BlockPos board, String tab) {
        var bulletin = Bulletin.read(level, village, player, board, tab);
        PacketDistributor.sendToPlayer(
                player,
                new MissionDataPayload(
                        board, village == null ? "" : village.name, bulletin.toString()));
    }

    public static void handle(MissionDataPayload payload, IPayloadContext context) {
        context.enqueueWork(
                () ->
                        ClientHooks.openMissionBoard(
                                payload.board(), payload.village(), payload.notices()));
    }
}
