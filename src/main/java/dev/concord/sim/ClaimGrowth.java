package dev.concord.sim;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongPredicate;

/**
 * Which chunk a settlement's claim grows into next. It heads for the chunks its chief wants, then for rich ones, and
 * otherwise stays round; but a chunk is only taken with at least {@link #BESIDE} of the eight about it claimed, so it
 * goes there broadly, filling in as it goes, never in a line. Chunks are their x and z packed in a long.
 */
public final class ClaimGrowth {
    /** How many of the eight chunks about one must be claimed before it can be. */
    public static final int BESIDE = 3;
    /** How far off a wanted chunk and a rich one draw the claim (chunks past its edge), and how hard, against a rich one's 1 at most. */
    private static final int WANTED_REACH = 24, RICH_REACH = 5;
    private static final double WANTED = 3;
    /** What a chunk loses for each it's further from the Town Hall, and gains for each claimed one within two of it: an arm reaching out thickens as it goes. */
    private static final double FAR = 0.08, FILL = 0.11;

    private ClaimGrowth() {
    }

    public static long at(int x, int z) {
        return x & 0xFFFFFFFFL | (z & 0xFFFFFFFFL) << 32;
    }

    public static int x(long c) {
        return (int) c;
    }

    public static int z(long c) {
        return (int) (c >> 32);
    }

    /**
     * The next chunk, or null with nowhere to go.
     *
     * @param free whether a chunk may be claimed at all (nobody else's)
     * @param rich how rich a chunk is, 0 to 1, for those that are
     */
    public static Long next(Set<Long> claimed, long hall, Set<Long> wanted, LongPredicate free, Map<Long, Double> rich) {
        Set<Long> edge = new HashSet<>();
        for (long c : claimed) for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            long n = at(x(c) + d[0], z(c) + d[1]);
            if (!claimed.contains(n) && free.test(n)) edge.add(n);
        }
        Long best = null;
        double most = 0;
        // Hemmed in (another's land, a world's edge), a claim makes do with chunks that fewer of its own stand about.
        for (int beside = BESIDE; beside > 0 && best == null; beside--) {
            for (long c : edge) {
                if (about(claimed, c) < beside) continue;
                double score = score(claimed, hall, wanted, free, rich, c);
                if (best == null || score > most + 1e-9 || Math.abs(score - most) <= 1e-9 && c < best) {
                    best = c;
                    most = score;
                }
            }
        }
        return best;
    }

    /** A wanted chunk and those wanted that touch it, corners too, and those that touch them. */
    public static Set<Long> group(Set<Long> wanted, long c) {
        Set<Long> group = new HashSet<>(Set.of(c));
        List<Long> look = new ArrayList<>(group);
        while (!look.isEmpty()) {
            long a = look.remove(look.size() - 1);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                long b = at(x(a) + dx, z(a) + dz);
                if (wanted.contains(b) && group.add(b)) look.add(b);
            }
        }
        return group;
    }

    /** The chunks it would take, in order, until it has all those asked about; empty if it hasn't within so many. */
    public static List<Long> path(Set<Long> claimed, long hall, Set<Long> wanted, LongPredicate free, Map<Long, Double> rich, Set<Long> to, int most) {
        Set<Long> has = new HashSet<>(claimed);
        List<Long> path = new ArrayList<>();
        while (path.size() < most) {
            Long c = next(has, hall, wanted, free, rich);
            if (c == null) break;
            has.add(c);
            path.add(c);
            if (has.containsAll(to)) return path;
        }
        return List.of();
    }

    /** How many of the eight chunks about one are claimed. */
    public static int about(Set<Long> claimed, long c) {
        return about(claimed, c, 1);
    }

    private static int about(Set<Long> claimed, long c, int reach) {
        int n = 0;
        for (int dx = -reach; dx <= reach; dx++) for (int dz = -reach; dz <= reach; dz++) {
            if ((dx != 0 || dz != 0) && claimed.contains(at(x(c) + dx, z(c) + dz))) n++;
        }
        return n;
    }

    private static double score(Set<Long> claimed, long hall, Set<Long> wanted, LongPredicate free, Map<Long, Double> rich, long c) {
        double score = FILL * about(claimed, c, 2) - FAR * Math.hypot(x(c) - x(hall), z(c) - z(hall)), draw = 0;
        for (long w : wanted) {
            double d = apart(c, w);
            if (!claimed.contains(w) && free.test(w) && d <= WANTED_REACH) draw = Math.max(draw, WANTED * (1 - d / (WANTED_REACH + 1)));
        }
        for (Map.Entry<Long, Double> r : rich.entrySet()) {
            double d = apart(c, r.getKey());
            if (d <= RICH_REACH && !claimed.contains(r.getKey()) && free.test(r.getKey())) draw = Math.max(draw, r.getValue() * (1 - d / (RICH_REACH + 1)));
        }
        return score + draw;
    }

    private static double apart(long a, long b) {
        return Math.hypot(x(a) - x(b), z(a) - z(b));
    }
}
