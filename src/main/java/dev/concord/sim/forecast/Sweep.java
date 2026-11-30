package dev.concord.sim.forecast;

import dev.concord.sim.econ.Json;
import dev.concord.sim.econ.Probe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * A sweep: a blueprint varied along axes (each value sets blueprint paths, by expressions over
 * the axis values), every point forecast over the same seeds, and each run reduced to balance
 * metrics. Across seeds a metric gets its median, p10, p90, mean and how often it happened (for
 * events like a shortfall, whose metric is infinite when it never came). Targets check stats at
 * chosen points; lines mark where a stat crosses a threshold along each axis (critical points).
 */
public final class Sweep {
    private Sweep() {
    }

    public record Spec(String name, String base, int days, int seeds, long seed, List<Axis> axes, List<Event> events, String balance) {
    }

    /** An axis: its name, its values, and the blueprint paths each value sets ("villagers[0].count": "farmers"). */
    public record Axis(String name, List<Double> values, Map<String, String> set) {
    }

    /** What balance means here: targets to meet, and lines whose crossings are the critical points. */
    public record Balance(List<Target> targets, List<Line> lines) {
    }

    /**
     * A stat (median, p10, p90, mean, share, min, max) of a metric at the points matching `at`,
     * within min..max; `sweep` limits it to the sweep of that name.
     */
    public record Target(String name, String sweep, Map<String, Double> at, String metric, String stat, Double min, Double max) {
    }

    /** A threshold on a metric's stat; where it's crossed along an axis is a critical point. */
    public record Line(String label, String sweep, String metric, String stat, double at) {
    }

    /** The targets and lines that apply to a sweep. */
    public static Balance forSweep(Balance b, String sweep) {
        if (b == null) return new Balance(List.of(), List.of());
        List<Target> t = new ArrayList<>();
        for (Target x : b.targets() == null ? List.<Target>of() : b.targets()) if (x.sweep() == null || x.sweep().equals(sweep)) t.add(x);
        List<Line> l = new ArrayList<>();
        for (Line x : b.lines() == null ? List.<Line>of() : b.lines()) if (x.sweep() == null || x.sweep().equals(sweep)) l.add(x);
        return new Balance(t, l);
    }

    /** A metric's id, label, unit and which way is better. */
    public record Metric(String id, String label, String unit, boolean higherBetter) {
    }

    public static final List<Metric> METRICS = List.of(
            new Metric("shortfall", "first shortfall", "day", true),
            new Metric("warning", "warning before it", "days", true),
            new Metric("recovery", "back to fed after it", "days", false),
            new Metric("served", "servings given of wanted", "share", true),
            new Metric("foodTrend", "food in store, trend over the last third", "servings/day", true),
            new Metric("fedEnd", "fed at the end", "0..1.2", true),
            new Metric("loyaltyEnd", "loyalty at the end", "score", true),
            new Metric("untended", "plots untended", "share", false),
            new Metric("harvests", "harvests a day", "harvests", true));

    /** Daily series kept per run for the drill-down. */
    public static final List<String> SERIES = List.of("food", "fed", "loyalty", "harvests");

    /** A metric across seeds; share is how often it was finite (for shortfall: how often there was one). */
    public record Stat(double median, double p10, double p90, double mean, double share, double min, double max, int runs) {
        public double get(String stat) {
            return switch (stat) {
                case "median", "p50" -> median;
                case "p10" -> p10;
                case "p90" -> p90;
                case "mean" -> mean;
                case "share" -> share;
                case "min" -> min;
                case "max" -> max;
                default -> throw new IllegalArgumentException("unknown stat " + stat);
            };
        }
    }

    /** A point of the sweep: its axis values, each metric's stat, and each daily series' p10, p50 and p90 by day. */
    public record Point(Map<String, Double> values, Map<String, Stat> stats, Map<String, double[][]> daily) {
    }

    public record Checked(Target target, boolean pass, double low, double high, int points) {
    }

    /** Where a line's stat crosses its threshold along an axis, the other axes held at these values. */
    public record Crossing(int line, String axis, Map<String, Double> others, double value) {
    }

    public record Result(Spec spec, List<Point> points, Balance balance, List<Checked> checks, List<Crossing> crossings, int runs,
                         double seconds) {
    }

    /** Every combination of the axes' values, in order (the last axis fastest). */
    public static List<Map<String, Double>> grid(List<Axis> axes) {
        List<Map<String, Double>> out = new ArrayList<>();
        out.add(new LinkedHashMap<>());
        for (Axis a : axes) {
            List<Map<String, Double>> next = new ArrayList<>();
            for (Map<String, Double> p : out) {
                for (double v : a.values()) {
                    Map<String, Double> q = new LinkedHashMap<>(p);
                    q.put(a.name(), v);
                    next.add(q);
                }
            }
            out = next;
        }
        return out;
    }

    /** The blueprint at a point: each axis's paths set from its expressions over the point's values. */
    @SuppressWarnings("unchecked")
    public static Blueprint blueprint(Map<String, Object> base, List<Axis> axes, Map<String, Double> at) {
        Object doc = Json.parse(Json.write(base));
        for (Axis a : axes) {
            if (a.set() == null) continue;
            a.set().forEach((path, expr) -> {
                double v = Expr.eval(expr, at);
                Paths.set(doc, path, v == Math.rint(v) && Math.abs(v) < 1e15 ? (Object) (long) v : (Object) v);
            });
        }
        return (Blueprint) Json.to(doc, Blueprint.class);
    }

    public static Result run(Spec spec, Map<String, Object> base, Scenario tables, Balance balance) {
        long t0 = System.nanoTime();
        List<Axis> axes = spec.axes() == null ? List.of() : spec.axes();
        List<Map<String, Double>> grid = grid(axes);
        List<Scenario> scenarios = new ArrayList<>();
        for (Map<String, Double> at : grid) scenarios.add(blueprint(base, axes, at).build(tables));
        long[] seeds = Forecast.seeds(new Forecast.Options(spec.days(), spec.seeds(), spec.seed()));
        List<Event> events = spec.events() == null ? List.of() : spec.events();
        int n = grid.size() * spec.seeds();
        double[][][] metrics = new double[grid.size()][spec.seeds()][];
        double[][][][] daily = new double[grid.size()][spec.seeds()][][];
        IntStream.range(0, n).parallel().forEach(k -> {
            int p = k / spec.seeds(), s = k % spec.seeds();
            Output.Kept rows = new Output.Kept();
            new Run(scenarios.get(p), events, seeds[s], Probe.NONE, rows, s).advance(spec.days() * 24000L);
            Days d = Days.of(rows, spec.days());
            metrics[p][s] = d.metrics();
            daily[p][s] = d.series();
        });
        List<Point> points = new ArrayList<>();
        for (int p = 0; p < grid.size(); p++) {
            Map<String, Stat> stats = new LinkedHashMap<>();
            for (int m = 0; m < METRICS.size(); m++) {
                double[] v = new double[spec.seeds()];
                for (int s = 0; s < v.length; s++) v[s] = metrics[p][s][m];
                stats.put(METRICS.get(m).id(), stat(v));
            }
            Map<String, double[][]> series = new LinkedHashMap<>();
            for (int k = 0; k < SERIES.size(); k++) {
                double[][] band = new double[3][spec.days()];
                for (int day = 0; day < spec.days(); day++) {
                    double[] v = new double[spec.seeds()];
                    for (int s = 0; s < v.length; s++) v[s] = daily[p][s][k][day];
                    Stat st = stat(v);
                    band[0][day] = st.p10();
                    band[1][day] = st.median();
                    band[2][day] = st.p90();
                }
                series.put(SERIES.get(k), band);
            }
            points.add(new Point(grid.get(p), stats, series));
        }
        Balance b = balance == null ? new Balance(List.of(), List.of()) : balance;
        return new Result(spec, points, b, check(points, b), crossings(points, axes, b), n, (System.nanoTime() - t0) / 1e9);
    }

    // ---- one run's days ----

    /** A run's days, summed over settlements: servings wanted and given, food in store, fed and loyalty (means), harvests, plots. */
    record Days(double[] wanted, double[] given, double[] food, double[] fed, double[] loyalty, double[] harvests, double[] plots,
                double[] untended) {
        static Days of(Output.Kept rows, int days) {
            Days d = new Days(new double[days], new double[days], new double[days], new double[days], new double[days], new double[days],
                    new double[days], new double[days]);
            int[] people = new int[days];
            for (Rows.Settlement r : rows.settlements) {
                int i = (int) r.day();
                if (i < 0 || i >= days) continue;
                d.wanted[i] += r.servingsWanted();
                d.given[i] += r.servingsGiven();
                d.food[i] += r.servingsInStore();
                d.harvests[i] += r.harvests();
                d.plots[i] += r.plots();
                d.untended[i] += r.untended();
            }
            for (Rows.Villager v : rows.villagers) {
                int i = (int) v.day();
                if (i < 0 || i >= days) continue;
                d.fed[i] += v.fed();
                d.loyalty[i] += v.loyalty();
                people[i]++;
            }
            for (int i = 0; i < days; i++) {
                d.fed[i] = people[i] == 0 ? Double.NaN : d.fed[i] / people[i];
                d.loyalty[i] = people[i] == 0 ? Double.NaN : d.loyalty[i] / people[i];
            }
            return d;
        }

        private boolean short_(int i) {
            return given[i] < wanted[i] - 1e-6;
        }

        /** The metrics, in METRICS order. */
        double[] metrics() {
            int days = wanted.length;
            double shortfall = Double.POSITIVE_INFINITY;
            for (int i = 0; i < days; i++) {
                if (short_(i)) {
                    shortfall = i;
                    break;
                }
            }
            double warning = Double.NaN, recovery = Double.NaN;
            if (!Double.isInfinite(shortfall)) {
                int s = (int) shortfall, low = s;
                for (int i = 0; i < s; i++) {
                    if (wanted[i] > 0 && food[i] / wanted[i] < 3) {
                        low = i;
                        break;
                    }
                }
                warning = s - low;
                recovery = Double.POSITIVE_INFINITY;
                for (int i = s + 1; i < days; i++) {
                    if (!short_(i) && (i + 1 >= days || !short_(i + 1))) {
                        recovery = i - s;
                        break;
                    }
                }
            }
            double gave = 0, want = 0, untendedShare = 0, harvested = 0;
            int farmDays = 0;
            for (int i = 0; i < days; i++) {
                gave += given[i];
                want += wanted[i];
                harvested += harvests[i];
                if (plots[i] > 0) {
                    untendedShare += untended[i] / plots[i];
                    farmDays++;
                }
            }
            return new double[]{shortfall, warning, recovery, want > 0 ? gave / want : Double.NaN, slope(food, days * 2 / 3, days),
                    fed[days - 1], loyalty[days - 1], farmDays > 0 ? untendedShare / farmDays : Double.NaN, harvested / days};
        }

        /** The daily series, in SERIES order. */
        double[][] series() {
            return new double[][]{food, fed, loyalty, harvests};
        }
    }

    /** Least-squares slope of v over days from..to (exclusive). */
    static double slope(double[] v, int from, int to) {
        int n = to - from;
        if (n < 2) return Double.NaN;
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (int i = from; i < to; i++) {
            sx += i;
            sy += v[i];
            sxx += (double) i * i;
            sxy += i * v[i];
        }
        return (n * sxy - sx * sy) / (n * sxx - sx * sx);
    }

    /** Stats over runs: NaN (didn't apply) is left out; infinity (never happened) sorts last and isn't in the mean. */
    static Stat stat(double[] values) {
        double[] v = Arrays.stream(values).filter(x -> !Double.isNaN(x)).sorted().toArray();
        if (v.length == 0) return new Stat(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, 0);
        double sum = 0;
        int finite = 0;
        for (double x : v) {
            if (Double.isInfinite(x)) continue;
            sum += x;
            finite++;
        }
        return new Stat(quantile(v, 0.5), quantile(v, 0.1), quantile(v, 0.9), finite == 0 ? Double.NaN : sum / finite,
                finite / (double) v.length, v[0], v[v.length - 1], v.length);
    }

    static double quantile(double[] sorted, double q) {
        double pos = q * (sorted.length - 1);
        int lo = (int) Math.floor(pos), hi = (int) Math.ceil(pos);
        if (lo == hi || sorted[lo] == sorted[hi]) return sorted[lo];
        if (Double.isInfinite(sorted[hi])) return pos - lo < 1e-12 ? sorted[lo] : Double.POSITIVE_INFINITY;
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo);
    }

    // ---- balance ----

    static boolean matches(Map<String, Double> at, Map<String, Double> values) {
        if (at == null) return true;
        for (Map.Entry<String, Double> e : at.entrySet()) {
            Double v = values.get(e.getKey());
            if (v == null || Math.abs(v - e.getValue()) > 1e-9) return false;
        }
        return true;
    }

    static List<Checked> check(List<Point> points, Balance b) {
        List<Checked> out = new ArrayList<>();
        for (Target t : b.targets() == null ? List.<Target>of() : b.targets()) {
            double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
            boolean pass = true;
            int n = 0;
            for (Point p : points) {
                if (!matches(t.at(), p.values())) continue;
                Stat st = p.stats().get(t.metric());
                if (st == null) throw new IllegalArgumentException("unknown metric " + t.metric());
                double v = st.get(t.stat() == null ? "median" : t.stat());
                n++;
                low = Math.min(low, v);
                high = Math.max(high, v);
                if (Double.isNaN(v) || (t.min() != null && v < t.min()) || (t.max() != null && v > t.max())) pass = false;
            }
            out.add(new Checked(t, pass && n > 0, low, high, n));
        }
        return out;
    }

    static List<Crossing> crossings(List<Point> points, List<Axis> axes, Balance b) {
        List<Crossing> out = new ArrayList<>();
        List<Line> lines = b.lines() == null ? List.of() : b.lines();
        for (int li = 0; li < lines.size(); li++) {
            Line l = lines.get(li);
            for (Axis a : axes) {
                Map<Map<String, Double>, List<Point>> groups = new LinkedHashMap<>();
                for (Point p : points) {
                    Map<String, Double> others = new LinkedHashMap<>(p.values());
                    others.remove(a.name());
                    groups.computeIfAbsent(others, k -> new ArrayList<>()).add(p);
                }
                for (Map.Entry<Map<String, Double>, List<Point>> g : groups.entrySet()) {
                    List<Point> run = new ArrayList<>(g.getValue());
                    run.sort(Comparator.comparingDouble(p -> p.values().get(a.name())));
                    for (int i = 0; i + 1 < run.size(); i++) {
                        double x1 = run.get(i).values().get(a.name()), x2 = run.get(i + 1).values().get(a.name());
                        double v1 = run.get(i).stats().get(l.metric()).get(l.stat()) - l.at();
                        double v2 = run.get(i + 1).stats().get(l.metric()).get(l.stat()) - l.at();
                        if (Double.isNaN(v1) || Double.isNaN(v2) || Double.isInfinite(v1) || Double.isInfinite(v2)) continue;
                        if (v1 == 0 && i > 0) continue; // counted as the end of the pair before
                        if (v1 * v2 > 0 || (v1 == 0 && v2 == 0)) continue;
                        double x = v1 == v2 ? x1 : x1 + (x2 - x1) * (-v1) / (v2 - v1);
                        out.add(new Crossing(li, a.name(), g.getKey(), x));
                    }
                }
            }
        }
        return out;
    }
}
