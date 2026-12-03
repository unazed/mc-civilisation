package dev.concord.sim;

/**
 * Milling and baking's standard numbers, and a quern's and an oven's work as they were first
 * written (the reference sim/process/Batches is checked against). Fuel is counted in ticks of
 * burn, as a furnace counts it. Plain Java, unit tested.
 */
public final class Baking {
    /**
     * millTicks: work to mill one wheat. bakeTicks: work to bake one loaf. flourPerLoaf: flour a
     * loaf takes. burnPerLoaf: ticks of burn a loaf takes (a furnace's 200 an item).
     */
    public record Rules(double millTicks, double bakeTicks, int flourPerLoaf, int burnPerLoaf) {
    }

    /** One wheat a flour in 0.02 h, three flour a loaf in 0.05 h (the chains page's numbers), a furnace's burn a loaf. */
    public static final Rules STANDARD = new Rules(20, 50, 3, 200);

    // ---- the machines ----

    /** A quern: wheat waiting, flour made, and the work done on the wheat being milled (ticks). */
    public record Quern(int wheat, int flour, double progress) {
    }

    /**
     * A quern worked for so many ticks: a wheat at a time becomes a flour, while there's wheat and
     * the flour has room (holds: what its slot takes). Work on nothing is lost.
     */
    public static Quern mill(Quern q, int holds, double work, Rules r) {
        int wheat = q.wheat(), flour = q.flour();
        double progress = q.progress();
        while (work > EPS) {
            if (wheat <= 0 || flour >= holds) {
                progress = 0;
                break;
            }
            double step = Math.min(work, r.millTicks() - progress);
            progress += step;
            work -= step;
            if (progress >= r.millTicks() - EPS) {
                progress = 0;
                wheat--;
                flour++;
            }
        }
        return new Quern(wheat, flour, progress);
    }

    /** An oven: flour waiting, fuel items waiting, bread made, heat left (ticks of burn), and the work done on the loaf in it (ticks). */
    public record Oven(int flour, int fuel, int bread, double burn, double progress) {
    }

    /**
     * An oven left to bake for so many ticks: a loaf at a time, taking its flour when it's done,
     * while there's flour for one and the bread has room. Baking uses heat as it goes (a loaf's
     * burn over a loaf's time); short of heat it lights a fuel item (fuelBurn: what one burns
     * for), and with none it waits as it is. Heat is only used while something bakes.
     */
    public static Oven bake(Oven o, int fuelBurn, int holds, double work, Rules r) {
        int flour = o.flour(), fuel = o.fuel(), bread = o.bread();
        double burn = Math.max(0, o.burn()), progress = o.progress();
        double rate = r.bakeTicks() <= 0 ? 0 : r.burnPerLoaf() / r.bakeTicks();
        while (work > EPS) {
            if (flour < r.flourPerLoaf() || bread >= holds) {
                progress = 0;
                break;
            }
            double step = Math.min(work, r.bakeTicks() - progress);
            if (burn < step * rate - EPS) {
                if (fuel > 0 && fuelBurn > 0) {
                    fuel--;
                    burn += fuelBurn;
                    continue;
                }
                step = burn / rate;
                if (step <= EPS) break;
            }
            burn = Math.max(0, burn - step * rate);
            progress += step;
            work -= step;
            if (progress >= r.bakeTicks() - EPS) {
                progress = 0;
                flour -= r.flourPerLoaf();
                bread++;
            }
        }
        return new Oven(flour, fuel, bread, burn, progress);
    }

    private static final double EPS = 1e-9;
}
