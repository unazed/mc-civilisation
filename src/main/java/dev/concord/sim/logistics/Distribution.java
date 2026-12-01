package dev.concord.sim.logistics;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * How a structure shares out a batch of one good: its rules for that good, top down, each taking
 * its cut and passing the rest on. A destination never gets more than it has room for; what no
 * rule takes stays where it is. "Itself" is a destination like any other.
 */
public final class Distribution {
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

    private static double clean(double v) {
        return Double.isNaN(v) ? 0 : v;
    }

    private static long whole(double v) {
        return (long) Math.floor(Math.max(0, clean(v)));
    }
}
