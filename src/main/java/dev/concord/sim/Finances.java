package dev.concord.sim;

/**
 * How a villager's doing for money (the owner's call, 2026-12-27: finances, not pay alone): recent pay
 * against the going wage, with what's put by making up for pay that's been missed, and a little on top for
 * having it. With nothing put by it's just their pay. It's a factor of loyalty, and how freely they spend.
 * Plain Java, unit tested.
 */
public final class Finances {
    /** Food money for this many days is all the savings that count. */
    public static final double DAYS = 10;
    /** What those savings add on top, and the most finances come to (unless pay alone is more). */
    public static final double EXTRA = 0.15, CAP = 1.25;
    /** They start to spend more freely past this, in a straight line up to {@link #CAP}. */
    public static final double EASY = 0.9;

    private Finances() {
    }

    /** pay: the average of recent paydays (1: the going wage); days: how many days of food their purse would buy. */
    public static double factor(double pay, double days) {
        double put = Math.max(0, Math.min(1, days / DAYS));
        double covered = pay < 1 ? pay + put * (1 - pay) : pay;
        return Math.max(pay, Math.min(CAP, covered + EXTRA * put));
    }

    /** How freely someone with finances like these spends: 0 to 1. */
    public static double ease(double factor) {
        return Math.max(0, Math.min(1, (factor - EASY) / (CAP - EASY)));
    }
}
