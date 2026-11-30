package dev.concord.sim.econ;

import dev.concord.sim.Market;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Market edges the golden traces never reached. */
class MarketModuleTest {
    private static final Market.Params MARKET = new Market.Params(3, 0.5, 0.5, 3);

    @Test
    void demandThatFadesOutDrops() {
        Map<String, double[]> demand = new HashMap<>(Map.of("a", new double[]{0.001, 0, 0}, "b", new double[]{0.002, 0, 0}));
        MarketModule.closeDemand(demand, new HashMap<>(), 0.3, Probe.NONE, 0, "s", 0);
        assertFalse(demand.containsKey("a")); // 0.0007 a day
        assertTrue(demand.containsKey("b")); // 0.0014 a day
    }

    @Test
    void onlyStockOnHandJoinsTheAverage() {
        Map<String, Double> avg = new HashMap<>();
        List<Trace.AvgRow> rows = new ArrayList<>();
        MarketModule.averageStock(avg, Map.of("a", 1L, "b", 0L), Map.of(), rows);
        assertEquals(Map.of("a", 1.0), avg);
        assertEquals(1, rows.size());
    }

    @Test
    void smoothedStockIsTheCountNowUntilThereIsAnAverage() {
        assertEquals(5, MarketModule.smoothedStock(Map.of(), Map.of("a", 5L), "a"), 0);
        assertEquals(2.5, MarketModule.smoothedStock(Map.of("a", 2.5), Map.of("a", 5L), "a"), 0);
        assertEquals(0, MarketModule.smoothedStock(Map.of(), Map.of(), "a"), 0);
    }

    @Test
    void researchIsNeverScarce() {
        assertEquals(1, MarketModule.scarcity(LabourModule.RESEARCH, 0, 10, MARKET), 0);
        assertEquals(3, MarketModule.scarcity("minecraft:bread", 0, 10, MARKET), 0);
    }
}
