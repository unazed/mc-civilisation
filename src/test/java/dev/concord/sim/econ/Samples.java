package dev.concord.sim.econ;

import dev.concord.sim.Hunger;
import dev.concord.sim.Market;

import java.util.List;

/** Hand-made traces for the codec and replayer tests. */
final class Samples {
    static final Hunger.Params HUNGER = new Hunger.Params(16, 8, 10, 0.4, 3, -0.5, 1.5, 10);
    static final Trace.Settings SETTINGS = new Trace.Settings(HUNGER, new Market.Params(3, 0.5, 0.5, 3), 5, 6, 0.3, 0.3, 0.5,
            1.25, 3, 0.5, 0.1, 6, 8000, 10, 0xFFF << 6, 0xFFFF << 6, false);
    static final String A = "00000000-0000-0000-0000-00000000000a", B = "00000000-0000-0000-0000-00000000000b", S = "settlement";

    private Samples() {
    }

    /** One of every record, with awkward values: NaN, infinities, nulls, big longs, escapes. */
    static List<Trace> all() {
        return List.of(
                new Trace.Start(0, "sample \"quoted\"\n", SETTINGS),
                new Trace.HungerStep(1100, S, A, 1000, 100, 0, 0, 0, 0.5, 0.25, 0.5125, 0.2625),
                new Trace.Due(6000, S, 5, 6, true, 8000, List.of(new Trace.Candidate(A, 0xFF << 6, List.of(6, 14), -1, true, -1))),
                new Trace.Sitting(6000, S, "fair", "cheapest", -1, 0, 0,
                        List.of(new Trace.Diner(A, 1.1, 1, 0.1, 500, 1, 1.2, 1, 1, 1, 0.2)),
                        List.of(new Trace.Food(0, "minecraft:bread", 3, 5, 1, 1.2)),
                        List.of(new Trace.Draw(0, "minecraft:bread", 1, 1, Double.NaN)), 1, 5, 0, 0),
                new Trace.Drew(6000, S, "minecraft:bread", 1, 0),
                new Trace.Harvest(6100, S, Long.MIN_VALUE + 12345, "minecraft:wheat_seeds",
                        List.of(new Trace.Weighted("minecraft:wheat", 1), new Trace.Weighted("minecraft:wheat_seeds", 2)),
                        List.of(new Trace.Weighted("minecraft:wheat", 1))),
                new Trace.DemandClose(24100, S, 0, 0.3, List.of(new Trace.DemandRow("minecraft:bread", null, new double[]{2, 0, 0},
                        new double[]{2, 0, 0}))),
                new Trace.ColonyClose(24050, "colony", 0, false, 0.3, List.of(), List.of(), Double.POSITIVE_INFINITY, List.of(), List.of()),
                new Trace.Payday(24100, S, new Trace.MealValue(0, 0, true, 0.5), List.of()),
                new Trace.StockHour(7000, S, 7, 2.0 / 25, List.of(new Trace.AvgRow("minecraft:bread", Double.NaN, 3, true, 3)),
                        List.of(new Trace.SampleRow("minecraft:bread", 3, 3, 2, 0.5, Double.NEGATIVE_INFINITY))));
    }
}
