package dev.concord.sim.wind;

/**
 * What wind does to a windmill's sails: four equal arms, a sail a square metre on each metre of
 * arm. Only the wind blowing straight at the mill's front turns them (a sail's torque goes with
 * that squared, so a mill side-on to the wind gets little); what a storm adds over the strongest
 * fair wind is spilled ({@link Wind#taken}). Held still its torque is ½ρv²·Σr (each sail's thrust
 * at its distance from the hub); it freewheels at a tip-speed ratio of {@link #TIP_RATIO}, the
 * drag making the straight line between. Blocks upwind shelter it. Pure.
 */
public final class Sails {
    private Sails() {
    }

    /** Air (kg/m³), and the sails' tip-speed ratio at freewheeling. */
    public static final double RHO = 1.225, TIP_RATIO = 3;
    /** How far upwind blocks shelter a mill (m), and how much one right by it takes off the wind. */
    public static final int SHELTER = 24;
    public static final double SHELTERED = 0.4;

    /** The sum of every sail's lever (m) for arms so long: 4 arms × (1 + 2 + … + length). */
    public static double leverSum(int length) {
        return 4 * length * (length + 1) / 2.0;
    }

    /**
     * The wind the sails take (m/s): what blows at the hub (after shelter), the bearing it blows
     * from, the way the mill's front points (a unit, x and z), and the hub's height above sea level.
     */
    public static double head(double wind, double from, double frontX, double frontZ, double above) {
        double[] t = Wind.toward(from);
        double facing = -(t[0] * frontX + t[1] * frontZ);
        return Wind.taken(wind * Math.max(0, facing), above);
    }

    /** The torque held still (N·m) in so much wind at the sails. */
    public static double stall(double head, int arms) {
        return 0.5 * RHO * head * head * leverSum(arms);
    }

    /** The drag (N·m a rad/s) that has it freewheel with its tips at TIP_RATIO times the wind. */
    public static double drag(double head, int arms) {
        return head > 0 ? stall(head, arms) / (TIP_RATIO * head / (arms + 0.5)) : 0;
    }

    /** The share of the wind left along one line upwind whose nearest solid block is so many blocks off (1 and up); none within SHELTER: all of it. */
    public static double ray(int blocks) {
        if (blocks < 1 || blocks > SHELTER) return 1;
        return 1 - SHELTERED * (1 - (blocks - 1) / (double) SHELTER);
    }
}
