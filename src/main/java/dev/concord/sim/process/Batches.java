package dev.concord.sim.process;

/**
 * Any machine's work, a batch at a time: while the inputs for a batch are there and every output
 * has room, work goes into the batch; when it's done the inputs are taken and the outputs made.
 * Work on nothing is lost. A machine that burns (an oven) uses heat as it goes, `burnRate` a unit
 * of work; short of heat it lights a fuel item, and with none it waits as it is. Heat is only used
 * while something's being made. Work is in the recipe's effort unit: an hour of standard work is
 * {@link Recipe#WORK_PER_HOUR}, a heat batch's time is its burn over the burn rate, rotation is joules.
 */
public final class Batches {
    private static final double EPS = 1e-9;

    private Batches() {
    }

    /** A batch: so many of each input taken, of each output made, the work it takes, and burn a unit of work (0: none). */
    public record Spec(int[] in, int[] out, double time, double burnRate) {
    }

    /** What's in the machine: each input and output, fuel items, heat left (ticks of burn), work done on the batch. */
    public record State(int[] in, int[] out, int fuel, double burn, double progress) {
    }

    /** Whether a batch can start: its inputs there, room for its outputs (holds: what a slot takes). */
    public static boolean ready(State s, Spec p, int holds) {
        for (int i = 0; i < p.in().length; i++) if (s.in()[i] < p.in()[i]) return false;
        for (int i = 0; i < p.out().length; i++) if (s.out()[i] + p.out()[i] > holds) return false;
        return true;
    }

    /** The machine worked for so much (fuelBurn: what a fuel item burns for). */
    public static State run(State s, Spec p, int holds, double work, int fuelBurn) {
        int[] in = s.in().clone(), out = s.out().clone();
        int fuel = s.fuel();
        double burn = Math.max(0, s.burn()), progress = s.progress(), rate = p.burnRate();
        while (work > EPS) {
            if (!ready(new State(in, out, fuel, burn, progress), p, holds)) {
                progress = 0;
                break;
            }
            double step = Math.min(work, p.time() - progress);
            if (rate > 0 && burn < step * rate - EPS) {
                if (fuel > 0 && fuelBurn > 0) {
                    fuel--;
                    burn += fuelBurn;
                    continue;
                }
                step = burn / rate;
                if (step <= EPS) break;
            }
            if (rate > 0) burn = Math.max(0, burn - step * rate);
            progress += step;
            work -= step;
            if (progress >= p.time() - EPS) {
                progress = 0;
                for (int i = 0; i < in.length; i++) in[i] -= p.in()[i];
                for (int i = 0; i < out.length; i++) out[i] += p.out()[i];
            }
        }
        return new State(in, out, fuel, burn, progress);
    }
}
