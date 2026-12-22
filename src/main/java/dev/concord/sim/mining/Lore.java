package dev.concord.sim.mining;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a colony can read of the minerals it has come across. A mineral is a row of signs until its
 * scholars have worked it out, a letter at a time. That work takes nothing from the techs: it gets
 * a share of the research points made, on top of them, split between the minerals in hand.
 * Plain Java, unit tested.
 */
public final class Lore {
    /** Points it takes to read a mineral's whole name. */
    public static final double COST = 25;
    /** What deciphering gets for every research point made (the techs still get the whole point). */
    public static final double SHARE = 0.25;

    private Lore() {
    }

    /** Starts on a mineral the colony has just come across; false if it already had. */
    public static boolean begin(Map<String, Double> progress, String mineral) {
        return progress.putIfAbsent(mineral, 0.0) == null;
    }

    public static boolean known(Map<String, Double> progress, String mineral) {
        return progress.getOrDefault(mineral, 0.0) >= COST;
    }

    /** How far along a mineral is, 0..1, or -1 if the colony hasn't come across it. */
    public static double fraction(Map<String, Double> progress, String mineral) {
        Double done = progress.get(mineral);
        return done == null ? -1 : Math.min(1, done / COST);
    }

    /**
     * Shares points equally between the minerals not yet read; what one doesn't need goes to the
     * rest. With none in hand the points are lost.
     *
     * @return the minerals whose names can now be read in full, by id
     */
    public static List<String> study(Map<String, Double> progress, double points) {
        List<String> finished = new ArrayList<>();
        while (points > 1e-9) {
            List<String> open = new ArrayList<>();
            for (Map.Entry<String, Double> e : new TreeMap<>(progress).entrySet()) if (e.getValue() < COST) open.add(e.getKey());
            if (open.isEmpty()) break;
            double each = points / open.size();
            points = 0;
            for (String m : open) {
                double done = progress.get(m) + each;
                if (done >= COST) {
                    points += done - COST;
                    done = COST;
                    finished.add(m);
                }
                progress.put(m, done);
            }
        }
        return finished;
    }

    private static final String RAW = "Raw ";

    /**
     * How many of a name's characters can be read at this fraction, counted from its start: its
     * letters come one at a time, and spaces go with the letter before them. The whole name at 1,
     * none of it under 0. A metal ore's "Raw" says nothing of which it is, so it comes free with the
     * first letter after it.
     */
    public static int readable(String name, double fraction) {
        if (fraction >= 1) return name.length();
        if (name.startsWith(RAW)) {
            int rest = readable(name.substring(RAW.length()), fraction);
            return rest == 0 ? 0 : RAW.length() + rest;
        }
        int letters = 0;
        for (int i = 0; i < name.length(); i++) if (name.charAt(i) != ' ') letters++;
        int show = fraction <= 0 ? 0 : (int) Math.floor(letters * fraction + 1e-9);
        int i = 0;
        for (int seen = 0; i < name.length() && seen < show; i++) if (name.charAt(i) != ' ') seen++;
        while (i < name.length() && i > 0 && name.charAt(i) == ' ') i++;
        return i;
    }
}
