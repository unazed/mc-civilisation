package dev.concord.sim;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a melt of several metals casts as (the owner's design, 2026-12-22: bronze first, co-smelted in
 * the shaft furnace). Whatever melts the metals together (a furnace charged with two ores, a crucible
 * to come) hands over how much of each there is; this says what ingots that is. An alloy is a base
 * metal and one added to it at a share. The rule is soft (the owner's): metal is never spoilt by a
 * mix that's off. As much alloy is made as the scarcer of the two allows, at its proper share, and
 * what's over of either is cast as itself. A new alloy is a line in {@link #ALL}.
 */
public final class Alloys {
    private Alloys() {
    }

    /** A metal and what it leaves a furnace as: the ingot it casts as, or iron's bloom (never melted, so never cast). */
    public record Metal(String id, String ingot) {
    }

    /** An alloy: its ingot, the metal it's mostly, the one added, and the share of it that's the added one. */
    public record Alloy(String id, String ingot, String base, String add, double share) {
    }

    public static final String COPPER = "copper", TIN = "tin", IRON = "iron";
    public static final List<Metal> METALS = List.of(new Metal(COPPER, "minecraft:copper_ingot"), new Metal(TIN, "concord:tin_ingot"),
            new Metal(IRON, "concord:iron_bloom"));
    /** Tin bronze: about an eighth tin (softened from a tenth, so a charge of 24 takes a whole 3 of tin ore). */
    public static final Alloy BRONZE = new Alloy("bronze", "concord:bronze_ingot", COPPER, TIN, 0.125);
    /** The alloys, the first made first where two want the same metal. */
    public static final List<Alloy> ALL = List.of(BRONZE);

    public static String ingot(String metal) {
        for (Metal m : METALS) if (m.id().equals(metal)) return m.ingot();
        return null;
    }

    /** Every ingot a melt can cast as. */
    public static List<String> ingots() {
        List<String> out = new java.util.ArrayList<>();
        for (Alloy a : ALL) out.add(a.ingot());
        for (Metal m : METALS) out.add(m.ingot());
        return out;
    }

    /** What so much of each metal (kg, by metal) casts as: kg by ingot, the alloys first. Nothing's lost. */
    public static Map<String, Double> cast(Map<String, Double> metals) {
        Map<String, Double> left = new LinkedHashMap<>(metals);
        Map<String, Double> out = new LinkedHashMap<>();
        for (Alloy a : ALL) {
            double base = left.getOrDefault(a.base(), 0.0), add = left.getOrDefault(a.add(), 0.0);
            double made = Math.min(base / (1 - a.share()), add / a.share());
            if (made <= 1e-9) continue;
            out.merge(a.ingot(), made, Double::sum);
            left.put(a.base(), Math.max(0, base - made * (1 - a.share())));
            left.put(a.add(), Math.max(0, add - made * a.share()));
        }
        left.forEach((metal, kg) -> {
            String ingot = ingot(metal);
            if (ingot != null && kg > 1e-9) out.merge(ingot, kg, Double::sum);
        });
        return out;
    }

    /**
     * Of a charge of so many items, how many should be the added metal's ore for the alloy to come out
     * right: the base's ore carrying baseShare of its weight as metal, the added one's addShare.
     */
    public static int added(Alloy a, int items, double baseShare, double addShare) {
        if (items <= 0 || baseShare <= 0 || addShare <= 0) return 0;
        double n = items * a.share() * baseShare / (addShare * (1 - a.share()) + a.share() * baseShare);
        return (int) Math.max(1, Math.round(n));
    }
}
