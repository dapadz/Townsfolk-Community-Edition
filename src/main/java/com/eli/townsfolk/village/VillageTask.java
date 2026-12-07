package com.eli.townsfolk.village;

/** Every period is a multiple of 20. Use distinct slots even for a single village. */
enum VillageTask {
    RESIDENTS(100, 1),
    TRADE(400, 2),
    LIVESTOCK(600, 3),
    FESTIVAL(20, 4),
    JUSTICE(20, 5),
    HIRING(20, 6),
    BACKGROUND(100, 22),
    STALLS(400, 7),
    EXPEDITIONS(400, 8),
    HOMES(600, 9),
    WATCH(20, 10),
    RAIDS(400, 11),
    VISITORS(200, 12),
    BORDER(20, 13),
    CARAVANS(600, 14),
    BIRTHS(600, 15),
    SOCIAL(300, 16),
    WEATHER(100, 17),
    COUNTERS(60, 18),
    HOUR(100, 19),
    VENUES(200, 0);

    final int period;
    private final int offset;

    VillageTask(int period, int offset) {
        this.period = period;
        this.offset = offset;
    }

    boolean due(long tick) {
        return (tick + offset) % period == 0;
    }

    /** Every second resident refresh is already part of a building rescan. */
    static boolean rescanDue(long tick) {
        return (tick + RESIDENTS.offset) % (2 * RESIDENTS.period) == 0;
    }
}
