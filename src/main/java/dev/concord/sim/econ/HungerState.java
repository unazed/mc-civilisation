package dev.concord.sim.econ;

/** A villager's hunger, as the hunger and sitting modules read and write it. */
public interface HungerState {
    /** Meals of hunger owed (negative: still full). */
    double hunger();

    void setHunger(double hunger);

    /** Hunger built since their last sitting. */
    double accrued();

    void setAccrued(double accrued);

    /** Game time hunger was last brought up to date (-1: never), and their farm and study ticks then. */
    long updated();

    long farmMark();

    long studyMark();

    void mark(long updated, long farmMark, long studyMark);

    /** Game time of their last sitting (-1: none yet). */
    long lastSitting();

    void setLastSitting(long time);
}
