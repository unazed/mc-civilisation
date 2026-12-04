package dev.concord.sim;

/**
 * A block's face as a 3 × 3 grid that picks one of the block's six sides, the way GregTech's wrench
 * does: the middle square (the middle half of the face each way) is the face itself, the strip along
 * an edge is the side that edge belongs to, and the four corners are the side opposite the face.
 * Strips go by where they are in the world, not by where the player stands: on any face the strip
 * towards the east is east, and the one towards the top is up.
 *
 * Sides are numbered as Minecraft numbers them: 0 down, 1 up, 2 north (−z), 3 south (+z), 4 west
 * (−x), 5 east (+x). Cells are numbered column + 3 × row: columns run along the face's first axis
 * (x, or z on a west or east face), rows along its second (y, or z on a top or bottom face), both
 * from the low end.
 */
public final class Grid3 {
    public static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
    /** How far in from an edge its strip reaches (of a block). */
    public static final double STRIP = 0.25;
    /** The middle cell: the face itself. */
    public static final int MIDDLE = 4;

    private Grid3() {
    }

    /** A side's axis: 0 x, 1 y, 2 z. */
    public static int axis(int side) {
        return side < 2 ? 1 : side < 4 ? 2 : 0;
    }

    /** The side at an axis's low end, or its high end. */
    public static int side(int axis, boolean high) {
        int low = axis == 0 ? WEST : axis == 1 ? DOWN : NORTH;
        return high ? low + 1 : low;
    }

    public static int opposite(int side) {
        return side ^ 1;
    }

    /** The axis a face's columns run along. */
    public static int columns(int face) {
        return axis(face) == 0 ? 2 : 0;
    }

    /** The axis a face's rows run along. */
    public static int rows(int face) {
        return axis(face) == 1 ? 2 : 1;
    }

    /** Which third a place along an edge (0 to 1) falls in: 0 the low strip, 1 the middle, 2 the high strip. */
    public static int band(double along) {
        return along < STRIP ? 0 : along > 1 - STRIP ? 2 : 1;
    }

    /** Where a band starts (0, 1, 2), or with 3, where the last one ends. */
    public static double edge(int band) {
        return band <= 0 ? 0 : band == 1 ? STRIP : band == 2 ? 1 - STRIP : 1;
    }

    /** The cell a point on a face is in; the point is measured from the block's low corner. */
    public static int cell(int face, double x, double y, double z) {
        double[] at = {x, y, z};
        return band(at[columns(face)]) + 3 * band(at[rows(face)]);
    }

    /** The side a cell of a face picks. */
    public static int side(int face, int cell) {
        int column = cell % 3, row = cell / 3;
        if (column == 1 && row == 1) return face;
        if (column != 1 && row != 1) return opposite(face);
        return column != 1 ? side(columns(face), column == 2) : side(rows(face), row == 2);
    }

    /** The side picked by a hit on a face; the point is measured from the block's low corner. */
    public static int side(int face, double x, double y, double z) {
        return side(face, cell(face, x, y, z));
    }

    /** The cells of a face that pick a side: one, or all four corners for the side opposite the face. */
    public static int[] cells(int face, int side) {
        int[] found = new int[4];
        int n = 0;
        for (int cell = 0; cell < 9; cell++) {
            if (side(face, cell) == side) found[n++] = cell;
        }
        return java.util.Arrays.copyOf(found, n);
    }

    /** A point of a face's plane, from the block's low corner: so far along its columns and rows, at a depth along its own axis. */
    public static double[] point(int face, double column, double row, double depth) {
        double[] at = new double[3];
        at[axis(face)] = depth;
        at[columns(face)] = column;
        at[rows(face)] = row;
        return at;
    }
}
