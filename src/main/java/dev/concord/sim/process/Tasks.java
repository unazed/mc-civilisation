package dev.concord.sim.process;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A workshop's task board (the owner's model): workers aren't given machines; a task is there only
 * while its conditions hold, and a free worker takes the most pressing one, or waits.
 * <ul>
 * <li>WORK: a hand machine with a batch it can start (its inputs in, room for its outputs) and nobody at it;</li>
 * <li>MOVE: an internal edge, a maker holding the item and a taker with room for it;</li>
 * <li>FETCH: an import edge, a taker with room and some of it in the stores;</li>
 * <li>HAUL: an export edge, a maker holding the item, past what the takers inside have room for;</li>
 * <li>what a machine holds that its recipe has no part in (left from the one it was on before) goes as a
 * MOVE to a machine inside that takes it, else as a HAUL;</li>
 * <li>WATER: a machine wanting water carried to it (nothing plumbs it), and some in the workshop's tanks: a pail.</li>
 * </ul>
 * Pressing: a taker that's emptier, a maker that's fuller (a machine about to stop either way); work
 * at a hand machine counts as half pressing. Of two as pressing, the bigger load goes first. Amounts are what one load can be: at most carry.
 */
public final class Tasks {
    private Tasks() {
    }

    /** A machine as the board sees it: its group in the flow, what it holds and has room for by item, whether it's a hand machine, and what's left in it from another recipe. */
    public record Machine(String id, String group, Map<String, Integer> holds, Map<String, Integer> room, int size,
                          boolean hand, boolean ready, boolean manned, double thirst, double waterHolds, Set<String> left) {
        /** One that wants no water carried. */
        public Machine(String id, String group, Map<String, Integer> holds, Map<String, Integer> room, int size,
                       boolean hand, boolean ready, boolean manned) {
            this(id, group, holds, room, size, hand, ready, manned, 0, 0, Set.of());
        }

        int held(String item) {
            return holds.getOrDefault(item, 0);
        }

        int roomFor(String item) {
            return room.getOrDefault(item, 0);
        }
    }

    public enum Kind { WORK, MOVE, FETCH, HAUL, WATER }

    /** from/to: machine ids; FETCH has no from (the stores), HAUL no to (the rules); WATER's amount is litres, from the tanks. */
    public record Task(Kind kind, String from, String to, String item, int amount, double pressing) {
    }

    /** stores: what there is to fetch, by item, or by "group>item" where a group can't have all of it. */
    public static List<Task> board(List<Machine> machines, List<Flow.Edge> edges, Map<String, Long> stores, int carry, Set<String> claimed) {
        return board(machines, edges, stores, carry, claimed, 0, 0);
    }

    /** As above, with water to carry: what the workshop's tanks hold (L) and a pail's worth. A machine dry of it is as pressing as an empty taker. */
    public static List<Task> board(List<Machine> machines, List<Flow.Edge> edges, Map<String, Long> stores, int carry, Set<String> claimed,
                                   double tankLitres, double pail) {
        List<Task> out = new ArrayList<>();
        for (Machine m : machines) {
            int litres = (int) Math.floor(Math.min(Math.min(m.thirst(), pail), tankLitres) + 1e-9);
            if (litres <= 0 || claimed.contains("water|" + m.id())) continue;
            out.add(new Task(Kind.WATER, null, m.id(), "", litres, m.waterHolds() <= 0 ? 1 : Math.min(1, m.thirst() / m.waterHolds())));
        }
        for (Machine m : machines) {
            if (m.hand() && m.ready() && !m.manned() && !claimed.contains("work|" + m.id())) out.add(new Task(Kind.WORK, null, m.id(), "", 0, 0.5));
        }
        Set<String> seen = new HashSet<>();
        for (Flow.Edge e : edges) {
            String key = e.from() + ">" + e.to() + ">" + e.item();
            if (!seen.add(key)) continue;
            String item = e.item();
            if (e.from().startsWith("in:")) {
                long stock = stores.getOrDefault(e.to() + ">" + item, stores.getOrDefault(item, 0L));
                if (stock <= 0) continue;
                for (Machine t : of(machines, e.to())) {
                    int n = (int) Math.min(Math.min(t.roomFor(item), carry), stock);
                    if (n <= 0 || claimed.contains("in|" + t.id() + "|" + item)) continue;
                    out.add(new Task(Kind.FETCH, null, t.id(), item, n, emptier(t, item)));
                }
            } else if (e.to().startsWith("out:")) {
                // What its own lines inside still have room for stays to be carried there.
                int roomInside = 0;
                for (Flow.Edge x : edges) {
                    if (!x.item().equals(item) || !x.from().equals(e.from()) || x.to().startsWith("out:")) continue;
                    for (Machine t : of(machines, x.to())) roomInside += t.roomFor(item);
                }
                for (Machine m : of(machines, e.from())) {
                    int n = Math.min(Math.max(0, m.held(item) - roomInside), carry);
                    if (n <= 0 || claimed.contains("out|" + m.id() + "|" + item)) continue;
                    out.add(new Task(Kind.HAUL, m.id(), null, item, n, fuller(m, item)));
                }
            } else {
                for (Machine m : of(machines, e.from())) {
                    if (m.held(item) <= 0 || claimed.contains("out|" + m.id() + "|" + item)) continue;
                    for (Machine t : of(machines, e.to())) {
                        int n = Math.min(Math.min(m.held(item), t.roomFor(item)), carry);
                        if (n <= 0 || claimed.contains("in|" + t.id() + "|" + item)) continue;
                        out.add(new Task(Kind.MOVE, m.id(), t.id(), item, n, Math.max(emptier(t, item), fuller(m, item))));
                    }
                }
            }
        }
        for (Machine m : machines) {
            for (String item : m.left()) {
                if (m.held(item) <= 0 || claimed.contains("out|" + m.id() + "|" + item)) continue;
                boolean taken = false; // a machine here takes it: it's kept for that, though it's full just now
                for (Machine t : machines) {
                    if (t == m || !t.room().containsKey(item)) continue;
                    taken = true;
                    int n = Math.min(Math.min(m.held(item), t.roomFor(item)), carry);
                    if (n <= 0 || claimed.contains("in|" + t.id() + "|" + item)) continue;
                    out.add(new Task(Kind.MOVE, m.id(), t.id(), item, n, 1)); // it's in the way of what the machine's on now
                }
                if (!taken) out.add(new Task(Kind.HAUL, m.id(), null, item, Math.min(m.held(item), carry), 1));
            }
        }
        out.sort(Comparator.comparingDouble((Task t) -> -t.pressing()).thenComparing(t -> t.kind().ordinal())
                .thenComparingInt(t -> -t.amount())
                .thenComparing(t -> String.valueOf(t.to())).thenComparing(t -> String.valueOf(t.from())));
        return out;
    }

    /** The claim a worker holds while doing a task, so nobody else takes the same one. */
    public static List<String> claims(Task t) {
        return switch (t.kind()) {
            case WORK -> List.of("work|" + t.to());
            case WATER -> List.of("water|" + t.to());
            case FETCH -> List.of("in|" + t.to() + "|" + t.item());
            case HAUL -> List.of("out|" + t.from() + "|" + t.item());
            case MOVE -> List.of("out|" + t.from() + "|" + t.item(), "in|" + t.to() + "|" + t.item());
        };
    }

    private static List<Machine> of(List<Machine> machines, String group) {
        List<Machine> out = new ArrayList<>();
        for (Machine m : machines) if (m.group().equals(group)) out.add(m);
        return out;
    }

    /** 1 for a taker with none of the item, 0 for one that's full. */
    private static double emptier(Machine t, String item) {
        int held = t.held(item), cap = held + t.roomFor(item);
        return cap <= 0 ? 0 : 1 - held / (double) cap;
    }

    /** 1 for a maker whose output is full, towards 0 for one holding little. */
    private static double fuller(Machine m, String item) {
        return m.size() <= 0 ? 0 : Math.min(1, m.held(item) / (double) m.size());
    }
}
