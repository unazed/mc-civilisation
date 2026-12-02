package dev.concord.sim;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Who works where. Workplaces fill in priority order (high first; on a tie, by kind: food before
 * research). Each opening takes the best fit among villagers without a job: most experience in
 * that work, then longest-serving. If none is free, it takes the newest worker from a workplace of
 * lower priority. Nobody moves without a reason: existing jobs stay unless the workplace is gone,
 * over its want, or a higher priority is short. Pinned villagers never move. Plain Java, unit tested.
 */
public final class JobAllocation {
    /** A priority is a signed number: higher fills first, 0 unless the chief says otherwise. */
    public static final int LOW = -9, NORMAL = 0, HIGH = 9;

    /** A workplace: its key, how many it wants (after its cap), priority, kind order (lower first on ties), and its profession. */
    public record Workplace(String key, int want, int priority, int kindOrder, String profession) {
    }

    /** A villager: when they arrived (earlier = longer-serving), experience per profession, current job (or null), pinned. */
    public record Worker(String id, long arrived, Map<String, Long> worked, String current, boolean pinned) {
    }

    private JobAllocation() {
    }

    public static Map<String, String> allocate(List<Workplace> workplaces, List<Worker> workers) {
        List<Workplace> order = new ArrayList<>(workplaces);
        order.sort(Comparator.comparingInt((Workplace w) -> -w.priority()).thenComparingInt(Workplace::kindOrder)
                .thenComparing(Workplace::key));
        Map<String, Workplace> byKey = new HashMap<>();
        for (Workplace w : order) byKey.put(w.key(), w);

        Map<String, String> job = new LinkedHashMap<>();
        Map<String, Worker> byId = new HashMap<>();
        for (Worker v : workers) {
            byId.put(v.id(), v);
            job.put(v.id(), v.current() != null && byKey.containsKey(v.current()) ? v.current() : null);
        }
        // Over its want: the newest unpinned workers leave.
        for (Workplace w : order) {
            List<Worker> at = at(w.key(), job, byId);
            at.sort(Comparator.comparingLong(Worker::arrived).reversed());
            int extra = at.size() - w.want();
            for (Worker v : at) {
                if (extra <= 0) break;
                if (v.pinned()) continue;
                job.put(v.id(), null);
                extra--;
            }
        }
        // Fill, highest priority first.
        for (Workplace w : order) {
            while (at(w.key(), job, byId).size() < w.want()) {
                Worker pick = bestFree(w, job, workers);
                if (pick == null) pick = bump(w, order, job, byId);
                if (pick == null) break;
                job.put(pick.id(), w.key());
            }
        }
        return job;
    }

    private static List<Worker> at(String key, Map<String, String> job, Map<String, Worker> byId) {
        List<Worker> out = new ArrayList<>();
        job.forEach((id, k) -> {
            if (key.equals(k)) out.add(byId.get(id));
        });
        return out;
    }

    /** The best villager without a job: most experience in the work, then longest-serving. */
    private static Worker bestFree(Workplace w, Map<String, String> job, List<Worker> workers) {
        Worker best = null;
        for (Worker v : workers) {
            if (job.get(v.id()) != null || v.pinned()) continue;
            if (best == null || better(v, best, w.profession())) best = v;
        }
        return best;
    }

    private static boolean better(Worker a, Worker b, String profession) {
        long ea = a.worked().getOrDefault(profession, 0L), eb = b.worked().getOrDefault(profession, 0L);
        if (ea != eb) return ea > eb;
        return a.arrived() < b.arrived();
    }

    /** The newest unpinned worker at the lowest-priority workplace below this one's priority, or null. */
    private static Worker bump(Workplace w, List<Workplace> order, Map<String, String> job, Map<String, Worker> byId) {
        for (int i = order.size() - 1; i >= 0; i--) {
            Workplace lower = order.get(i);
            if (lower.priority() >= w.priority()) break;
            List<Worker> at = at(lower.key(), job, byId);
            at.removeIf(Worker::pinned);
            if (at.isEmpty()) continue;
            at.sort(Comparator.comparingLong(Worker::arrived).reversed());
            return at.get(0);
        }
        return null;
    }
}
