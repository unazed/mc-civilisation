package dev.concord.sim.process;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * A container in a workshop as its flow sees it (the owner's ask, 2026-12-22): with no lines it takes
 * anything and gives anything to any machine. The chief can pull lines to and from it, and a side
 * with a line does only what's linked: in, the items its lines bring (a maker's, or an import kept
 * there); out, those items to those groups. The flow's rates don't know of boxes: they hold what
 * passes, they don't make or use any of it.
 * <p>
 * An item is asked about through what its lines' names match ({@code is}): a line may carry a group of
 * items (fuel).
 */
public record Box(String id, List<Flow.Line> in, List<Flow.Line> out) {
    /** What a box's id starts with; the rest is its place (BlockPos.asLong). */
    public static final String PREFIX = "box:";

    public static boolean isBox(String id) {
        return id.startsWith(PREFIX);
    }

    /** Whether a line has a box at either end. */
    public static boolean on(Flow.Line l) {
        return isBox(l.from()) || isBox(l.to());
    }

    /** A box with those of the lines that are its own and fit the flow as it is now (the rest wait, as a flow's own do). */
    public static Box of(String id, List<Flow.Line> lines, Flow.Result flow) {
        List<Flow.Line> in = new ArrayList<>(), out = new ArrayList<>();
        for (Flow.Line l : lines) {
            if (l.to().equals(id) && brings(flow, l)) in.add(l);
            if (l.from().equals(id) && takes(flow, l)) out.add(l);
        }
        return new Box(id, List.copyOf(in), List.copyOf(out));
    }

    private static boolean brings(Flow.Result flow, Flow.Line l) {
        if (l.from().equals("in:" + l.item())) {
            return flow.unlinked().contains(l.item()) || flow.imports().stream().anyMatch(e -> e.item().equals(l.item()));
        }
        Recipe r = recipe(flow, l.from());
        return r != null && r.outputs().stream().anyMatch(s -> s.item().equals(l.item()));
    }

    private static boolean takes(Flow.Result flow, Flow.Line l) {
        Recipe r = recipe(flow, l.to());
        return r != null && r.takes(l.item()) > 0;
    }

    private static Recipe recipe(Flow.Result flow, String group) {
        for (Flow.Group g : flow.groups()) if (g.id().equals(group)) return g.recipe();
        return null;
    }

    /** Whether a line brings it here. */
    public boolean asks(Predicate<String> is) {
        return in.stream().anyMatch(l -> is.test(l.item()));
    }

    /** Whether it may be put in. */
    public boolean accepts(Predicate<String> is) {
        return in.isEmpty() || asks(is);
    }

    /** Whether a line takes it to a group. */
    public boolean feeds(String group, Predicate<String> is) {
        return out.stream().anyMatch(l -> l.to().equals(group) && is.test(l.item()));
    }

    /** Whether a group's machines may be filled with it from here. */
    public boolean gives(String group, Predicate<String> is) {
        return out.isEmpty() || feeds(group, is);
    }

    /** Whether a line brings it here from a group. */
    public boolean from(String group, String item) {
        return in.stream().anyMatch(l -> l.from().equals(group) && l.item().equals(item));
    }

    /** Whether it stays here till a machine takes it, and isn't carted on (an import linked here isn't carted straight back). used: it's one of the workshop's imports. */
    public boolean keeps(Predicate<String> is, boolean used) {
        return out.isEmpty() ? used : out.stream().anyMatch(l -> is.test(l.item())) || in.stream().anyMatch(l -> l.from().startsWith("in:") && is.test(l.item()));
    }
}
