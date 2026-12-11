package dev.concord.gametest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a game test measured, kept for the journal to quote (the owner's idea, 2026-12-11): a burn's
 * length, a charge's yield. A test calls {@link #record} with what it saw; it's written into
 * assets/concord/journal/measured.properties in the source tree (found from the test server's own
 * folder, run/gametest), which is committed, so a build with no test run has the last figures. Run
 * outside the source tree it does nothing.
 */
final class Measured {
    private Measured() {
    }

    private static final String HEAD = "# What the game tests last measured (gametest/Measured writes this; the journal quotes it: sim/JournalFigures).";

    static synchronized void record(String key, long value) {
        Path file = Path.of("..", "..", "src", "main", "resources", "assets", "concord", "journal", "measured.properties");
        if (!Files.isRegularFile(file)) return;
        try {
            Map<String, String> all = new TreeMap<>();
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (!line.startsWith("#") && eq > 0) all.put(line.substring(0, eq), line.substring(eq + 1));
            }
            if (String.valueOf(value).equals(all.put(key, String.valueOf(value)))) return;
            List<String> out = new ArrayList<>();
            out.add(HEAD);
            all.forEach((k, v) -> out.add(k + "=" + v));
            Files.writeString(file, String.join("\n", out) + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            org.slf4j.LoggerFactory.getLogger("concord.gametest").warn("measured figures not written: {}", e.toString());
        }
    }
}
