package dev.concord.sim.forecast;

import dev.concord.sim.econ.Probe;
import dev.concord.sim.econ.Trace;
import dev.concord.sim.econ.TraceCodec;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Runs a forecast from the command line (the `forecast` Gradle task):
 * <pre>forecast scenario.json [--days 30] [--runs 20] [--seed 1] [--events file.json] [--out folder] [--trace]</pre>
 * Events default to scenario.events.json beside the scenario, output to a scenario-forecast folder
 * beside it; --trace also writes the first run's economy steps as trace.jsonl.
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 0 || args[0].startsWith("--")) {
            System.err.println("usage: forecast <scenario.json> [--days N] [--runs N] [--seed N] [--events file] [--out folder] [--trace]");
            System.exit(2);
        }
        Path scenario = Path.of(args[0]);
        String stem = scenario.getFileName().toString().replaceFirst("\\.json$", "");
        Path parent = scenario.toAbsolutePath().getParent();
        Path events = parent.resolve(stem + ".events.json"), out = parent.resolve(stem + "-forecast");
        int days = 30, runs = 20;
        long seed = 1;
        boolean trace = false;
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--days" -> days = Integer.parseInt(args[++i]);
                case "--runs" -> runs = Integer.parseInt(args[++i]);
                case "--seed" -> seed = Long.parseLong(args[++i]);
                case "--events" -> events = Path.of(args[++i]);
                case "--out" -> out = Path.of(args[++i]);
                case "--trace" -> trace = true;
                default -> throw new IllegalArgumentException("unknown option " + args[i]);
            }
        }
        Scenario sc = Forecast.read(scenario);
        List<Event> ev = Files.exists(events) ? Forecast.readEvents(events) : List.of();
        Files.createDirectories(out);
        long t0 = System.nanoTime();
        Output.Kept rows;
        if (trace) {
            try (BufferedWriter w = Files.newBufferedWriter(out.resolve("trace.jsonl"), StandardCharsets.UTF_8)) {
                rows = Forecast.run(sc, ev, new Forecast.Options(days, runs, seed), new Probe() {
                    public boolean enabled() {
                        return true;
                    }

                    public void emit(Trace t) {
                        try {
                            w.write(TraceCodec.line(t));
                            w.write('\n');
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    }
                });
            }
        } else {
            rows = Forecast.run(sc, ev, new Forecast.Options(days, runs, seed), Probe.NONE);
        }
        Forecast.writeCsv(rows, out);
        System.out.printf("%s: %d days x %d runs%s in %.1f s -> %s%n", sc.name(), days, runs,
                ev.isEmpty() ? "" : ", " + ev.size() + " events", (System.nanoTime() - t0) / 1e9, out.toAbsolutePath());
    }
}
