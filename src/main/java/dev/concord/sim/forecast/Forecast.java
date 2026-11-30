package dev.concord.sim.forecast;

import dev.concord.sim.econ.Json;
import dev.concord.sim.econ.Probe;
import dev.concord.sim.econ.Trace;

import java.io.IOException;
import java.io.Writer;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.stream.IntStream;

/**
 * Forecasts: a scenario run forward for some days, several times over with different seeds (crop
 * growth and harvests are chance), with events along the way. Rows come out per run as CSV, with a
 * summary across runs (mean and spread per day). Plain Java: the game runs it from a command, the
 * `forecast` Gradle task from a file.
 */
public final class Forecast {
    private Forecast() {
    }

    public record Options(int days, int runs, long seed) {
        public Options {
            if (days < 1 || runs < 1) throw new IllegalArgumentException("days and runs must be at least 1");
        }
    }

    public static Scenario read(Path file) throws IOException {
        Scenario sc = (Scenario) Json.to(Json.parse(Files.readString(file, StandardCharsets.UTF_8)), Scenario.class);
        if (sc.version() != Scenario.VERSION) {
            throw new IOException("scenario version " + sc.version() + ", this build reads " + Scenario.VERSION);
        }
        return sc;
    }

    public static List<Event> readEvents(Path file) throws IOException {
        List<Event> out = new ArrayList<>();
        for (Object o : (List<?>) Json.parse(Files.readString(file, StandardCharsets.UTF_8))) {
            Event e = (Event) Json.to(o, Event.class);
            if (!Event.KINDS.contains(e.kind())) throw new IOException("unknown event kind: " + e.kind());
            out.add(e);
        }
        return out;
    }

    public static void write(Scenario sc, Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, Json.pretty(sc), StandardCharsets.UTF_8);
    }

    /** The seed each run gets. */
    static long[] seeds(Options o) {
        SplittableRandom r = new SplittableRandom(o.seed());
        long[] out = new long[o.runs()];
        for (int i = 0; i < out.length; i++) out[i] = r.nextLong();
        return out;
    }

    /**
     * Runs the forecast (runs in parallel) and keeps every row, run by run. The first run's steps
     * go to `trace` (Probe.NONE for none), starting with the economy's settings, like a game trace.
     */
    public static Output.Kept run(Scenario sc, List<Event> events, Options o, Probe trace) {
        long[] seeds = seeds(o);
        Output.Kept[] kept = new Output.Kept[o.runs()];
        IntStream.range(0, o.runs()).parallel().forEach(i -> {
            Output.Kept k = new Output.Kept();
            Probe probe = i == 0 ? trace : Probe.NONE;
            if (probe.enabled()) probe.emit(new Trace.Start(sc.gameTime(), sc.name() + " forecast", sc.economy()));
            new Run(sc, events, seeds[i], probe, k, i).advance(o.days() * 24000L);
            kept[i] = k;
        });
        Output.Kept all = new Output.Kept();
        for (Output.Kept k : kept) all.addAll(k);
        return all;
    }

    /** Writes market.csv, villagers.csv, settlements.csv, colony.csv and summary.csv into a folder. */
    public static void writeCsv(Output.Kept rows, Path dir) throws IOException {
        Files.createDirectories(dir);
        csv(dir.resolve("market.csv"), Rows.Market.class, rows.market);
        csv(dir.resolve("villagers.csv"), Rows.Villager.class, rows.villagers);
        csv(dir.resolve("settlements.csv"), Rows.Settlement.class, rows.settlements);
        csv(dir.resolve("colony.csv"), Rows.Colony.class, rows.colonies);
        try (Writer w = Files.newBufferedWriter(dir.resolve("summary.csv"), StandardCharsets.UTF_8)) {
            w.write("table,day,settlement,subject,metric,runs,mean,p10,p50,p90,min,max\n");
            for (Summary s : summary(rows)) {
                w.write(String.join(",", s.table, Long.toString(s.day), field(s.settlement), field(s.subject), s.metric,
                        Integer.toString(s.runs), num(s.mean), num(s.p10), num(s.p50), num(s.p90), num(s.min), num(s.max)));
                w.write('\n');
            }
        }
    }

    private static <R extends Record> void csv(Path file, Class<R> type, List<R> rows) throws IOException {
        RecordComponent[] cs = type.getRecordComponents();
        try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write(String.join(",", Arrays.stream(cs).map(RecordComponent::getName).toList()));
            w.write('\n');
            for (R r : rows) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < cs.length; i++) {
                    if (i > 0) sb.append(',');
                    Object v = value(cs[i], r);
                    sb.append(v instanceof Double d ? num(d) : v instanceof String s ? field(s) : String.valueOf(v));
                }
                w.write(sb.append('\n').toString());
            }
        }
    }

    private static Object value(RecordComponent c, Record r) {
        try {
            return c.getAccessor().invoke(r);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String num(double d) {
        if (Double.isNaN(d)) return "";
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
        return Double.toString(d);
    }

    private static String field(String s) {
        if (s == null) return "";
        if (s.indexOf(',') < 0 && s.indexOf('"') < 0 && s.indexOf('\n') < 0) return s;
        return '"' + s.replace("\"", "\"\"") + '"';
    }

    // ---- across runs ----

    /** One figure across runs on one day: its mean and spread. */
    public record Summary(String table, long day, String settlement, String subject, String metric, int runs, double mean,
                          double p10, double p50, double p90, double min, double max) {
    }

    /** Every numeric figure, per table, day, settlement and subject (item, villager, colony), across runs. */
    public static List<Summary> summary(Output.Kept rows) {
        Map<List<Object>, List<Double>> groups = new LinkedHashMap<>();
        for (Rows.Market r : rows.market) gather(groups, "market", r.day(), r.settlement(), r.item(), r);
        for (Rows.Villager r : rows.villagers) gather(groups, "villagers", r.day(), r.settlement(), r.name(), r);
        for (Rows.Settlement r : rows.settlements) gather(groups, "settlements", r.day(), r.settlement(), "", r);
        for (Rows.Colony r : rows.colonies) gather(groups, "colony", r.day(), "", r.colony(), r);
        List<Summary> out = new ArrayList<>();
        groups.forEach((k, values) -> {
            double[] v = values.stream().mapToDouble(Double::doubleValue).filter(d -> !Double.isNaN(d)).sorted().toArray();
            if (v.length == 0) return;
            double mean = Arrays.stream(v).sum() / v.length;
            out.add(new Summary((String) k.get(0), (Long) k.get(1), (String) k.get(2), (String) k.get(3), (String) k.get(4), v.length,
                    mean, quantile(v, 0.1), quantile(v, 0.5), quantile(v, 0.9), v[0], v[v.length - 1]));
        });
        out.sort(Comparator.comparing(Summary::table).thenComparingLong(Summary::day).thenComparing(Summary::settlement)
                .thenComparing(Summary::subject));
        return out;
    }

    private static void gather(Map<List<Object>, List<Double>> groups, String table, long day, String settlement, String subject,
                               Record r) {
        for (RecordComponent c : r.getClass().getRecordComponents()) {
            if (c.getName().equals("run") || c.getName().equals("day")) continue;
            Object v = value(c, r);
            if (!(v instanceof Number n)) continue;
            groups.computeIfAbsent(List.of(table, day, settlement == null ? "" : settlement, subject == null ? "" : subject, c.getName()),
                    k -> new ArrayList<>()).add(n.doubleValue());
        }
    }

    /** The q-quantile of sorted values, interpolating between neighbours. */
    static double quantile(double[] sorted, double q) {
        double pos = q * (sorted.length - 1);
        int lo = (int) Math.floor(pos), hi = (int) Math.ceil(pos);
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo);
    }
}
