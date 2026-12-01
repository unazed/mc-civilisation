package dev.concord.sim.econ;

/**
 * Walking inside a settlement, as a cost. A worker's day has fixed walks: from home to the Town
 * Hall for the waking sitting, then to work; to the Hall and back at the meal hour; back to the
 * Hall after work and on home. A farmer also carries the harvest to the stockpile nearest the farm,
 * a carry-load a trip. Legs are path lengths in blocks; time is length over walking speed, times a
 * day's multiplier drawn around how long real walks take against their planned length (learnt from
 * villagers that are walking in the world). Time walked inside work hours comes out of the work
 * (and is already counted as work); walking outside them counts as work for hunger and fatigue too.
 * Plain Java over Dice; every draw is traced.
 */
public final class TravelModule {
    /** Path lengths in blocks (NaN: no such leg, counted as 0). */
    public record Legs(double homeToHall, double hallToWork, double workToHall, double hallToHome, double workToStockpile) {
    }

    /** Walking speed (blocks a tick), the meal hour and a sitting's eating (ticks), and items carried a trip. */
    public record Rules(double blocksPerTick, double mealTicks, double eatTicks, int carry) {
    }

    /** Real walk time over planned (mean and spread of the ratio). */
    public record Walking(double mean, double sd) {
        public static final Walking DEFAULT = new Walking(1.2, 0.1);
    }

    /** The least a day's multiplier can be: nobody walks much faster than planned. */
    public static final double FLOOR = 0.8;

    private TravelModule() {
    }

    /** A day's multiplier from two uniform draws (a normal around the mean, by Box–Muller), at least FLOOR. */
    public static double multiplier(Walking w, double u1, double u2) {
        double z = Math.sqrt(-2 * Math.log(Math.max(1e-12, 1 - u1))) * Math.cos(2 * Math.PI * u2);
        return Math.max(FLOOR, w.mean() + w.sd() * z);
    }

    /** Ticks to walk a leg at the day's multiplier (0 for no leg). */
    public static double ticks(double blocks, Rules r, double m) {
        return Double.isNaN(blocks) || blocks <= 0 ? 0 : blocks / r.blocksPerTick() * m;
    }

    /**
     * A worker's walking for the day: inside work hours (home to the Hall, eating, on to work; and
     * whatever the meal-hour walk and meal run past the hour), walking outside work hours (the
     * meal-hour walk within the hour, then work to the Hall and home), and a farmer's hauling time
     * per item harvested (there and back, a carry-load a trip).
     */
    public static Trace.TravelDay day(Legs legs, Rules r, Walking w, BirthModule.Dice dice, long time, String settlement,
                                      String villager, Probe probe) {
        double u1 = dice.next(), u2 = dice.next();
        double m = multiplier(w, u1, u2);
        double toHall = ticks(legs.homeToHall(), r, m), toWork = ticks(legs.hallToWork(), r, m);
        double back = ticks(legs.workToHall(), r, m), home = ticks(legs.hallToHome(), r, m);
        double mealWalk = 2 * back;
        double inWork = toHall + r.eatTicks() + toWork + Math.max(0, mealWalk + r.eatTicks() - r.mealTicks());
        double outside = Math.min(mealWalk, r.mealTicks()) + back + home;
        double haul = r.carry() <= 0 ? 0 : 2 * ticks(legs.workToStockpile(), r, m) / r.carry();
        Trace.TravelDay rec = new Trace.TravelDay(time, settlement, villager, legs, r, w, new double[]{u1, u2}, m, inWork, outside, haul);
        if (probe.enabled()) probe.emit(rec);
        return rec;
    }

    /** What's left of a shift after walking inside it, as a share (0..1). */
    public static double share(double shiftTicks, double inWork) {
        return shiftTicks <= 0 ? 0 : Math.max(0, 1 - inWork / shiftTicks);
    }

    /** Learns from one real walk: its time over the planned time, moving the mean and spread by weight. */
    public static Walking learn(Walking w, double ratio, double weight) {
        if (Double.isNaN(ratio) || Double.isInfinite(ratio) || ratio <= 0) return w;
        double d = ratio - w.mean();
        double mean = w.mean() + weight * d;
        double var = (1 - weight) * (w.sd() * w.sd() + weight * d * d);
        return new Walking(mean, Math.sqrt(var));
    }
}
