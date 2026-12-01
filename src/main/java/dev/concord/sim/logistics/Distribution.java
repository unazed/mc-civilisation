package dev.concord.sim.logistics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * How a structure shares out a batch of one good: its rules for that good, top down, each taking
 * its cut and passing the rest on. A destination never gets more than it has room for; what no
 * rule takes stays where it is. "Itself" is a destination like any other.
 */
public final class Distribution {
    /** The id rules use for the structure doing the sharing out. */
    public static final String SELF = "self";

    private Distribution() {
    }

    /**
     * MAX: up to what the destination is asking for. REST: everything left. AMOUNT: at most value
     * a day. SHARE: value (0 to 1) of the whole batch.
     */
    public enum Kind { MAX, REST, AMOUNT, SHARE }

    public record Rule(String to, Kind kind, double value) {
    }

    /** What a destination takes right now: what it's asking for, and what it has room for. */
    public record Taker(long wants, long room) {
    }

    /** What lasts between a good's batches: units sent to each destination today, and what shares still owe (under a unit each). */
    public static final class Tally {
        private final Map<String, Long> sent = new HashMap<>();
        private final Map<String, Double> owed = new HashMap<>();

        public void newDay() {
            sent.clear();
        }

        public long sent(String to) {
            return sent.getOrDefault(to, 0L);
        }

        public Tally() {
        }

        /** A tally as it was saved. */
        public Tally(Map<String, Long> sent, Map<String, Double> owed) {
            this.sent.putAll(sent);
            this.owed.putAll(owed);
        }

        /** A copy to plan with: a plan counts what it would send, and only what's really sent should stay counted. */
        public Tally copy() {
            return new Tally(sent, owed);
        }

        /** Units really sent to a destination. */
        public void add(String to, long n) {
            if (n > 0) sent.merge(to, n, Long::sum);
        }

        /** Takes on what a plan's copy left owed to shares. */
        public void keepOwed(Tally planned) {
            owed.clear();
            owed.putAll(planned.owed);
        }

        public Map<String, Long> sentToday() {
            return java.util.Collections.unmodifiableMap(sent);
        }

        public Map<String, Double> owed() {
            return java.util.Collections.unmodifiableMap(owed);
        }
    }

    /** Units for each rule, in the rules' order, and what none of them took. */
    public record Result(long[] given, long left) {
    }

    /** takers answers for a destination's id (null: it takes nothing). */
    public static Result allot(long batch, List<Rule> rules, Function<String, Taker> takers, Tally tally) {
        long left = Math.max(0, batch);
        long[] given = new long[rules.size()];
        Map<String, Long> taken = new HashMap<>();
        for (int i = 0; i < rules.size(); i++) {
            Rule r = rules.get(i);
            Taker t = takers.apply(r.to());
            if (t == null) continue;
            long before = taken.getOrDefault(r.to(), 0L);
            double due = r.kind() != Kind.SHARE ? 0
                    : Math.max(0, Math.min(1, clean(r.value()))) * Math.max(0, batch) + tally.owed.getOrDefault(r.to(), 0.0);
            long cap = switch (r.kind()) {
                case MAX -> t.wants() - before;
                case REST -> Long.MAX_VALUE;
                case AMOUNT -> whole(r.value()) - tally.sent(r.to());
                case SHARE -> (long) Math.floor(due + 1e-9);
            };
            long n = Math.max(0, Math.min(Math.min(cap, left), t.room() - before));
            // A share that couldn't all be sent stays owed, but never more than one unit: a full destination mustn't build a backlog.
            if (r.kind() == Kind.SHARE) tally.owed.put(r.to(), Math.max(0, Math.min(1, due - n)));
            given[i] = n;
            left -= n;
            if (n > 0) {
                taken.merge(r.to(), n, Long::sum);
                tally.sent.merge(r.to(), n, Long::sum);
            }
        }
        return new Result(given, left);
    }

    /** One walk's drop: a destination and how much of each good it gets. */
    public record Stop(String to, Map<String, Long> goods) {
    }

    /**
     * A load shared out: the stops to make, in the order destinations first take something, what
     * the carrier's own structure keeps (never a stop: it's already there), and what nothing took.
     */
    public record Plan(List<Stop> stops, Map<String, Long> kept, Map<String, Long> left) {
    }

    /**
     * Shares out everything a carrier holds, each good by its own rules. self is the id the rules
     * use for the carrier's own structure. takers answers for a destination and a good.
     */
    public static Plan plan(Map<String, Long> load, Function<String, List<Rule>> rules, BiFunction<String, String, Taker> takers,
                            Function<String, Tally> tallies, String self) {
        Map<String, Map<String, Long>> drops = new LinkedHashMap<>();
        Map<String, Long> kept = new LinkedHashMap<>(), left = new LinkedHashMap<>();
        for (Map.Entry<String, Long> e : load.entrySet()) {
            String good = e.getKey();
            List<Rule> list = rules.apply(good);
            if (list == null) list = List.of();
            Result r = allot(e.getValue(), list, to -> takers.apply(to, good), tallies.apply(good));
            for (int i = 0; i < list.size(); i++) {
                if (r.given()[i] <= 0) continue;
                String to = list.get(i).to();
                if (to.equals(self)) kept.merge(good, r.given()[i], Long::sum);
                else drops.computeIfAbsent(to, k -> new LinkedHashMap<>()).merge(good, r.given()[i], Long::sum);
            }
            if (r.left() > 0) left.put(good, r.left());
        }
        List<Stop> stops = new ArrayList<>();
        drops.forEach((to, goods) -> stops.add(new Stop(to, goods)));
        return new Plan(stops, kept, left);
    }

    private static double clean(double v) {
        return Double.isNaN(v) ? 0 : v;
    }

    private static long whole(double v) {
        return (long) Math.floor(Math.max(0, clean(v)));
    }
}
