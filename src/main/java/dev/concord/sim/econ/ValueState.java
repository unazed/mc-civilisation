package dev.concord.sim.econ;

/** A villager's value made, as the colony's day close reads and writes it (labour-hours). */
public interface ValueState {
    /** Rolling average a day; -1 until the first day closes. */
    double valueMade();

    void setValueMade(double v);

    /** Made so far today (from farms), and research points made today. */
    double valueToday();

    void setValueToday(double v);

    double pointsToday();

    void setPointsToday(double p);
}
