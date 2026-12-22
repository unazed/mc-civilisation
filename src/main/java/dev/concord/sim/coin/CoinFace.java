package dev.concord.sim.coin;

/**
 * What's struck on a coin: a level for each pixel of its round face, a character each, row by row
 * ({@link #CUT}, {@link #FLAT}, {@link #RAISED}). The metal gives the colours, so one face does for coins of
 * any metal. Always kept clean: {@link #SIZE} squared long, flat outside the round.
 */
public final class CoinFace {
    public static final int SIZE = 10, NAME = 24;
    public static final char CUT = '0', FLAT = '1', RAISED = '2';
    /** A face with nothing on it. */
    public static final String BLANK = String.valueOf(FLAT).repeat(SIZE * SIZE);

    private CoinFace() {
    }

    /** Whether a pixel's on the round face. */
    public static boolean inside(int x, int y) {
        if (x < 0 || y < 0 || x >= SIZE || y >= SIZE) return false;
        double r = SIZE / 2.0, dx = x + 0.5 - r, dy = y + 0.5 - r;
        return dx * dx + dy * dy <= r * r;
    }

    public static char at(String face, int x, int y) {
        return face.charAt(y * SIZE + x);
    }

    /** The face with a pixel set (and the one across from it, mirrored); as it was where that's off the round. */
    public static String set(String face, int x, int y, char level, boolean mirror) {
        if (!inside(x, y)) return face;
        char[] c = face.toCharArray();
        c[y * SIZE + x] = level;
        if (mirror) c[y * SIZE + SIZE - 1 - x] = level;
        return new String(c);
    }

    /** Whatever was sent or saved, as a face: blank if it's the wrong length, flat where it's no level or off the round. */
    public static String clean(String face) {
        if (face == null || face.length() != SIZE * SIZE) return BLANK;
        char[] c = face.toCharArray();
        for (int i = 0; i < c.length; i++) {
            if (c[i] < CUT || c[i] > RAISED || !inside(i % SIZE, i / SIZE)) c[i] = FLAT;
        }
        return new String(c);
    }
}
