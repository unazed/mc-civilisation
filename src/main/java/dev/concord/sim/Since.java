package dev.concord.sim;

/**
 * When something was last told or looked at (game ticks), for the two questions asked of it
 * everywhere: was it within so many ticks ({@link #within}: a reading only stands while whoever
 * gives it keeps giving it), and is it time again ({@link #due}: looked at every so often). One
 * place, because each written by hand got the never-yet case wrong in its own way: counted from
 * the least long there is, "now less then" runs over and reads as just told (a cylinder never fed
 * counted as fed; a heating wall gave its ovens nothing). Time gone backwards (another world)
 * counts as long ago. Plain Java, unit tested.
 */
public final class Since {
    private static final long NEVER = Long.MIN_VALUE;
    private long at = NEVER;

    /** Told, or looked at, now. */
    public void mark(long now) {
        at = now;
    }

    /** As if never told. */
    public void clear() {
        at = NEVER;
    }

    public boolean never() {
        return at == NEVER;
    }

    /** Whether it was told no more than so many ticks ago. */
    public boolean within(long now, long ticks) {
        return at != NEVER && now >= at && now - at <= ticks;
    }

    /** Whether it's time again: never yet, or so many ticks since, or time's gone backwards. */
    public boolean due(long now, long every) {
        return at == NEVER || now < at || now - at >= every;
    }

    /** The ticks since (the most there are, if never). */
    public long ticks(long now) {
        return at == NEVER || now < at ? Long.MAX_VALUE : now - at;
    }
}
