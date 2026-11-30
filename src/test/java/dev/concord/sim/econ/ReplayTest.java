package dev.concord.sim.econ;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Golden traces: every *.jsonl under src/test/resources/traces (recorded in game with /concord
 * trace) must replay with no problems. Record one, copy it in, and it guards the economy's
 * behaviour from then on.
 */
class ReplayTest {
    static final Path GOLDEN = Path.of("src", "test", "resources", "traces");

    @Test
    void goldenTracesReplay() throws IOException {
        if (!Files.isDirectory(GOLDEN)) {
            System.out.println("No golden traces yet (" + GOLDEN + ")");
            return;
        }
        List<Path> files;
        try (Stream<Path> s = Files.walk(GOLDEN)) {
            files = s.filter(p -> p.toString().endsWith(".jsonl")).sorted().toList();
        }
        List<String> problems = new ArrayList<>();
        for (Path f : files) {
            Replay r = new Replay(null);
            int line = 0;
            for (String text : Files.readAllLines(f)) {
                line++;
                if (text.isBlank()) continue;
                Trace t;
                try {
                    t = TraceCodec.read(text);
                } catch (RuntimeException e) {
                    problems.add(f.getFileName() + ":" + line + " unreadable: " + e.getMessage());
                    continue;
                }
                if (line == 1 && !(t instanceof Trace.Start)) {
                    problems.add(f.getFileName() + ": doesn't begin with a Start record");
                    break;
                }
                r.check(t);
            }
            for (String p : r.problems) problems.add(f.getFileName() + ": " + p);
            System.out.println(f.getFileName() + ": " + r.counts + ", " + r.problems.size() + " problem(s)");
        }
        if (!problems.isEmpty()) {
            for (String p : problems.subList(0, Math.min(40, problems.size()))) System.out.println("  " + p);
        }
        assertTrue(problems.isEmpty(), problems.size() + " replay problem(s); first: " + (problems.isEmpty() ? "" : problems.get(0)));
    }
}
