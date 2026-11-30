package dev.concord.sim.econ;

import dev.concord.sim.forecast.Event;
import dev.concord.sim.forecast.Forecast;
import dev.concord.sim.forecast.ForecastSamples;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A forecast drives the same modules as the game, so its trace must replay as cleanly as a game's. */
class ForecastReplayTest {
    @Test
    void aForecastsTraceReplays() {
        Replay.Capture cap = new Replay.Capture();
        Forecast.run(ForecastSamples.colony(2, 2, 8, 64, true),
                List.of(new Event(1.5, "wage", "", "farmer", ForecastSamples.CARROT, 2, 0, null),
                        new Event(2.2, "leave", "", "Idler 3", null, 0, 0, null)),
                new Forecast.Options(4, 2, 9), cap);
        Replay r = new Replay(ForecastSamples.SETTINGS);
        for (Trace t : cap.traces) r.check(t);
        assertTrue(r.counts.getOrDefault("Payday", 0) >= 3, String.valueOf(r.counts));
        assertTrue(r.counts.getOrDefault("Sitting", 0) > 0 && r.counts.getOrDefault("Harvest", 0) > 0, String.valueOf(r.counts));
        assertEquals(List.of(), r.problems);
        assertTrue(r.counts.getOrDefault("DemandClose", 0) >= 3, String.valueOf(r.counts));
        for (Trace t : cap.traces) {
            if (t instanceof Trace.Payday p) assertTrue(!p.mealValue().fromStore(), "meals were drawn, so they set a meal's value");
            if (t instanceof Trace.StockHour h && t.time() > ForecastSamples.START + 2000) assertTrue(!h.averages().isEmpty());
        }
        assertTrue(cap.traces.stream().anyMatch(t -> t instanceof Trace.Drew d && d.kind() == 1), "wage draws are logged");
        assertTrue(cap.traces.stream().anyMatch(t -> t instanceof Trace.Drew d && d.kind() == 2 && d.item().equals(ForecastSamples.SEEDS)),
                "sowing draws seeds");
    }
}
