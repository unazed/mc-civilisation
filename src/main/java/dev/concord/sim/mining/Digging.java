package dev.concord.sim.mining;

import dev.concord.sim.mining.Geology.Lode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What miners get out of a chunk. Their hours are shared between its minerals, each coming out at
 * its own rate, so working one more means less of the others. Plain Java, unit tested.
 */
public final class Digging {
    /** Units a miner-hour at a rate of 1. A placeholder until the chains set what a day's mining is worth. */
    public static final double PER_HOUR = 8;

    private Digging() {
    }

    /** Each mineral's share of the work when nobody has chosen: its share of what's there. */
    public static Map<String, Double> natural(List<Lode> lodes) {
        Map<String, Double> out = new LinkedHashMap<>();
        double sum = 0;
        for (Lode l : lodes) if (l.available() > 0) sum += l.left();
        if (sum <= 0) return out;
        for (Lode l : lodes) if (l.available() > 0) out.put(l.mineral(), l.left() / sum);
        return out;
    }

    /**
     * Shares from a chosen mix (percent by mineral, scaled to their total), over the minerals still
     * there. No mix at all: the natural shares; the same when every mineral chosen has run out. A
     * mix that's been set but has every share at nothing digs nothing.
     */
    public static Map<String, Double> shares(Map<String, Integer> mix, List<Lode> lodes) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (mix.isEmpty()) return natural(lodes);
        if (mix.values().stream().allMatch(p -> p <= 0)) return out;
        double sum = 0;
        for (Lode l : lodes) {
            int p = mix.getOrDefault(l.mineral(), 0);
            if (p > 0 && l.available() > 0) sum += p;
        }
        if (sum <= 0) return natural(lodes);
        for (Lode l : lodes) {
            int p = mix.getOrDefault(l.mineral(), 0);
            if (p > 0 && l.available() > 0) out.put(l.mineral(), p / sum);
        }
        return out;
    }

    /**
     * A mix as the screen starts it when the chief first changes it: the natural shares in steps
     * of step percent, rounded down, with what's left over going to the largest. Never over 100.
     */
    public static Map<String, Integer> asMix(Map<String, Double> shares, int step) {
        Map<String, Integer> out = new LinkedHashMap<>();
        String largest = null;
        int total = 0;
        for (Map.Entry<String, Double> e : shares.entrySet()) {
            int p = (int) Math.floor(e.getValue() * 100 / step + 1e-9) * step;
            out.put(e.getKey(), p);
            total += p;
            if (largest == null || e.getValue() > shares.get(largest)) largest = e.getKey();
        }
        if (largest != null) out.merge(largest, (100 - total) / step * step, Integer::sum);
        out.values().removeIf(p -> p <= 0);
        return out;
    }

    /** Units of each mineral a miner's day of this many hours brings up, skill and productivity already in the hours. */
    public static Map<String, Double> day(List<Lode> lodes, Map<String, Double> shares, double hours) {
        Map<String, Double> out = new LinkedHashMap<>();
        for (Lode l : lodes) {
            double share = shares.getOrDefault(l.mineral(), 0.0);
            if (share > 0 && l.available() > 0) out.put(l.mineral(), PER_HOUR * hours * share * l.rate());
        }
        return out;
    }

    /** What one day of this many hours brings up in all. */
    public static double total(List<Lode> lodes, Map<String, Double> shares, double hours) {
        double n = 0;
        for (double v : day(lodes, shares, hours).values()) n += v;
        return n;
    }

    /**
     * Miners it takes to bring up target units a day, each working a novice's standard day of
     * this many hours: rounded up, none for a target of none or nothing to dig.
     */
    public static int crew(double target, List<Lode> lodes, Map<String, Double> shares, double hours) {
        double one = total(lodes, shares, hours);
        if (target <= 0 || one <= 0) return 0;
        return (int) Math.ceil(target / one - 1e-9);
    }

    /**
     * Units of each mineral that come out of the given miner-hours (skill and productivity already
     * in them): never more than is there.
     */
    public static Map<String, Double> dig(List<Lode> lodes, Map<String, Double> shares, double hours) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (hours <= 0) return out;
        for (Lode l : lodes) {
            double share = shares.getOrDefault(l.mineral(), 0.0);
            if (share <= 0) continue;
            double units = Math.min(l.available(), PER_HOUR * hours * share * l.rate());
            if (units > 0) out.put(l.mineral(), units);
        }
        return out;
    }
}
