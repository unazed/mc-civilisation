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

    private static BoilerShape.Found find(Map<Long, BoilerShape.Part> world, long front) {
        return BoilerShape.find(front, q -> world.getOrDefault(q, BoilerShape.Part.NONE));
    }

    /** A hollow box of plate from (0,0,0) to (x,y,z) inclusive. */
    private static Map<Long, BoilerShape.Part> box(int x, int y, int z) {
        Map<Long, BoilerShape.Part> w = new HashMap<>();
        for (int i = 0; i <= x; i++) for (int j = 0; j <= y; j++) for (int k = 0; k <= z; k++) {
            if (i == 0 || j == 0 || k == 0 || i == x || j == y || k == z) w.put(c(i, j, k), BoilerShape.Part.SHELL);
        }
        return w;
    }

    /** A 4 × 3 × 3 box (2 × 1 × 1 inside), its front on the near face, a feed low, a steam and a safety valve on top. */
    private static Map<Long, BoilerShape.Part> drum() {
        Map<Long, BoilerShape.Part> w = box(3, 2, 2);
        w.put(c(1, 1, 0), BoilerShape.Part.FRONT);
        w.put(c(3, 1, 1), BoilerShape.Part.FEED);
        w.put(c(1, 2, 1), BoilerShape.Part.STEAM);
        w.put(c(2, 2, 1), BoilerShape.Part.SAFETY);
        return w;
    }

    @Test
    void aSealedBoxIsABoilerWithItsHollowInside() {
        BoilerShape.Found f = find(drum(), c(1, 1, 0));
        assertTrue(f.formed(), f.problems().toString());
        assertTrue(f.problems().isEmpty(), f.problems().toString());
        assertEquals(4 * 3 * 3 - 2, f.shell().size());
        assertEquals(2, f.inside().size());
        assertTrue(f.inside().contains(c(1, 1, 1)) && f.inside().contains(c(2, 1, 1)));
        assertArrayEquals(new int[]{2}, f.layers());
        assertEquals(1, f.lowest());
        assertEquals(1, f.feeds().size());
    }

    @Test
    void aHoleAnywhereUnsealsIt() {
        Map<Long, BoilerShape.Part> w = drum();
        w.remove(c(2, 0, 1)); // the floor under the hollow
        BoilerShape.Found f = find(w, c(1, 1, 0));
        assertFalse(f.formed());
        assertTrue(f.problems().contains("not_sealed"), f.problems().toString());
    }

    @Test
    void plugginAHoleWithAnythingElseDoesntSealIt() {
        Map<Long, BoilerShape.Part> w = drum();
        w.put(c(2, 0, 1), BoilerShape.Part.OTHER);
        assertTrue(find(w, c(1, 1, 0)).problems().contains("not_sealed"));
    }

    @Test
    void solidPlateHasNoHollow() {
        Map<Long, BoilerShape.Part> w = drum();
        w.put(c(1, 1, 1), BoilerShape.Part.SHELL);
        w.put(c(2, 1, 1), BoilerShape.Part.SHELL);
        assertTrue(find(w, c(1, 1, 0)).problems().contains("not_sealed"));
    }

    @Test
    void somethingSolidInsideIsNoBoiler() {
        Map<Long, BoilerShape.Part> w = drum();
        w.put(c(2, 1, 1), BoilerShape.Part.OTHER);
        BoilerShape.Found f = find(w, c(1, 1, 0));
        assertFalse(f.formed());
        assertTrue(f.problems().contains("filled"));
    }

    @Test
    void anyShapeThatSealsWorks() {
        // An L: a 3 × 3 × 3 box and another beside it sharing a wall with an opening through it.
        Map<Long, BoilerShape.Part> w = box(2, 2, 2);
        Map<Long, BoilerShape.Part> b = box(2, 2, 2);
        b.forEach((k, v) -> w.put(c(Cells.x(k) + 2, Cells.y(k), Cells.z(k)), v));
        w.remove(c(2, 1, 1)); // the shared wall's middle: one hollow of three
        w.put(c(1, 1, 0), BoilerShape.Part.FRONT);
        BoilerShape.Found f = find(w, c(1, 1, 0));
        assertEquals(3, f.inside().size(), f.problems().toString());
        assertFalse(f.problems().contains("not_sealed"));
    }

    @Test
    void tooBigIsNoBoiler() {
        Map<Long, BoilerShape.Part> w = box(5, 3, 5); // 4 × 2 × 4 = 32 inside: the most
        w.put(c(1, 1, 0), BoilerShape.Part.FRONT);
        assertEquals(32, find(w, c(1, 1, 0)).inside().size());
        assertTrue(find(w, c(1, 1, 0)).formed());
        Map<Long, BoilerShape.Part> v = box(5, 4, 5); // 4 × 3 × 4 = 48
        v.put(c(1, 1, 0), BoilerShape.Part.FRONT);
        BoilerShape.Found f = find(v, c(1, 1, 0));
        assertFalse(f.formed());
        assertTrue(f.problems().get(0).startsWith("too_big:48"), f.problems().toString());
    }

    @Test
    void aShellJoiningTwoFrontsIsNeithers() {
        Map<Long, BoilerShape.Part> w = drum();
        w.put(c(2, 1, 0), BoilerShape.Part.FRONT);
        assertFalse(find(w, c(1, 1, 0)).formed());
    }
}
