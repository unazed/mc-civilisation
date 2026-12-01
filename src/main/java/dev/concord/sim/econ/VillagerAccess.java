package dev.concord.sim.econ;

/**
 * How the economy's modules see a villager of whatever type the host keeps (the game's records, a
 * forecast's model). One accessor serves every villager, so nothing is allocated per villager.
 */
public interface VillagerAccess<V> {
    String id(V v);

    /** Game time they arrived (tenure counts from here). */
    long arrived(V v);

    HungerState hunger(V v);

    /** The clock hours they work, as a 24-bit mask (0: no work). Only asked for when needed. */
    int workMask(V v);

    /** The clock hour of their meal (-1: none, the old midday rule). */
    default int meal(V v) {
        return -1;
    }

    /** How fed they were at recent sittings, oldest first. */
    double[] meals(V v);

    void setMeals(V v, double[] meals);
}
