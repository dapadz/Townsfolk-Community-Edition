package com.eli.townsfolk.village;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class VillageTaskTest {
    @Test
    void periodicWorkIsSpreadEvenForTheFirstVillage() {
        var tasks = VillageTask.values();
        for (long offset : new long[] {0, 37, 74}) {
            int[] counts = new int[tasks.length];
            int scans = 0;
            for (long tick = offset + 1; tick <= offset + 1200; tick++) {
                int due = 0;
                for (var task : tasks)
                    if (task.due(tick)) {
                        counts[task.ordinal()]++;
                        due++;
                    }
                assertTrue(due <= 1, "Overlapping village tasks at " + tick);
                if (VillageTask.rescanDue(tick)) {
                    assertTrue(VillageTask.RESIDENTS.due(tick));
                    scans++;
                }
            }
            assertEquals(6, scans);
            for (var task : tasks)
                assertEquals(1200 / task.period, counts[task.ordinal()], task.name());
        }
    }
}
