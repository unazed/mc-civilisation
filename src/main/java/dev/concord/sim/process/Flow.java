package dev.concord.sim.process;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * A workshop's processes in theory: which recipe each machine runs, how its machines group, what
 * passes between them and at what rates. A machine runs the recipe the chief picked for it, or one
 * inferred (the owner's call): one whose make another machine's recipe takes ({@link #wanted}), else
 * the first of the recipes it can run (by id) whose inputs are all to be had, from the imports or
 * made inside; made inside counts as it's found, so a chain settles in a few
 * rounds. Rates are batches a game hour (1000 ticks): a hand machine at one standard worker, a heat
 * one at its burn rate, a shaft-driven one at the power it's given now.
 * <p>
 * Goods pass along lines: the chief's, or left to itself every maker of an item feeds every group
 * that takes it, and an item nothing inside makes comes in as an import. A source shares what it
 * has over its lines by what each taker wants, a taker never getting more than it wants; short, its
 * lines in are starved; over, the source's lines are oversupplied, and what's left leaves as an export.
 */
public final class Flow {
    private Flow() {
    }

    /**
     * One machine: its type (a block id), the recipes it can run with the effort it has, the effort
     * it's given a second in its recipes' unit (W for rotation and heat, kg/s for burning), and for
     * burning the fuel (null: none) and what an item of it weighs (kg): a burn recipe then takes its
     * kg ÷ that of the fuel a batch, as an input.
     */
    public record Machine(String type, List<Recipe> recipes, double power, String fuel, double fuelBurn, String pinned) {
        public Machine(String type, List<Recipe> recipes, double power) {
            this(type, recipes, power, null, 0, null);
        }

        public Machine(String type, List<Recipe> recipes, double power, String fuel, double fuelBurn) {
            this(type, recipes, power, fuel, fuelBurn, null);
        }

        /** As this, running the recipe with that id whatever's to be had (null: inferred). */
        public Machine pin(String recipe) {
            return new Machine(type, recipes, power, fuel, fuelBurn, recipe);
        }

        /** Its recipes with the fuel a burn batch takes among the inputs. */
        List<Recipe> fuelled() {
            if (fuel == null || !(fuelBurn > 0)) return recipes;
            List<Recipe> out = new ArrayList<>();
            for (Recipe r : recipes) {
                if (r.effort().kind() != Recipe.Kind.BURN) {
                    out.add(r);
                    continue;
                }
                List<Recipe.Stack> in = new ArrayList<>(r.inputs());
                in.add(new Recipe.Stack(fuel, r.effort().amount() / fuelBurn));
                out.add(new Recipe(r.id(), r.machine(), List.copyOf(in), r.outputs(), r.effort()));
            }
            return out;
        }
    }

    /** Machines of a type running one recipe (null: none they can run); batches a game hour at most, and as things stand. */
    public record Group(String id, String type, Recipe recipe, int count, double capacity, double running) {
    }

    public enum State { OK, STARVED, OVER, MISSING }

    /** A line: from a group or an import ("in:item") to a group or an export ("out:item"), an item, items a game hour. */
    public record Edge(String from, String to, String item, double rate, State state) {
    }

    /** An item from outside (available: there's some to be had) or going out, and its rate a game hour. */
    public record End(String item, double rate, boolean available) {
    }

    /** A line the chief drew: from a group or an import ("in:item") to a group, carrying an item. */
    public record Line(String from, String to, String item) {
    }

    /**
     * machineGroups: the group each machine is in, in the machines' order. unlinked: items nothing
     * inside makes that some group takes but no line brings in (only with the chief's lines).
     */
    public record Result(List<Group> groups, List<End> imports, List<End> exports, List<Edge> edges, List<String> problems,
                         List<String> machineGroups, List<String> unlinked) {
    }

    private static final double EPS = 1e-9;

    /** Batches a game hour one machine manages on a recipe. */
    public static double rate(Recipe r, double power) {
        double a = r.effort().amount();
        return switch (r.effort().kind()) {
            case WORKER -> 1 / a;
            case HEAT, ROTATION, BURN -> Math.max(0, power) * 50 / a; // a game hour is 50 s
        };
    }

    private static boolean runnable(Recipe r, Set<String> have) {
        for (Recipe.Stack s : r.inputs()) if (!have.contains(s.item())) return false;
        return true;
    }

    /**
     * What a machine left to itself makes because another here is on a recipe that takes it (a forge
     * heats blooms for an anvil told to hammer them), whatever's in stock; of several wanted, the one
     * the fewest machines make yet, then the first by id. Null: nothing it can make is wanted, or it
     * has only the one recipe.
     */
    private static Recipe wanted(Machine m, Recipe[] chosen) {
        if (m.recipes().size() < 2) return null;
        List<Recipe> rs = new ArrayList<>(m.fuelled());
        rs.sort(Comparator.comparing(Recipe::id));
        Recipe best = null;
        int fewest = Integer.MAX_VALUE;
        for (Recipe r : rs) {
            int takers = 0, makers = 0;
            for (Recipe c : chosen) {
                if (c == null) continue;
                if (c.id().equals(r.id())) makers++;
                for (Recipe.Stack o : r.outputs()) if (c.takes(o.item()) > 0) takers++;
            }
            if (takers == 0 || makers >= fewest) continue;
            best = r;
            fewest = makers;
        }
        return best;
    }

    public static Result of(List<Machine> machines, Collection<String> stock) {
        return of(machines, stock, Map.of());
    }

    /**
     * plans: imports' rates as the chief plans them (items a game hour): the flow takes them as that
     * import's supply, whatever's in stock. Without a plan an import is unlimited if there's any in stock.
     */
    public static Result of(List<Machine> machines, Collection<String> stock, Map<String, Double> plans) {
        return of(machines, stock, plans, null);
    }

    /**
     * lines: the chief's (null: left to itself). One that doesn't fit what's there now (a group gone,
     * an item it no longer makes or takes, an import of something made inside) is left out.
     */
    public static Result of(List<Machine> machines, Collection<String> stock, Map<String, Double> plans, List<Line> lines) {
        Set<String> had = new HashSet<>(stock);
        had.addAll(plans.keySet());
        stock = had;
        // Recipes: settle what each machine runs, internal outputs counting as they turn up.
        Set<String> have = new HashSet<>(stock);
        Recipe[] chosen = new Recipe[machines.size()];
        for (int i = 0; i < machines.size(); i++) {
            String pin = machines.get(i).pinned();
            if (pin == null) continue;
            for (Recipe r : machines.get(i).fuelled()) {
                if (!r.id().equals(pin)) continue;
                chosen[i] = r;
                for (Recipe.Stack o : r.outputs()) have.add(o.item());
                break;
            }
        }
        for (int i = 0; i < machines.size(); i++) {
            if (chosen[i] != null) continue;
            chosen[i] = wanted(machines.get(i), chosen);
            if (chosen[i] != null) for (Recipe.Stack o : chosen[i].outputs()) have.add(o.item());
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = 0; i < machines.size(); i++) {
                if (chosen[i] != null) continue;
                List<Recipe> rs = new ArrayList<>(machines.get(i).fuelled());
                rs.sort(Comparator.comparing(Recipe::id));
                for (Recipe r : rs) {
                    if (!runnable(r, have)) continue;
                    chosen[i] = r;
                    for (Recipe.Stack o : r.outputs()) have.add(o.item());
                    changed = true;
                    break;
                }
            }
        }
        // A machine with nothing it can run shows its first recipe, its inputs missing.
        List<String> idle = new ArrayList<>();
        String[] groupOf = new String[machines.size()];
        for (int i = 0; i < machines.size(); i++) {
            if (chosen[i] != null || machines.get(i).recipes().isEmpty()) continue;
            List<Recipe> rs = new ArrayList<>(machines.get(i).fuelled());
            rs.sort(Comparator.comparing(Recipe::id));
            chosen[i] = rs.get(0);
            if (!idle.contains(machines.get(i).type())) idle.add(machines.get(i).type());
        }
        // Groups by type and recipe.
        Map<String, double[]> cap = new TreeMap<>();
        Map<String, Integer> counts = new HashMap<>();
        Map<String, Recipe> recipeOf = new HashMap<>();
        Map<String, String> typeOf = new HashMap<>();
        for (int i = 0; i < machines.size(); i++) {
            Machine m = machines.get(i);
            Recipe r = chosen[i];
            String id = m.type() + "|" + (r == null ? "" : r.id());
            groupOf[i] = id;
            cap.computeIfAbsent(id, k -> new double[1])[0] += r == null ? 0 : rate(r, m.power());
            counts.merge(id, 1, Integer::sum);
            recipeOf.put(id, r);
            typeOf.put(id, m.type());
        }
        // Items: who makes and who takes each.
        Map<String, List<String>> makers = new TreeMap<>(), takers = new TreeMap<>();
        for (String g : cap.keySet()) {
            Recipe r = recipeOf.get(g);
            if (r == null) continue;
            for (Recipe.Stack s : r.outputs()) makers.computeIfAbsent(s.item(), k -> new ArrayList<>()).add(g);
            for (Recipe.Stack s : r.inputs()) takers.computeIfAbsent(s.item(), k -> new ArrayList<>()).add(g);
        }
        Set<String> items = new TreeSet<>(makers.keySet());
        items.addAll(takers.keySet());
        // The lines: the chief's that fit, or every maker to every taker, an import where nothing makes it.
        List<Line> drawn = new ArrayList<>();
        Set<Line> seen = new HashSet<>();
        if (lines == null) {
            for (String item : items) {
                for (String t : takers.getOrDefault(item, List.of())) {
                    if (makers.containsKey(item)) for (String m : makers.get(item)) drawn.add(new Line(m, t, item));
                    else drawn.add(new Line("in:" + item, t, item));
                }
            }
        } else {
            for (Line l : lines) {
                boolean from = l.from().equals("in:" + l.item()) ? !makers.containsKey(l.item())
                        : makers.getOrDefault(l.item(), List.of()).contains(l.from());
                if (from && takers.getOrDefault(l.item(), List.of()).contains(l.to()) && seen.add(l)) drawn.add(l);
            }
        }
        // Each taker's want of each input, at its capacity.
        Map<String, Double> want = new HashMap<>();
        for (Line l : drawn) want.put(l.to() + ">" + l.item(), cap.get(l.to())[0] * count(recipeOf.get(l.to()).inputs(), l.item()));
        // Run: each group at its capacity cut to its scarcest input, in rounds until it settles.
        Map<String, Double> running = new HashMap<>();
        for (String g : cap.keySet()) running.put(g, cap.get(g)[0]);
        double[] given = new double[drawn.size()];
        Map<String, Double> got = new HashMap<>(), has = new HashMap<>();
        for (int round = 0; round < 20; round++) {
            share(drawn, want, running, recipeOf, makers, had, plans, given, got, has);
            boolean moved = false;
            for (String g : cap.keySet()) {
                Recipe r = recipeOf.get(g);
                double run = cap.get(g)[0];
                if (r != null) {
                    for (Recipe.Stack in : r.inputs()) {
                        String key = g + ">" + in.item();
                        double d = want.getOrDefault(key, 0.0), s = got.getOrDefault(key, 0.0);
                        if (!want.containsKey(key)) run = 0; // nothing brings it in
                        else if (d > EPS && s < d) run = Math.min(run, cap.get(g)[0] * s / d);
                    }
                }
                if (Math.abs(run - running.get(g)) > EPS) moved = true;
                running.put(g, run);
            }
            if (!moved) break;
        }
        share(drawn, want, running, recipeOf, makers, had, plans, given, got, has);
        // Edges, ends and problems.
        Map<String, Double> left = new HashMap<>(has);
        for (int i = 0; i < drawn.size(); i++) left.merge(drawn.get(i).from() + ">" + drawn.get(i).item(), -given[i], Double::sum);
        List<Edge> edges = new ArrayList<>();
        List<End> imports = new ArrayList<>(), exports = new ArrayList<>();
        Map<String, Double> shortBy = new LinkedHashMap<>();
        for (int i = 0; i < drawn.size(); i++) {
            Line l = drawn.get(i);
            String key = l.to() + ">" + l.item();
            boolean imported = l.from().startsWith("in:");
            double spare = left.getOrDefault(l.from() + ">" + l.item(), 0.0);
            State st = imported && !stock.contains(l.item()) ? State.MISSING : got.get(key) < want.get(key) - 1e-6 ? State.STARVED
                    : (!imported || plans.containsKey(l.item())) && Double.isFinite(spare) && spare > 1e-6 ? State.OVER : State.OK;
            edges.add(new Edge(l.from(), l.to(), l.item(), given[i], st));
        }
        Set<String> counted = new HashSet<>();
        for (Line l : drawn) {
            String key = l.to() + ">" + l.item();
            if (!counted.add(key)) continue;
            double gap = want.get(key) - got.get(key);
            if (gap > 1e-6) shortBy.merge(l.item(), gap, Double::sum);
        }
        List<String> unlinked = new ArrayList<>(), unfed = new ArrayList<>();
        for (String item : items) {
            boolean imported = !makers.containsKey(item);
            List<String> to = takers.getOrDefault(item, List.of());
            for (String t : to) {
                if (!want.containsKey(t + ">" + item) && !unfed.contains(item)) unfed.add(item);
            }
            if (imported) {
                double d = 0;
                boolean linked = false;
                for (Line l : drawn) {
                    if (!l.from().equals("in:" + item)) continue;
                    linked = true;
                    d += want.get(l.to() + ">" + item);
                }
                if (linked) imports.add(new End(item, d, stock.contains(item)));
                else unlinked.add(item);
                continue;
            }
            double out = 0;
            boolean anyLine = false;
            for (String m : makers.get(item)) {
                boolean lined = false;
                for (Line l : drawn) if (l.from().equals(m) && l.item().equals(item)) lined = anyLine = true;
                double spare = Math.max(0, left.getOrDefault(m + ">" + item, 0.0));
                if (spare > EPS || !lined) edges.add(new Edge(m, "out:" + item, item, spare, State.OK));
                out += spare;
            }
            if (out > EPS || !anyLine) exports.add(new End(item, out, true));
        }
        List<String> problems = new ArrayList<>();
        for (End e : imports) if (!e.available()) problems.add("missing:" + e.item());
        for (String item : unfed) problems.add("unlinked:" + item);
        shortBy.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
                .forEach(e -> problems.add("short:" + e.getKey() + ":" + e.getValue()));
        for (String t : idle) problems.add("idle:" + t);
        List<Group> groups = new ArrayList<>();
        for (String g : cap.keySet()) groups.add(new Group(g, typeOf.get(g), recipeOf.get(g), counts.get(g), cap.get(g)[0], running.get(g)));
        return new Result(groups, imports, exports, edges, problems, java.util.Arrays.asList(groupOf), unlinked);
    }

    /**
     * Shares each source's goods over its lines: by what each taker wants, never more than it wants.
     * An import's is its plan, or all that's wanted while there's some in stock. given: each line's
     * rate; got: each taker's of an item ("group>item"); has: each source's of an item.
     */
    private static void share(List<Line> drawn, Map<String, Double> want, Map<String, Double> running, Map<String, Recipe> recipeOf,
                              Map<String, List<String>> makers, Set<String> stock, Map<String, Double> plans,
                              double[] given, Map<String, Double> got, Map<String, Double> has) {
        has.clear();
        got.clear();
        for (Map.Entry<String, List<String>> e : makers.entrySet()) {
            for (String m : e.getValue()) has.put(m + ">" + e.getKey(), running.get(m) * count(recipeOf.get(m).outputs(), e.getKey()));
        }
        Map<String, Double> asked = new HashMap<>();
        for (Line l : drawn) {
            String src = l.from() + ">" + l.item();
            if (l.from().startsWith("in:")) {
                has.putIfAbsent(src, plans.containsKey(l.item()) ? plans.get(l.item()) : stock.contains(l.item()) ? Double.POSITIVE_INFINITY : 0);
            }
            asked.merge(src, want.get(l.to() + ">" + l.item()), Double::sum);
        }
        for (int i = 0; i < drawn.size(); i++) {
            Line l = drawn.get(i);
            String src = l.from() + ">" + l.item();
            double w = want.get(l.to() + ">" + l.item()), s = has.getOrDefault(src, 0.0), d = asked.get(src);
            given[i] = d <= EPS ? 0 : Double.isInfinite(s) ? w : s * w / d;
            got.merge(l.to() + ">" + l.item(), given[i], Double::sum);
        }
        // A taker fed more than it wants by several sources takes from each in proportion.
        for (int i = 0; i < drawn.size(); i++) {
            String key = drawn.get(i).to() + ">" + drawn.get(i).item();
            double w = want.get(key), g = got.get(key);
            if (g > w + EPS && g > 0) given[i] *= w / g;
        }
        for (String key : new ArrayList<>(got.keySet())) got.put(key, Math.min(got.get(key), want.get(key)));
    }

    private static double count(List<Recipe.Stack> stacks, String item) {
        double n = 0;
        for (Recipe.Stack s : stacks) if (s.item().equals(item)) n += s.count();
        return n;
    }
}
