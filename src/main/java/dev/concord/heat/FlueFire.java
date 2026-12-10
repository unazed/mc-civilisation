package dev.concord.heat;

import dev.concord.sim.flows.FlueGraph;

/**
 * A heat body a flue network is built from (Flues): a firebox, a charcoal kiln. Its node in the
 * network is held at its temperature and takes the gas it gives off; air comes in through its inlet
 * (a firebox's grate, a kiln's vents), and leaks out of its mouth; it hears back what came through.
 */
public interface FlueFire extends HeatBody {
    /** Gas it gives off into its node over the next second (kg/s): burnt fuel, a kiln's volatiles and steam. */
    double flueFuel();

    /** Its inlet's loss coefficient (as against FlueGraph's grate bore) for the next second. */
    double inletLoss();

    /** A push through its inlet (Pa): blowers at a grate, a kiln's hot chamber below its crown. */
    double inletBlown();

    /** Its mouth leak's loss coefficient (a firebox's door gaps; a kiln has none to speak of). */
    default double mouthLoss() {
        return FlueGraph.MOUTH_LOSS;
    }

    /** Flues' reading for the second to come: the air through its inlet (kg/s), the draught (Pa), the gas over it (K), what heating its gas takes (W/K above the outside air). */
    void flue(double air, double pascals, double kelvin, double exhaust);

    /** No flue network joins it. */
    void noFlue();

    /** Whether its network has anywhere to let gas out (a vent, or a sink): a capped flue hasn't. Told after flue(). */
    default void outlet(boolean any) {
    }
}
