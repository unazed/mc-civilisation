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
 * to from on top of it (Farms.search). The first is worked out whole; once stale (past fresh ticks, or
 * a block placed or broken near it) it's checked again a few searches a tick while the old answer
 * stands, so a big farm going stale doesn't make one long tick. Dropped outright when its boundary
 * changes or its screen is opened, so that answer is new at once.
 */
final class Reaches {
    /** Searches a stale check does a tick at most, however often it's asked; and how long it waits for a tick with searching to spare (Access.spare) before doing one anyway. */
    private static final int SEARCHES_A_TICK = 2;
    private static final long WAITS = 40;

    interface Places {
        Set<Long> of(ServerLevel level, ConcordData data, BlockPos controller);
    }

    private static final class Entry {
        final BlockPos controller;
        Set<Long> unreachable;
        long at, stepped = Long.MIN_VALUE;
        boolean stale;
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

    Reaches(String what, long fresh, Places places, BiFunction<Level, BlockPos, Access.Destination> destination) {
        this.what = what;
        this.fresh = fresh;
        this.places = places;
        this.destination = destination;
    }

    private static String key(ServerLevel level, BlockPos c) {
        return SettlementService.dimensionId(level) + "@" + c.asLong();
    }

    Set<Long> unreachable(ServerLevel level, ConcordData data, BlockPos controller) {
        String k = key(level, controller);
        Entry e = kept.get(k);
        long now = level.getGameTime();
        if (e == null || now < e.at) { // never checked (or another world's answer): all of it now
            Set<Long> all = places.of(level, data, controller);
            e = new Entry(controller.immutable(), Farms.findUnreachable(level, controller, all, destination), now);
            kept.put(k, e);
            report(level, controller, null, e.unreachable, all.size());
            return e.unreachable;
        }
        if ((e.stale || now - e.at > fresh) && e.stepped != now && (Access.spare(level) || now - e.stepped > WAITS)) {
            e.stepped = now;
            Set<Long> all = null;
            if (e.pending == null) {
                all = places.of(level, data, controller);
                e.pending = Farms.search(level, controller, all, destination);
            }
            boolean done = false;
            for (int i = 0; i < SEARCHES_A_TICK && !done && (i == 0 || Access.spare(level)); i++) done = e.pending.step();
            if (done) {
                Set<Long> before = e.unreachable;
                e.unreachable = e.pending.bad();
                e.pending = null;
                e.stale = false;
                e.at = now;
                report(level, controller, before, e.unreachable, all == null ? -1 : all.size());
            }
        }
        return e.unreachable;
    }

    void forget(ServerLevel level, BlockPos controller) {
        kept.remove(key(level, controller));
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
