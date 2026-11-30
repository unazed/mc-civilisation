package dev.concord.sim.forecast;

import dev.concord.sim.econ.Json;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Runs a sweep from the command line (the `sweep` Gradle task):
 * <pre>sweep naive.sweep.json [--out folder]</pre>
 * The sweep's base blueprint is found beside it, the blueprint's tables beside that, and targets in
 * the sweep's balance file (balance.json beside it by default). Writes report.html and points.csv
 * to a name-report folder beside the sweep.
 */
public final class SweepMain {
    private SweepMain() {
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws IOException {
        if (args.length == 0 || args[0].startsWith("--")) {
            System.err.println("usage: sweep <name.sweep.json> [--out folder]");
            System.exit(2);
        }
        Path file = Path.of(args[0]).toAbsolutePath();
        Path dir = file.getParent();
        Sweep.Spec spec = (Sweep.Spec) Json.to(Json.parse(Files.readString(file, StandardCharsets.UTF_8)), Sweep.Spec.class);
        Path out = dir.resolve(spec.name() + "-report");
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("--out")) out = Path.of(args[++i]);
            else throw new IllegalArgumentException("unknown option " + args[i]);
        }
        Path basePath = dir.resolve(spec.base());
        Map<String, Object> base = (Map<String, Object>) Json.parse(Files.readString(basePath, StandardCharsets.UTF_8));
        Object tablesName = base.get("tables");
        if (tablesName == null) throw new IOException(spec.base() + " names no tables (an exported scenario)");
        Scenario tables = Forecast.read(basePath.getParent().resolve((String) tablesName));
        Path balancePath = dir.resolve(spec.balance() == null ? "balance.json" : spec.balance());
        Sweep.Balance balance = Files.exists(balancePath)
                ? (Sweep.Balance) Json.to(Json.parse(Files.readString(balancePath, StandardCharsets.UTF_8)), Sweep.Balance.class) : null;
        Sweep.Result r = Sweep.run(spec, base, tables, Sweep.forSweep(balance, spec.name()));
        Files.createDirectories(out);
        Files.writeString(out.resolve("report.html"), Report.html(r), StandardCharsets.UTF_8);
        writePoints(r, out.resolve("points.csv"));
        System.out.printf("%s: %d points x %d seeds x %d days = %d runs in %.1f s -> %s%n", spec.name(), r.points().size(), spec.seeds(),
                spec.days(), r.runs(), r.seconds(), out.resolve("report.html"));
        for (Sweep.Checked c : r.checks()) {
            System.out.printf("  %s %s: %s%n", c.pass() ? "pass" : "FAIL", c.target().name(),
                    c.low() == c.high() ? num(c.low()) : num(c.low()) + " to " + num(c.high()));
        }
        for (Sweep.Crossing c : r.crossings()) {
            System.out.printf("  %s: %s %s at %s%n", r.balance().lines().get(c.line()).label(), c.axis(), num(c.value()), c.others());
        }
    }

    static void writePoints(Sweep.Result r, Path file) throws IOException {
        List<String> head = new ArrayList<>();
        List<Sweep.Axis> axes = r.spec().axes() == null ? List.of() : r.spec().axes();
        for (Sweep.Axis a : axes) head.add(a.name());
        for (Sweep.Metric m : Sweep.METRICS) for (String s : List.of("median", "p10", "p90", "share")) head.add(m.id() + "_" + s);
        try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write(String.join(",", head) + "\n");
            for (Sweep.Point p : r.points()) {
                List<String> row = new ArrayList<>();
                for (Sweep.Axis a : axes) row.add(num(p.values().get(a.name())));
                for (Sweep.Metric m : Sweep.METRICS) {
                    Sweep.Stat st = p.stats().get(m.id());
                    for (String s : List.of("median", "p10", "p90", "share")) row.add(num(st.get(s)));
                }
                w.write(String.join(",", row) + "\n");
            }
        }
    }

    static String num(double d) {
        if (Double.isNaN(d)) return "";
        if (Double.isInfinite(d)) return d > 0 ? "inf" : "-inf";
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
        return String.format(java.util.Locale.ROOT, "%.4g", d);
    }
}
