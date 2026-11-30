package dev.concord.room;

import dev.concord.room.RoomScanner.Cell;
import dev.concord.room.RoomScanner.Outcome;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RoomScannerTest {

    /** A tiny world: everything is OPEN unless set, and y outside 0..15 is VOID. */
    private static final class Grid implements RoomScanner.CellQuery {
        final Map<Long, Cell> cells = new HashMap<>();

        void set(int x, int y, int z, Cell c) {
            cells.put(RoomScanner.pack(x, y, z), c);
        }

        /** Hollow box: walls on every face of [x0..x1] x [y0..y1] x [z0..z1], air inside. */
        void box(int x0, int y0, int z0, int x1, int y1, int z1) {
            for (int x = x0; x <= x1; x++)
                for (int y = y0; y <= y1; y++)
                    for (int z = z0; z <= z1; z++) {
                        boolean shell = x == x0 || x == x1 || y == y0 || y == y1 || z == z0 || z == z1;
                        set(x, y, z, shell ? Cell.WALL : Cell.OPEN);
                    }
        }

        @Override
        public Cell at(int x, int y, int z) {
            if (y < 0 || y > 15) return Cell.VOID;
            return cells.getOrDefault(RoomScanner.pack(x, y, z), Cell.OPEN);
        }
    }

    @Test
    void closedRoomWithDoorIsEnclosed() {
        Grid g = new Grid();
        g.box(0, 1, 0, 4, 4, 4);          // interior 3 x 2 x 3 = 18
        g.set(0, 2, 2, Cell.DOOR);
        var r = RoomScanner.scan(g, 2, 2, 2, 4096);
        assertEquals(Outcome.ENCLOSED, r.outcome());
        assertEquals(18, r.volume());
        assertEquals(1, r.doors());
    }

    @Test
    void roomWithoutDoorIsRejected() {
        Grid g = new Grid();
        g.box(0, 1, 0, 4, 4, 4);
        assertEquals(Outcome.NO_DOOR, RoomScanner.scan(g, 2, 2, 2, 4096).outcome());
    }

    @Test
    void holeInWallLeaks() {
        Grid g = new Grid();
        g.box(0, 1, 0, 4, 4, 4);
        g.set(0, 2, 2, Cell.DOOR);
        g.set(4, 2, 2, Cell.OPEN);        // missing wall block
        assertEquals(Outcome.LEAKS, RoomScanner.scan(g, 2, 2, 2, 4096).outcome());
    }

    @Test
    void roofOpenToVoidLeaks() {
        Grid g = new Grid();
        g.box(0, 10, 0, 4, 15, 4);
        g.set(0, 12, 2, Cell.DOOR);
        g.set(2, 15, 2, Cell.OPEN);       // hole in the roof at the build limit
        assertEquals(Outcome.LEAKS, RoomScanner.scan(g, 2, 12, 2, 4096).outcome());
    }

    @Test
    void startingInsideAWallHasNoSpace() {
        Grid g = new Grid();
        g.box(0, 1, 0, 4, 4, 4);
        assertEquals(Outcome.NO_SPACE, RoomScanner.scan(g, 0, 2, 2, 4096).outcome());
    }

    @Test
    void negativeCoordinatesWork() {
        Grid g = new Grid();
        g.box(-10, 1, -10, -6, 4, -6);
        g.set(-10, 2, -8, Cell.DOOR);
        assertEquals(Outcome.ENCLOSED, RoomScanner.scan(g, -8, 2, -8, 4096).outcome());
    }

    @Test
    void holeToTheSkyLeaks() {
        Grid g = new Grid();
        g.box(0, 1, 0, 4, 4, 4);
        g.set(0, 2, 2, Cell.DOOR);
        g.set(4, 2, 2, Cell.OPEN);
        g.set(5, 2, 2, Cell.SKY);
        g.set(5, 1, 2, Cell.WALL);
        assertEquals(Outcome.LEAKS, RoomScanner.scan(g, 2, 2, 2, 4096).outcome());
    }

    @Test
    void hugeEnclosedSpaceIsTooBig() {
        Grid g = new Grid();
        g.box(0, 1, 0, 30, 14, 30);       // a closed cave: 29 x 12 x 29 inside
        g.set(0, 2, 2, Cell.DOOR);
        assertEquals(Outcome.TOO_BIG, RoomScanner.scan(g, 2, 2, 2, 4096).outcome());
    }
}
