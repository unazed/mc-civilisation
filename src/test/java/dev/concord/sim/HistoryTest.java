package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HistoryTest {
    private static float[] v(float x) {
        float[] a = new float[History.STATS];
        java.util.Arrays.fill(a, x);
        return a;
    }

    @Test
    void hoursRollAndSkippedHoursAreBlank() {
        History h = new History(30);
        h.startHour(100);
        History.Track t = h.track("wheat", 4, 10);
        h.putHour(t, v(1));
        h.startHour(101);
        h.putHour(t, v(2));
        h.startHour(104); // 102 and 103 skipped
        h.putHour(t, v(5));
        float[] out = h.hours("wheat");
        int last = History.HOURS - 1;
        assertEquals(5, out[last * History.STATS], 1e-6);
        assertTrue(Float.isNaN(out[(last - 1) * History.STATS]));
        assertTrue(Float.isNaN(out[(last - 2) * History.STATS]));
        assertEquals(2, out[(last - 3) * History.STATS], 1e-6);
        assertEquals(1, out[(last - 4) * History.STATS], 1e-6);
    }

    @Test
    void aWeekLaterOldHoursAreGone() {
        History h = new History(30);
        h.startHour(0);
        History.Track t = h.track("wheat", 0, 10);
        h.putHour(t, v(1));
        h.startHour(History.HOURS);
        float[] out = h.hours("wheat");
        for (int i = 0; i < History.HOURS; i++) assertTrue(Float.isNaN(out[i * History.STATS]));
        assertTrue(!h.startHour(5)); // going back is ignored
    }

    @Test
    void daysKeepTheConfiguredLength() {
        History h = new History(3);
        History.Track t = null;
        for (int d = 0; d < 5; d++) {
            h.startDay(d);
            if (t == null) t = h.track("wheat", d, 10);
            h.putDay(t, v(d));
        }
        float[] out = h.dayValues("wheat");
        assertEquals(3 * History.STATS, out.length);
        assertEquals(2, out[0], 1e-6);
        assertEquals(4, out[2 * History.STATS], 1e-6);
    }

    @Test
    void capAndPrune() {
        History h = new History(3);
        assertTrue(h.track("a", 0, 1) != null);
        assertTrue(h.track("b", 0, 1) == null);
        h.prune(10);
        assertTrue(h.tracks.isEmpty());
    }

    @Test
    void dayMeanAveragesItsHours() {
        History h = new History(30);
        History.Track t = null;
        for (long hr = 48; hr < 72; hr++) {
            h.startHour(hr);
            if (t == null) t = h.track("carrot", 2, 10);
            h.putHour(t, v(hr < 60 ? 0 : 10)); // half the day empty, half at 10
        }
        assertEquals(5, h.dayMean("carrot", 2)[History.STOCK], 1e-6);
        assertTrue(h.dayMean("carrot", 1) == null);
    }

    @Test
    void clearingForgetsItemsButKeepsTheClock() {
        History h = new History(30);
        h.startHour(100);
        h.putHour(h.track("wheat", 4, 10), v(1));
        h.putHour(h.track("bread", 4, 10), v(2));
        assertTrue(h.clear("wheat"));
        assertTrue(!h.clear("wheat"));
        assertEquals(1, h.tracks.size());
        assertEquals(1, h.clear());
        assertEquals(0, h.tracks.size());
        assertTrue(!h.startHour(100)); // the same hour isn't sampled twice
        assertTrue(h.startHour(101));
        h.putHour(h.track("wheat", 4, 10), v(3));
        assertEquals(3, h.hours("wheat")[(History.HOURS - 1) * History.STATS], 1e-6);
    }
}
