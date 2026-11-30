package dev.concord.settlement;

import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.sim.econ.Probe;
import dev.concord.sim.forecast.Event;
import dev.concord.sim.forecast.Forecast;
import dev.concord.sim.forecast.Output;
import dev.concord.sim.forecast.Scenario;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Forecasts from the game: scenarios are exported to `<world>/concord/forecasts/<name>.json` (events
 * beside them as `<name>.events.json`), and run off the server thread, one at a time, into a
 * `<name>` folder of CSVs.
 */
public final class Forecasts {
    private static ExecutorService worker;
    private static volatile boolean running;

    private Forecasts() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(ServerStoppingEvent.class, e -> {
            if (worker != null) worker.shutdownNow();
            worker = null;
            running = false;
        });
    }

    public static Path folder(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("concord").resolve("forecasts");
    }

    public static Path scenario(MinecraftServer server, String name) {
        return folder(server).resolve(name + ".json");
    }

    /** Writes the colony as it stands now; returns the file. */
    public static Path export(ServerLevel level, Colony c, String name) throws IOException {
        Scenario sc = ForecastExport.of(level.getServer().overworld(), ConcordData.get(level.getServer()), c, name);
        Path file = scenario(level.getServer(), name);
        Forecast.write(sc, file);
        return file;
    }

    public static boolean running() {
        return running;
    }

    /** What a run came to: where its CSVs are, how long it took, and how many events it had. */
    public record Done(Path folder, double seconds, int events) {
    }

    /**
     * Reads the scenario (and its events, if any) now, then runs it on a worker thread; `done` and
     * `failed` are called back on the server thread.
     */
    public static void run(MinecraftServer server, String name, Forecast.Options options, Consumer<Done> done, Consumer<String> failed)
            throws IOException {
        Scenario sc = Forecast.read(scenario(server, name));
        Path events = folder(server).resolve(name + ".events.json");
        List<Event> ev = Files.exists(events) ? Forecast.readEvents(events) : List.of();
        Path out = folder(server).resolve(name);
        if (worker == null) {
            worker = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "Concord forecast");
                t.setDaemon(true);
                return t;
            });
        }
        running = true;
        worker.execute(() -> {
            long t0 = System.nanoTime();
            try {
                Output.Kept rows = Forecast.run(sc, ev, options, Probe.NONE);
                Forecast.writeCsv(rows, out);
                Done d = new Done(out, (System.nanoTime() - t0) / 1e9, ev.size());
                server.execute(() -> done.accept(d));
            } catch (Exception e) {
                server.execute(() -> failed.accept(String.valueOf(e.getMessage())));
            } finally {
                running = false;
            }
        });
    }
}
