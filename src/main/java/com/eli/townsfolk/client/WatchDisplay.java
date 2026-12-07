package com.eli.townsfolk.client;

import java.util.EnumSet;

/** Local display choices. Editing these never changes a guard's AI or another player's overlay. */
public enum WatchDisplay {
    PATH,
    POINTS,
    PLAN,
    PROBLEM,
    COORDS,
    COMPACT,
    LOW;
    private static final EnumSet<WatchDisplay> ENABLED = EnumSet.of(PATH, POINTS, PROBLEM);

    public boolean enabled() {
        return ENABLED.contains(this);
    }

    public void toggle() {
        if (!ENABLED.remove(this)) ENABLED.add(this);
    }

    public static void reset() {
        ENABLED.clear();
        ENABLED.addAll(EnumSet.of(PATH, POINTS, PROBLEM));
    }
}
