package dev.concord.world;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A resource family: minerals that occur together, with one layer of deposits. Loaded from data.
 *
 * @param density  deposits per region (64 × 64 chunks, about 1,000 × 1,000 blocks), min and max
 * @param size     deposit area in chunks, min and max
 * @param depth    blocks below the local ground the family occupies, min and max
 * @param only     biome tags a deposit centre must be in (any of them); empty means anywhere
 * @param likelier biome tag to how much likelier a centre there is (1.5 = 1.5×)
 */
public record Family(String id, String main, Map<String, Double> companions, double[] density, double[] size,
                     int[] depth, List<String> only, Map<String, Double> likelier) {

    /**
     * The biome multiplier for a centre with these tags: 0 outside an "only" biome, else the
     * largest bonus (over 1) times the strongest penalty (under 1) that applies.
     */
    public double weight(Set<String> tags) {
        if (!only.isEmpty() && only.stream().noneMatch(tags::contains)) return 0;
        double bonus = 1, penalty = 1;
        for (Map.Entry<String, Double> e : likelier.entrySet()) {
            if (!tags.contains(e.getKey())) continue;
            bonus = Math.max(bonus, e.getValue());
            penalty = Math.min(penalty, e.getValue());
        }
        return bonus * penalty;
    }

    public double maxWeight() {
        double w = 1;
        for (double v : likelier.values()) w = Math.max(w, v);
        return w;
    }

    /**
     * From a parsed data file:
     * {"main": "…", "companions": {"…": 0.09}, "density": [4, 6], "size": [100, 400],
     *  "depth": [16, 64], "only": ["c:is_swamp"], "likelier": {"c:is_mountain": 1.5}}
     */
    @SuppressWarnings("unchecked")
    public static Family fromJson(String id, Map<String, Object> m) {
        Map<String, Double> comp = new LinkedHashMap<>();
        ((Map<String, Object>) m.getOrDefault("companions", Map.of())).forEach((k, v) -> comp.put(k, ((Number) v).doubleValue()));
        Map<String, Double> like = new LinkedHashMap<>();
        ((Map<String, Object>) m.getOrDefault("likelier", Map.of())).forEach((k, v) -> like.put(k, ((Number) v).doubleValue()));
        List<String> only = new ArrayList<>();
        for (Object o : (List<Object>) m.getOrDefault("only", List.of())) only.add((String) o);
        return new Family(id, (String) m.get("main"), comp, pair(m.get("density")), pair(m.get("size")),
                ints(m.getOrDefault("depth", List.of(0.0, 64.0))), only, like);
    }

    @SuppressWarnings("unchecked")
    private static double[] pair(Object o) {
        List<Object> l = (List<Object>) o;
        return new double[]{((Number) l.get(0)).doubleValue(), ((Number) l.get(1)).doubleValue()};
    }

    private static int[] ints(Object o) {
        double[] d = pair(o);
        return new int[]{(int) d[0], (int) d[1]};
    }
}
