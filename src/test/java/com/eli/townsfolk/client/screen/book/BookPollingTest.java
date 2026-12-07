package com.eli.townsfolk.client.screen.book;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.network.book.BookPage;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BookPollingTest {
    @Test
    void delayedReplySurvivesSeveralPollIntervalsAndARetry() {
        BookPolling polling = new BookPolling();
        BookPage page = BookPage.OVERVIEW;
        long first = polling.poll(page, 20);
        assertNotEquals(0, first);
        for (int tick = 21; tick < 120; tick++) assertEquals(0, polling.poll(page, tick));
        long retry = polling.poll(page, 120);
        assertNotEquals(0, retry);
        assertTrue(polling.accepts(page, first));
        assertTrue(polling.accepts(page, retry));
        polling.received();
        assertFalse(polling.accepts(page, retry));
        assertNotEquals(0, polling.poll(page, 140));
        assertFalse(polling.accepts(page, first));
        assertFalse(polling.accepts(page, retry));
    }

    @Test
    void changingSelectionAndReopeningDiscardObsoleteReplies() {
        BookPolling polling = new BookPolling();
        BookPage a = new BookPage(2, UUID.randomUUID(), 0, true);
        BookPage b = new BookPage(2, UUID.randomUUID(), 0, true);
        long old = polling.poll(a, 4);
        assertNotEquals(0, old);
        assertFalse(polling.accepts(b, old));
        assertEquals(0, polling.poll(b, 5));
        long other = polling.poll(b, 8);
        assertTrue(polling.accepts(b, other));
        long latest = polling.poll(a, 12);
        assertFalse(polling.accepts(a, old));
        assertFalse(polling.accepts(a, other));
        assertTrue(polling.accepts(a, latest));
        polling.invalidate();
        assertFalse(polling.accepts(a, latest));
        assertNotEquals(0, polling.poll(a, 16));
    }
}
