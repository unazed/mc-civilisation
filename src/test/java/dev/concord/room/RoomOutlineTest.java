package dev.concord.room;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoomOutlineTest {

    private static Set<Long> cells(int[]... ps) {
        Set<Long> s = new HashSet<>();
        for (int[] p : ps) s.add(RoomScanner.pack(p[0], p[1], p[2]));
        return s;
    }

    @Test
    void packRoundTripsNegatives() {
        long p = RoomScanner.pack(-1234567, -64, 7654321);
        assertEquals(-1234567, RoomScanner.unpackX(p));
        assertEquals(-64, RoomScanner.unpackY(p));
        assertEquals(7654321, RoomScanner.unpackZ(p));
    }

    @Test
    void singleCellHasTwelveEdges() {
        assertEquals(12, RoomOutline.edges(cells(new int[]{0, 0, 0})).size());
    }

    @Test
    void twoCellsInARowDropTheSeam() {
        // A 2 x 1 x 1 box: 4 long edges of 2 units each plus 8 short ones.
        List<RoomOutline.Edge> e = RoomOutline.edges(cells(new int[]{0, 0, 0}, new int[]{1, 0, 0}));
        assertEquals(16, e.size());
        for (RoomOutline.Edge edge : e) {
            assertTrue(!(edge.x() == 1 && edge.axis() != 0), "no edge across the seam at x = 1: " + edge);
        }
    }

    @Test
    void lShapeKeepsTheInsideCorner() {
        // Cells (0,0,0), (1,0,0), (0,0,1): the inside corner is the vertical edge at (1, 0, 1).
        List<RoomOutline.Edge> e = RoomOutline.edges(cells(new int[]{0, 0, 0}, new int[]{1, 0, 0}, new int[]{0, 0, 1}));
        assertTrue(e.contains(new RoomOutline.Edge(1, 0, 1, 1)));
    }
}
