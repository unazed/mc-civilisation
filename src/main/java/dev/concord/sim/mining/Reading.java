package dev.concord.sim.mining;

/** A prospector's word for how much of a mineral a chunk has, from its abundance (0..1). */
public enum Reading {
    TRACE, LITTLE, SOME, MODERATE, PLENTY, ABUNDANT;

    public static Reading of(double abundance) {
        if (abundance <= 0) return TRACE;
        if (abundance <= 0.15) return LITTLE;
        if (abundance < 0.35) return SOME;
        if (abundance < 0.60) return MODERATE;
        if (abundance < 0.85) return PLENTY;
        return ABUNDANT;
    }
}
