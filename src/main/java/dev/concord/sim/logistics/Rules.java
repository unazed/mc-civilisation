package dev.concord.sim.logistics;

import dev.concord.sim.logistics.Distribution.Kind;
import dev.concord.sim.logistics.Distribution.Rule;

import java.util.ArrayList;
import java.util.List;

/**
 * Changes to a good's list of rules, as the chief makes them: every one gives back a new list, and
 * one that can't be made gives back the list as it was. A destination appears once in a list.
 */
public final class Rules {
    /** What a rule switched to a number a day, or to a share, starts at. */
    public static final double AMOUNT = 16, SHARE = 0.5;

    private Rules() {
    }

    private static boolean has(List<Rule> rules, String to) {
        for (Rule r : rules) if (r.to().equals(to)) return true;
        return false;
    }

    /** A new last rule: the destination takes whatever's left. */
    public static List<Rule> add(List<Rule> rules, String to) {
        if (has(rules, to)) return rules;
        List<Rule> out = new ArrayList<>(rules);
        out.add(new Rule(to, Kind.REST, 0));
        return out;
    }

    public static List<Rule> remove(List<Rule> rules, int index) {
        if (index < 0 || index >= rules.size()) return rules;
        List<Rule> out = new ArrayList<>(rules);
        out.remove(index);
        return out;
    }

    /** Every rule for a destination gone (it was unlinked). */
    public static List<Rule> strip(List<Rule> rules, String to) {
        if (!has(rules, to)) return rules;
        List<Rule> out = new ArrayList<>(rules);
        out.removeIf(r -> r.to().equals(to));
        return out;
    }

    /** Only the rules for destinations still allowed (the structure's links changed). */
    public static List<Rule> keep(List<Rule> rules, java.util.Set<String> allowed) {
        List<Rule> out = new ArrayList<>(rules);
        return out.removeIf(r -> !allowed.contains(r.to())) ? out : rules;
    }

    /** One place up (dir -1) or down (+1) the order. */
    public static List<Rule> move(List<Rule> rules, int index, int dir) {
        int other = index + dir;
        if (Math.abs(dir) != 1 || index < 0 || index >= rules.size() || other < 0 || other >= rules.size()) return rules;
        List<Rule> out = new ArrayList<>(rules);
        out.set(index, rules.get(other));
        out.set(other, rules.get(index));
        return out;
    }

    /** The rule sends to somewhere else (not somewhere already in the list). */
    public static List<Rule> retarget(List<Rule> rules, int index, String to) {
        if (index < 0 || index >= rules.size() || has(rules, to)) return rules;
        List<Rule> out = new ArrayList<>(rules);
        out.set(index, new Rule(to, rules.get(index).kind(), rules.get(index).value()));
        return out;
    }

    /** The rule's amount becomes another kind, with that kind's starting value. */
    public static List<Rule> kind(List<Rule> rules, int index, Kind kind) {
        if (index < 0 || index >= rules.size() || rules.get(index).kind() == kind) return rules;
        List<Rule> out = new ArrayList<>(rules);
        out.set(index, new Rule(rules.get(index).to(), kind, kind == Kind.AMOUNT ? AMOUNT : kind == Kind.SHARE ? SHARE : 0));
        return out;
    }

    /** A typed value: whole units a day for an amount, 0 to 1 for a share; other kinds have none. */
    public static List<Rule> value(List<Rule> rules, int index, double value) {
        if (index < 0 || index >= rules.size() || Double.isNaN(value)) return rules;
        Rule r = rules.get(index);
        double v = switch (r.kind()) {
            case AMOUNT -> Math.floor(Math.max(0, Math.min(value, 1_000_000)));
            case SHARE -> Math.max(0, Math.min(1, value));
            default -> r.value();
        };
        if (v == r.value()) return rules;
        List<Rule> out = new ArrayList<>(rules);
        out.set(index, new Rule(r.to(), r.kind(), v));
        return out;
    }

    /**
     * Whether some of a batch can be left with nowhere to go even when there's room everywhere:
     * no rule sends all that's left (rest, or max) to somewhere other than the structure itself.
     */
    public static boolean leaves(List<Rule> rules, String self) {
        for (Rule r : rules) {
            if (!r.to().equals(self) && (r.kind() == Kind.REST || r.kind() == Kind.MAX)) return false;
        }
        return true;
    }
}
