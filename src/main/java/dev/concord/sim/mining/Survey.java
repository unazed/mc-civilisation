package dev.concord.sim.mining;

import dev.concord.sim.mining.Geology.Lode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a colony knows of a chunk: each mineral's abundance (0..1) as it was when looked at, so a
 * survey goes stale as the chunk is worked.
 *
 * @param time the level's day time when it was taken
 */
public record Survey(long time, Map<String, Double> abundance) {
    public Survey {
        abundance = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(abundance));
    }

    public static Survey of(long time, List<Lode> lodes) {
        Map<String, Double> a = new LinkedHashMap<>();
        for (Lode l : lodes) a.put(l.mineral(), l.now());
        return new Survey(time, a);
    }

    public Reading reading(String mineral) {
        return Reading.of(abundance.getOrDefault(mineral, 0.0));
    }
}
