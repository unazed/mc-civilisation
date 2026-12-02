package dev.concord.sim;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Who works where, worked out afresh every time (the owner's model): nobody holds a job by having
 * had it. Workplaces are served a priority level at a time, the highest first. Within a level,
 * each workplace first takes its specialists: free villagers whose own best skill is its work,
 * the most experienced first. Whoever is left floats: the openings still unfilled at that level
 * take, by kind (food before research), villagers with no specialism of their own before another
 * trade's specialists, then the most experienced in the work. So a villager takes a job when it's
 * what they're best at and it has room, and otherwise goes wherever hands are short; a higher
 * priority can still take a lower one's specialist when there's nobody else.
 *
 * <p>It settles by itself: working a job builds skill in it, so its holders keep winning it, and
 * only someone better moves them. Between equals (new villagers have no skill at all) the one
 * already there keeps it, then anyone without a job, then the longest-serving. Pinned villagers
 * never move, and count against their workplace's openings. Plain Java, unit tested.
 */
public final class JobAllocation {
    /** A priority is a signed number: higher fills first, 0 unless the chief says otherwise. */
    public static final int LOW = -9, NORMAL = 0, HIGH = 9;

    /** A workplace: its key, how many it wants (after its cap), priority, kind order (lower first on ties), and its profession. */
    public record Workplace(String key, int want, int priority, int kindOrder, String profession) {
    }

    /** A villager: when they arrived (earlier = longer-serving), experience per profession, current job (or null), pinned. */
    public record Worker(String id, long arrived, Map<String, Long> worked, String current, boolean pinned) {
        long experience(String profession) {
            return worked.getOrDefault(profession, 0L);
        }

        /** Their most experience in any one profession (0: none at all). */
        long best() {
            long best = 0;
            for (long n : worked.values()) best = Math.max(best, n);
            return best;
        }

        /** Whether this work is what they're best at (and they've done some). */
        boolean specialist(String profession) {
            long mine = experience(profession);
            return mine > 0 && mine >= best();
        }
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
        Map<String, Integer> open = new HashMap<>();
        for (Workplace w : order) open.put(w.key(), Math.max(0, w.want()));
        List<Worker> free = new ArrayList<>();
        for (Worker v : workers) {
            boolean stays = v.pinned() && v.current() != null && byKey.containsKey(v.current());
            job.put(v.id(), stays ? v.current() : null);
            if (stays) open.merge(v.current(), -1, Integer::sum); // a pinned villager holds their place, over the want or not
            else if (!v.pinned()) free.add(v);
        }

        for (int i = 0; i < order.size(); ) {
            int level = order.get(i).priority(), end = i;
            while (end < order.size() && order.get(end).priority() == level) end++;
            List<Workplace> tier = order.subList(i, end);
            // Specialists first: the work they're best at, while it has room.
            for (Workplace w : tier) {
                fill(w, free, job, open, true);
            }
            // Then whoever's left goes where hands are short.
            for (Workplace w : tier) {
                fill(w, free, job, open, false);
            }
            i = end;
        }
        return job;
    }

    /** Fills a workplace's openings from the free villagers, the best fit first: only its specialists, or anyone. */
    private static void fill(Workplace w, List<Worker> free, Map<String, String> job, Map<String, Integer> open, boolean specialists) {
        while (open.get(w.key()) > 0) {
            Worker pick = null;
            for (Worker v : free) {
                if (specialists && !v.specialist(w.profession())) continue;
                if (pick == null || better(v, pick, w)) pick = v;
            }
            if (pick == null) return;
            free.remove(pick);
            job.put(pick.id(), w.key());
            open.merge(w.key(), -1, Integer::sum);
        }
    }

    /**
     * Whether a fits this workplace better than b: someone with no other trade before another
     * trade's specialist, then more experience in the work; between equals the one already
     * there, then one without a job, then the longest-serving.
     */
    private static boolean better(Worker a, Worker b, Workplace w) {
        String p = w.profession();
        boolean awayA = elsewhere(a, p), awayB = elsewhere(b, p);
        if (awayA != awayB) return !awayA;
        long ea = a.experience(p), eb = b.experience(p);
        if (ea != eb) return ea > eb;
        int sa = standing(a, w), sb = standing(b, w);
        if (sa != sb) return sa < sb;
        if (a.arrived() != b.arrived()) return a.arrived() < b.arrived();
        return a.id().compareTo(b.id()) < 0;
    }

    /** Whether their trade is some other work than this. */
    private static boolean elsewhere(Worker v, String profession) {
        return v.best() > 0 && !v.specialist(profession);
    }

    /** 0 already here, 1 without a job, 2 at another workplace. */
    private static int standing(Worker v, Workplace w) {
        return w.key().equals(v.current()) ? 0 : v.current() == null ? 1 : 2;
    }
}
