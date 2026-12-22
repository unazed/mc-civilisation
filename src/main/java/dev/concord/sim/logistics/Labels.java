package dev.concord.sim.logistics;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the label of a line on a graph goes: beside one of its stretches (above or below one that runs
 * across, right or left of one that runs down), the longest first, from its middle out to its ends: the
 * first spot clear of everything there already. With none clear, the one that covers least, a line
 * before a box or another label.
 */
public final class Labels {
    /** How much worse it is to cover a box or a label than a line. */
    private static final int SOLID = 20;
    private static final int H = 10, GAP = 2;

    private Labels() {
    }

    /** Something there already. solid: a box or a label (else a line). */
    public record Taken(int x, int y, int w, int h, boolean solid) {
        int covered(int ax, int ay, int aw, int ah) {
            int over = Math.max(0, Math.min(x + w, ax + aw) - Math.max(x, ax)) * Math.max(0, Math.min(y + h, ay + ah) - Math.max(y, ay));
            return solid ? over * SOLID : over;
        }
    }

    /** A line's stretches as things there already, a pixel's room round them. */
    public static List<Taken> line(int[] xs, int[] ys) {
        List<Taken> out = new ArrayList<>();
        for (int i = 0; i + 1 < xs.length; i++) {
            out.add(new Taken(Math.min(xs[i], xs[i + 1]) - 1, Math.min(ys[i], ys[i + 1]) - 1,
                    Math.abs(xs[i + 1] - xs[i]) + 3, Math.abs(ys[i + 1] - ys[i]) + 3, false));
        }
        return out;
    }

    /** {x, y} of a label so wide (and 10 tall) on the line with these corners. */
    public static int[] place(int w, int[] xs, int[] ys, List<Taken> taken) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i + 1 < xs.length; i++) order.add(i);
        order.sort((a, b) -> length(xs, ys, b) - length(xs, ys, a));
        int[] best = null;
        long least = Long.MAX_VALUE;
        for (int i : order) {
            for (int part : new int[]{6, 5, 7, 4, 8, 3, 9, 2, 10, 1, 11}) {
                int mx = xs[i] + (xs[i + 1] - xs[i]) * part / 12, my = ys[i] + (ys[i + 1] - ys[i]) * part / 12;
                int[][] spots = ys[i] == ys[i + 1]
                        ? new int[][]{{mx - w / 2, my - H - GAP}, {mx - w / 2, my + GAP + 1}}
                        : new int[][]{{mx + GAP + 1, my - H / 2}, {mx - w - GAP, my - H / 2}};
                for (int[] spot : spots) {
                    long covers = 0;
                    for (Taken t : taken) covers += t.covered(spot[0], spot[1], w, H);
                    if (covers == 0) return spot;
                    if (covers < least) {
                        least = covers;
                        best = spot;
                    }
                }
            }
        }
        return best;
    }

    /** How far a point is from a line with these corners (pixels, across or down whichever is more). */
    public static int distance(int[] xs, int[] ys, double x, double y) {
        double least = Double.MAX_VALUE;
        for (int i = 0; i + 1 < xs.length; i++) {
            double dx = Math.max(0, Math.max(Math.min(xs[i], xs[i + 1]) - x, x - Math.max(xs[i], xs[i + 1]) - 1));
            double dy = Math.max(0, Math.max(Math.min(ys[i], ys[i + 1]) - y, y - Math.max(ys[i], ys[i + 1]) - 1));
            least = Math.min(least, Math.max(dx, dy));
        }
        return (int) Math.ceil(least);
    }

    private static int length(int[] xs, int[] ys, int i) {
        return Math.abs(xs[i + 1] - xs[i]) + Math.abs(ys[i + 1] - ys[i]);
    }
}
