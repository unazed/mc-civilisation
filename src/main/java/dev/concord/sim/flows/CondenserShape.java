package dev.concord.sim.flows;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongFunction;

/**
 * Which blocks make a condenser (steam slice 6, the owner's design): one to MOST shell blocks in a
 * row along their axis, a water box on either end or both (its cooling water's inlet and outlet), and
 * hotwells under any of the shells. With no water box it isn't one; with no hotwell it is, but its
 * condensate has nowhere to go but over its tubes. The lead is the first shell along the axis: it
 * keeps the condenser. Pure, tested; the game says what stands where (shells and boxes of the row's axis only).
 */
public final class CondenserShape {
    private CondenserShape() {
    }

    public static final int MOST = 4;

    public enum Part { NONE, SHELL, BOX, HOTWELL }

    /** What a condenser's made of (cells as {@link Cells#pack}), shells in order along the axis; and what's wrong with it, fatal first. */
    public record Found(List<Long> shells, List<Long> boxes, List<Long> hotwells, List<String> problems) {
        public boolean formed() {
            return problems.stream().noneMatch(CondenserShape::fatal);
        }

        public long lead() {
            return shells.get(0);
        }
    }

    public static boolean fatal(String problem) {
        return problem.equals("too_long") || problem.equals("no_water_box");
    }

    /** From any shell of the row, along an axis (0: x, 2: z). */
    public static Found find(long start, int axis, LongFunction<Part> at) {
        int[] step = axis == 0 ? new int[]{1, 0, 0} : new int[]{0, 0, 1};
        long first = start;
        for (int i = 0; i <= MOST && at.apply(move(first, step, -1)) == Part.SHELL; i++) first = move(first, step, -1);
        List<Long> shells = new ArrayList<>();
        for (long c = first; at.apply(c) == Part.SHELL && shells.size() <= MOST; c = move(c, step, 1)) shells.add(c);
        List<String> problems = new ArrayList<>();
        if (shells.size() > MOST) {
            problems.add("too_long");
            shells = shells.subList(0, MOST);
        }
        List<Long> boxes = new ArrayList<>();
        long before = move(shells.get(0), step, -1), after = move(shells.get(shells.size() - 1), step, 1);
        if (at.apply(before) == Part.BOX) boxes.add(before);
        if (at.apply(after) == Part.BOX) boxes.add(after);
        if (boxes.isEmpty()) problems.add("no_water_box");
        List<Long> hotwells = new ArrayList<>();
        for (long c : shells) {
            long under = Cells.pack(Cells.x(c), Cells.y(c) - 1, Cells.z(c));
            if (at.apply(under) == Part.HOTWELL) hotwells.add(under);
        }
        if (hotwells.isEmpty()) problems.add("no_hotwell");
        return new Found(List.copyOf(shells), boxes, hotwells, problems);
    }

    private static long move(long c, int[] d, int n) {
        return Cells.pack(Cells.x(c) + d[0] * n, Cells.y(c) + d[1] * n, Cells.z(c) + d[2] * n);
    }
}
