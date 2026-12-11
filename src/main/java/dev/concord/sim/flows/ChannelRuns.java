package dev.concord.sim.flows;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.LongToIntFunction;

/**
 * Irrigation channels as a liquid network has them: channel cells side by side are one run where
 * both are open to each other (sideways only: the wrench sets their sides), and a run is one open
 * trough, as wide as it's long, that a pipe against any of its cells feeds. Pure.
 */
public final class ChannelRuns {
    private ChannelRuns() {
    }

    /** The sideways steps a run is walked by, in this order (north, east, south, west, as sides). */
    private static final int[] AROUND = {2, 5, 3, 4};

    /**
     * The runs among some channel cells, each by its key (its least cell) with its cells in the order
     * walked from there. sides: each cell's open sides (bits in Cells' order).
     */
    public static Map<Long, List<Long>> runs(Set<Long> cells, LongToIntFunction sides) {
        Map<Long, List<Long>> out = new LinkedHashMap<>();
        Map<Long, Long> at = new HashMap<>();
        for (long start : new TreeSet<>(cells)) {
            if (at.containsKey(start)) continue;
            List<Long> run = new ArrayList<>();
            ArrayDeque<Long> next = new ArrayDeque<>(List.of(start));
            at.put(start, start);
            while (!next.isEmpty()) {
                long c = next.poll();
                run.add(c);
                int mine = sides.applyAsInt(c);
                for (int i : AROUND) {
                    long q = Cells.side(c, i);
                    // One run only where both are open to each other.
                    if (!cells.contains(q) || !Cells.open(mine, i) || !Cells.open(sides.applyAsInt(q), i ^ 1)) continue;
                    if (at.putIfAbsent(q, start) == null) next.add(q);
                }
            }
            out.put(start, run);
        }
        return out;
    }

    /**
     * A run as the network's vessel: a trough of cells holding capacity kg of the liquid each, standing
     * depth m deep, its floor 0.4 m up its cells; holding the parcel it's given up to full, as warm as
     * that is and carrying what it does (so many shares tracked).
     */
    public static PipeGraph.Tank trough(long key, int cells, Parcel held, double density, double capacity, double depth, int shares) {
        double area = cells * capacity / (density * depth);
        double[] sh = new double[shares];
        for (int i = 0; i < shares; i++) sh[i] = held.share(i);
        return new PipeGraph.Tank(Cells.y(key) + 0.4, depth, Math.min(held.kg(), cells * capacity), held.kelvin(), sh, area);
    }
}
