package com.eli.townsfolk.network.mission;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.block.MissionBoardBlock;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.mission.Mission;
import com.eli.townsfolk.village.mission.Missions;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Carries a player's requested action on a village mission. */
public record MissionActionPayload(BlockPos board, UUID mission, int action)
        implements CustomPacketPayload {
    public static final int TAKE = 0;
    public static final int DROP = 1;
    public static final int HAND_IN = 2;
    public static final Type<MissionActionPayload> TYPE =
            new Type<>(Townsfolk.id("mission_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MissionActionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    MissionActionPayload::board,
                    UUIDUtil.STREAM_CODEC,
                    MissionActionPayload::mission,
                    ByteBufCodecs.VAR_INT,
                    MissionActionPayload::action,
                    MissionActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(MissionActionPayload request, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    if (!(context.player() instanceof ServerPlayer player)) return;
                    ServerLevel level = player.serverLevel();
                    BlockPos board = request.board();
                    if (request.action() < TAKE
                            || request.action() > HAND_IN
                            || player.blockPosition().distSqr(board) > 64.0
                            || !(level.getBlockState(board).getBlock()
                                    instanceof MissionBoardBlock)) return;
                    Village village = MissionBoardBlock.villageAt(level, board);
                    if (village == null) return;

                    // Midnight or another reader can change the board between drawing a button and
                    // clicking it.
                    long day = com.eli.townsfolk.village.Calendar.day(level);
                    Mission mission =
                            village.missions.stream()
                                    .filter(
                                            m ->
                                                    m.id.equals(request.mission())
                                                            && !m.paid
                                                            && !m.expired(day))
                                    .findFirst()
                                    .orElse(null);
                    if (mission != null
                            && apply(level, player, village, mission, request.action())) {
                        VillageSavedData.get(level).setDirty();
                    }
                    MissionDataPayload.send(player, level, village, board, "quests");
                });
    }

    private static boolean apply(
            ServerLevel level, ServerPlayer player, Village village, Mission mission, int action) {
        if (action == TAKE) {
            if (mission.isTaken()) {
                player.displayClientMessage(
                        Text.t(
                                        "text.townsfolk.missionactionpayload.somebody_else_has_that_one.d62d74")
                                .withStyle(ChatFormatting.GRAY),
                        true);
                return false;
            }
            mission.takenBy = player.getUUID();
            mission.takenByName = player.getName().getString();
            player.displayClientMessage(
                    Text.t("text.townsfolk.missionactionpayload.taken_s.9b55d0", mission.title)
                            .withStyle(ChatFormatting.YELLOW),
                    true);
            return true;
        }
        if (!player.getUUID().equals(mission.takenBy)) {
            player.displayClientMessage(
                    Text.t("text.townsfolk.missionactionpayload.that_notice_is_not_yours.466612")
                            .withStyle(ChatFormatting.GRAY),
                    true);
            return false;
        }
        if (action == DROP) {
            mission.takenBy = null;
            mission.takenByName = "";
            mission.killed = 0;
            player.displayClientMessage(
                    Text.t("text.townsfolk.missionactionpayload.given_back_s.8b9f1f", mission.title)
                            .withStyle(ChatFormatting.GRAY),
                    true);
            return true;
        }
        if (!Missions.handIn(level, village, mission, player)) {
            player.displayClientMessage(
                    Text.t("text.townsfolk.missionactionpayload.not_done_yet.d44ffd")
                            .withStyle(ChatFormatting.GRAY),
                    true);
            return false;
        }
        player.displayClientMessage(
                Text.t("text.townsfolk.missionactionpayload.paid_for_s.d1166e", mission.title)
                        .withStyle(ChatFormatting.GREEN),
                true);
        return true;
    }
}
