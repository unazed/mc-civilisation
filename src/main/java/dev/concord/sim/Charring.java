package dev.concord.sim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A charcoal clamp's rules (the owner's design, 2026-12-06): logs stacked round a stake, covered in
 * earth, left to smoulder. The charge is every log joined to the stake within RADIUS; a log face open
 * to the air is a leak, and a clamp with a leak can't be lit. The flue straight up from the stake is
 * its vent, where it's lit from, and may stay open. It burns two to three game days by its
 * size, cools a quarter of one, and gives a charcoal for two logs tended, falling towards one for
 * three for the share of the burn nobody watched (softened: never nothing). Positions are offsets from
 * the stake. Pure.
 */
public final class Charring {
    private Charring() {
    }

    /** How far from the stake a clamp reaches sideways and up, and the most logs it holds. */
    public static final int RADIUS = 4, MOST = 256;
    /** A game day (ticks), and the cooling after the burn. */
    public static final long DAY = 24000, COOL = DAY / 4;
    /** Charcoal a log gives tended and untended. */
    public static final double TENDED = 1 / 2.0, UNTENDED = 1 / 3.0;
    /**
     * Burn time a tick of watching covers (softened: a collier on a day shift sees to a clamp that
     * keeps through the night, as the real ones did, sleeping beside it in turns).
     */
    public static final double COVERS = 2;

    /** Where a clamp is: not lit, gone out (opened while burning), burning, cooling, or done (to be charred). */
    public enum Phase { UNLIT, OUT, BURNING, COOLING, DONE }

    /**
     * A clamp's burn: the logs its charge is built of (item ids, most first; empty until it was first
     * lit), when it was lit (game time, UNLIT while it isn't; moved on when it's relit after going out, so
     * the time already burnt counts), the burn time watched, the logs in the charge, and when it went
     * out (-1 unless it has).
     */
    public record Clamp(List<String> kinds, long since, long watched, int logs, long outAt) {
        /** since while it isn't lit (any real time, even one before the world began, is a time it was lit). */
        public static final long UNLIT = Long.MIN_VALUE;
        public static final Clamp NONE = new Clamp(List.of(), UNLIT, 0, 0, -1);

        public boolean lit() {
            return since != UNLIT;
        }

        /** Ticks it has burnt (and cooled) so far. */
        public long progress(long now) {
            return !lit() ? 0 : Math.max(0, (outAt >= 0 ? outAt : now) - since);
        }

        public Phase phase(long now) {
            if (!lit()) return Phase.UNLIT;
            if (outAt >= 0) return Phase.OUT;
            long p = progress(now), burn = burnTicks(logs);
            return p < burn ? Phase.BURNING : p < burn + COOL ? Phase.COOLING : Phase.DONE;
        }

        /** The share of the burn so far that was watched, 0 to 1. */
        public double tended(long now) {
            long p = Math.min(progress(now), burnTicks(logs));
            return p <= 0 ? 0 : Math.min(1, watched / (double) p);
        }

        /** Lit now with this charge; after going out, the burn goes on where it stopped. */
        public Clamp light(long now, int charge, List<String> built) {
            if (outAt >= 0) return new Clamp(built, now - progress(now), watched, charge, -1);
            return new Clamp(built, now, 0, charge, -1);
        }

        /** Opened to the air while it burnt: it goes out, keeping what it had burnt. */
        public Clamp out(long now) {
            return outAt >= 0 || !lit() ? this : new Clamp(kinds, since, watched, logs, now);
        }

        /** Watched for ticks while it burns: each covers COVERS of the burn, never more than has passed. */
        public Clamp watch(long now, double ticks) {
            if (phase(now) != Phase.BURNING) return this;
            long cap = Math.min(progress(now), burnTicks(logs));
            return new Clamp(kinds, since, Math.min(cap, watched + Math.round(ticks * COVERS)), logs, outAt);
        }

        /** Burnt out and charred: unlit again, its kinds and size kept for the next charge. */
        public Clamp charred() {
            return new Clamp(kinds, UNLIT, 0, logs, -1);
        }
    }

    /** What a cell round a clamp is: a log of its charge, a charred stack, something that seals it, or open air. */
    public enum Cell { LOG, CHARRED, SEAL, OPEN }

    /** What's at an offset from the stake, or null when it can't be known now (not loaded). */
    public interface World {
        Cell at(int dx, int dy, int dz);
    }

    /** A clamp as it stands: its charge (offsets of its logs, or of its charred stacks) and its leaks (open cells a log touches). */
    public record Scan(List<int[]> charge, List<int[]> leaks) {
        public boolean sealed() {
            return leaks.isEmpty();
        }
    }

    private static long key(int dx, int dy, int dz) {
        return ((long) (dx + 512) << 20) | ((long) (dy + 512) << 10) | (dz + 512);
    }

    /** Whether an offset is in the flue straight up from the stake. */
    public static boolean vent(int dx, int dy, int dz) {
        return dx == 0 && dz == 0 && dy > 0;
    }

    /** Whether an offset is inside the clamp's reach: within RADIUS sideways, from a block under the stake to RADIUS over it. */
    public static boolean inReach(int dx, int dy, int dz) {
        return Math.abs(dx) <= RADIUS && Math.abs(dz) <= RADIUS && dy >= -1 && dy <= RADIUS;
    }

    /**
     * The clamp round a stake: the cells of kind (LOG, or CHARRED for a burnt one) joined to the stake
     * face to face within reach, and every open cell one of them touches. Null if a cell it needed
     * couldn't be known.
     */
    public static Scan scan(World world, Cell kind) {
        List<int[]> charge = new ArrayList<>();
        Set<Long> leaks = new LinkedHashSet<>();
        List<int[]> leakCells = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        seen.add(key(0, 0, 0));
        queue.add(new int[]{0, 0, 0});
        int[][] steps = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            for (int[] s : steps) {
                int x = c[0] + s[0], y = c[1] + s[1], z = c[2] + s[2];
                if (x == 0 && y == 0 && z == 0) continue;
                Cell at = world.at(x, y, z);
                if (at == null) return null;
                if (at == Cell.OPEN) {
                    // The flue straight up from the stake is the clamp's vent (where it's lit), not a leak.
                    if (!vent(x, y, z) && leaks.add(key(x, y, z))) leakCells.add(new int[]{x, y, z});
                    continue;
                }
                if (at != kind || !inReach(x, y, z) || charge.size() >= MOST || !seen.add(key(x, y, z))) continue;
                charge.add(new int[]{x, y, z});
                queue.add(new int[]{x, y, z});
            }
        }
        return new Scan(charge, leakCells);
    }

    /** How long a charge of so many logs burns (ticks): two days, a day more for every 128 logs, at most three. */
    public static long burnTicks(int logs) {
        return Math.round(DAY * Math.min(3.0, 2.0 + logs / 128.0));
    }

    /** Whole charcoal a burnt charge gives: rounded, at least one for any logs at all. */
    public static int yield(int logs, double tended) {
        return logs <= 0 ? 0 : Math.max(1, (int) Math.round(charcoal(logs, tended)));
    }

    /** Whether the i-th of a charge's logs (of logs) gives a charcoal, so that count of them do, spread evenly. */
    public static boolean yields(int i, int logs, int count) {
        if (logs <= 0) return false;
        return (long) (i + 1) * count / logs > (long) i * count / logs;
    }

    /** Charcoal from so many logs, with this share (0 to 1) of the burn watched. */
    public static double charcoal(int logs, double tended) {
        double t = Math.max(0, Math.min(1, tended));
        return logs * (t * TENDED + (1 - t) * UNTENDED);
    }
}
