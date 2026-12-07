package com.eli.townsfolk.server;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class TickHistoryTest {
    @Test
    void timeWindowsKeepTheActualPeakAndItsOwnSectionCosts() {
        var ticks = new TickHistory();
        var times = new long[TickMonitor.KEYS.length];
        long end = 100 * TickHistory.SECOND;
        for (int i = 1; i <= 200; i++) {
            times[1] = i == 83 ? 8_000_000 : 1_000_000;
            ticks.push(end - (200 - i) * 50_000_000L, i == 83 ? 49_000_000 : 10_000_000, times);
        }
        var snapshot = ticks.summary(end, 10 * TickHistory.SECOND);
        assertEquals(20, snapshot.getDouble("tps"), .001);
        assertEquals(10.195, snapshot.getDouble("mean"), .0001);
        assertEquals(10, snapshot.getDouble("p95"));
        assertEquals(49, snapshot.getDouble("peak"));
        assertEquals(8, snapshot.getDouble("peak_navigation"));
        assertEquals(49000, snapshot.getIntArray("graph")[54]);
        assertEquals(
                0, ticks.summary(end + TickHistory.MINUTE, TickHistory.MINUTE).getInt("samples"));
    }

    @Test
    void ringDoesNotRetainOldTicksOrTimeOutsideTheWindow() {
        var ticks = new TickHistory();
        var costs = new long[TickMonitor.KEYS.length];
        for (int i = 0; i < 5000; i++)
            ticks.push(i * 50_000_000L, i < 3000 ? 90_000_000 : 1_000_000, costs);
        var report = ticks.summary(4999 * 50_000_000L, TickHistory.MINUTE);
        assertEquals(1200, report.getInt("samples"));
        assertEquals(1, report.getDouble("peak"));
    }

    @Test
    void stallAcrossRecordingDeadlineKeepsEarlySamplesAndRealElapsedTime() {
        var recording = new TickHistory();
        var costs = new long[TickMonitor.KEYS.length];
        for (int i = 1; i <= 1100; i++) recording.push(i * 50_000_000L, 10_000_000, costs);
        recording.push(75 * TickHistory.SECOND, 20 * TickHistory.SECOND, costs);
        var report = recording.recorded(TickHistory.MINUTE);
        assertEquals(1101, report.getInt("samples"));
        assertEquals(1101 / 75d, report.getDouble("tps"), .001);
        assertEquals(20000, report.getDouble("peak"));
        assertEquals(10000, report.getIntArray("graph")[0]);
        assertEquals(20000000, report.getIntArray("graph")[59]);
    }
}
