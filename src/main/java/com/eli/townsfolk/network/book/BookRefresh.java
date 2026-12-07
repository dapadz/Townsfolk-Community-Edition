package com.eli.townsfolk.network.book;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.server.BookSync;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Base identifies the last response this screen actually applied. Zero requests a new page
 * snapshot.
 */
public record BookRefresh(UUID village, BookPage page, long request, long base)
        implements CustomPacketPayload {
    public static final Type<BookRefresh> TYPE = new Type<>(Townsfolk.id("book_refresh"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BookRefresh> STREAM_CODEC =
            StreamCodec.of(
                    (b, p) -> {
                        b.writeUUID(p.village);
                        b.writeByte(p.page.tab());
                        b.writeUUID(p.page.person());
                        b.writeLong(p.page.building());
                        b.writeBoolean(p.page.paths());
                        b.writeLong(p.request);
                        b.writeLong(p.base);
                    },
                    b ->
                            new BookRefresh(
                                    b.readUUID(),
                                    new BookPage(
                                            b.readUnsignedByte(),
                                            b.readUUID(),
                                            b.readLong(),
                                            b.readBoolean()),
                                    b.readLong(),
                                    b.readLong()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BookRefresh p, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    if (context.player() instanceof ServerPlayer player
                            && p.page.valid()
                            && p.request != 0) BookSync.refresh(player, p);
                });
    }
}
