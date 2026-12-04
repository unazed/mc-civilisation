package dev.concord.sim.flows;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Function;

/**
 * What a change takes apart, for liquids and flues alike: the networks at each changed cell and
 * beside it, and those that asked, and then every network sharing a stretch of joined cells with
 * them (reach: what any flood from in there could take, whatever the fluid), until none is left out.
 * Flooding that stretch again from its anchors, in the level's order, makes of it what a level-wide
 * rebuild would: no flood from outside comes in, and none from inside goes out. A new piece joining
 * two networks takes both; a piece taken out splitting one is looked at from both sides. Pure.
 */
public final class Rebuilds {
    private Rebuilds() {
    }

    /** The networks to take apart, in the order met, and the stretch of cells to flood again. */
    public record Plan<N>(Set<N> taken, Set<Long> reach) {
    }

    /**
     * changed: cells that changed; asked: networks that asked to be built again; at: the network a cell
     * is in now (null for none); cells: a network's cells; reach: every cell joined to some seeds (null
     * past max). Null if the stretch is past max cells: leave it to a level-wide rebuild.
     */
    public static <N> Plan<N> plan(Collection<Long> changed, Collection<N> asked, Function<Long, N> at, Function<N, Set<Long>> cells,
                                   Function<Set<Long>, Set<Long>> reach, int max) {
        Set<Long> seeds = new LinkedHashSet<>();
        for (long c : changed) {
            seeds.add(c);
            for (int i = 0; i < 6; i++) seeds.add(Cells.side(c, i));
        }
        Set<N> taken = new LinkedHashSet<>(asked);
        for (long s : seeds) {
            N n = at.apply(s);
            if (n != null) taken.add(n);
        }
        for (N n : taken) seeds.addAll(cells.apply(n));
        Set<Long> stretch = new HashSet<>();
        while (!seeds.isEmpty()) {
            Set<Long> more = reach.apply(seeds);
            if (more == null || stretch.size() + more.size() > max) return null;
            stretch.addAll(more);
            seeds = new LinkedHashSet<>();
            for (long c : more) {
                N n = at.apply(c);
                if (n == null || !taken.add(n)) continue;
                // Its old cells may now be apart from these: look from them too.
                for (long q : cells.apply(n)) if (!stretch.contains(q)) seeds.add(q);
            }
        }
        return new Plan<>(taken, stretch);
    }
}
