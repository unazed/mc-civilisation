package dev.concord.sim.econ;

import dev.concord.sim.Market;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A settlement's market: demand rolls on at each day's close (an average a day per item and
 * kind: meal, wage, use), stock is averaged hourly over about a day, and scarcity is judged on
 * that average against demand. Trace rows come out sorted by item.
 */
public final class MarketModule {
    /** The hourly stock average's weight: an exponential average over about 24 hours. */
    public static final double STOCK_WEIGHT = 2.0 / (24 + 1);

    private MarketModule() {
    }

    /** The day closes: each item's demand blends today's draws in; lines that fade out drop. */
    public static void closeDemand(Map<String, double[]> demand, Map<String, double[]> today, double w, Probe probe, long time,
                                   String settlement, long day) {
        List<Trace.DemandRow> rows = probe.enabled() ? new ArrayList<>() : null;
        Set<String> keys = new HashSet<>(demand.keySet());
        keys.addAll(today.keySet());
        for (String k : keys) {
            double[] avg = demand.get(k);
            double[] t = today.getOrDefault(k, new double[3]);
            double[] next = new double[3];
            for (int i = 0; i < 3; i++) next[i] = avg == null ? t[i] : Market.blend(avg[i], t[i], w, false);
            boolean drop = next[0] + next[1] + next[2] < 1e-3;
            if (drop) demand.remove(k);
            else demand.put(k, next);
            if (rows != null) {
                double[] td = today.get(k);
                rows.add(new Trace.DemandRow(k, avg == null ? null : avg.clone(), td == null ? null : td.clone(),
                        drop ? null : next.clone()));
            }
        }
        if (rows != null) {
            rows.sort(Comparator.comparing(Trace.DemandRow::item));
            probe.emit(new Trace.DemandClose(time, settlement, day, w, rows));
        }
    }

    /** Hourly: rolls each item's average stock on. Items with nothing in stock, no average left and no demand drop. */
    public static void averageStock(Map<String, Double> avg, Map<String, Long> stock, Map<String, double[]> demand,
                                    List<Trace.AvgRow> rows) {
        Set<String> items = new HashSet<>(avg.keySet());
        stock.forEach((k, n) -> {
            if (n > 0) items.add(k);
        });
        items.addAll(demand.keySet());
        int from = rows == null ? 0 : rows.size();
        for (String k : items) {
            double now = stock.getOrDefault(k, 0L);
            Double before = avg.get(k);
            double next = before == null ? now : Market.blend(before, now, STOCK_WEIGHT, false);
            boolean demanded = demand.containsKey(k);
            boolean drop = next < 0.01 && now <= 0 && !demanded;
            if (drop) avg.remove(k);
            else avg.put(k, next);
            if (rows != null) rows.add(new Trace.AvgRow(k, before == null ? Double.NaN : before, now, demanded, drop ? Double.NaN : next));
        }
        if (rows != null) rows.subList(from, rows.size()).sort(Comparator.comparing(Trace.AvgRow::item));
    }

    /** Stock as scarcity sees it: the average, or the count now until there is one. */
    public static double smoothedStock(Map<String, Double> avg, Map<String, Long> stock, String item) {
        Double a = avg.get(item);
        return a != null ? a : stock.getOrDefault(item, 0L);
    }

    /** Scarcity at this stock and demand a day; research points are never scarce. */
    public static double scarcity(String item, double stock, double perDay, Market.Params p) {
        if (item.equals(LabourModule.RESEARCH)) return 1;
        return Market.scarcity(stock, perDay, p);
    }
}
