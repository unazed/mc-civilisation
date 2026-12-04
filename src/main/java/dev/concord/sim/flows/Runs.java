package dev.concord.sim.flows;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongToDoubleFunction;

/**
 * Collapses pipe cells into a network's pipes, for liquids and flues alike. Straight runs of cells
 * become one pipe between key cells: ends, branches, open ends, a change of bore, a cell beside
 * something that isn't a pipe (a tank, a firebox, a pump's face), and every cell whose x + y + z is
 * a multiple of 8 (so a long run still has places along it). A ring with no key cell gets one.
 * Losses along a run (valves, dampers) add up, each cell's counted once. Pure.
 */
final class Runs {
    private Runs() {
    }

    static final int SPACING = 8;

    /**
     * One pipe as built: its ends (cells, or what isn't a pipe cell at b), its length in cells, its
     * bore (its first cell's), the losses in it added up, and the cells inside it.
     */
    record Run(long a, long b, int length, double bore, double loss, List<Long> inner) {
    }

    /** The key cells and the runs between them. */
    record Collapsed(Set<Long> keys, List<Run> runs) {
    }

    /**
     * cells: each pipe cell's bore; links: what each joins (cells, or keys of things that aren't);
     * forced: cells that are keys whatever (open ends); counted: cells whose loss is had elsewhere
     * (a venting cell's damper, which goes on its vents); loss: a cell's own loss coefficient.
     */
    static Collapsed collapse(Map<Long, Double> cells, Map<Long, List<Long>> links, Set<Long> forced, Set<Long> counted,
                              LongToDoubleFunction loss) {
        Set<Long> keys = new HashSet<>();
        for (long c : cells.keySet()) {
            List<Long> ns = links.get(c);
            boolean key = ns.size() != 2 || forced.contains(c)
                    || Math.floorMod(Cells.x(c) + Cells.y(c) + Cells.z(c), SPACING) == 0;
            for (long q : ns) {
                if (!cells.containsKey(q) || cells.get(q).doubleValue() != cells.get(c).doubleValue()) key = true;
            }
            if (key) keys.add(c);
        }
        while (true) {
            List<Run> runs = runs(cells, links, keys, counted, loss);
            Set<Long> covered = new HashSet<>(keys);
            for (Run r : runs) covered.addAll(r.inner());
            Long stray = null;
            for (long c : cells.keySet()) if (!covered.contains(c)) {
                stray = c;
                break;
            }
            if (stray == null) return new Collapsed(keys, runs);
            keys.add(stray); // a ring with no key cell
        }
    }

    private static List<Run> runs(Map<Long, Double> cells, Map<Long, List<Long>> links, Set<Long> keys, Set<Long> already,
                                  LongToDoubleFunction loss) {
        List<Run> runs = new ArrayList<>();
        Set<String> done = new HashSet<>();
        // Each cell's loss counts once: a key cell's in the first run leaving it.
        Set<Long> counted = new HashSet<>(already);
        for (long k : keys) {
            for (long first : links.get(k)) {
                if (!cells.containsKey(first)) {
                    // Into what isn't a pipe cell: one step, through this cell's own loss.
                    if (done.add(k + ">" + first)) runs.add(new Run(k, first, 1, cells.get(k), counted.add(k) ? loss.applyAsDouble(k) : 0, List.of()));
                    continue;
                }
                if (done.contains(k + ">" + first)) continue;
                List<Long> inner = new ArrayList<>();
                long prev = k, cur = first;
                double sum = counted.add(k) ? loss.applyAsDouble(k) : 0;
                int length = 1;
                while (!keys.contains(cur)) {
                    inner.add(cur);
                    sum += loss.applyAsDouble(cur);
                    long next = cur;
                    for (long q : links.get(cur)) if (q != prev) next = q;
                    prev = cur;
                    cur = next;
                    length++;
                }
                if (counted.add(cur)) sum += loss.applyAsDouble(cur);
                done.add(k + ">" + first);
                done.add(cur + ">" + prev);
                runs.add(new Run(k, cur, length, cells.get(k), sum, inner));
            }
        }
        return runs;
    }

    /** What each end holds: half of each run's volume at each of its ends (m³). */
    static Map<Long, Double> volumes(List<Run> runs) {
        Map<Long, Double> volume = new HashMap<>();
        for (Run r : runs) {
            double half = Math.PI * r.bore() * r.bore() / 4 * r.length() / 2;
            volume.merge(r.a(), half, Double::sum);
            volume.merge(r.b(), half, Double::sum);
        }
        return volume;
    }
}
