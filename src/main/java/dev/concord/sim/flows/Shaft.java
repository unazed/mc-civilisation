package dev.concord.sim.flows;

import java.util.Set;

/**
 * The pipes in a well's shaft and the water in it. A well's own water stands under the water around
 * it by how hard it's drawn: what it gave over a second against how the ground resists, coming back
 * up at RISE a second once it's drawn less. A pipe in the shaft draws from it while its floor is
 * under that water: a wet pipe leaves at its floor, a dry one joins once the water stands JOIN over
 * its floor (so a pipe at the surface doesn't flicker in and out). Pure.
 */
public final class Shaft {
    private Shaft() {
    }

    /** A pipe joins the well's water once that stands so far over the pipe's floor (m), and leaves it at its floor. */
    public static final double JOIN = 0.25;
    /** How fast a well's own water comes back up to the water around it once it's drawn less (m a second). */
    public static final double RISE = 0.1;

    /** Whether a pipe at height y is in a well's shaft: under its head, and no lower than the shaft's lowest open cell. */
    public static boolean in(int y, int head, int bottom) {
        return y < head && y >= bottom;
    }

    /** Whether a pipe in the shaft stands out of the well's own water (at own, y): a wet one only once that's at its floor. */
    public static boolean dry(boolean wasWet, int y, double own) {
        return wasWet ? y >= own : y + JOIN > own;
    }

    /** Whether a wet pipe has been left dry: the water's fallen to its floor. */
    public static boolean leaves(int y, double own) {
        return y >= own;
    }

    /** Whether a dry pipe has been reached: the water's risen JOIN over its floor. */
    public static boolean reached(int y, double own) {
        return y + JOIN <= own;
    }

    /** How far a well's own water is drawn under the water around it (m): what it gave over a second (kg) against the ground's resistance (Pa a kg/s). */
    public static double pulled(double kg, double resists, double density) {
        return Math.max(0, kg * resists / (density * Fluid.G));
    }

    /** How far it's drawn a second later, drawn no more: RISE less, and 0 (back where it stands) once that's all. */
    public static double rise(double pulled) {
        return pulled <= RISE ? 0 : pulled - RISE;
    }

    /** How many wells share what a chunk's ground gives: those that gave last second (busy), and this one if it didn't. */
    public static <T> int sharing(Set<T> busy, T me) {
        return busy == null ? 1 : busy.size() + (busy.contains(me) ? 0 : 1);
    }
}
