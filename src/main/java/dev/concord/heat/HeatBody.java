package dev.concord.heat;

/**
 * A block with a temperature (agreed design, 2026-12-03): a firebox, an oven. Each second Heat puts
 * every loaded one in one thermal network with the rooms they're in (and the outside air), steps it,
 * and tells each how hot it now is.
 */
public interface HeatBody {
    /** K. */
    double temperature();

    void temperature(double kelvin);

    /** J/K. */
    double capacity();

    /** W/K to the air of the room it stands in (a firebox's includes the heat its exhaust carries off). */
    double loss();

    /** W/K straight to the outside air (a firebox's exhaust up its flue). */
    default double exhaust() {
        return 0;
    }

    /** Heat it makes (W, a fire) or takes (negative: an oven's loaves) over the next second. */
    double heatIn();

    /** Whether it heats what touches it (a firebox). */
    default boolean fire() {
        return false;
    }

    /** The second is over at its new temperature: burn, bake, record. */
    void heated(double seconds);

    /** Its recent readings, oldest first: times (game hours), then °C, then anything else it charts. */
    float[][] history();

    /** The least °C its work needs (NaN: none). */
    default double minimum() {
        return Double.NaN;
    }
}
