package dev.concord.gametest;

import dev.concord.TickSchedule;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A tick's time watched over a test (the load tests, -PstressTest): every so many ticks it logs
 * ("tick watch ...") the mean, the 99th percentile and the worst tick, how many went over the budget
 * (10 ms), and each step of TickSchedule's mean and worst run, dearest first. The headless server
 * runs its ticks back to back, so the time from one tick to the next is the tick's own. With
 * -PstressSpark (spark in run/gametest/mods) the test is profiled by spark, saved to a file when
 * {@link #stop} is called.
 */
final class TickWatch {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    /** A tick over this is one too slow (ms). */
    static final double BUDGET = 10;

    private final GameTestHelper helper;
    private final String what;
    private final long[] tick;
    private int n;
    private long last;
    private boolean stopped;
    private int slow;
    private long lastMade = TickSchedule.allocated();
    /** The JVM's garbage collections so far (how many, ms) at the last tick; and over the watch: how many, their ms, the slow ticks that had one. */
    private long[] lastGc = gc();
    int gcs, slowGc;
    long gcMs;

    private static long[] gc() {
        long n = 0, ms = 0;
        for (var b : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
            n += Math.max(0, b.getCollectionCount());
            ms += Math.max(0, b.getCollectionTime());
        }
        return new long[]{n, ms};
    }
    /** Over the whole watch: ticks, ticks over the budget, the worst (ms), each step's worst run (ms). */
    int ticks, over;
    double worst;
    /**
     * Ticks in which one thing of the mod's (a step, a part of one, the path searches) took over the
     * budget by itself, with no collection of garbage in the tick to blame, after the first
     * {@link #WARM} ticks (code run for the first time is slow once). What the load tests hold to.
     */
    int ours;
    static final int WARM = 600;
    private int seen;
    final Map<String, Double> worstStep = new java.util.TreeMap<>();

    /** Whether it takes the steps' times itself (a test that reads them its own way has only its slow ticks logged). */
    private final boolean steps;

    private TickWatch(GameTestHelper helper, String what, int every, boolean steps) {
        this.helper = helper;
        this.what = what;
        this.tick = new long[every];
        this.steps = steps;
    }

    /** Only the slow ticks logged, for a test that measures the rest itself (it turns TickSchedule's measuring on, and profiles). */
    static TickWatch slowOnly(GameTestHelper helper, String what) {
        TickWatch w = new TickWatch(helper, what, 6000, false);
        Build.eachTick(helper, w::tick);
        return w;
    }

    /** Starts watching, logging every so many ticks. */
    static TickWatch start(GameTestHelper helper, String what, int every) {
        TickWatch w = new TickWatch(helper, what, every, true);
        TickSchedule.measure(true);
        spark(helper, ("spark profiler start " + System.getProperty("concord.stressSparkArgs", "")).trim());
        Build.eachTick(helper, w::tick);
        return w;
    }

    private void tick() {
        if (stopped) return;
        long now = System.nanoTime();
        long[] gc = gc();
        if (last != 0) {
            tick[n++] = now - last;
            long pauses = gc[0] - lastGc[0], paused = gc[1] - lastGc[1];
            if (pauses > 0) {
                gcs += (int) pauses;
                gcMs += paused;
                if (now - last > BUDGET * 1e6) slowGc++;
            }
            if (now - last > BUDGET * 1e6 && slow++ < 400) {
                // A slow tick: when it fell (over the second, and over the 30 s the networks are looked over again in), and what in it took the time.
                long t = helper.getLevel().getGameTime();
                StringBuilder sb = new StringBuilder();
                double counted = 0;
                long most = 0;
                for (var e : TickSchedule.lastTick()) most = Math.max(most, e.getValue());
                if (most > BUDGET * 1e6 && pauses == 0 && seen >= WARM) ours++;
                for (var e : TickSchedule.lastTick()) {
                    counted += e.getValue() / 1e6;
                    if (e.getValue() > 200_000) sb.append(' ').append(e.getKey()).append(' ').append(f(e.getValue() / 1e6));
                }
                LOG.info("tick watch {}: slow tick {} ms at {} (tick {} of the second, {} of 600, {} of 6000): {} collections of garbage {} ms; the steps {} ms:{}", what, f((now - last) / 1e6), t, t % 20, t % 600, t % 6000, pauses, paused, f(counted), sb);
            }
        }
        seen++;
        lastGc = gc;
        last = now;
        if (n == tick.length) log();
    }

    private void log() {
        if (n == 0) return;
        long[] t = Arrays.copyOf(tick, n);
        Arrays.sort(t);
        double mean = Arrays.stream(t).sum() / 1e6 / t.length, p99 = t[Math.min(t.length - 1, (int) (t.length * 0.99))] / 1e6, w = t[t.length - 1] / 1e6;
        long o = Arrays.stream(t).filter(x -> x > BUDGET * 1e6).count();
        ticks += n;
        over += (int) o;
        worst = Math.max(worst, w);
        if (!steps) {
            n = 0;
            return;
        }
        Map<String, long[]> m = TickSchedule.takeMeasured();
        List<Map.Entry<String, long[]>> es = new ArrayList<>(m.entrySet());
        es.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, long[]> e : es) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(e.getKey()).append(' ').append(f(e.getValue()[0] / 1e6 / n)).append(" (worst ").append(f(e.getValue()[2] / 1e6))
                    .append(", ").append(Math.round(e.getValue()[3] / 1024.0 / n)).append(" kB)");
            worstStep.merge(e.getKey(), e.getValue()[2] / 1e6, Math::max);
        }
        long made = TickSchedule.allocated();
        LOG.info("tick watch {}: {} ticks: {} ms mean, {} ms 99th, {} ms worst, {} over {} ms, {} kB made a tick; steps (ms a tick, worst run, kB a tick) {}",
                what, n, f(mean), f(p99), f(w), o, Math.round(BUDGET), Math.round((made - lastMade) / 1024.0 / n), sb);
        lastMade = made;
        n = 0;
    }

    /** Stops watching: the rest logged, the spark profile saved. */
    void stop() {
        if (stopped) return;
        log();
        stopped = true;
        if (steps) {
            TickSchedule.measure(false);
            spark(helper, "spark profiler stop --save-to-file --comment " + what.replace(' ', '-'));
        }
        LOG.info("tick watch {}: over all, {} ticks, {} over {} ms ({} of them with a collection of garbage; {} collections, {} ms; {} the mod's own doing), worst {} ms; steps' worst runs {}",
                what, ticks, over, Math.round(BUDGET), slowGc, gcs, gcMs, ours, f(worst), worstStep);
    }

    private static void spark(GameTestHelper helper, String command) {
        if (!Boolean.getBoolean("concord.stressSpark")) return;
        var server = helper.getLevel().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
    }

    private static String f(double x) {
        return String.format(Locale.ROOT, "%.3f", x);
    }
}
