package dev.concord.sim.chains;

import dev.concord.sim.forecast.Scenario;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Processing chains: raw goods followed through the structures that work them into their final
 * outputs, as docs/chains.json lists them. A step belongs to the chain of its first input (its
 * main input); its other inputs are shared, and link to the chain that makes them. Every path from
 * a raw good to an output has a yield, a worth in meals and the labour in one output, split by
 * kind of work. All of a step's labour goes into its first output: byproducts count as free.
 */
public final class Chains {
    public static final String PLANNED = "planned";

    /** The file: the exported tables beside it, goods the tables lack or name badly, raw goods' sources, and the steps. */
    public record Spec(String tables, Map<String, Good> goods, Map<String, Source> sources, List<Step> steps) {
    }

    /** A good's name, nutrition points and base hours, each replacing the tables' when set. */
    public record Good(String name, Double points, Double base) {
    }

    /** Where a raw good comes from. Hours is the labour in one unit (the good's base value when unset). */
    public record Source(String structure, String work, String status, String group, Double hours) {
    }

    public record Amount(String item, double count) {
    }

    /** One recipe at a structure. Hours is the labour in one batch. */
    public record Step(String structure, String work, String status, double hours, List<Amount> inputs, List<Amount> outputs) {
        public Amount main() {
            return inputs.get(0);
        }

        public Amount made() {
            return outputs.get(0);
        }

        public boolean planned() {
            return PLANNED.equals(status);
        }
    }

    /** A step along a path, and the good it leaves. */
    public record Hop(Step step, String good) {
    }

    /** One way from a raw good to an output: outputs per raw unit, and the hours in one output by kind of work. */
    public record Path(String raw, List<Hop> hops, double yield, Map<String, Double> labour) {
        public String leaf() {
            return hops.get(hops.size() - 1).good();
        }

        public double hours() {
            double sum = 0;
            for (double h : labour.values()) sum += h;
            return sum;
        }
    }

    public record Chain(String id, String raw, List<Path> paths) {
    }

    /** A structure elsewhere that takes one of a chain's goods as a shared input, and the chain it's on. */
    public record Use(String structure, String chain) {
    }

    private final Spec spec;
    private final Map<String, Scenario.Item> items;
    private final double mealPoints;
    private final List<Chain> chains = new ArrayList<>();
    private final Map<String, String> chainOf = new LinkedHashMap<>();

    public Chains(Spec spec, Map<String, Scenario.Item> items, double mealPoints) {
        this.spec = spec;
        this.items = items == null ? Map.of() : items;
        this.mealPoints = mealPoints;
        for (Step s : steps()) {
            if (s.inputs() == null || s.inputs().isEmpty() || s.outputs() == null || s.outputs().isEmpty()) {
                throw new IllegalArgumentException(s.structure() + " needs an input and an output");
            }
            for (Amount a : s.inputs()) check(s, a);
            for (Amount a : s.outputs()) check(s, a);
        }
        Set<String> ids = new HashSet<>();
        for (Step s : steps()) {
            String raw = s.main().item();
            if (!root(raw) || chainOf.containsKey(raw)) continue;
            List<Path> paths = new ArrayList<>();
            Map<String, Double> labour = new LinkedHashMap<>();
            labour.put(rawWork(raw), rawHours(raw));
            walk(raw, raw, new ArrayList<>(), 1, labour, new HashSet<>(), paths);
            String id = id(name(raw), ids);
            chains.add(new Chain(id, raw, paths));
            chainOf.putIfAbsent(raw, id);
            for (Path p : paths) for (Hop h : p.hops()) chainOf.putIfAbsent(h.good(), id);
        }
    }

    /**
     * Whether a good starts a chain of its own: it has a source (a mined good stays raw even when a
     * step also gives some off), or no step makes it as its main output (a byproduct, worked on
     * further by steps of its own).
     */
    private boolean root(String item) {
        if (source(item) != null) return true;
        for (Step s : steps()) if (s.made().item().equals(item)) return false;
        return true;
    }

    private static void check(Step s, Amount a) {
        if (a.item() == null || !(a.count() > 0)) throw new IllegalArgumentException(s.structure() + " has an amount without an item or a count");
    }

    private void walk(String raw, String good, List<Hop> hops, double yield, Map<String, Double> labour, Set<String> seen, List<Path> out) {
        boolean ended = true;
        if (seen.add(good)) {
            for (Step s : steps()) {
                if (!s.main().item().equals(good)) continue;
                ended = false;
                double made = s.made().count();
                Map<String, Double> next = new LinkedHashMap<>();
                for (Map.Entry<String, Double> e : labour.entrySet()) next.put(e.getKey(), e.getValue() * s.main().count() / made);
                next.merge(work(s), s.hours() / made, Double::sum);
                for (Amount a : s.inputs().subList(1, s.inputs().size())) {
                    next.merge(name(a.item()).toLowerCase(Locale.ROOT), a.count() * labour(a.item()) / made, Double::sum);
                }
                List<Hop> hopsNext = new ArrayList<>(hops);
                hopsNext.add(new Hop(s, s.made().item()));
                walk(raw, s.made().item(), hopsNext, yield * made / s.main().count(), next, seen, out);
            }
            seen.remove(good);
        }
        if (ended && !hops.isEmpty()) out.add(new Path(raw, List.copyOf(hops), yield, labour));
    }

    private static String id(String name, Set<String> taken) {
        String base = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (base.isEmpty()) base = "chain";
        String id = base;
        for (int n = 2; !taken.add(id); n++) id = base + "-" + n;
        return id;
    }

    private List<Step> steps() {
        return spec.steps() == null ? List.of() : spec.steps();
    }

    public List<Chain> chains() {
        return chains;
    }

    /** The chain a good is on (as its raw good or anything made along it), or null. */
    public String chainOf(String item) {
        return chainOf.get(item);
    }

    /** The step that makes an item (as any of its outputs), or null for a raw good. */
    public Step producer(String item) {
        for (Step s : steps()) for (Amount a : s.outputs()) if (a.item().equals(item)) return s;
        return null;
    }

    public Source source(String item) {
        return spec.sources() == null ? null : spec.sources().get(item);
    }

    public String name(String item) {
        Good g = spec.goods() == null ? null : spec.goods().get(item);
        if (g != null && g.name() != null) return g.name();
        String path = item.substring(item.indexOf(':') + 1).replace('_', ' ');
        return path.isEmpty() ? item : Character.toUpperCase(path.charAt(0)) + path.substring(1);
    }

    /** Meals in one unit, as villagers eat it. */
    public double meals(String item) {
        Good g = spec.goods() == null ? null : spec.goods().get(item);
        Scenario.Item it = items.get(item);
        double points = g != null && g.points() != null ? g.points() : it == null ? 0 : it.points();
        return mealPoints > 0 ? points / mealPoints : 0;
    }

    /** Hours in one unit: a raw good's own, else its step's hours and inputs over what the step makes. */
    public double labour(String item) {
        return labour(item, new HashSet<>());
    }

    private double labour(String item, Set<String> seen) {
        if (source(item) != null) return rawHours(item);
        Step s = producer(item);
        if (s == null || !seen.add(item)) return rawHours(item);
        double sum = s.hours();
        for (Amount a : s.inputs()) sum += a.count() * labour(a.item(), seen);
        seen.remove(item);
        return s.made().item().equals(item) ? sum / s.made().count() : 0;
    }

    private double rawHours(String item) {
        Source src = source(item);
        if (src != null && src.hours() != null) return src.hours();
        Good g = spec.goods() == null ? null : spec.goods().get(item);
        if (g != null && g.base() != null) return g.base();
        Scenario.Item it = items.get(item);
        return it == null ? 0 : it.base();
    }

    private String rawWork(String item) {
        Source src = source(item);
        return src != null && src.work() != null ? src.work() : name(item).toLowerCase(Locale.ROOT);
    }

    private static String work(Step s) {
        return s.work() != null ? s.work() : s.structure().toLowerCase(Locale.ROOT);
    }

    /** Whether a good can't be had yet: its step, or a raw good's source, is only planned. */
    public boolean planned(String item) {
        Source src = source(item);
        if (src != null) return PLANNED.equals(src.status());
        Step s = producer(item);
        return s != null && s.planned();
    }

    /** Whether nothing on the chain is built past its raw good. */
    public boolean planned(Chain c) {
        for (Path p : c.paths()) for (Hop h : p.hops()) if (!h.step().planned()) return false;
        return true;
    }

    public boolean food(Chain c) {
        for (Path p : c.paths()) if (meals(p.leaf()) > 0) return true;
        return false;
    }

    /** The filter a chain sits under: its source's group, else Food when something on it ends up eaten. */
    public String group(Chain c) {
        return group(c, new HashSet<>());
    }

    /** A byproduct's chain sits with the chain that gives it off. */
    private String group(Chain c, Set<String> seen) {
        Source src = source(c.raw());
        if (src != null && src.group() != null) return src.group();
        Step from = producer(c.raw());
        if (from != null && seen.add(c.id())) {
            String on = chainOf(from.main().item());
            for (Chain other : chains) if (other.id().equals(on)) return group(other, seen);
        }
        return food(c) ? "Food" : "Other";
    }

    /** Structures on other chains that take this chain's goods as shared inputs. */
    public List<Use> usedBy(Chain c) {
        List<Use> out = new ArrayList<>();
        for (Step s : steps()) {
            String on = chainOf(s.made().item());
            if (c.id().equals(on)) continue;
            for (Amount a : s.inputs().subList(1, s.inputs().size())) {
                Use use = new Use(s.structure(), on);
                if (c.id().equals(chainOf(a.item())) && !out.contains(use)) out.add(use);
            }
        }
        return out;
    }
}
