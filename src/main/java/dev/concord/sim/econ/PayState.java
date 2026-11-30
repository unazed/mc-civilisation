package dev.concord.sim.econ;

/** A villager's pay, as payday reads and writes it. */
public interface PayState {
    /** Recent paydays, oldest first: pay against the going wage. */
    double[] pay();

    void setPay(double[] pay);

    /** Value they make a day (labour-hours, rolling average); -1 until the first day closes. */
    double valueMade();

    /** What this payday came to: the going wage, meals' share and the basket's. */
    void setSlip(double going, double meals, double basket);
}
