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
 * gets through it faster), HEAT joules of heat taken in at or above a temperature (°C, the effort's
 * "temperature"), ROTATION joules taken off the shaft (torque × angle), BURN kg of fuel burnt (a
 * firebox: the fuel is its import, from Fuel's group). Liquids a batch takes ("fluids": litres of a
 * fluid, by its id in Fluids) are apart from the items: they come from tanks, never stockpiles, so
 * nothing that plans items (Flow, the chains) sees them.
 */
public record Recipe(String id, String machine, List<Stack> inputs, List<Stack> outputs, Effort effort, List<Liquid> fluids, List<Outflow> fluidsOut) {
    public Recipe(String id, String machine, List<Stack> inputs, List<Stack> outputs, Effort effort) {
        this(id, machine, inputs, outputs, effort, List.of(), List.of());
    }

    public Recipe(String id, String machine, List<Stack> inputs, List<Stack> outputs, Effort effort, List<Liquid> fluids) {
        this(id, machine, inputs, outputs, effort, fluids, List.of());
    }

    /** So many litres of a fluid a batch gives off ("fluids_out"), and what it carries (shares of its mass by name: silt in a washing table's water). */
    public record Outflow(String fluid, double litres, Map<String, Double> carries) {
    }

    public record Stack(String item, double count) {
    }

    /** So many litres of a fluid a batch. */
    public record Liquid(String fluid, double litres) {
    }

    public enum Kind { WORKER, HEAT, ROTATION, BURN }

    /** temperature: the least a HEAT batch is worked at (°C; NaN for none). */
    public record Effort(Kind kind, double amount, double temperature) {
        public Effort(Kind kind, double amount) {
            this(kind, amount, Double.NaN);
        }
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
        double temperature = em.containsKey("temperature") ? number(em.get("temperature"), id + ": effort temperature") : Double.NaN;
        return new Recipe(id, machine, stacks(m.get("inputs"), id), stacks(m.get("outputs"), id), new Effort(kind, amount, temperature),
                liquids(m.get("fluids"), id), outflows(m.get("fluids_out"), id));
    }

    private static List<Outflow> outflows(Object v, String id) {
        List<Outflow> out = new ArrayList<>();
        for (Liquid l : liquids(v, id)) out.add(new Outflow(l.fluid(), l.litres(), Map.of()));
        if (v instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                if (!(list.get(i) instanceof Map<?, ?> s) || !(s.get("carries") instanceof Map<?, ?> c)) continue;
                Map<String, Double> carries = new java.util.LinkedHashMap<>();
                for (Map.Entry<?, ?> e : c.entrySet()) carries.put(String.valueOf(e.getKey()), number(e.getValue(), id + ": carries"));
                out.set(i, new Outflow(out.get(i).fluid(), out.get(i).litres(), Map.copyOf(carries)));
            }
        }
        return List.copyOf(out);
    }

    private static List<Liquid> liquids(Object v, String id) {
        List<Liquid> out = new ArrayList<>();
        if (v == null) return out;
        if (!(v instanceof List<?> l)) throw new IllegalArgumentException(id + ": fluids must be a list");
        for (Object o : l) {
            if (!(o instanceof Map<?, ?> s)) throw new IllegalArgumentException(id + ": a fluid must be an object");
            double litres = number(s.get("litres"), id + ": litres");
            if (!(litres > 0)) throw new IllegalArgumentException(id + ": litres must be more than 0");
            out.add(new Liquid(string(s, "fluid", id), litres));
        }
        return List.copyOf(out);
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

    /** The first recipe for a machine done with this kind of effort, or null. */
    public static Recipe of(Collection<Recipe> all, String machine, Kind kind) {
        for (Recipe r : all) if (r.machine().equals(machine) && r.effort().kind() == kind) return r;
        return null;
    }

    /** How many litres of a fluid a batch takes, 0 if none. */
    public double litres(String fluid) {
        for (Liquid l : fluids) if (l.fluid().equals(fluid)) return l.litres();
        return 0;
    }

    /** How much of an item a recipe takes, 0 if none. */
    public double takes(String item) {
        for (Stack s : inputs) if (s.item().equals(item)) return s.count();
        return 0;
    }

    /**
     * Milling and baking's numbers for labour values: milling from the quern's worker hours, a loaf's
     * flour from the recipe that takes it (the kneading trough's: a dough a loaf). Baking's work and
     * fuel stay {@link Baking#STANDARD}'s (the oven bakes on a firebox's heat now). What's missing
     * stays standard too.
     */
    public static Baking.Rules baking(Collection<Recipe> all, String quern, String kneader, String flour) {
        Baking.Rules d = Baking.STANDARD;
        Recipe q = of(all, quern, Kind.WORKER), o = null;
        for (Recipe r : all) if (o == null && r.machine().equals(kneader)) o = r;
        double mill = q != null ? q.effort().amount() * WORK_PER_HOUR : d.millTicks();
        double take = o != null ? o.takes(flour) : 0;
        int perLoaf = take >= 1 ? (int) Math.round(take) : d.flourPerLoaf();
        return new Baking.Rules(mill, d.bakeTicks(), perLoaf, d.burnPerLoaf());
    }

    /** The batch this recipe makes on a machine: whole items in and out, its time in effort units, its burn. */
    public Batches.Spec spec() {
        int[] in = new int[inputs.size()], out = new int[outputs.size()];
        for (int i = 0; i < in.length; i++) in[i] = (int) Math.round(inputs.get(i).count());
        for (int i = 0; i < out.length; i++) out[i] = (int) Math.round(outputs.get(i).count());
        return switch (effort.kind()) {
            case WORKER -> new Batches.Spec(in, out, effort.amount() * WORK_PER_HOUR, 0);
            case HEAT, ROTATION, BURN -> new Batches.Spec(in, out, effort.amount(), 0);
        };
    }

    /** The quern's batch from the bakehouse's numbers: a wheat to a flour. */
    public static Batches.Spec quern(Baking.Rules r) {
        return new Batches.Spec(new int[]{1}, new int[]{1}, r.millTicks(), 0);
    }

    /** The oven's batch: a loaf's flour to a loaf, burning a loaf's burn over a loaf's time. */
    public static Batches.Spec oven(Baking.Rules r) {
        return new Batches.Spec(new int[]{r.flourPerLoaf()}, new int[]{1}, r.bakeTicks(), r.bakeTicks() <= 0 ? 0 : r.burnPerLoaf() / r.bakeTicks());
    }
}
