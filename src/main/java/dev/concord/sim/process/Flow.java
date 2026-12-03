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
 * passes between them and at what rates. A machine's recipe is inferred (the owner's call): the first
 * of the recipes it can run (by id) whose inputs are all to be had, from the imports or made inside;
 * made inside counts as it's found, so a chain settles in a few rounds. Rates are batches a game hour
 * (1000 ticks): a hand machine at one standard worker, a heat one at its burn rate, a shaft-driven one
 * at the power it's given now. Each item's supply meets its demand: short, every edge carrying it is
 * starved; over, oversupplied; and what nothing inside takes is an export.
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
    public record Machine(String type, List<Recipe> recipes, double power, String fuel, double fuelBurn) {
        public Machine(String type, List<Recipe> recipes, double power) {
            this(type, recipes, power, null, 0);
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

    /** machineGroups: the group each machine is in, in the machines' order. */
    public record Result(List<Group> groups, List<End> imports, List<End> exports, List<Edge> edges, List<String> problems,
                         List<String> machineGroups) {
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

    public static Result of(List<Machine> machines, Collection<String> stock) {
        return of(machines, stock, Map.of());
    }

    /**
     * plans: imports' rates as the chief plans them (items a game hour): the flow takes them as that
     * import's supply, whatever's in stock. Without a plan an import is unlimited if there's any in stock.
     */
    public static Result of(List<Machine> machines, Collection<String> stock, Map<String, Double> plans) {
        Set<String> had = new HashSet<>(stock);
        had.addAll(plans.keySet());
        stock = had;
        // Recipes: settle what each machine runs, internal outputs counting as they turn up.
        Set<String> have = new HashSet<>(stock);
        Recipe[] chosen = new Recipe[machines.size()];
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
        // Run: each group at its capacity cut to its scarcest input, in rounds until it settles.
        Map<String, Double> running = new HashMap<>();
        for (String g : cap.keySet()) running.put(g, cap.get(g)[0]);
        Map<String, Double> supply = new HashMap<>(), demand = new HashMap<>();
        for (int round = 0; round < 20; round++) {
            supply.clear();
            demand.clear();
            for (String item : items) {
                double s = 0, d = 0;
                if (!makers.containsKey(item)) s = plans.containsKey(item) ? plans.get(item) : stock.contains(item) ? Double.POSITIVE_INFINITY : 0;
                for (String g : makers.getOrDefault(item, List.of())) s += running.get(g) * count(recipeOf.get(g).outputs(), item);
                for (String g : takers.getOrDefault(item, List.of())) d += cap.get(g)[0] * count(recipeOf.get(g).inputs(), item);
                supply.put(item, s);
                demand.put(item, d);
            }
            boolean moved = false;
            for (String g : cap.keySet()) {
                Recipe r = recipeOf.get(g);
                double run = cap.get(g)[0];
                if (r != null) {
                    for (Recipe.Stack in : r.inputs()) {
                        double d = demand.get(in.item()), s = supply.get(in.item());
                        if (d > EPS && s < d) run = Math.min(run, cap.get(g)[0] * s / d);
                    }
                }
                if (Math.abs(run - running.get(g)) > EPS) moved = true;
                running.put(g, run);
            }
            if (!moved) break;
        }
        // Edges, ends and problems.
        List<Edge> edges = new ArrayList<>();
        List<End> imports = new ArrayList<>(), exports = new ArrayList<>();
        Map<String, Double> shortBy = new LinkedHashMap<>();
        for (String item : items) {
            double s = supply.get(item), d = demand.get(item);
            boolean imported = !makers.containsKey(item);
            State st = imported && !stock.contains(item) ? State.MISSING : s < d - 1e-6 ? State.STARVED
                    : takers.containsKey(item) && (makers.containsKey(item) || plans.containsKey(item)) && s > d + 1e-6 ? State.OVER : State.OK;
            if (st == State.STARVED) shortBy.put(item, d - s);
            List<String> to = takers.getOrDefault(item, List.of());
            double given = Math.min(s, d);
            if (imported) {
                imports.add(new End(item, d, stock.contains(item)));
                for (String g : to) edges.add(new Edge("in:" + item, g, item, share(g, item, recipeOf, cap, d, given), st));
                continue;
            }
            for (String m : makers.get(item)) {
                double made = running.get(m) * count(recipeOf.get(m).outputs(), item), part = s > EPS ? made / s : 0;
                for (String g : to) edges.add(new Edge(m, g, item, part * share(g, item, recipeOf, cap, d, given), st));
                double left = Math.max(0, s - d);
                if (left > EPS || to.isEmpty()) edges.add(new Edge(m, "out:" + item, item, part * (to.isEmpty() ? s : left), State.OK));
            }
            double out = to.isEmpty() ? s : Math.max(0, s - d);
            if (out > EPS || to.isEmpty()) exports.add(new End(item, out, true));
        }
        List<String> problems = new ArrayList<>();
        for (End e : imports) if (!e.available()) problems.add("missing:" + e.item());
        shortBy.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
                .forEach(e -> problems.add("short:" + e.getKey() + ":" + e.getValue()));
        for (String t : idle) problems.add("idle:" + t);
        List<Group> groups = new ArrayList<>();
        for (String g : cap.keySet()) groups.add(new Group(g, typeOf.get(g), recipeOf.get(g), counts.get(g), cap.get(g)[0], running.get(g)));
        return new Result(groups, imports, exports, edges, problems, java.util.Arrays.asList(groupOf));
    }

    /** What a taker gets of an item: its share of what's given, by what it would take. */
    private static double share(String g, String item, Map<String, Recipe> recipeOf, Map<String, double[]> cap, double demand, double given) {
        double want = cap.get(g)[0] * count(recipeOf.get(g).inputs(), item);
        return demand > EPS ? given * want / demand : 0;
    }

    private static double count(List<Recipe.Stack> stacks, String item) {
        double n = 0;
        for (Recipe.Stack s : stacks) if (s.item().equals(item)) n += s.count();
        return n;
    }
}
