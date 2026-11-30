package dev.concord.sim;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Splits a farm's plots between its farmers. Each plot has a load (how much tending its crop
 * takes); each farmer can carry so much (more with skill). Fields are ranked by how much of them
 * grows the farm's main crop (its largest share in the mix), and the most capable farmer takes
 * the best fields first, then the next, and so on; a field is split where a farmer runs out.
 * Whatever's left over is untended. Plain Java, unit tested.
 */
public final class Patches {
    private Patches() {
    }

    /** A plot: its position (packed), the field it's in, what grows (or will) on it, and its load. */
    public record Plot(long pos, int field, String crop, double load) {
    }

    /** A farmer and how much load they can carry. */
    public record Farmer(String id, double capacity) {
    }

    /** Each farmer's plots (in the order given), and the plots nobody has. */
    public record Result(Map<String, List<Plot>> patches, List<Plot> untended) {
    }

    /** Load of tending one plot of this crop (by seed id): root crops take twice the work. */
    public static double load(String crop) {
        return crop.equals("minecraft:carrot") || crop.equals("minecraft:potato") ? 2 : 1;
    }

    /** The load an empty plot will take, given the mix it'll be sown to (percent per crop). */
    public static double expected(Map<String, Integer> mix) {
        int total = 0;
        double sum = 0;
        for (Map.Entry<String, Integer> e : mix.entrySet()) {
            total += e.getValue();
            sum += e.getValue() * load(e.getKey());
        }
        return total == 0 ? 1 : sum / total;
    }

    /** The mix's largest share (ties: first by id), or null with no mix. */
    public static String mainCrop(Map<String, Integer> mix) {
        String best = null;
        for (Map.Entry<String, Integer> e : mix.entrySet()) {
            if (e.getValue() <= 0) continue;
            if (best == null || e.getValue() > mix.get(best) || e.getValue().equals(mix.get(best)) && e.getKey().compareTo(best) < 0) {
                best = e.getKey();
            }
        }
        return best;
    }

    public static Result assign(List<Plot> plots, Map<String, Integer> mix, List<Farmer> farmers) {
        String main = mainCrop(mix);
        // Fields in order: most of the main crop first (as a share of the field), then by index.
        Map<Integer, List<Plot>> fields = new LinkedHashMap<>();
        for (Plot p : plots) fields.computeIfAbsent(p.field(), k -> new ArrayList<>()).add(p);
        Map<Integer, Double> share = new HashMap<>();
        fields.forEach((f, list) -> share.put(f, list.stream().filter(p -> p.crop().equals(main)).count() / (double) list.size()));
        List<Integer> order = new ArrayList<>(fields.keySet());
        order.sort(Comparator.comparingDouble((Integer f) -> -share.get(f)).thenComparingInt(f -> f));
        List<Plot> queue = new ArrayList<>();
        for (int f : order) queue.addAll(fields.get(f));

        List<Farmer> byCapacity = new ArrayList<>(farmers);
        byCapacity.sort(Comparator.comparingDouble((Farmer f) -> -f.capacity()).thenComparing(Farmer::id));
        Map<String, List<Plot>> patches = new LinkedHashMap<>();
        int i = 0;
        for (Farmer f : byCapacity) {
            List<Plot> mine = new ArrayList<>();
            double carried = 0;
            while (i < queue.size() && carried + queue.get(i).load() <= f.capacity() + 1e-9) {
                carried += queue.get(i).load();
                mine.add(queue.get(i++));
            }
            patches.put(f.id(), mine);
        }
        return new Result(patches, new ArrayList<>(queue.subList(i, queue.size())));
    }
}
