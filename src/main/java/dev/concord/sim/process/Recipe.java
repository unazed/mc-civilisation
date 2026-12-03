package dev.concord.sim.process;

import dev.concord.sim.Baking;
import dev.concord.sim.econ.Json;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * What a machine does to items, from a JSON file (`data/<ns>/concord/recipe/*.json`): the machine
 * it runs on, items in and out (counts may be fractions, like an eighth of a coal), and the effort
 * a batch takes. Effort is in its kind's own unit: WORKER hours of standard work (a better worker
 * gets through it faster), HEAT ticks of fuel burn (a furnace's unit), ROTATION joules taken off the
 * shaft (torque × angle).
 */
public record Recipe(String id, String machine, List<Stack> inputs, List<Stack> outputs, Effort effort) {
    public record Stack(String item, double count) {
    }

    public enum Kind { WORKER, HEAT, ROTATION }

    public record Effort(Kind kind, double amount) {
    }

    /** Baking's work units an hour of standard work (`Baking.Rules` counts work in these). */
    public static final double WORK_PER_HOUR = 1000;
    /** An oven burns this many ticks of fuel a tick it bakes. */
    public static final double OVEN_BURN_RATE = 4;

    public static Recipe parse(String id, String json) {
        Object v = Json.parse(json);
        if (!(v instanceof Map<?, ?> m)) throw new IllegalArgumentException(id + ": not an object");
        String machine = string(m, "machine", id);
        Object e = m.get("effort");
        if (!(e instanceof Map<?, ?> em)) throw new IllegalArgumentException(id + ": no effort");
        Kind kind = Kind.valueOf(string(em, "kind", id).toUpperCase(java.util.Locale.ROOT));
        double amount = number(em.get("amount"), id + ": effort amount");
        if (!(amount > 0)) throw new IllegalArgumentException(id + ": effort must be more than 0");
        return new Recipe(id, machine, stacks(m.get("inputs"), id), stacks(m.get("outputs"), id), new Effort(kind, amount));
    }

    private static String string(Map<?, ?> m, String key, String id) {
        Object v = m.get(key);
        if (!(v instanceof String s) || s.isEmpty()) throw new IllegalArgumentException(id + ": no " + key);
        return s;
    }

    private static double number(Object v, String what) {
        if (!(v instanceof Number n) || !Double.isFinite(n.doubleValue())) throw new IllegalArgumentException(what + " isn't a number");
        return n.doubleValue();
    }

    private static List<Stack> stacks(Object v, String id) {
        List<Stack> out = new ArrayList<>();
        if (v == null) return out;
        if (!(v instanceof List<?> l)) throw new IllegalArgumentException(id + ": items must be a list");
        for (Object o : l) {
            if (!(o instanceof Map<?, ?> s)) throw new IllegalArgumentException(id + ": an item must be an object");
            double count = s.containsKey("count") ? number(s.get("count"), id + ": count") : 1;
            out.add(new Stack(string(s, "item", id), count));
        }
        return List.copyOf(out);
    }

    /** The first recipe for a machine, or null. */
    public static Recipe of(Collection<Recipe> all, String machine) {
        for (Recipe r : all) if (r.machine().equals(machine)) return r;
        return null;
    }

    /** How much of an item a recipe takes, 0 if none. */
    public double takes(String item) {
        for (Stack s : inputs) if (s.item().equals(item)) return s.count();
        return 0;
    }

    /**
     * The bakehouse's numbers from its machines' recipes: milling from the quern's worker hours,
     * baking from the oven's heat (its time at the oven's burn rate) and its flour. What's missing
     * stays as {@link Baking#STANDARD}.
     */
    public static Baking.Rules baking(Collection<Recipe> all, String quern, String oven, String flour) {
        Baking.Rules d = Baking.STANDARD;
        Recipe q = of(all, quern), o = of(all, oven);
        double mill = q != null && q.effort().kind() == Kind.WORKER ? q.effort().amount() * WORK_PER_HOUR : d.millTicks();
        double burn = o != null && o.effort().kind() == Kind.HEAT ? o.effort().amount() : d.burnPerLoaf();
        double take = o != null ? o.takes(flour) : 0;
        int perLoaf = take >= 1 ? (int) Math.round(take) : d.flourPerLoaf();
        return new Baking.Rules(mill, o != null ? burn / OVEN_BURN_RATE : d.bakeTicks(), perLoaf, (int) Math.round(burn));
    }
}
