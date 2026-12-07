package com.eli.townsfolk.client.screen.book;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.village.security.PatrolRoutes;
import com.eli.townsfolk.village.security.WatchOrders;
import com.eli.townsfolk.village.security.WatchOrders.Shift;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/** Covers the editor's undo snapshots and imports without opening a client screen. */
class PatrolDraftTest {
    @Test
    void importingPersonalOrdersNeverOverwritesASharedRoute() {
        var row =
                JsonParser.parseString(
                                """
                {"id":"resident-uuid","version":27,"watchShift":"night",
                 "watchPoints":[[-12,65,4],[5,68,-3]]}
                """)
                        .getAsJsonObject();
        String title = "Мост".repeat(12);
        row.addProperty("name", title);
        var draft = PatrolDraft.from(row);
        assertEquals(0, draft.id());
        assertEquals(0, draft.version());
        assertEquals(title.substring(0, PatrolRoutes.NAME_SIZE), draft.name());
        assertEquals(Shift.NIGHT, draft.shift());
        assertEquals(List.of(new BlockPos(-12, 65, 4), new BlockPos(5, 68, -3)), draft.points());
    }

    @Test
    void changingASharedDraftPreservesItsRevisionAndUndoHistory() {
        var row =
                JsonParser.parseString(
                                """
                {"id":7,"version":4294967299,"name":"East","shift":"relief",
                 "points":[[1,64,5],[2,64,5],[3,64,5]]}
                """)
                        .getAsJsonObject();
        var original = PatrolDraft.from(row);
        BlockPos first = new BlockPos(1, 64, 5);
        var moved = original.reorder(2, -1);
        var edited = moved.reorder(0, 0).rename("West").cycle();
        assertEquals(List.of(first, first.east(), first.east(2)), original.points());
        assertEquals("East", original.name());
        assertEquals(Shift.RELIEF, original.shift());
        assertEquals(List.of(first, first.east(2), first.east()), moved.points());
        assertEquals(
                new PatrolDraft(
                        7, 4294967299L, "West", Shift.ALL, List.of(first.east(2), first.east())),
                edited);
    }

    @Test
    void editsUseDistinctMapColumnsAndCanMoveAStopAtCapacity() {
        var draft = PatrolDraft.empty("Market");
        assertSame(draft, draft.place(-1, BlockPos.ZERO));
        assertSame(draft, draft.place(1, BlockPos.ZERO));
        for (int i = 0; i < WatchOrders.LIMIT; i++) draft = draft.place(i, BlockPos.ZERO.east(i));
        assertEquals(WatchOrders.LIMIT, draft.points().size());
        assertSame(draft, draft.place(WatchOrders.LIMIT, BlockPos.ZERO.south()));
        assertSame(draft, draft.place(1, BlockPos.ZERO.above(8)));
        var moved = draft.place(0, BlockPos.ZERO.south());
        assertEquals(BlockPos.ZERO.south(), moved.points().getFirst());
        assertEquals(BlockPos.ZERO, draft.points().getFirst());
        assertEquals(WatchOrders.LIMIT, moved.points().size());
    }

    @Test
    void aSnapshotDoesNotShareTheMutableServerReplyList() {
        var reply = new ArrayList<>(List.of(BlockPos.ZERO));
        var draft = PatrolDraft.empty("Bridge").replace(reply);
        reply.clear();
        assertEquals(List.of(BlockPos.ZERO), draft.points());
        assertThrows(UnsupportedOperationException.class, () -> draft.points().clear());
    }
}
