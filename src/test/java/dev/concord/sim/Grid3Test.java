package dev.concord.sim;

import org.junit.jupiter.api.Test;

import static dev.concord.sim.Grid3.DOWN;
import static dev.concord.sim.Grid3.EAST;
import static dev.concord.sim.Grid3.NORTH;
import static dev.concord.sim.Grid3.SOUTH;
import static dev.concord.sim.Grid3.UP;
import static dev.concord.sim.Grid3.WEST;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class Grid3Test {
    /** A point on a face of the unit block: the face's own coordinate is pinned, the others as given. */
    private static int hit(int face, double x, double y, double z) {
        double[] at = {x, y, z};
        at[Grid3.axis(face)] = face % 2;
        return Grid3.side(face, at[0], at[1], at[2]);
    }

    @Test
    void theMiddleIsTheFaceItself() {
        for (int face = 0; face < 6; face++) {
            assertEquals(face, hit(face, 0.5, 0.5, 0.5));
            assertEquals(face, hit(face, 0.3, 0.7, 0.3));
        }
    }

    @Test
    void theCornersAreTheSideBehind() {
        for (int face = 0; face < 6; face++) {
            for (double a : new double[]{0.1, 0.9}) {
                for (double b : new double[]{0.1, 0.9}) {
                    for (double c : new double[]{0.1, 0.9}) {
                        assertEquals(Grid3.opposite(face), hit(face, a, b, c), "face " + face);
                    }
                }
            }
        }
    }

    @Test
    void stripsGoByTheWorldOnEveryFace() {
        // Each side face: the top strip is up, the bottom down, and the others whichever way they lie.
        for (int face : new int[]{NORTH, SOUTH}) {
            assertEquals(UP, hit(face, 0.5, 0.9, 0.5));
            assertEquals(DOWN, hit(face, 0.5, 0.1, 0.5));
            assertEquals(WEST, hit(face, 0.1, 0.5, 0.5));
            assertEquals(EAST, hit(face, 0.9, 0.5, 0.5));
        }
        for (int face : new int[]{WEST, EAST}) {
            assertEquals(UP, hit(face, 0.5, 0.9, 0.5));
            assertEquals(DOWN, hit(face, 0.5, 0.1, 0.5));
            assertEquals(NORTH, hit(face, 0.5, 0.5, 0.1));
            assertEquals(SOUTH, hit(face, 0.5, 0.5, 0.9));
        }
        // The top and the bottom: by compass, wherever the player stands.
        for (int face : new int[]{UP, DOWN}) {
            assertEquals(NORTH, hit(face, 0.5, 0.5, 0.1));
            assertEquals(SOUTH, hit(face, 0.5, 0.5, 0.9));
            assertEquals(WEST, hit(face, 0.1, 0.5, 0.5));
            assertEquals(EAST, hit(face, 0.9, 0.5, 0.5));
        }
    }

    @Test
    void theStripsAreAQuarterWide() {
        assertEquals(WEST, hit(NORTH, 0.24, 0.5, 0));
        assertEquals(NORTH, hit(NORTH, 0.25, 0.5, 0));
        assertEquals(NORTH, hit(NORTH, 0.75, 0.5, 0));
        assertEquals(EAST, hit(NORTH, 0.76, 0.5, 0));
        // A hit a hair outside the block (rounding) still lands in the edge strips.
        assertEquals(WEST, hit(NORTH, -1e-7, 0.5, 0));
        assertEquals(EAST, hit(NORTH, 1 + 1e-7, 0.5, 0));
    }

    @Test
    void everyFaceReachesEverySide() {
        for (int face = 0; face < 6; face++) {
            int cells = 0;
            for (int side = 0; side < 6; side++) {
                int[] found = Grid3.cells(face, side);
                assertEquals(side == Grid3.opposite(face) ? 4 : 1, found.length, "face " + face + " side " + side);
                for (int cell : found) assertEquals(side, Grid3.side(face, cell));
                cells += found.length;
            }
            assertEquals(9, cells);
            assertArrayEquals(new int[]{Grid3.MIDDLE}, Grid3.cells(face, face));
            assertArrayEquals(new int[]{0, 2, 6, 8}, Grid3.cells(face, Grid3.opposite(face)));
        }
    }

    @Test
    void aCellsMiddleIsBackInThatCell() {
        for (int face = 0; face < 6; face++) {
            for (int cell = 0; cell < 9; cell++) {
                double column = (Grid3.edge(cell % 3) + Grid3.edge(cell % 3 + 1)) / 2;
                double row = (Grid3.edge(cell / 3) + Grid3.edge(cell / 3 + 1)) / 2;
                double[] at = Grid3.point(face, column, row, face % 2);
                assertEquals(cell, Grid3.cell(face, at[0], at[1], at[2]));
                assertEquals(face % 2, at[Grid3.axis(face)], 0);
            }
        }
    }
}
