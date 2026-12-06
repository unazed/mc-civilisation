package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

class VesselsTest {
    private static long c(int x, int y, int z) {
        return Cells.pack(x, y, z);
    }

    private static Set<Long> box(int x0, int y0, int z0, int w, int h, int d) {
        Set<Long> out = new HashSet<>();
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) for (int z = 0; z < d; z++) out.add(c(x0 + x, y0 + y, z0 + z));
        return out;
    }

    @Test
    void aBoxOfTanksIsOneVesselWithItsWholeFloor() {
        Map<Long, Vessels.Vessel> v = Vessels.of(box(-1, 5, 2, 3, 2, 3));
        Vessels.Vessel one = v.get(c(1, 6, 4));
        assertSame(one, v.get(c(-1, 5, 2)));
        assertEquals(c(-1, 5, 2), one.key());
        assertEquals(9, one.area());
        assertEquals(2, one.height());
        assertEquals(18, one.volume());
    }

    @Test
    void aStackIsAColumnKeyedByItsFloor() {
        Map<Long, Vessels.Vessel> v = Vessels.of(box(0, 0, 0, 1, 3, 1));
        assertEquals(c(0, 0, 0), v.get(c(0, 2, 0)).key());
        assertEquals(1, v.get(c(0, 2, 0)).area());
    }

    @Test
    void anLShapeFallsBackToColumns() {
        Set<Long> l = box(0, 0, 0, 2, 2, 1);
        l.add(c(0, 0, 1));
        Map<Long, Vessels.Vessel> v = Vessels.of(l);
        assertSame(v.get(c(0, 0, 0)), v.get(c(0, 1, 0)));
        assertNotSame(v.get(c(0, 0, 0)), v.get(c(1, 0, 0)));
        assertNotSame(v.get(c(0, 0, 0)), v.get(c(0, 0, 1)));
        assertEquals(1, v.get(c(1, 1, 0)).area());
        // In a column, joined up and down only.
        assertEquals(2, Vessels.joined(v, c(0, 0, 0)));
    }

    @Test
    void aBoxCellIsJoinedTowardTheRestOfTheBox() {
        Map<Long, Vessels.Vessel> v = Vessels.of(box(0, 0, 0, 2, 1, 2));
        // At the north-west corner: joined south (8) and east (32).
        assertEquals(8 | 32, Vessels.joined(v, c(0, 0, 0)));
    }

    @Test
    void itFillsALayerAtATime() {
        Vessels.Vessel v = Vessels.of(box(0, 0, 0, 2, 2, 1)).get(c(0, 0, 0));
        assertArrayEquals(new double[]{1000, 1000, 250, 250}, Vessels.fill(v.cells(), 2500, 1000), 1e-9);
        assertArrayEquals(new double[]{1000, 1000, 1000, 1000}, Vessels.fill(v.cells(), 9000, 1000), 1e-9);
    }
}
