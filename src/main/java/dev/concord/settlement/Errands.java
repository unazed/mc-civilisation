package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.FreeTime;
import dev.concord.sim.econ.TravelModule;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What villagers do off shift, as a job is a list of duties: each {@link Errand} says who wants to go on it, how
 * much, where, how long it takes there and what's done. The rest is written here and in {@link WorkPlan} once, with
 * a body or without: only off shift and rested, each at their own moment, the one that pulls hardest first
 * (sim/FreeTime), only if there's time there and back before their next shift or bed, and one that comes to nothing
 * thought of again a while on. A new thing to do in free time is a class and its line in {@link #ALL}.
 */
public final class Errands {
    /** How long until another look after one that came to nothing, and the time to spare a trip must leave (ticks). */
    private static final int AGAIN = 600, SPARE = 300;

    private static final List<Errand> ALL = List.of(Shopping.ERRAND, Hearths.ERRAND);

    private Errands() {
    }

    /** Somewhere to go off shift, and something to do there. */
    abstract static class Errand {
        /** What they're doing on it (the debug tool's word). */
        abstract String doing();

        /** Whether they'd go now if they could. Asked often: nothing dear. */
        abstract boolean wants(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v);

        /** How hard it pulls, against the others: 1 can't wait, about 0.5 would be nice, 0 not at all. */
        abstract double pull(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v);

        /** Where they'd go from here ({@link #ticks} says if there's time for it), or null: nowhere worth it. */
        abstract Trip trip(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos at, long free);

        /** How long it takes once there (ticks). */
        abstract int takes();

        /** They've been there that long: what's done there, and where it takes them next (fuel to a fire), or null: it's over. */
        abstract Trip done(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos place);

        /** They set off some time in this long after they first could, so they don't all come at once (ticks). */
        int spread() {
            return 1500;
        }

        /** How near counts as there for a body. */
        double reach() {
            return 1.3;
        }
    }

    /** An errand they're off on: where they walk to, and the place it's at (a market's controller). */
    public record Trip(Errand errand, Access.Destination to, BlockPos place) {
        public double reach() {
            return errand.reach();
        }
    }

    /** When each next thinks of an errand (game time); absent: they haven't had the chance yet. */
    private static final Map<Errand, Map<UUID, Long>> NEXT = new HashMap<>();

    public static void clear() {
        NEXT.clear();
    }

    private static Map<UUID, Long> next(Errand e) {
        return NEXT.computeIfAbsent(e, k -> new HashMap<>());
    }

    /** Whether it isn't yet time they thought of it again. */
    static boolean waiting(ServerLevel level, Errand e, VillagerRecord v) {
        Long at = next(e).get(v.id());
        return at != null && level.getGameTime() < at;
    }

    /** Nothing came of it: they think again a while on. */
    static void later(ServerLevel level, Errand e, VillagerRecord v) {
        next(e).put(v.id(), level.getGameTime() + AGAIN);
    }

    /** They've done it: next time they've the chance afresh. */
    static void over(Errand e, VillagerRecord v) {
        next(e).remove(v.id());
    }

    /** Whether they'd go on this one now, as far as can be told without planning a walk. */
    private static boolean ready(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Errand e) {
        if (waiting(level, e, v) || !e.wants(level, data, s, v)) return false;
        if (Shifts.workingAt(level, v) != null || Sleep.wantsRest(level, data, v)) return false;
        if (next(e).containsKey(v.id())) return true;
        next(e).put(v.id(), level.getGameTime() + level.random.nextInt(e.spread()));
        return false;
    }

    /** Whether there's any errand they'd go on now, as far as can be told without planning a walk. */
    static boolean ready(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
        boolean any = false;
        for (Errand e : ALL) any |= ready(level, data, s, v, e); // each asked, so each has its moment set
        return any;
    }

    /** What they go and do from here, or null. */
    static Trip choose(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos at) {
        long free = free(level, v);
        return FreeTime.choose(ALL, e -> ready(level, data, s, v, e) ? e.pull(level, data, s, v) : 0, e -> {
            Trip t = e.trip(level, data, s, v, at, free);
            if (t == null) later(level, e, v);
            return t;
        });
    }

    /** Ticks the walk there and back takes, or -1: it can't be walked, or there isn't time for it and what's done there. */
    static double ticks(ServerLevel level, Errand e, BlockPos at, Access.Destination to, long free) {
        Walking.Walk walk = to == null ? null : Walking.walk(level, at, to);
        if (walk == null) return -1;
        double ticks = 2 * TravelModule.ticks(walk.blocks(), Walking.rules(), 1);
        return ticks + e.takes() + SPARE <= free ? ticks : -1;
    }

    /** Ticks until they're next on shift or it's bedtime. */
    private static long free(ServerLevel level, VillagerRecord v) {
        int hour = Shifts.hour(level);
        long into = Math.floorMod(level.getDayTime(), 1000L);
        for (int h = 1; h < 24; h++) {
            int at = (hour + h) % 24;
            if (ConcordConfig.bedtime(at) || Shifts.workingAt(level, v, at) != null) return h * 1000L - into;
        }
        return 24000L - into;
    }
}
