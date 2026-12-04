package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlueFloodTest {
    private final Map<Long, FlueFlood.At> world = new HashMap<>();

    private static long c(int x, int y, int z) {
        return FlueGraph.pack(x, y, z);
    }

    /** A firebox with its mouth facing south (+z). */
    private void firebox(int x, int y, int z) {
        world.put(c(x, y, z), FlueFlood.At.firebox(c(x, y, z + 1)));
    }

    private void flue(int x, int y, int z) {
        world.put(c(x, y, z), FlueFlood.At.FLUE);
    }

    @Test
    void aChimneyOverAFireboxIsItsNetwork() {
        firebox(0, 0, 0);
        for (int y = 1; y <= 5; y++) flue(0, y, 0);
        FlueFlood.Found f = FlueFlood.from(c(0, 0, 0), world::get, new HashSet<>(), 512);
        assertEquals(5, f.flues().size());
        assertEquals(Map.of(c(0, 0, 0), c(0, 0, 1)), f.fires());
    }

    @Test
    void aFlueInFrontOfItsMouthDoesntJoin() {
        firebox(0, 0, 0);
        flue(0, 0, 1);
        assertTrue(FlueFlood.from(c(0, 0, 0), world::get, new HashSet<>(), 512).flues().isEmpty());
    }

    @Test
    void twoFireboxesOnOneChimneyAreOneNetworkWithTheSecondsOwnSideFlue() {
        // A and B side by side under a shared flue run; B has a flue on its far side that only B touches.
        firebox(0, 0, 0);
        firebox(2, 0, 0);
        flue(0, 1, 0);
        flue(1, 1, 0);
        flue(2, 1, 0);
        flue(3, 0, 0);
        flue(3, 1, 0); // the side flue's own way up: it meets the run again
        Set<Long> seen = new HashSet<>();
        // As the game builds them: each firebox in turn, the same seen.
        FlueFlood.Found a = FlueFlood.from(c(0, 0, 0), world::get, seen, 512);
        FlueFlood.Found b = FlueFlood.from(c(2, 0, 0), world::get, seen, 512);
        assertEquals(Set.of(c(0, 0, 0), c(2, 0, 0)), a.fires().keySet());
        assertEquals(5, a.flues().size());
        assertTrue(b.flues().isEmpty(), "the second firebox has nothing left for a network of its own");
    }

    @Test
    void aSideFlueOnlyTheSecondFireboxTouchesStillJoinsTheFirstsNetwork() {
        firebox(0, 0, 0);
        firebox(2, 0, 0);
        flue(0, 1, 0);
        flue(1, 1, 0);
        flue(2, 1, 0);
        flue(3, 0, 0); // touches nothing but B
        Set<Long> seen = new HashSet<>();
        FlueFlood.Found a = FlueFlood.from(c(0, 0, 0), world::get, seen, 512);
        assertTrue(a.flues().contains(c(3, 0, 0)));
        assertTrue(FlueFlood.from(c(2, 0, 0), world::get, seen, 512).flues().isEmpty());
    }

    @Test
    void itStopsAtItsLimit() {
        firebox(0, 0, 0);
        for (int y = 1; y <= 100; y++) flue(0, y, 0);
        assertEquals(10, FlueFlood.from(c(0, 0, 0), world::get, new HashSet<>(), 10).flues().size());
    }

    // Sides as bits: down 1, up 2, north 4, south 8, west 16, east 32.

    @Test
    void fluesJoinOnlyWhereBothAreOpenToEachOther() {
        // A firebox, a flue over it open down and up, and one above that: shut toward it, then open.
        firebox(0, 0, 0);
        world.put(c(0, 1, 0), FlueFlood.At.flue(1 | 2));
        world.put(c(0, 2, 0), FlueFlood.At.flue(2));
        assertEquals(Set.of(c(0, 1, 0)), FlueFlood.from(c(0, 0, 0), world::get, new HashSet<>(), 512).flues());
        world.put(c(0, 2, 0), FlueFlood.At.flue(1 | 2));
        assertEquals(2, FlueFlood.from(c(0, 0, 0), world::get, new HashSet<>(), 512).flues().size());
    }

    @Test
    void aFlueShutTowardTheFireboxDoesntJoinIt() {
        firebox(0, 0, 0);
        world.put(c(0, 1, 0), FlueFlood.At.flue(2));
        assertTrue(FlueFlood.from(c(0, 0, 0), world::get, new HashSet<>(), 512).flues().isEmpty());
        // Nor is a second firebox reached through a side shut toward it.
        world.put(c(0, 1, 0), FlueFlood.At.flue(1));
        firebox(1, 1, 0);
        assertEquals(Set.of(c(0, 0, 0)), FlueFlood.from(c(0, 0, 0), world::get, new HashSet<>(), 512).fires().keySet());
    }
}
