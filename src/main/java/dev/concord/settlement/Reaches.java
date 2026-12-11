package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.debug.DebugLog;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * A reach check's answer kept per controller (a farm's plots, a lodge's stands): what can't be walked
 * to from on top of it (Farms.search). It's checked a few searches a tick: once stale (past fresh
 * ticks, or a block placed or broken near it) while the old answer stands, and the first time (a world
 * loaded, with every farm asked in one pass of the jobs: 50 ms) with everything taken as reachable
 * until it's done, a second or so. Dropped outright when its boundary changes or its screen is
 * opened, and that answer is worked out whole, so it's new at once.
 */
final class Reaches {
    /** How long a check under way waits for a tick with searching to spare (Access.spare) before carrying on anyway. */
    private static final long WAITS = 40;
    /** Every one made, for {@link #tick}. */
    private static final java.util.List<Reaches> ALL = new java.util.ArrayList<>();
    private static long stepped = Long.MIN_VALUE;

    /**
     * Every tick (TickSchedule): one check under way in this level carries on for a slice of a
     * millisecond (SlicedSearch), so a stale farm costs no tick more than that however many of its
     * plots can't be got to.
     */
    static void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (!Access.spare(level) && now >= stepped && now - stepped <= WAITS) return;
        String dim = SettlementService.dimensionId(level) + "@";
        for (Reaches r : ALL) {
            for (var en : r.kept.entrySet()) {
                Entry e = en.getValue();
                if (e.pending == null || !en.getKey().startsWith(dim)) continue;
                stepped = now;
                if (e.pending.step(Access.SLICE_NS)) {
                    Set<Long> before = e.first ? null : e.unreachable;
                    e.unreachable = e.pending.bad();
                    e.pending = null;
                    e.stale = false;
                    e.first = false;
                    e.at = now;
                    r.report(level, e.controller, before, e.unreachable, e.of);
                }
                return;
            }
        }
    }

    interface Places {
        Set<Long> of(ServerLevel level, ConcordData data, BlockPos controller);
    }

    private static final class Entry {
        final BlockPos controller;
        Set<Long> unreachable;
        long at;
        boolean stale, first;
        /** How many places the check under way is of. */
        int of;
        Farms.Search pending;

        Entry(BlockPos controller, Set<Long> unreachable, long at) {
            this.controller = controller;
            this.unreachable = unreachable;
            this.at = at;
        }
    }

    private final String what;
    private final long fresh;
    private final Places places;
    private final BiFunction<Level, BlockPos, Access.Destination> destination;
    private final Map<String, Entry> kept = new HashMap<>();
    /** Those forgotten on purpose: their next answer is worked out whole. */
    private final Set<String> whole = new java.util.HashSet<>();

    Reaches(String what, long fresh, Places places, BiFunction<Level, BlockPos, Access.Destination> destination) {
        this.what = what;
        this.fresh = fresh;
        this.places = places;
        this.destination = destination;
        ALL.add(this);
    }

    private static String key(ServerLevel level, BlockPos c) {
        return SettlementService.dimensionId(level) + "@" + c.asLong();
    }

    Set<Long> unreachable(ServerLevel level, ConcordData data, BlockPos controller) {
        String k = key(level, controller);
        Entry e = kept.get(k);
        long now = level.getGameTime();
        if ((e == null || now < e.at) && !whole.remove(k)) { // never checked (or another world's answer): a few searches a tick
            e = new Entry(controller.immutable(), Set.of(), now);
            e.stale = true;
            e.first = true;
            kept.put(k, e);
        }
        if (e == null || now < e.at) { // forgotten on purpose: all of it now
            Set<Long> all = places.of(level, data, controller);
            e = new Entry(controller.immutable(), Farms.findUnreachable(level, controller, all, destination), now);
            kept.put(k, e);
            report(level, controller, null, e.unreachable, all.size());
            return e.unreachable;
        }
        if ((e.stale || now - e.at > fresh) && e.pending == null) { // carried on by tick()
            Set<Long> all = places.of(level, data, controller);
            e.of = all.size();
            e.pending = Farms.search(level, controller, all, destination);
        }
        return e.unreachable;
    }

    void forget(ServerLevel level, BlockPos controller) {
        if (kept.remove(key(level, controller)) != null) whole.add(key(level, controller));
    }

    /** A block placed or broken by a player: checks near it go stale (started again if under way). */
    void touched(ServerLevel level, BlockPos pos) {
        if (kept.isEmpty()) return;
        String dim = SettlementService.dimensionId(level) + "@";
        for (var en : kept.entrySet()) {
            if (!en.getKey().startsWith(dim) || !Farms.near(en.getValue().controller, pos)) continue;
            en.getValue().stale = true;
            en.getValue().pending = null;
        }
    }

    private void report(ServerLevel level, BlockPos controller, Set<Long> before, Set<Long> now, int of) {
        if (before == null ? now.isEmpty() : before.size() == now.size()) return;
        DebugLog.log(level.getServer(), "reach", what + " at " + controller.toShortString() + ": "
                + now.size() + (of >= 0 ? " of " + of : "") + " unreachable");
    }
}
