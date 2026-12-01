package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.sim.Timetables;
import dev.concord.sim.econ.Probe;
import dev.concord.sim.econ.Trace;
import dev.concord.sim.econ.TraceCodec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Economy traces: while one is recording, every economy step is written as a JSON line to
 * {@code <world>/concord/traces/<name>.jsonl} (see sim.econ.Trace). Off by default: the economy
 * then only pays for checking {@link #probe()}'s enabled(). Started and stopped with
 * /concord trace; stopped with the server.
 */
public final class Traces {
    private static Probe probe = Probe.NONE;
    private static FileProbe file;

    private Traces() {
    }

    public static Probe probe() {
        return probe;
    }

    public static void register(IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppingEvent.class, e -> stop());
    }

    public static Path folder(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("concord").resolve("traces");
    }

    /** Starts recording to a new file; returns its path. Stops any recording already running. */
    public static Path start(MinecraftServer server, String name) throws IOException {
        stop();
        Path dir = folder(server);
        Files.createDirectories(dir);
        Path path = dir.resolve(name + ".jsonl");
        int n = 2;
        while (Files.exists(path)) path = dir.resolve(name + "-" + n++ + ".jsonl");
        file = new FileProbe(path, Files.newBufferedWriter(path, StandardCharsets.UTF_8));
        probe = file;
        probe.emit(new Trace.Start(server.overworld().getGameTime(), name, settings()));
        return path;
    }

    /** Stops recording; returns how many records were written (-1 if nothing was recording). */
    public static long stop() {
        FileProbe f = file;
        probe = Probe.NONE;
        file = null;
        if (f == null) return -1;
        f.close();
        return f.count;
    }

    public static boolean recording() {
        return file != null;
    }

    public static Path path() {
        return file == null ? null : file.path;
    }

    public static long count() {
        return file == null ? 0 : file.count;
    }

    static Trace.Settings settings() {
        return new Trace.Settings(ConcordConfig.hunger(), ConcordConfig.market(), ConcordConfig.MEAL_POINTS.get(),
                ConcordConfig.MEAL_HISTORY.get(), ConcordConfig.DEMAND_WEIGHT.get(), ConcordConfig.WAGE_SHARE.get(),
                ConcordConfig.WAGE_UNWANTED.get(), ConcordConfig.PAY_CAP.get(), ConcordConfig.PAY_HISTORY.get(),
                ConcordConfig.BASE_MEAL_HOURS.get(), ConcordConfig.BASE_ITEM_HOURS.get(), ConcordConfig.DAY_START.get(),
                ConcordConfig.HUNGER_FALLBACK.get(), ConcordConfig.HUNGER_MID_MEAL.get(),
                ConcordConfig.window(dev.concord.sim.Professions.FARMER), ConcordConfig.window(dev.concord.sim.Professions.SCHOLAR), true);
    }

    private static final class FileProbe implements Probe {
        final Path path;
        private BufferedWriter out;
        long count;

        FileProbe(Path path, BufferedWriter out) {
            this.path = path;
            this.out = out;
        }

        @Override
        public boolean enabled() {
            return out != null;
        }

        @Override
        public void emit(Trace t) {
            if (out == null) return;
            try {
                out.write(TraceCodec.line(t));
                out.write('\n');
                if (++count % 256 == 0) out.flush();
            } catch (IOException | RuntimeException e) {
                dev.concord.Concord.LOGGER.error("Economy trace stopped: couldn't write to {}", path, e);
                close();
            }
        }

        void close() {
            if (out == null) return;
            try {
                out.close();
            } catch (IOException e) {
                dev.concord.Concord.LOGGER.error("Couldn't close economy trace {}", path, e);
            }
            out = null;
        }
    }
}
