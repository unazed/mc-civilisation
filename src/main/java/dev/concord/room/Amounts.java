package dev.concord.room;

/** Number formatting and storage maths shared by the stockpile. Plain Java, unit tested. */
public final class Amounts {
    private Amounts() {
    }

    /** Short counts for item grids: 999, 1.5k, 15k, 150k, 2.3M, 1.1B. Rounds down so it never overstates. */
    public static String shortFormat(long n) {
        if (n < 1000) return Long.toString(n);
        String[] units = {"k", "M", "B", "T"};
        double v = n;
        int u = -1;
        while (v >= 1000 && u < units.length - 1) {
            v /= 1000;
            u++;
        }
        if (v < 10) {
            double down = Math.floor(v * 10) / 10;
            return (down == Math.floor(down) ? Long.toString((long) down) : Double.toString(down)) + units[u];
        }
        return (long) Math.floor(v) + units[u];
    }

    /**
     * How many of an item one slot holds. Slot limits up to 99 are ordinary inventories, so the
     * item's own stack size applies (16 pearls, 1 sword). Bigger limits are bulk storage, which by
     * convention counts in 64-item stacks, so scale by the item's stack size.
     */
    public static long slotCapacity(int slotLimit, int maxStackSize) {
        if (slotLimit <= 99) return Math.min(slotLimit, maxStackSize);
        return (long) slotLimit * maxStackSize / 64;
    }
}
