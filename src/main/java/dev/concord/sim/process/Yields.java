package dev.concord.sim.process;

/**
 * A machine's work where a batch gives part items (a washing table: 0.8 of a concentrate and 0.05 of
 * a by-product a crushed ore) and takes a liquid. Each output's part items are kept until they make
 * a whole one, so over many batches the yields are the recipe's. A batch starts only with its input
 * there, its liquid there and room for whatever its outputs might then come to; work on nothing is
 * lost, as in {@link Batches}. Plain Java, unit tested.
 */
public final class Yields {
    private static final double EPS = 1e-9;

    private Yields() {
    }

    /** A batch: so many of its input taken, so much of each output made (part items allowed), the work it takes, the litres of its liquid. */
    public record Spec(int in, double[] out, double time, double litres) {
        public static Spec of(Recipe r, String fluid) {
            double[] out = new double[r.outputs().size()];
            for (int i = 0; i < out.length; i++) out[i] = r.outputs().get(i).count();
            double time = r.effort().kind() == Recipe.Kind.WORKER ? r.effort().amount() * Recipe.WORK_PER_HOUR : r.effort().amount();
            return new Spec((int) Math.round(r.inputs().get(0).count()), out, time, r.litres(fluid));
        }
    }

    /** What's in the machine: its input, each output's whole items and the part of one kept, the work done on the batch, its liquid (L). */
    public record State(int in, int[] out, double[] part, double progress, double litres) {
    }

    /** Whether a batch can start (holds: what a slot takes). */
    public static boolean ready(State s, Spec p, int holds) {
        if (s.in() < p.in() || s.litres() < p.litres() - EPS) return false;
        for (int i = 0; i < p.out().length; i++) if (s.out()[i] + (int) Math.floor(s.part()[i] + p.out()[i] + EPS) > holds) return false;
        return true;
    }

    /** The machine worked for so much, in the batch's unit. */
    public static State run(State s, Spec p, int holds, double work) {
        int in = s.in();
        int[] out = s.out().clone();
        double[] part = s.part().clone();
        double progress = s.progress(), litres = s.litres();
        while (work > EPS) {
            if (!ready(new State(in, out, part, progress, litres), p, holds)) {
                progress = 0;
                break;
            }
            double step = Math.min(work, p.time() - progress);
            progress += step;
            work -= step;
            if (progress >= p.time() - EPS) {
                progress = 0;
                in -= p.in();
                litres = Math.max(0, litres - p.litres());
                for (int i = 0; i < part.length; i++) {
                    part[i] += p.out()[i];
                    int whole = (int) Math.floor(part[i] + EPS);
                    out[i] += whole;
                    part[i] = Math.max(0, part[i] - whole);
                }
            }
        }
        return new State(in, out, part, progress, litres);
    }
}
