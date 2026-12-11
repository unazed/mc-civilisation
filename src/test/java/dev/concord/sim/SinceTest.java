package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SinceTest {
    @Test
    void neverToldIsNotJustTold() {
        Since s = new Since();
        // The sum that ran over: now less the least long there is.
        assertFalse(s.within(0, 1));
        assertFalse(s.within(1_000_000, 1));
        assertFalse(s.within(Long.MAX_VALUE, 1));
        assertTrue(s.due(0, 40));
        assertTrue(s.never());
    }

    @Test
    void toldStandsForItsTicksAndNoLonger() {
        Since s = new Since();
        s.mark(100);
        assertTrue(s.within(100, 1));
        assertTrue(s.within(101, 1));
        assertFalse(s.within(102, 1));
        assertFalse(s.due(139, 40));
        assertTrue(s.due(140, 40));
        assertEquals(7, s.ticks(107));
    }

    @Test
    void timeGoneBackwardsIsLongAgo() {
        Since s = new Since();
        s.mark(5000);
        assertFalse(s.within(10, 1));
        assertTrue(s.due(10, 40));
        s.clear();
        assertTrue(s.never());
    }
}
