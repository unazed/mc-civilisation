package dev.concord.sim.flows;

/**
 * A piston pump (liquids slice 4b, agreed design): each turn of its shaft moves a fixed volume, so its
 * flow follows its speed whatever it pushes against, and the shaft pays the pressure it makes × the
 * flow. It can only pull water up so far on its suction side before it cavitates. Pure; the numbers
 * are placeholders until balancing.
 */
public final class Pumping {
    private Pumping() {
    }

    /** What a turn moves (m³: half a litre), and how much of the shaft's work reaches the water. */
    public static final double DISPLACEMENT = 0.5e-3, EFFICIENCY = 0.85;
    /** How little it gives way (Pa a kg/s of slip: 600 kPa slips 0.1 kg/s). */
    public static final double STIFFNESS = 6e6;
    /**
     * Its relief valve lifts at this (Pa): 40 m of water, under what the weakest pipe takes (600 kPa).
     * Pumping against something shut (tanks full, a valve closed) it holds this and turns on, the
     * water going round inside it, where without one the pressure climbed until a pipe burst.
     */
    public static final double RELIEF = 4e5;
    /** Suction: full flow up to LIFT_FULL m of lift, none past LIFT_NONE (m of water). */
    public static final double LIFT_FULL = 6, LIFT_NONE = 8;

    /** How long its suction takes to follow its inlet's pressure (s). */
    public static final double SETTLE = 1;

    /**
     * The inlet's pressure as its suction feels it (Pa gauge): the pressure there averaged over SETTLE,
     * from what it felt before (NaN: nothing yet). Every change in a pump's flow kicks its inlet by the
     * weight of the water in the pipe under it, for a tick; fed straight back, that kick alone was past
     * the whole of the lift's range, so the pump switched itself off and on every tick.
     */
    public static double felt(double before, double inletGauge, double dt) {
        if (Double.isNaN(before)) return inletGauge;
        return before + (inletGauge - before) * Math.min(1, dt / SETTLE);
    }

    /** The flow it's set to at a speed (rad/s, either way: its valves make it one way), kg/s of a liquid this dense. */
    public static double set(double radPerSecond, double density) {
        return DISPLACEMENT * Math.abs(radPerSecond) / (2 * Math.PI) * density;
    }

    /** What cold water's vapour pressure is (Pa, 15 °C): where LIFT_FULL and LIFT_NONE were reckoned. */
    public static final double COLD_VAPOUR = 1698;

    /** How much of its flow it still gets with its inlet so far under the outside's pressure (Pa gauge, negative under), on cold water. */
    public static double suction(double inletGauge, double density) {
        return suction(inletGauge, density, COLD_VAPOUR);
    }

    /**
     * As above, on a liquid whose vapour pressure is this (Pa): what a pump's suction comes to is how
     * far its inlet's pressure stands over the liquid's boiling (NPSH); under that it boils in the
     * pump and nothing's moved. Reckoned so cold water lifts as LIFT_FULL and LIFT_NONE say; water
     * near boiling, or under a condenser's vacuum, needs the pump set below it.
     */
    public static double suction(double inletGauge, double density, double vapour) {
        double lift = -(inletGauge + COLD_VAPOUR - vapour) / (density * Fluid.G);
        if (lift <= LIFT_FULL) return 1;
        if (lift >= LIFT_NONE) return 0;
        return (LIFT_NONE - lift) / (LIFT_NONE - LIFT_FULL);
    }

    /**
     * The torque pumping takes off its shaft (N·m): the pressure it makes × what a turn moves ÷ 2π, over
     * its efficiency. A fixed volume a turn, so the torque follows the pressure, flow or none: against a
     * shut valve it climbs with it.
     */
    public static double torque(double pascals) {
        return Math.max(0, pascals) * DISPLACEMENT / (2 * Math.PI * EFFICIENCY);
    }
}
