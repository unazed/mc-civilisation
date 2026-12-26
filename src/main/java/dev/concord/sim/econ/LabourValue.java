package dev.concord.sim.econ;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An item's labour value in hours a unit: the colony's own work where there's enough of it (its
 * rolling labour per unit), else the cheapest recipe's inputs (followed a few steps deep), else a
 * base value. Food nobody here made is never worth less than its base value by nutrition, so
 * cooking can't make it cheaper. A good the colony's structures process (flour from wheat, bread
 * from flour and fuel) is its inputs plus the work a unit takes: the hours villagers really spent
 * on it where there's enough of that, else the process's standard hours. Values are memoised in a cache cleared when labour moves; an
 * "item#worked" key marks a recipe chain with villagers' work somewhere in it.
 */
public final class LabourValue {
    /** Recipes are followed this many steps deep; past that, items count at their base value. */
    public static final int MAX_DEPTH = 4;

    private LabourValue() {
    }

    /** A recipe for an item: how many it makes, and each ingredient's options (item ids, in the recipe's order). */
    public record Recipe(int count, List<List<String>> ingredients) {
    }

    /** One input of a process: any of these items (the cheapest counts), so many a unit made. */
    public record Input(List<String> options, double count) {
    }

    /** How a structure makes an item out of others: the standard hours of work a unit, and its inputs a unit. */
    public record Process(double hours, List<Input> inputs) {
    }

    /** What's known about items apart from the colony's work. */
    public interface Book {
        /** How the colony's structures make the item out of other goods, or null if they don't. */
        default Process process(String item) {
            return null;
        }

        /** What the colony used on a unit of the item, on average (empty: nothing's recorded). */
        default Map<String, Double> inputs(String item) {
            return Map.of();
        }

        /** Recipes that make the item (crafting and cooking). */
        List<Recipe> recipes(String item);

        /** Whether villagers eat it. */
        boolean edible(String item);

        /** Its value with no work or recipe behind it. */
        double base(String item);
    }

    /** Labour-hours a unit (never negative). */
    public static double of(Map<String, double[]> labour, Map<String, Double> cache, Book book, String item) {
        return Math.max(0, of(labour, cache, book, item, new HashSet<>(), 0));
    }

    /**
     * The work alone in a processed item's value, without its inputs: what whoever made it added
     * (hours a unit). For anything else, its whole value.
     */
    public static double added(Map<String, double[]> labour, Map<String, Double> cache, Book book, String item) {
        Process p = book.process(item);
        double[] l = labour.get(item);
        if (p == null && made(l) && !book.inputs(item).isEmpty()) return l[0] / l[1];
        if (p == null) return of(labour, cache, book, item);
        return LabourModule.worked(l) ? l[0] / l[1] : Math.max(0, p.hours());
    }

    /** Whether enough of it was made here to go by, whoever or whatever did the work. */
    private static boolean made(double[] l) {
        return l != null && l[1] > 1e-3;
    }

    /** Whether villagers' work is anywhere behind an item's value (directly, or in the recipe it was valued by). */
    public static boolean workedChain(Map<String, double[]> labour, Map<String, Double> cache, String item) {
        return LabourModule.worked(labour.get(item)) || cache.containsKey(item + "#worked");
    }

    /** -1 for a recipe loop being followed. */
    private static double of(Map<String, double[]> labour, Map<String, Double> cache, Book book, String id, Set<String> seen, int depth) {
        Double cached = cache.get(id);
        if (cached != null) return cached;
        if (seen.contains(id)) return -1;
        double v = compute(labour, cache, book, id, seen, depth);
        if (v >= 0) cache.put(id, v);
        return v;
    }

    private static double compute(Map<String, double[]> labour, Map<String, Double> cache, Book book, String id, Set<String> seen,
                                  int depth) {
        double[] l = labour.get(id);
        Process p = book.process(id);
        if (p != null) {
            // Its inputs at their own values, plus the work: measured if there's enough of it, else the standard.
            seen.add(id);
            double sum = LabourModule.worked(l) ? l[0] / l[1] : Math.max(0, p.hours());
            for (Input in : p.inputs()) {
                double cheapest = -1;
                for (String o : in.options()) {
                    double c = of(labour, cache, book, o, seen, depth + 1);
                    if (c >= 0 && (cheapest < 0 || c < cheapest)) cheapest = c;
                }
                if (cheapest < 0 && !in.options().isEmpty()) cheapest = book.base(in.options().get(0)); // a loop: its base value
                if (cheapest > 0) sum += cheapest * in.count();
            }
            seen.remove(id);
            cache.put(id + "#worked", 1.0);
            return sum;
        }
        Map<String, Double> used = made(l) ? book.inputs(id) : Map.of();
        if (!used.isEmpty()) {
            // What was used on it at its own value (its makers' work, theirs in turn), and the work done on it here.
            seen.add(id);
            double sum = l[0] / l[1];
            boolean worked = LabourModule.worked(l);
            for (Map.Entry<String, Double> in : used.entrySet()) {
                double each = of(labour, cache, book, in.getKey(), seen, depth + 1);
                sum += in.getValue() * (each < 0 ? book.base(in.getKey()) : each); // a loop: its base value
                worked |= workedChain(labour, cache, in.getKey());
            }
            seen.remove(id);
            if (worked) cache.put(id + "#worked", 1.0);
            return sum;
        }
        if (LabourModule.worked(l)) return l[0] / l[1];
        if (id.equals(LabourModule.RESEARCH)) return 0;
        boolean edible = book.edible(id);
        double base = book.base(id);
        if (depth > MAX_DEPTH) return base;
        seen.add(id);
        double best = -1;
        boolean bestWorked = false;
        for (Recipe r : book.recipes(id)) {
            if (r.count() <= 0) continue;
            double sum = 0;
            boolean ok = true, worked = false;
            for (List<String> in : r.ingredients()) {
                double cheapest = -1;
                boolean cheapestWorked = false;
                for (String o : in) {
                    double c = of(labour, cache, book, o, seen, depth + 1);
                    if (c >= 0 && (cheapest < 0 || c < cheapest)) {
                        cheapest = c;
                        cheapestWorked = workedChain(labour, cache, o);
                    }
                }
                if (cheapest < 0) {
                    ok = false;
                    break;
                }
                sum += cheapest;
                worked |= cheapestWorked;
            }
            if (!ok) continue;
            double per = sum / r.count();
            if (best < 0 || per < best) {
                best = per;
                bestWorked = worked;
            }
        }
        seen.remove(id);
        if (best < 0) return base;
        if (bestWorked) {
            cache.put(id + "#worked", 1.0);
            return best;
        }
        return edible ? Math.max(best, base) : best;
    }
}
