package dev.concord.sim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongPredicate;
import java.util.function.UnaryOperator;

/**
 * What was found looking at a place (a kiln's chamber, a still's parts), kept by its dimension and
 * position so it's looked at again only every so often, or when something near it changes. Each
 * structure kept its own: a map by a string put together and taken apart again, its own freshness
 * sum, and whether old ones were ever dropped or the lot cleared with the world differed from one
 * to the next. Every one made is cleared by {@link #clearAll} when the server stops. Not thread
 * safe: the server's thread. Plain Java, unit tested.
 */
public final class Timed<V> {
    private record Key(String dimension, long pos) {
    }

    private record Held<V>(V value, long at) {
    }

    private static final List<Timed<?>> ALL = new ArrayList<>();
    /** One not asked for in this long is dropped (ticks: twenty minutes). */
    private static final long KEEPS = 20 * 60 * 20;

    private final Map<Key, Held<V>> held = new HashMap<>();
    private final long fresh;
    private long swept;

    /** Looked at again after so many ticks. */
    public Timed(long fresh) {
        this.fresh = fresh;
        synchronized (ALL) {
            ALL.add(this);
        }
    }

    /**
     * What's there: what was found last if that's fresh, else looked at again (the look is given
     * what was found before, or null, to fall back on when it can't see).
     */
    public V get(String dimension, long pos, long now, UnaryOperator<V> look) {
        Key k = new Key(dimension, pos);
        Held<V> h = held.get(k);
        if (h != null && now >= h.at() && now - h.at() < fresh) return h.value();
        if (now < swept || now - swept > KEEPS) {
            swept = now;
            held.values().removeIf(o -> now < o.at() || now - o.at() > KEEPS);
        }
        V found = look.apply(h == null ? null : h.value());
        held.put(k, new Held<>(found, now));
        return found;
    }

    public void forget(String dimension, long pos) {
        held.remove(new Key(dimension, pos));
    }

    /** Forgets those in a dimension whose position this picks (a block changed near them). */
    public void forgetIf(String dimension, LongPredicate pos) {
        if (held.isEmpty()) return;
        held.keySet().removeIf(k -> k.dimension().equals(dimension) && pos.test(k.pos()));
    }

    public void clear() {
        held.clear();
        swept = 0;
    }

    /** Every one there is, cleared: what they hold belongs to one world. */
    public static void clearAll() {
        synchronized (ALL) {
            for (Timed<?> t : ALL) t.clear();
        }
    }
}
