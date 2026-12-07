package com.eli.townsfolk.network.book;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.ClientHooks;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Supplies the selected sections of a village snapshot to the book interface. */
public record VillageViewPayload(UUID transfer, int index, int count, boolean open, String part)
        implements CustomPacketPayload {
    public static final Type<VillageViewPayload> TYPE = new Type<>(Townsfolk.id("village_view"));
    public static final int PART_SIZE = 16_000;
    public static final int MAX_PARTS = 256;
    public static final StreamCodec<RegistryFriendlyByteBuf, VillageViewPayload> STREAM_CODEC =
            StreamCodec.of(
                    (b, p) -> {
                        b.writeUUID(p.transfer);
                        b.writeVarInt(p.index);
                        b.writeVarInt(p.count);
                        b.writeBoolean(p.open);
                        b.writeUtf(p.part, PART_SIZE);
                    },
                    b ->
                            new VillageViewPayload(
                                    b.readUUID(),
                                    b.readVarInt(),
                                    b.readVarInt(),
                                    b.readBoolean(),
                                    b.readUtf(PART_SIZE)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static boolean validCount(int count) {
        return count > 0 && count <= MAX_PARTS;
    }

    /** An empty list signals an oversized report. Never send or acknowledge a partial tree. */
    public static java.util.List<String> split(String report) {
        if (report.length() > PART_SIZE * MAX_PARTS) return java.util.List.of();
        java.util.List<String> parts = new java.util.ArrayList<>();
        for (int start = 0; start < report.length(); ) {
            if (parts.size() >= MAX_PARTS) return java.util.List.of();
            int end = Math.min(report.length(), start + PART_SIZE);
            if (end < report.length()
                    && Character.isHighSurrogate(report.charAt(end - 1))
                    && Character.isLowSurrogate(report.charAt(end))) end--;
            parts.add(report.substring(start, end));
            start = end;
        }
        return parts;
    }

    public static void send(ServerPlayer player, String report, boolean open) {
        sendParts(player, split(report), open);
    }

    public static boolean sendParts(
            ServerPlayer player, java.util.List<String> parts, boolean open) {
        if (!validCount(parts.size())) {
            player.displayClientMessage(Component.translatable("village.book.limit"), true);
            return false;
        }
        UUID transfer = UUID.randomUUID();
        for (int i = 0; i < parts.size(); i++)
            PacketDistributor.sendToPlayer(
                    player, new VillageViewPayload(transfer, i, parts.size(), open, parts.get(i)));
        return true;
    }

    public static void handle(VillageViewPayload p, IPayloadContext context) {
        context.enqueueWork(() -> ClientHooks.receiveVillagePart(p));
    }
}
