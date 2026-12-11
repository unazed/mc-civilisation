package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TimedTest {
    @Test
    void itLooksAgainOnlyOnceStaleAndHandsTheLookWhatWasThere() {
        Timed<String> t = new Timed<>(40);
        int[] looks = new int[1];
        assertEquals("a1", t.get("overworld", 7, 100, was -> "a" + ++looks[0]));
        assertEquals("a1", t.get("overworld", 7, 139, was -> "a" + ++looks[0]));
        assertEquals("a1+", t.get("overworld", 7, 140, was -> was + "+")); // stale: looked again, given the last
        assertEquals("b", t.get("nether", 7, 100, was -> was == null ? "b" : "not its own")); // another dimension's is another
    }

    @Test
    void aChangeNearForgetsOnlyThoseItPicks() {
        Timed<String> t = new Timed<>(40);
        t.get("overworld", 1, 0, was -> "one");
        t.get("overworld", 2, 0, was -> "two");
        t.get("nether", 1, 0, was -> "other");
        t.forgetIf("overworld", p -> p == 1);
        assertEquals("again", t.get("overworld", 1, 1, was -> was == null ? "again" : was));
        assertEquals("two", t.get("overworld", 2, 1, was -> "looked"));
        assertEquals("other", t.get("nether", 1, 1, was -> "looked"));
        Timed.clearAll();
        assertEquals("looked", t.get("overworld", 2, 2, was -> "looked"));
    }
}
