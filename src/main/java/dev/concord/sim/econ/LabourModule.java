package dev.concord.sim.econ;

import dev.concord.sim.Market;
import dev.concord.sim.Patches;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * A colony's labour, at the close of its day. Farm hours go to the crops by the farm's mix (load
 * share), so hours spent growing count even without a harvest; labour per unit (hours, units)
 * rolls on per item; then each farm's output, at its labour value (a bakehouse's, logged the same
 * way, at the work added: its inputs' value was their makers'), is shared out by its workers'
 * weighted hours, research points at desk hours a point, and each villager's value made rolls on.
 * Labour rows come out sorted by item.
 */
public final class LabourModule {
    /** Research points, as a pseudo-item: their labour is desk hours. */
    public static final String RESEARCH = "concord:research";

    /** The most a day weighs in a crop's labour: about ten days' average, or it leaps between harvests. */
    public static final double CROP_WEIGHT = 0.1;

    private LabourModule() {
    }

    /** Whether villagers' work is behind a labour line (enough units made, with hours behind them). */
    public static boolean worked(double[] l) {
        return l != null && l[1] > 1e-3 && l[0] > 0;
    }

    /** A crop mix (seed to percentage) as hour shares by the item each seed is grown for, weighted by load. */
    public static Map<String, Double> mixShares(Map<String, Integer> mix, UnaryOperator<String> main) {
        Map<String, Double> shares = new LinkedHashMap<>();
        mix.forEach((seed, pct) -> {
            if (pct > 0) shares.merge(main.apply(seed), pct * Patches.load(seed), Double::sum);
        });
        return shares;
    }

    /** Hours booked to a seed, before what it's grown for was known, go to that (a seed that's been made keeps its own). */
    public static void settleSeeds(Map<String, double[]> labour, Map<String, String> main) {
        main.forEach((seed, item) -> {
            double[] l = labour.get(seed);
            if (seed.equals(item) || l == null || l[1] > 1e-3) return;
            labour.remove(seed);
            labour.merge(item, l, (a, b) -> new double[]{a[0] + b[0], a[1] + b[1]});
        });
    }

    public static void close(ColonyLabour c, long day, double w, Probe probe, long time, String colony) {
        boolean first = c.day() < 0;
        c.setDay(day);
        boolean tracing = probe.enabled();
        Map<String, double[]> today = c.today();
        if (first) {
            today.clear();
            c.farms().clear();
            if (tracing) probe.emit(new Trace.ColonyClose(time, colony, day, true, w, List.of(), List.of(), 0, List.of(), List.of()));
            return;
        }
        Map<String, Map<String, Double>> todayIn = new HashMap<>();
        Map<Long, Double> farmTicks = new HashMap<>();
        Map<Long, Map<String, Double>> farmShares = tracing ? new HashMap<>() : null;
        for (Map.Entry<Long, ? extends FarmLog> e : c.farms().entrySet()) {
            FarmLog f = e.getValue();
            double ticks = f.ticks();
            Map<String, Double> used = f.used();
            Map<String, Double> shares = new LinkedHashMap<>(c.mixShares(e.getKey()));
            if (shares.isEmpty()) f.crops().forEach((item, cr) -> shares.put(item, cr[0]));
            if (tracing) farmShares.put(e.getKey(), new LinkedHashMap<>(shares));
            double total = shares.values().stream().mapToDouble(Double::doubleValue).sum();
            if (f.keeps()) {
                ColonyLabour.Waiting before = c.waiting().remove(e.getKey());
                if (before != null) {
                    ticks += before.ticks();
                    used = new HashMap<>(used);
                    for (Map.Entry<String, Double> u : before.used().entrySet()) used.merge(u.getKey(), u.getValue(), Double::sum);
                }
                if (total <= 0 && (ticks > 0 || !used.isEmpty())) {
                    c.waiting().put(e.getKey(), new ColonyLabour.Waiting(ticks, Map.copyOf(used)));
                    ticks = 0;
                }
            }
            farmTicks.put(e.getKey(), ticks);
            double hours = ticks / 1000.0;
            if (total > 0) {
                shares.forEach((item, s) -> today.computeIfAbsent(item, k -> new double[2])[0] += hours * s / total);
                used.forEach((in, n) -> shares.forEach((item, s) -> {
                    if (s > 0) todayIn.computeIfAbsent(item, k -> new HashMap<>()).merge(in, n * s / total, Double::sum);
                }));
            }
            f.inputs().forEach((item, ins) -> ins.forEach((in, n) -> todayIn.computeIfAbsent(item, k -> new HashMap<>()).merge(in, n, Double::sum)));
            f.crops().forEach((item, cr) -> today.computeIfAbsent(item, k -> new double[2])[1] += cr[1]);
        }

        Map<String, double[]> labour = c.labour();
        List<Trace.LabourRow> labourRows = tracing ? new ArrayList<>() : null;
        Set<String> keys = new HashSet<>(labour.keySet());
        keys.addAll(today.keySet());
        for (String k : keys) {
            double[] avg = labour.get(k);
            double[] t = today.getOrDefault(k, new double[2]);
            double weight = c.crop(k) ? Math.min(w, CROP_WEIGHT) : w;
            double[] next = avg == null ? t.clone() : new double[]{Market.blend(avg[0], t[0], weight, false), Market.blend(avg[1], t[1], weight, false)};
            boolean drop = next[0] < 1e-4 && next[1] < 1e-4;
            if (drop) labour.remove(k);
            else labour.put(k, next);
            Map<String, Double> in = drop ? Map.of() : inputs(c.inputs().get(k), todayIn.get(k), t[1], next[1], weight);
            if (in.isEmpty()) c.inputs().remove(k);
            else c.inputs().put(k, in);
            if (tracing) {
                double[] td = today.get(k);
                labourRows.add(new Trace.LabourRow(k, avg == null ? null : avg.clone(), td == null ? null : td.clone(),
                        drop ? null : next.clone()));
            }
        }
        if (tracing) labourRows.sort(Comparator.comparing(Trace.LabourRow::item));
        c.labourChanged();

        List<Trace.FarmDay> farmRows = tracing ? new ArrayList<>() : null;
        for (Map.Entry<Long, ? extends FarmLog> fe : c.farms().entrySet()) {
            FarmLog f = fe.getValue();
            double value = 0;
            List<Trace.CropRow> cropRows = tracing ? new ArrayList<>() : null;
            for (Map.Entry<String, double[]> cr : f.crops().entrySet()) {
                double lab = c.addedOf(cr.getKey());
                value += cr.getValue()[1] * lab;
                if (tracing) cropRows.add(new Trace.CropRow(cr.getKey(), cr.getValue()[0], cr.getValue()[1], lab));
            }
            if (tracing) {
                List<Trace.Weighted> workers = new ArrayList<>();
                f.weight().forEach((id, wt) -> workers.add(new Trace.Weighted(id.toString(), wt)));
                farmRows.add(new Trace.FarmDay(fe.getKey(), farmTicks.get(fe.getKey()), weighted(farmShares.getOrDefault(fe.getKey(), Map.of())),
                        cropRows, workers, value));
            }
            double weights = f.weight().values().stream().mapToDouble(Double::doubleValue).sum();
            if (weights <= 0) continue;
            for (Map.Entry<UUID, Double> wt : f.weight().entrySet()) {
                ValueState v = c.value(wt.getKey());
                v.setValueToday(v.valueToday() + value * wt.getValue() / weights);
            }
        }

        double perPoint = c.labourOf(RESEARCH);
        List<Trace.ValueRow> valueRows = tracing ? new ArrayList<>() : null;
        for (UUID id : c.villagers()) {
            ValueState v = c.value(id);
            double before = v.valueMade(), fromFarms = v.valueToday(), points = v.pointsToday();
            double made = v.valueToday() + v.pointsToday() * perPoint;
            v.setValueMade(Market.blend(v.valueMade(), made, w, v.valueMade() < 0));
            v.setValueToday(0);
            v.setPointsToday(0);
            if (tracing) valueRows.add(new Trace.ValueRow(id.toString(), before, fromFarms, points, v.valueMade()));
        }
        if (tracing) probe.emit(new Trace.ColonyClose(time, colony, day, false, w, farmRows, labourRows, perPoint, valueRows,
                keys.stream().filter(c::crop).sorted().toList()));
        today.clear();
        c.farms().clear();
    }

    /**
     * What was used on an item, rolled on as its units are (units: made today; rolled: its new average),
     * so the one over the other is what a unit takes. The first time any's known, all its units are
     * taken to have been made the same way: an old save's would come in at a fraction otherwise.
     */
    private static Map<String, Double> inputs(Map<String, Double> avg, Map<String, Double> today, double units, double rolled, double w) {
        Map<String, Double> out = new HashMap<>();
        if (avg == null) {
            if (today != null && units > 1e-9) today.forEach((in, n) -> out.put(in, n * rolled / units));
            return out;
        }
        avg.forEach((in, n) -> out.put(in, n * (1 - w)));
        if (today != null) today.forEach((in, n) -> out.merge(in, n * w, Double::sum));
        out.values().removeIf(n -> n < 1e-6);
        return out;
    }

    private static List<Trace.Weighted> weighted(Map<String, Double> m) {
        List<Trace.Weighted> out = new ArrayList<>();
        m.forEach((k, n) -> out.add(new Trace.Weighted(k, n)));
        return out;
    }
}
