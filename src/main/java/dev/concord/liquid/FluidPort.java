package dev.concord.liquid;

import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.Parcel;

import java.util.function.Supplier;

/**
 * A block that gives fluid to the pipes or takes it from them: a valve on a boiler, a hotwell, a
 * receiver, a machine's slot, a barrel on its stand. There are only two things such a block does,
 * and each used to be written out again in a class for its machine (nine of them, each walking
 * every network's feeds every tick): it offers a parcel, or it takes one. So a block says which,
 * with a parcel, and one loop ({@link FluidPorts}) does the rest each tick: before the network's
 * step it sets the block's reservoir from what it offers or takes; after it, it hands the block
 * the parcel that crossed. Which way a block faces the pipes (a source or a sink) is as the network
 * built it ({@link PipeFeed#feed}).
 *
 * <p>What crosses is always a {@link Parcel}, a tick's worth: never a bare rate, which each machine
 * turned back into kilograms with its own tick length.
 */
public interface FluidPort {
    /** A liquid network's step (s): a rate over this is a tick's parcel. */
    double TICK = 0.05;

    /**
     * What a source gives a line this tick: the parcel is as it leaves (its temperature, what it
     * carries), its mass the most there is to give this tick. gauge: the pressure it stands at (Pa
     * over the outside), or NaN where the block only pushes (an offtake, a trap). stiffness and
     * relief: how hard it's pushed (as {@link dev.concord.sim.flows.FluidNetwork#displacement}).
     */
    record Offer(Parcel most, double gauge, double stiffness, double relief) {
        /** Standing at a pressure, let through as tight as a valve. */
        public static Offer at(Parcel most, double gauge) {
            return new Offer(most, gauge, Feed.STIFFNESS, 1e-3);
        }

        /** Pushed out, at no pressure of its own, up to a relief (Pa). */
        public static Offer pushed(Parcel most, double stiffness, double relief) {
            return new Offer(most, Double.NaN, stiffness, relief);
        }
    }

    /**
     * What a sink takes from a line this tick: the most (kg/s; with no limit of its own, what the
     * pipes bring), and the pressure its far side stands at (Pa over the outside; NaN: not held).
     */
    record Take(double most, double gauge) {
        public static final Take SHUT = new Take(0, Double.NaN);

        public static Take of(double kgPerSecond) {
            return new Take(Math.max(0, kgPerSecond), Double.NaN);
        }

        /** Open, taking what comes. */
        public static Take open() {
            return new Take(Double.POSITIVE_INFINITY, Double.NaN);
        }

        /** With its far side at a pressure (a boiler's drum, a condenser's shell). */
        public Take against(double gauge) {
            return new Take(most, gauge);
        }
    }

    /** Built as a source: what it offers a line of this fluid (null, or none of it: shut). */
    default Offer offers(String fluid) {
        return null;
    }

    /** Built as a sink: what it takes from a line of this fluid (null: shut). line: the fluid at it, when it matters what that carries. */
    default Take takes(String fluid, Supplier<Parcel> line) {
        return null;
    }

    /** After the step, a source: what the pipes drew this tick (nothing: none of it, as it stands in the line). */
    default void gave(Parcel drawn) {
    }

    /** After the step, a sink: what came in this tick (nothing: none of it, as it stands in the line). */
    default void took(Parcel came) {
    }
}
