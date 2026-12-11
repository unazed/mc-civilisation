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
    /** Over the whole watch: ticks, ticks over the budget, the worst (ms), each step's worst run (ms). */
    int ticks, over;
    double worst;
    final Map<String, Double> worstStep = new java.util.TreeMap<>();

    private TickWatch(GameTestHelper helper, String what, int every) {
        this.helper = helper;
        this.what = what;
        this.tick = new long[every];
    }

    /** Starts watching, logging every so many ticks. */
    static TickWatch start(GameTestHelper helper, String what, int every) {
        TickWatch w = new TickWatch(helper, what, every);
        TickSchedule.measure(true);
        spark(helper, ("spark profiler start " + System.getProperty("concord.stressSparkArgs", "")).trim());
        Build.eachTick(helper, w::tick);
        return w;
    }

    private void tick() {
        if (stopped) return;
        long now = System.nanoTime();
        if (last != 0) tick[n++] = now - last;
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
        Map<String, long[]> m = TickSchedule.takeMeasured();
        List<Map.Entry<String, long[]>> es = new ArrayList<>(m.entrySet());
        es.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, long[]> e : es) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(e.getKey()).append(' ').append(f(e.getValue()[0] / 1e6 / n)).append(" (worst ").append(f(e.getValue()[2] / 1e6)).append(')');
            worstStep.merge(e.getKey(), e.getValue()[2] / 1e6, Math::max);
        }
        LOG.info("tick watch {}: {} ticks: {} ms mean, {} ms 99th, {} ms worst, {} over {} ms; steps {}", what, n, f(mean), f(p99), f(w), o, Math.round(BUDGET), sb);
        n = 0;
    }

    /** Stops watching: the rest logged, the spark profile saved. */
    void stop() {
        if (stopped) return;
        log();
        stopped = true;
        TickSchedule.measure(false);
        spark(helper, "spark profiler stop --save-to-file --comment " + what.replace(' ', '-'));
        LOG.info("tick watch {}: over all, {} ticks, {} over {} ms, worst {} ms; steps' worst runs {}", what, ticks, over, Math.round(BUDGET), f(worst), worstStep);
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
