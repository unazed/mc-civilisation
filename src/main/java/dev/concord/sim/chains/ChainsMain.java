package dev.concord.sim.chains;

import dev.concord.sim.econ.Json;
import dev.concord.sim.forecast.Forecast;
import dev.concord.sim.forecast.Scenario;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Writes the processing chains page from the command line (the `chains` Gradle task):
 * <pre>chains [chains.json] [--out file]</pre>
 * docs/chains.json by default; the tables it names are found beside it, and the page is written
 * beside it under the same name.
 */
public final class ChainsMain {
    private ChainsMain() {
    }

    public static void main(String[] args) throws IOException {
        Path file = Path.of("docs/chains.json");
        Path out = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--out")) out = Path.of(args[++i]);
            else if (args[i].startsWith("--")) throw new IllegalArgumentException("unknown option " + args[i]);
            else file = Path.of(args[i]);
        }
        file = file.toAbsolutePath();
        Chains chains = read(file);
        String name = file.getFileName().toString();
        if (out == null) out = file.resolveSibling(name.replaceFirst("\\.json$", "") + ".html");
        Files.writeString(out, ChainsPage.html(chains, name), StandardCharsets.UTF_8);
        System.out.println(chains.chains().size() + " chains -> " + out);
        for (Chains.Chain c : chains.chains()) {
            for (Chains.Path p : c.paths()) {
                String worth = chains.food(c) ? ChainsPage.meals(p.yield() * chains.meals(p.leaf())) + " per "
                        + chains.name(c.raw()).toLowerCase(Locale.ROOT) + ", " : "";
                System.out.printf("  %s -> %s: %s%s%n", chains.name(c.raw()), chains.name(p.leaf()), worth, ChainsPage.hours(p.hours()));
            }
        }
    }

    public static Chains read(Path file) throws IOException {
        Chains.Spec spec = (Chains.Spec) Json.to(Json.parse(Files.readString(file, StandardCharsets.UTF_8)), Chains.Spec.class);
        if (spec.tables() == null) throw new IOException(file.getFileName() + " names no tables (an exported scenario)");
        Scenario tables = Forecast.read(file.toAbsolutePath().getParent().resolve(spec.tables()));
        return new Chains(spec, tables.items(), tables.economy().mealPoints());
    }
}
