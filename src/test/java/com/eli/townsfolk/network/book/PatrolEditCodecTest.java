package com.eli.townsfolk.network.book;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.network.book.PatrolEdit.Operation;
import com.eli.townsfolk.village.security.PatrolRoutes;
import com.eli.townsfolk.village.security.WatchOrders;
import com.eli.townsfolk.village.security.WatchOrders.Shift;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Checks the patrol wire format before a request reaches the server's validation queue. */
class PatrolEditCodecTest {
    private static final UUID TOWN = new UUID(37, 91);
    private final RegistryFriendlyByteBuf buffer =
            new RegistryFriendlyByteBuf(
                    Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.OTHER);

    @AfterEach
    void releaseBuffer() {
        buffer.release();
    }

    @Test
    void allOperationsRoundTripWithSignedPositionsAndLongRevisions() {
        var stops =
                IntStream.range(0, WatchOrders.LIMIT)
                        .mapToObj(i -> new BlockPos(-150000 + i, -51 + i, 210000 - i))
                        .toList();
        String title = "Я".repeat(PatrolRoutes.NAME_SIZE);
        for (var operation : Operation.values()) {
            var request =
                    new PatrolEdit(
                            TOWN,
                            1L << 41,
                            operation,
                            PatrolRoutes.CAPACITY,
                            1L << 38,
                            title,
                            Shift.NIGHT,
                            operation == Operation.DELETE ? List.of() : stops);
            PatrolEdit.CODEC.encode(buffer, request);
            assertEquals(request, PatrolEdit.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        }
    }

    @Test
    void localEncoderRejectsAnOversizedName() {
        var request =
                new PatrolEdit(
                        TOWN,
                        1,
                        Operation.SAVE,
                        0,
                        0,
                        "A".repeat(PatrolRoutes.NAME_SIZE + 1),
                        Shift.ALL,
                        List.of(BlockPos.ZERO));
        assertThrows(EncoderException.class, () -> PatrolEdit.CODEC.encode(buffer, request));
    }

    /** Write an untrusted request directly so the decoder's limits are tested independently. */
    private void writePacket(String title, int count) {
        buffer.writeUUID(TOWN);
        buffer.writeLong(1);
        buffer.writeEnum(Operation.CHECK);
        buffer.writeVarInt(0);
        buffer.writeLong(0);
        buffer.writeUtf(title);
        buffer.writeEnum(Shift.DAY);
        buffer.writeLongArray(new long[count]);
    }

    @Test
    void incomingNameLimitAppliesToDecodedCharacters() {
        writePacket("Я".repeat(PatrolRoutes.NAME_SIZE + 1), 1);
        assertThrows(DecoderException.class, () -> PatrolEdit.CODEC.decode(buffer));
    }

    @Test
    void oversizedPointListIsRejectedBeforeReadingItsCoordinates() {
        int count = WatchOrders.LIMIT + 1;
        writePacket("Quay", count);
        assertThrows(DecoderException.class, () -> PatrolEdit.CODEC.decode(buffer));
        assertEquals(count * Long.BYTES, buffer.readableBytes());
    }
}
