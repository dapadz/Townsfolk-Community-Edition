package com.eli.townsfolk.village.work;

import com.eli.townsfolk.text.Text;
import net.minecraft.network.chat.Component;

/**
 * Maps time of day to activities. Individual exceptions and duty rotations are handled by the
 * resident routine.
 */
public final class Schedule {
    public static final int MORNING_START = 24000;
    public static final int WORK_START = 1000;
    public static final int BREAK_START = 6000;
    public static final int AFTERNOON_START = 8000;
    public static final int LEISURE_START = 11000;
    public static final int SLEEP_START = 13000;
    public static final int MIN_WORK_START = 0;
    public static final int MAX_WORK_END = 12000;

    private Schedule() {}

    public static Schedule.Activity at(long time, int count, int quantity) {
        int count2 = (int) Math.floorMod(time, 24000L);
        int count3 = breakStart(count, quantity);
        int count4 = breakEnd(count, quantity);
        if (count2 < count) {
            return Schedule.Activity.MORNING;
        } else if (count2 < count3) {
            return Schedule.Activity.WORK;
        } else if (count2 < count4) {
            return Schedule.Activity.BREAK;
        } else if (count2 < quantity) {
            return Schedule.Activity.WORK;
        } else {
            return count2 < SLEEP_START ? Schedule.Activity.LEISURE : Schedule.Activity.SLEEP;
        }
    }

    public static int remaining(long time, int count, int quantity) {
        int count2 = (int) Math.floorMod(time, 24000L);
        int count3 = breakStart(count, quantity);
        int[] counts =
                new int[] {count, count3, breakEnd(count, quantity), quantity, SLEEP_START, 24000};

        for (int count4 : counts) {
            if (count2 < count4) {
                return count4 - count2;
            }
        }

        return 24000 - count2 + count;
    }

    public static Schedule.Activity at(long time) {
        return at(time, WORK_START, LEISURE_START);
    }

    public static int remaining(long time) {
        return remaining(time, WORK_START, LEISURE_START);
    }

    public static int breakStart(int start, int end) {
        return (start + end) / 2;
    }

    public static int breakEnd(int start, int end) {
        return Math.min(end - 500, breakStart(start, end) + 2000);
    }

    public enum Activity {
        MORNING(Text.t("text.townsfolk.schedule.waking_up.a1d1fb")),
        WORK(Text.t("text.townsfolk.schedule.working.3b4dfc")),
        BREAK(Text.t("text.townsfolk.schedule.on_break.982c5d")),
        LEISURE(Text.t("text.townsfolk.schedule.relaxing.3cf6df")),
        SLEEP(Text.t("text.townsfolk.schedule.sleeping.dd43b5"));

        public final Component displayName;

        Activity(Component displayName) {
            this.displayName = displayName;
        }

        public boolean isSocial() {
            return this == MORNING || this == BREAK || this == LEISURE;
        }

        public boolean isAwake() {
            return this != SLEEP;
        }
    }
}
