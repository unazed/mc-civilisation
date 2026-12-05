package dev.concord.sim.kinetics;

import dev.concord.sim.flows.Cells;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongFunction;

/**
 * Which blocks make a steam engine (the owner's design, 2026-12-05): one to MOST engine beds in a row
 * along their shaft, each with one cylinder, either standing on it (vertical) or lying beside it
 * across the shaft beyond a crosshead guide (horizontal, a mill engine); a flywheel at either end of
 * the row if it has one, and a governor on any cylinder if it has one. A bed without its cylinder,
 * or more beds than MOST in a row, isn't an engine. The lead is the first bed along the axis: it
 * keeps the engine. Pure, tested; the game says what stands where (beds of the row's axis only).
 */
public final class EngineShape {
    private EngineShape() {
    }

    public static final int MOST = 4;

    public enum Part { NONE, BED, SMALL, LARGE, GUIDE, FLYWHEEL, GOVERNOR }

    /** A cylinder: where it stands, its size, and whether it lies across the shaft (beyond a guide). */
    public record Cylinder(long cell, SteamEngine.Size size, boolean horizontal) {
    }

    /** What an engine's made of (cells as {@link Cells#pack}), beds in order along the axis; and what's wrong with it, fatal first. */
    public record Found(List<Long> beds, List<Cylinder> cylinders, List<Long> guides, Long flywheel, Long governor, List<String> problems) {
        public boolean formed() {
            return problems.stream().noneMatch(EngineShape::fatal);
        }

        public long lead() {
            return beds.get(0);
        }
    }

    public static boolean fatal(String problem) {
        return problem.equals("too_long") || problem.equals("no_cylinder");
    }

    /**
     * From any bed of the row, its shaft along an axis (0: x, 2: z). The row runs both ways from it
     * as far as beds go (MOST + 1 at most, to tell one too long).
     */
    public static Found find(long start, int axis, LongFunction<Part> at) {
        int[] step = axis == 0 ? new int[]{1, 0, 0} : new int[]{0, 0, 1};
        long first = start;
        for (int i = 0; i <= MOST && at.apply(move(first, step, -1)) == Part.BED; i++) first = move(first, step, -1);
        List<Long> beds = new ArrayList<>();
        for (long c = first; at.apply(c) == Part.BED && beds.size() <= MOST; c = move(c, step, 1)) beds.add(c);
        List<String> problems = new ArrayList<>();
        if (beds.size() > MOST) {
            problems.add("too_long");
            beds = beds.subList(0, MOST);
        }
        List<Cylinder> cylinders = new ArrayList<>();
        List<Long> guides = new ArrayList<>();
        boolean missing = false;
        int[] across = axis == 0 ? new int[]{0, 0, 1} : new int[]{1, 0, 0};
        for (long b : beds) {
            long up = Cells.pack(Cells.x(b), Cells.y(b) + 1, Cells.z(b));
            SteamEngine.Size s = size(at.apply(up));
            if (s != null) {
                cylinders.add(new Cylinder(up, s, false));
                continue;
            }
            boolean found = false;
            for (int side : new int[]{1, -1}) {
                long guide = move(b, across, side), cyl = move(b, across, 2 * side);
                SteamEngine.Size hs = at.apply(guide) == Part.GUIDE ? size(at.apply(cyl)) : null;
                if (hs == null) continue;
                cylinders.add(new Cylinder(cyl, hs, true));
                guides.add(guide);
                found = true;
                break;
            }
            missing |= !found;
        }
        if (missing) problems.add("no_cylinder");
        Long flywheel = null;
        long before = move(beds.get(0), step, -1), after = move(beds.get(beds.size() - 1), step, 1);
        if (at.apply(before) == Part.FLYWHEEL) flywheel = before;
        else if (at.apply(after) == Part.FLYWHEEL) flywheel = after;
        Long governor = null;
        for (Cylinder c : cylinders) {
            long over = Cells.pack(Cells.x(c.cell()), Cells.y(c.cell()) + 1, Cells.z(c.cell()));
            if (at.apply(over) == Part.GOVERNOR) {
                governor = over;
                break;
            }
        }
        if (flywheel == null) problems.add("no_flywheel");
        if (governor == null) problems.add("no_governor");
        return new Found(List.copyOf(beds), cylinders, guides, flywheel, governor, problems);
    }

    private static SteamEngine.Size size(Part p) {
        return p == Part.SMALL ? SteamEngine.Size.SMALL : p == Part.LARGE ? SteamEngine.Size.LARGE : null;
    }

    private static long move(long c, int[] d, int n) {
        return Cells.pack(Cells.x(c) + d[0] * n, Cells.y(c) + d[1] * n, Cells.z(c) + d[2] * n);
    }
}
