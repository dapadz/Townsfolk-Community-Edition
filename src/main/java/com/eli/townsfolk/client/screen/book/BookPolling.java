package com.eli.townsfolk.client.screen.book;

import com.eli.townsfolk.network.book.BookPage;
import java.util.concurrent.ThreadLocalRandom;

/** One outstanding poll per selection. Retries must not invalidate an answer already in transit. */
final class BookPolling {
    private BookPage requested = BookPage.OVERVIEW;
    private long first, latest = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE / 2);
    private int sentAt;

    long poll(BookPage active, int tick) {
        boolean changed = !active.equals(requested);
        int interval = changed ? 4 : first == 0 ? 20 : 100;
        if (tick - sentAt < interval) return 0;
        if (changed || first == 0) first = latest + 1;
        requested = active;
        sentAt = tick;
        return ++latest;
    }

    boolean accepts(BookPage active, long id) {
        return first != 0 && first <= id && id <= latest && active.equals(requested);
    }

    void received() {
        first = 0;
    }

    void invalidate() {
        requested = null;
        first = 0;
    }
}
