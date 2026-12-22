package dev.concord.sim.econ;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Eating from what's at home: whatever there's most of first, so it all runs down together. Plain Java, unit tested. */
public final class Larder {
    private Larder() {
    }

    /** A food at home: how many, and what one is in standard meals. */
    public record Food(String id, int count, double meals) {
    }

    /** All of it, in standard meals. */
    public static double meals(List<Food> foods) {
        double n = 0;
        for (Food f : foods) n += f.count() * f.meals();
        return n;
    }

    /** What's eaten for a sitting of so many meals: whole items, till it's met or there's nothing left. */
    public static Map<String, Integer> eat(List<Food> foods, double want) {
        Map<String, Integer> out = new LinkedHashMap<>();
        Map<String, Integer> left = new HashMap<>();
        for (Food f : foods) left.put(f.id(), f.count());
        while (want > 1e-9) {
            Food most = null;
            for (Food f : foods) {
                if (left.get(f.id()) <= 0 || f.meals() <= 0) continue;
                if (most == null || left.get(f.id()) * f.meals() > left.get(most.id()) * most.meals()) most = f;
            }
            if (most == null) break;
            left.merge(most.id(), -1, Integer::sum);
            out.merge(most.id(), 1, Integer::sum);
            want -= most.meals();
        }
        return out;
    }
}
