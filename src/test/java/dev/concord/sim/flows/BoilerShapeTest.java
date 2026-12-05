package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoilerShapeTest {
    private static long c(int x, int y, int z) {
        return Cells.pack(x, y, z);
    }

    private static BoilerShape.Found find(Map<Long, BoilerShape.Part> world) {
        return BoilerShape.find(c(0, 0, 0), q -> world.getOrDefault(q, BoilerShape.Part.NONE));
    }

    /** A front at the origin, a 3 × 2 × 2 drum of plate behind it (z 1..3), a feed, a steam valve and a safety valve on it. */
    private static Map<Long, BoilerShape.Part> drum() {
        Map<Long, BoilerShape.Part> w = new HashMap<>();
        w.put(c(0, 0, 0), BoilerShape.Part.FRONT);
        for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) for (int z = 1; z <= 3; z++) w.put(c(x, y, z), BoilerShape.Part.SHELL);
        w.put(c(0, 2, 2), BoilerShape.Part.STEAM);
        w.put(c(1, 2, 2), BoilerShape.Part.SAFETY);
        w.put(c(2, 0, 3), BoilerShape.Part.FEED);
        return w;
    }

    @Test
    void aWholeDrumIsEveryJoinedBlock() {
        BoilerShape.Found f = find(drum());
        assertTrue(f.formed());
        assertTrue(f.problems().isEmpty(), f.problems().toString());
        assertEquals(1 + 12 + 3, f.shell().size());
        assertEquals(1, f.feeds().size());
        assertEquals(1, f.steam().size());
        assertEquals(1, f.safety().size());
        assertArrayEquals(new int[]{1 + 6 + 1, 6, 2}, f.layers());
        assertEquals(0, f.lowest());
    }

    @Test
    void plateNotJoinedFaceToFaceIsntIt() {
        Map<Long, BoilerShape.Part> w = drum();
        w.put(c(5, 0, 0), BoilerShape.Part.SHELL); // apart
        w.put(c(2, 1, 4), BoilerShape.Part.SHELL); // only a corner on the drum
        assertEquals(16, find(w).shell().size());
    }

    @Test
    void missingPartsAreWarningsNotFatal() {
        Map<Long, BoilerShape.Part> w = drum();
        w.put(c(1, 2, 2), BoilerShape.Part.NONE);
        w.put(c(2, 0, 3), BoilerShape.Part.NONE);
        BoilerShape.Found f = find(w);
        assertTrue(f.formed());
        assertTrue(f.problems().contains("no_safety"));
        assertTrue(f.problems().contains("no_feed"));
        assertFalse(f.problems().contains("no_steam"));
    }

    @Test
    void tooBigIsNoBoiler() {
        Map<Long, BoilerShape.Part> w = drum();
        for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) for (int z = 4; z <= 8; z++) w.put(c(x, y, z), BoilerShape.Part.SHELL);
        BoilerShape.Found f = find(w);
        assertFalse(f.formed());
        assertTrue(f.problems().get(0).startsWith("too_big:"), f.problems().toString());
    }

    @Test
    void aShellJoiningTwoFrontsIsNeithers() {
        Map<Long, BoilerShape.Part> w = drum();
        w.put(c(1, 0, 0), BoilerShape.Part.FRONT);
        assertFalse(find(w).formed());
    }

    @Test
    void itReachesOnlySoFar() {
        Map<Long, BoilerShape.Part> w = new HashMap<>();
        w.put(c(0, 0, 0), BoilerShape.Part.FRONT);
        for (int z = 1; z <= 12; z++) w.put(c(0, 0, z), BoilerShape.Part.SHELL);
        assertEquals(1 + BoilerShape.REACH, find(w).shell().size());
    }
}
