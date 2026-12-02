package dev.concord.sim.mining;

import dev.concord.world.Family;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a chunk holds, in units (an ingot's worth of a metal, an item of anything else), from the
 * families' abundance there and what has been taken since. The vanilla ores' minerals are at a
 * trace everywhere and never run out below it; every other mineral is only in its deposits and
 * can be mined out. A deposit's main mineral is as abundant as the family is there, a companion
 * that times its ratio; where families share a mineral the richest counts. Plain Java, unit tested.
 */
public final class Geology {
    /** Coal a chunk holds outside any deposit; the other vanilla ores hold this × their rarity. */
    public static final double TRACE_COAL = 200;
    /** A perfect core over the trace: 160 × 437.5 = 70,000 units of iron in the richest chunk. */
    public static final double RICHNESS = 437.5;
    /** Rate at trace and what a perfect core adds: m = 0.2 + 1.8a. */
    public static final double BASE_RATE = 0.2, CORE_RATE = 1.8;

    /**
     * The vanilla ores as the minerals they are away from any deposit (coal is bituminous, iron's is
     * hematite, copper's malachite, redstone's cinnabar, lapis lazurite, emerald beryl), with their
     * rarity against coal. None of them is a vanilla item.
     */
    private static final Map<String, Double> FUNDAMENTAL = new LinkedHashMap<>();
    /** Rarity of minerals found only in deposits. Placeholders until their chains give them rates. */
    private static final Map<String, Double> RARITY = new LinkedHashMap<>();
    static final double DEFAULT_RARITY = 0.5;

    static {
        FUNDAMENTAL.put("concord:bituminous_coal", 1.0);
        FUNDAMENTAL.put("concord:hematite", 0.8);
        FUNDAMENTAL.put("concord:malachite", 0.5);
        FUNDAMENTAL.put("concord:cinnabar", 0.3);
        FUNDAMENTAL.put("concord:lazurite", 0.15);
        FUNDAMENTAL.put("concord:gold", 0.1);
        FUNDAMENTAL.put("concord:beryl", 0.04);
        FUNDAMENTAL.put("concord:diamond", 0.025);
        for (String iron : List.of("magnetite", "limonite", "siderite")) RARITY.put("concord:" + iron, 0.8);
        for (String rock : List.of("limestone", "dolomite", "marble", "basalt", "obsidian", "pumice", "halite", "gypsum",
                "peat", "bauxite", "kaolin", "fireclay", "lignite", "anthracite")) RARITY.put("concord:" + rock, 1.0);
        RARITY.put("concord:placer_gold", 0.1);
        for (String gem : List.of("garnet", "jade", "amethyst")) RARITY.put("concord:" + gem, 0.04);
    }

    private Geology() {
    }

    /** The minerals every chunk has a trace of, commonest first. */
    public static List<String> fundamental() {
        return List.copyOf(FUNDAMENTAL.keySet());
    }

    public static boolean isFundamental(String mineral) {
        return FUNDAMENTAL.containsKey(mineral);
    }

    public static double rarity(String mineral) {
        Double f = FUNDAMENTAL.get(mineral);
        return f != null ? f : RARITY.getOrDefault(mineral, DEFAULT_RARITY);
    }

    /** What a chunk outside any deposit holds: nothing of a mineral that isn't fundamental. */
    public static double trace(String mineral) {
        Double f = FUNDAMENTAL.get(mineral);
        return f == null ? 0 : TRACE_COAL * f;
    }

    /** What the richest chunk there can be holds. */
    public static double max(String mineral) {
        return TRACE_COAL * rarity(mineral) * RICHNESS;
    }

    /** A family at a chunk: its abundance there, 0..1 (DepositField.abundance). */
    public record Seam(Family family, double abundance) {
    }

    /**
     * One mineral in one chunk.
     *
     * @param abundance as generated, 0 (trace) to 1 (a perfect core)
     * @param taken     units taken out since
     */
    public record Lode(String mineral, double abundance, double taken) {
        public double trace() {
            return Geology.trace(mineral);
        }

        public double max() {
            return Geology.max(mineral);
        }

        /** Units it held before anything was taken. */
        public double start() {
            return trace() + abundance * (max() - trace());
        }

        /** Units it holds now: never under the trace. */
        public double left() {
            return Math.max(trace(), start() - taken);
        }

        /** Abundance now, 0..1: where what's left sits between trace and the most there can be. */
        public double now() {
            return (left() - trace()) / (max() - trace());
        }

        /** How fast it comes out: 0.2× at trace, 2× in a perfect core. */
        public double rate() {
            return BASE_RATE + CORE_RATE * now();
        }

        /** Units that can still be taken: without end for a fundamental mineral, as its trace never runs out. */
        public double available() {
            return isFundamental(mineral) ? Double.POSITIVE_INFINITY : left();
        }

        /** With units more taken out. What's taken stops counting at the trace. */
        public Lode less(double units) {
            return new Lode(mineral, abundance, Math.min(start() - trace(), taken + Math.max(0, units)));
        }
    }

    /**
     * The chunk's minerals: the fundamental ones always, the rest where a family there has them
     * and some is left. Most left first.
     *
     * @param taken units taken out of this chunk so far, by mineral
     */
    public static List<Lode> lodes(List<Seam> seams, Map<String, Double> taken) {
        Map<String, Double> abundance = new LinkedHashMap<>();
        for (String m : FUNDAMENTAL.keySet()) abundance.put(m, 0.0);
        for (Seam s : seams) {
            if (s.abundance() <= 0) continue;
            abundance.merge(s.family().main(), s.abundance(), Math::max);
            s.family().companions().forEach((m, ratio) -> abundance.merge(m, s.abundance() * ratio, Math::max));
        }
        List<Lode> out = new ArrayList<>();
        abundance.forEach((m, a) -> {
            Lode l = new Lode(m, Math.min(1, a), taken.getOrDefault(m, 0.0)).less(0);
            if (l.available() > 0) out.add(l);
        });
        out.sort(Comparator.comparingDouble(Lode::left).reversed().thenComparing(Lode::mineral));
        return out;
    }
}
