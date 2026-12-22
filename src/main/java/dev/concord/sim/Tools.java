package dev.concord.sim;

/**
 * Work tools (the owner's design, 2026-12-22): a tool is a multiplier on one kind of work, beside
 * skill. With none a villager works as they always did, so a tool only ever helps. A workplace draws
 * them from the stockpiles it takes from, one a worker; a tool wears with the time its worker is on
 * shift and is gone when its life is spent, so the metal is a running cost.
 *
 * <p>Any tool of the right sort will do (the owner's ask: any pickaxe, not copper's alone): the game
 * side says which work an item is for (a pickaxe, an axe, a hoe, by the game's own tags) and hands
 * over the two numbers every such item has, how fast its material digs and how many uses are in it.
 * What they come to is worked out here, so another mod's pick counts with no line of its own. Pure.
 */
public final class Tools {
    private Tools() {
    }

    /** What each point of a material's digging speed adds to the rate of work (stone 4, copper 5, iron 6, diamond 8). */
    public static final double PER_SPEED = 0.05;
    /** Ticks on shift in each use of a tool: a copper tool's 190 uses are about six working days of eight hours. */
    public static final double PER_USE = 250;
    /** An item with no material to ask (another mod's, made its own way) counts as stone. */
    public static final double PLAIN_SPEED = 4;

    /** How much quicker work goes with a tool whose material digs at a speed. */
    public static double speed(double digs) {
        return 1 + Math.max(0, digs) * PER_SPEED;
    }

    /** The life in so many uses (ticks on shift). */
    public static double life(double uses) {
        return Math.max(0, uses) * PER_USE;
    }

    /** A tool in use: its item, the work it's for, how much quicker that goes with it, and the life left in it and in a new one (ticks on shift). */
    public record Held(String item, String work, double speed, double left, double life) {
        /** After some ticks of work: itself with less left, or null, worn out. */
        public Held worn(double ticks) {
            double l = left - Math.max(0, ticks);
            return l > 0 ? new Held(item, work, speed, l, life) : null;
        }

        /** The share of its life left (0 to 1). */
        public double share() {
            return life <= 0 ? 0 : Math.max(0, Math.min(1, left / life));
        }
    }

    /** A tool taken up: of a material that digs so fast, with so many uses in a new one and so many already gone. */
    public static Held taken(String item, Works.Work work, double digs, double uses, double used) {
        return new Held(item, work.id(), speed(digs), life(Math.max(0, uses - used)), life(uses));
    }

    /** How much quicker a work goes with what's held (nothing, or a tool for another work: 1). */
    public static double speed(Held held, Works.Work work) {
        return held == null || work == null || !held.work().equals(work.id()) ? 1 : held.speed();
    }
}
