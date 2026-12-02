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
     * there. With none of them there, or nothing chosen, the natural shares.
     */
    public static Map<String, Double> shares(Map<String, Integer> mix, List<Lode> lodes) {
        Map<String, Double> out = new LinkedHashMap<>();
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
