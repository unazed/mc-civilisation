package dev.concord.sim.forecast;

import dev.concord.sim.econ.Json;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SweepTest {
    private static final double INF = Double.POSITIVE_INFINITY;

    private static Sweep.Days days(double[] wanted, double[] given, double[] food) {
        int n = wanted.length;
        double[] ones = new double[n], zeros = new double[n];
        Arrays.fill(ones, 1);
        return new Sweep.Days(wanted, given, food, ones, ones.clone(), zeros, zeros.clone(), zeros.clone());
    }

    @Test
    void shortfallWarningAndRecovery() {
        double[] wanted = {4, 4, 4, 4, 4, 4}, given = {4, 4, 4, 2, 3, 4}, food = {20, 10, 6, 0, 0, 2};
        double[] m = days(wanted, given, food).metrics();
        assertEquals(3, m[0], 0); // first short on day 3
        assertEquals(2, m[1], 0); // cover went under 3 days at day 1's close (10 / 4)
        assertEquals(2, m[2], 0); // back on day 5, and stayed
        assertEquals(21.0 / 24, m[3], 1e-12);
    }

    @Test
    void neverShortMeansNoWarningOrRecovery() {
        double[] m = days(new double[]{4, 4, 4}, new double[]{4, 4, 4}, new double[]{30, 33, 36}).metrics();
        assertEquals(INF, m[0], 0);
        assertTrue(Double.isNaN(m[1]) && Double.isNaN(m[2]));
    }

    @Test
    void neverBackIsInfinite() {
        double[] m = days(new double[]{4, 4, 4, 4}, new double[]{4, 1, 4, 1}, new double[]{1, 0, 0, 0}).metrics();
        assertEquals(1, m[0], 0);
        assertEquals(1, m[1], 0); // cover was already under 3 days at day 0's close
        assertEquals(INF, m[2], 0); // day 2 was fine but day 3 wasn't
    }

    @Test
    void theTrendIsOverTheLastThird() {
        double[] food = {0, 30, 60, 60, 60, 60};
        assertEquals(0, days(new double[]{1, 1, 1, 1, 1, 1}, new double[]{1, 1, 1, 1, 1, 1}, food).metrics()[4], 1e-12);
    }

    @Test
    void slopeIsLeastSquares() {
        assertEquals(2, Sweep.slope(new double[]{0, 0, 1, 3, 5}, 2, 5), 1e-12);
        assertTrue(Double.isNaN(Sweep.slope(new double[]{1, 2}, 1, 2)));
    }

    @Test
    void statsLeaveOutNaNAndCountInfinityAsNever() {
        Sweep.Stat s = Sweep.stat(new double[]{3, 5, INF, INF, Double.NaN});
        assertEquals(4, s.runs());
        assertEquals(INF, s.median(), 0);
        assertEquals(3.6, s.p10(), 1e-12);
        assertEquals(4, s.mean(), 0);
        assertEquals(0.5, s.share(), 0);
        assertEquals(INF, Sweep.quantile(new double[]{1, INF}, 0.5), 0);
        assertEquals(1, Sweep.quantile(new double[]{1, INF}, 0), 0);
    }

    private static Sweep.Point point(double farmers, double mouths, double trend) {
        Map<String, Double> values = new LinkedHashMap<>();
        values.put("farmers", farmers);
        values.put("mouths", mouths);
        Map<String, Sweep.Stat> stats = Map.of("foodTrend", new Sweep.Stat(trend, trend, trend, trend, 1, trend, trend, 1),
                "shortfall", new Sweep.Stat(INF, INF, INF, Double.NaN, 0, INF, INF, 1));
        return new Sweep.Point(values, stats, Map.of());
    }

    @Test
    void linesAreCrossedBetweenPoints() {
        List<Sweep.Point> points = List.of(point(1, 2, 6), point(1, 4, 2), point(1, 6, -2), point(2, 2, 8), point(2, 4, 4), point(2, 6, 1));
        List<Sweep.Axis> axes = List.of(new Sweep.Axis("farmers", List.of(1.0, 2.0), null), new Sweep.Axis("mouths", List.of(2.0, 4.0, 6.0), null));
        Sweep.Balance b = new Sweep.Balance(List.of(), List.of(new Sweep.Line("break-even", null, "foodTrend", "median", 0)));
        List<Sweep.Crossing> c = Sweep.crossings(points, axes, b);
        assertEquals(2, c.size());
        assertEquals("farmers", c.get(0).axis()); // at 6 mouths: -2 with one farmer, 1 with two
        assertEquals(1 + 2.0 / 3, c.get(0).value(), 1e-12);
        assertEquals(Map.of("mouths", 6.0), c.get(0).others());
        assertEquals("mouths", c.get(1).axis());
        assertEquals(5, c.get(1).value(), 1e-12);
        assertEquals(Map.of("farmers", 1.0), c.get(1).others());
    }

    @Test
    void targetsHoldAtEveryMatchingPoint() {
        List<Sweep.Point> points = List.of(point(1, 2, 6), point(1, 4, 2), point(2, 2, 8));
        Sweep.Balance b = new Sweep.Balance(List.of(
                new Sweep.Target("growing", null, Map.of("farmers", 1.0), "foodTrend", "median", 0.0, null),
                new Sweep.Target("fast", null, Map.of("farmers", 1.0), "foodTrend", "median", 3.0, null),
                new Sweep.Target("never short", null, null, "shortfall", "share", null, 0.1),
                new Sweep.Target("not too fast", null, Map.of("farmers", 1.0), "foodTrend", "median", null, 5.0)), List.of());
        List<Sweep.Checked> c = Sweep.check(points, b);
        assertTrue(c.get(0).pass());
        assertEquals(2, c.get(0).points());
        assertFalse(c.get(1).pass());
        assertEquals(2, c.get(1).low(), 0);
        assertTrue(c.get(2).pass());
        assertFalse(c.get(3).pass()); // 6 > 5
        assertEquals(1, Sweep.forSweep(new Sweep.Balance(List.of(new Sweep.Target("a", "x", null, "served", null, null, null),
                new Sweep.Target("b", "y", null, "served", null, null, null)), List.of()), "x").targets().size());
    }

    @Test
    void aSmallSweepRunsEndToEnd() {
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("name", "tiny");
        base.put("villagers", List.of(Map.of("role", "farmer", "count", 1), Map.of("role", "idle", "count", 1)));
        base.put("farms", List.of(Map.of("id", "f", "width", 4, "depth", 4, "mix", Map.of(ForecastSamples.CARROT, 100), "age", "random")));
        base.put("stock", Map.of(ForecastSamples.CARROT, 20));
        Sweep.Spec spec = new Sweep.Spec("tiny", "tiny.json", 3, 2, 1, List.of(
                new Sweep.Axis("mouths", List.of(1.0, 4.0), Map.of("villagers[1].count", "mouths - 1"))), List.of(), null);
        Sweep.Result r = Sweep.run(spec, base, ForecastSamples.colony(0, 0, 0, 0), new Sweep.Balance(List.of(),
                List.of(new Sweep.Line("served", null, "served", "median", 0.99))));
        assertEquals(2, r.points().size());
        assertEquals(4, r.runs());
        for (Sweep.Point p : r.points()) {
            assertEquals(Sweep.METRICS.size(), p.stats().size());
            assertEquals(3, p.daily().get("food")[1].length);
        }
        String html = Report.html(r);
        assertTrue(html.contains("\"name\":\"tiny\""));
        String data = html.substring(html.indexOf("type=\"application/json\">") + 24, html.indexOf("</script>", html.indexOf("application/json")));
        assertFalse(data.contains("</"));
        Json.parse(data);
    }
}
