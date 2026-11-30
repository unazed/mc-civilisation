package dev.concord.sim.econ;

/** A settlement's side of its sittings: the clock hour they were last checked at, what's carried over, and its policies. */
public interface SettlementMeals {
    /** Clock hour index (day time / 1000) sittings were last checked at; Long.MIN_VALUE before the first. */
    long hourIndex();

    void setHourIndex(long index);

    /** Servings carried over from the last sitting; negative before the first. */
    double carryServings();

    void setCarryServings(double servings);

    /** The nutrition points carried over with them. */
    double carryPoints();

    void setCarryPoints(double points);

    /** Portioning policy ("fair", "tenure", "hungriest") and food order ("cheapest", "filling"). */
    String portioning();

    String foodOrder();
}
