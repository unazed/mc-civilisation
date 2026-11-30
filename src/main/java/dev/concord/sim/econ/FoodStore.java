package dev.concord.sim.econ;

import java.util.List;

/** The food a sitting can draw on: what's there (in the order it was found) and taking it. */
public interface FoodStore {
    /** Each food lot: its stockpile, item, count, nutrition points, portion (items a serving) and plainness. */
    List<Trace.Food> lots();

    /** What came out of a take, and what each item counts as (its value; NaN if none came out). */
    record Taken(int got, double value) {
    }

    /** Takes up to n items of lot i. */
    Taken take(int lot, int n);
}
